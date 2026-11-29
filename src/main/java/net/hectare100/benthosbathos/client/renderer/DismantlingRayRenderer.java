package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.hectare100.benthosbathos.entity.DismantlingRayEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public class DismantlingRayRenderer extends EntityRenderer<DismantlingRayEntity> {
    private static final ResourceLocation WHITE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    // 魔法陣の規模を15倍化（半径・前後展開の奥行き・線幅すべて15倍）
    private static final float MAGIC_CIRCLE_SCALE = 15.0F;
    // ビームの径を10倍化（外殻半径 6.4m / コア半径 2.8m）
    private static final float BEAM_RADIUS_SCALE = 10.0F;

    // 立体展開する5層の魔法陣パラメータ（Zオフセット, 基本半径, 回転速度倍率）
    private static final float[] LAYER_Z_OFFSETS = {-1.8F, 0.0F, 2.4F, 5.2F, 8.5F};
    private static final float[] LAYER_RADII     = {1.45F, 2.35F, 1.75F, 1.25F, 0.85F};
    private static final float[] LAYER_ROT_SPEED = {-5.5F, 4.0F, -6.5F, 7.5F, -9.0F};

    public DismantlingRayRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(DismantlingRayEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        float time = entity.tickCount + partialTick;
        float seed = entity.getRotSeed();
        int state = entity.getRayState();
        float stateTicks = entity.getStateTicks() + partialTick;

        Vec3 dir = entity.getRayDirection();
        if (dir.lengthSqr() < 1.0E-6D) {
            dir = new Vec3(0.0D, -1.0D, 0.0D);
        } else {
            dir = dir.normalize();
        }

        float yawDeg = (float) (Math.atan2(dir.x, dir.z) * Mth.RAD_TO_DEG);
        float horizLen = (float) Math.sqrt(dir.x * dir.x + dir.z * dir.z);
        float pitchDeg = (float) (-Math.atan2(dir.y, horizLen) * Mth.RAD_TO_DEG);

        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(yawDeg));
        poseStack.mulPose(Axis.XP.rotationDegrees(pitchDeg));

        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(WHITE_TEXTURE));

        if (state == DismantlingRayEntity.STATE_STANDBY) {
            // 展開待機フェーズ：1秒かけて0から展開し、全13個が揃うまで単純な魔法陣が回転待機
            float deployRatio = Mth.clamp(stateTicks / (float) DismantlingRayEntity.DEPLOY_ANIM_TICKS, 0.05F, 1.0F);
            float ease = 1.0F - (1.0F - deployRatio) * (1.0F - deployRatio);
            float radius = 2.00F * MAGIC_CIRCLE_SCALE * ease;
            float lineThickness = 0.08F * MAGIC_CIRCLE_SCALE;
            float rot = time * 2.8F + seed;

            renderMagicCircleLayer(consumer, poseStack, 0.0F, radius, rot, lineThickness, 185, false);
        } else if (state == DismantlingRayEntity.STATE_CHARGING) {
            // ロック後・1秒無追尾チャージ：六芒星が浮かび上がり高速回転しながら少し拡大
            float chargeProgress = Mth.clamp(stateTicks / (float) DismantlingRayEntity.CHARGE_DURATION_TICKS, 0.0F, 1.0F);
            float radius = 2.00F * MAGIC_CIRCLE_SCALE * (1.0F + 0.12F * chargeProgress);
            float lineThickness = 0.095F * MAGIC_CIRCLE_SCALE;
            float rot = time * 7.5F + seed;
            int alpha = (int) Mth.lerp(chargeProgress, 200.0F, 245.0F);

            renderMagicCircleLayer(consumer, poseStack, 0.0F, radius, rot, lineThickness, alpha, true);
        } else {
            // 照射フェーズ（3秒間）：
            // 1. ビームを軸として前後に立体展開する回転拡大魔法陣（5層・15倍スケール）
            float deployProgress = Mth.clamp(stateTicks / 8.0F, 0.0F, 1.0F);
            float deployEase = 1.0F - (1.0F - deployProgress) * (1.0F - deployProgress);
            float fadeOut = Mth.clamp((DismantlingRayEntity.FIRE_DURATION_TICKS - stateTicks) / 8.0F, 0.0F, 1.0F);
            float pulse = 1.0F + 0.05F * Mth.sin(time * 0.45F + seed);
            float lineThickness = 0.085F * MAGIC_CIRCLE_SCALE;

            for (int i = 0; i < LAYER_Z_OFFSETS.length; i++) {
                float zOffset = LAYER_Z_OFFSETS[i] * MAGIC_CIRCLE_SCALE * deployEase;
                float radius = LAYER_RADII[i] * MAGIC_CIRCLE_SCALE * (0.65F + 0.35F * deployEase) * pulse * fadeOut;
                float rot = time * LAYER_ROT_SPEED[i] + seed + i * 36.0F;
                int alpha = (int) ((i == 1 ? 235 : 190) * fadeOut);
                boolean detailed = (i == 1 || i == 2);

                if (radius > 0.1F && alpha > 5) {
                    renderMagicCircleLayer(consumer, poseStack, zOffset, radius, rot, lineThickness, alpha, detailed);
                }
            }

            // 2. 三角形断面の2重光条ビーム（10倍太さ）
            float beamLen = entity.getBeamLength();
            float beamScale = (0.85F + 0.15F * Mth.sin(time * 0.8F)) * fadeOut;
            if (beamLen > 0.1F && beamScale > 0.05F) {
                renderTriangularBeam(consumer, poseStack, beamLen, time, seed, beamScale, fadeOut);
            }
        }

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    private void renderMagicCircleLayer(VertexConsumer consumer, PoseStack poseStack,
                                        float zOffset, float radius, float rotDeg,
                                        float lineThickness, int alpha, boolean withHexagram) {
        poseStack.pushPose();
        poseStack.translate(0.0F, 0.0F, zOffset);
        poseStack.mulPose(Axis.ZP.rotationDegrees(rotDeg));
        Matrix4f pose = poseStack.last().pose();

        int outerColor = FastColor.ARGB32.color(alpha, 195, 240, 255);
        int innerColor = FastColor.ARGB32.color(Math.min(255, alpha + 20), 255, 255, 255);

        int segments = 24;
        float rOuter = radius;
        float rInner = Math.max(0.05F, radius - lineThickness);
        for (int i = 0; i < segments; i++) {
            float a0 = (Mth.TWO_PI * i) / segments;
            float a1 = (Mth.TWO_PI * (i + 1)) / segments;
            emitRingSegment(consumer, pose, a0, a1, rInner, rOuter, outerColor);
        }

        emitInscribedTriangle(consumer, pose, radius * 0.92F, lineThickness * 0.9F, 0.0F, innerColor);

        if (withHexagram) {
            emitInscribedTriangle(consumer, pose, radius * 0.92F, lineThickness * 0.9F, Mth.PI, outerColor);
        }

        poseStack.popPose();
    }

    private void emitInscribedTriangle(VertexConsumer consumer, Matrix4f pose,
                                       float radius, float thickness, float angleOffset, int color) {
        Vector3f[] pts = new Vector3f[3];
        for (int i = 0; i < 3; i++) {
            float ang = angleOffset + (Mth.TWO_PI * i) / 3.0F;
            pts[i] = new Vector3f(Mth.cos(ang) * radius, Mth.sin(ang) * radius, 0.0F);
        }
        for (int i = 0; i < 3; i++) {
            emitLineRibbon(consumer, pose, pts[i], pts[(i + 1) % 3], thickness, color);
        }
    }

    private void emitRingSegment(VertexConsumer consumer, Matrix4f pose,
                                 float a0, float a1, float rIn, float rOut, int color) {
        float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
        float c1 = Mth.cos(a1), s1 = Mth.sin(a1);

        Vector3f p0Out = new Vector3f(c0 * rOut, s0 * rOut, 0.0F);
        Vector3f p1Out = new Vector3f(c1 * rOut, s1 * rOut, 0.0F);
        Vector3f p1In  = new Vector3f(c1 * rIn,  s1 * rIn,  0.0F);
        Vector3f p0In  = new Vector3f(c0 * rIn,  s0 * rIn,  0.0F);

        emitDoubleSidedQuad(consumer, pose, p0Out, p1Out, p1In, p0In, color);
    }

    private void emitLineRibbon(VertexConsumer consumer, Matrix4f pose,
                                Vector3f a, Vector3f b, float halfWidth, int color) {
        float dx = b.x - a.x;
        float dy = b.y - a.y;
        float len = Mth.sqrt(dx * dx + dy * dy);
        if (len < 1.0E-5F) {
            return;
        }
        float nx = (-dy / len) * halfWidth;
        float ny = (dx / len) * halfWidth;

        Vector3f v0 = new Vector3f(a.x - nx, a.y - ny, 0.0F);
        Vector3f v1 = new Vector3f(b.x - nx, b.y - ny, 0.0F);
        Vector3f v2 = new Vector3f(b.x + nx, b.y + ny, 0.0F);
        Vector3f v3 = new Vector3f(a.x + nx, a.y + ny, 0.0F);

        emitDoubleSidedQuad(consumer, pose, v0, v1, v2, v3, color);
    }

    /**
     * 三角形断面を持つ2重三角柱ビームの描画（10倍径）
     */
    private void renderTriangularBeam(VertexConsumer consumer, PoseStack poseStack,
                                      float length, float time, float seed,
                                      float scale, float fadeOut) {
        poseStack.pushPose();
        poseStack.mulPose(Axis.ZP.rotationDegrees(time * 14.0F + seed));
        Matrix4f pose = poseStack.last().pose();

        // 外殻の蒼白オーラ三角柱（0.64 * 10 = 6.4m）
        int shellAlpha = (int) (130 * fadeOut);
        int shellColor = FastColor.ARGB32.color(shellAlpha, 180, 232, 255);
        emitTriangularPrism(consumer, pose, 0.64F * BEAM_RADIUS_SCALE * scale, length, shellColor);

        // 中心の純白高輝度コア三角柱（0.28 * 10 = 2.8m）
        int coreAlpha = (int) (245 * fadeOut);
        int coreColor = FastColor.ARGB32.color(coreAlpha, 255, 255, 255);
        emitTriangularPrism(consumer, pose, 0.28F * BEAM_RADIUS_SCALE * scale, length, coreColor);

        poseStack.popPose();
    }

    private void emitTriangularPrism(VertexConsumer consumer, Matrix4f pose,
                                     float radius, float length, int color) {
        Vector3f[] front = new Vector3f[3];
        Vector3f[] back = new Vector3f[3];
        for (int i = 0; i < 3; i++) {
            float angle = (Mth.TWO_PI * i) / 3.0F;
            float x = Mth.cos(angle) * radius;
            float y = Mth.sin(angle) * radius;
            front[i] = new Vector3f(x, y, 0.0F);
            back[i]  = new Vector3f(x, y, length);
        }

        for (int i = 0; i < 3; i++) {
            int next = (i + 1) % 3;
            emitDoubleSidedQuad(consumer, pose, front[i], front[next], back[next], back[i], color);
        }
    }

    private void emitDoubleSidedQuad(VertexConsumer consumer, Matrix4f pose,
                                     Vector3f v0, Vector3f v1, Vector3f v2, Vector3f v3, int argb) {
        int light = LightTexture.FULL_BRIGHT;
        // 表面
        consumer.addVertex(pose, v0.x, v0.y, v0.z).setColor(argb).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
        consumer.addVertex(pose, v1.x, v1.y, v1.z).setColor(argb).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
        consumer.addVertex(pose, v2.x, v2.y, v2.z).setColor(argb).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
        consumer.addVertex(pose, v3.x, v3.y, v3.z).setColor(argb).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);

        // 裏面
        consumer.addVertex(pose, v0.x, v0.y, v0.z).setColor(argb).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
        consumer.addVertex(pose, v3.x, v3.y, v3.z).setColor(argb).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
        consumer.addVertex(pose, v2.x, v2.y, v2.z).setColor(argb).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
        consumer.addVertex(pose, v1.x, v1.y, v1.z).setColor(argb).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
    }

    @Override
    public ResourceLocation getTextureLocation(DismantlingRayEntity entity) {
        return WHITE_TEXTURE;
    }
}