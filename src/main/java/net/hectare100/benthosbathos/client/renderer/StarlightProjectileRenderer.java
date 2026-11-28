package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.hectare100.benthosbathos.entity.StarlightProjectileEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public class StarlightProjectileRenderer extends EntityRenderer<StarlightProjectileEntity> {
    private static final ResourceLocation WHITE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    private static final float SQRT3_HALF = 0.8660254F;

    public StarlightProjectileRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(StarlightProjectileEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        // 着弾後の多段階バースト待機中は星本体を描画しない
        if (entity.isBursting()) {
            return;
        }

        float time = entity.tickCount + partialTick;
        float seed = entity.getRotSeed();

        // フィナーレ星は3秒（60 tick）かけて大きく膨らみ、通常星は10 tickで素早く展開する
        float growTicks = entity.isFinale() ? (float) StarlightProjectileEntity.FINALE_CHARGE_TICKS : 10.0F;
        float spawnGrowRatio = Mth.clamp(time / growTicks, 0.08F, 1.0F);
        float pulse = 1.0F + 0.06F * Mth.sin(time * 0.35F + seed);
        float scale = entity.getScale() * spawnGrowRatio * pulse;

        poseStack.pushPose();
        poseStack.translate(0.0D, entity.getBbHeight() * 0.5D, 0.0D);

        renderDragonStyleRays(poseStack, bufferSource, time, seed, scale);
        renderRotatingTriangleCluster(poseStack, bufferSource, time, seed, scale);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    /**
     * 白い平面の正三角形6枚をそれぞれ異なる3軸回転・傾きで重ねて立体的な星の結晶を形成
     */
    private void renderRotatingTriangleCluster(PoseStack poseStack, MultiBufferSource bufferSource,
                                               float time, float seed, float scale) {
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(WHITE_TEXTURE));
        int fullBright = LightTexture.FULL_BRIGHT;

        // 外殻の半透明純白三角形（4枚）と、中心の濃密な純白コア三角形（2枚）
        for (int i = 0; i < 6; i++) {
            poseStack.pushPose();

            float layerScale = (i < 2) ? scale * 0.65F : scale * (0.95F + 0.08F * (i % 3));
            float speedDir = (i % 2 == 0) ? 1.0F : -1.0F;
            float rotX = (time * (3.2F + i * 0.7F) * speedDir) + seed * 17.0F + i * 60.0F;
            float rotY = (time * (4.1F - i * 0.5F) * -speedDir) + seed * 23.0F + i * 45.0F;
            float rotZ = (time * (2.6F + i * 0.6F)) + i * 30.0F;

            poseStack.mulPose(Axis.XP.rotationDegrees(rotX));
            poseStack.mulPose(Axis.YP.rotationDegrees(rotY));
            poseStack.mulPose(Axis.ZP.rotationDegrees(rotZ));
            poseStack.scale(layerScale, layerScale, layerScale);

            Matrix4f pose = poseStack.last().pose();
            int alpha = (i < 2) ? 245 : 185;
            int color = FastColor.ARGB32.color(alpha, 255, 255, 255);

            // 正三角形の3頂点（XY平面）
            Vector3f v0 = new Vector3f(0.0F, 1.0F, 0.0F);
            Vector3f v1 = new Vector3f(-SQRT3_HALF, -0.5F, 0.0F);
            Vector3f v2 = new Vector3f(SQRT3_HALF, -0.5F, 0.0F);

            // どの角度から見ても平面三角形が見えるよう表裏両面を描画（Quadとして縮退頂点で出力）
            emitDoubleSidedTriangle(consumer, pose, v0, v1, v2, color, fullBright);

            poseStack.popPose();
        }
    }

    private void emitDoubleSidedTriangle(VertexConsumer consumer, Matrix4f pose,
                                         Vector3f v0, Vector3f v1, Vector3f v2,
                                         int argb, int light) {
        // 表面
        consumer.addVertex(pose, v0.x, v0.y, v0.z).setColor(argb).setUv(0.5F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
        consumer.addVertex(pose, v1.x, v1.y, v1.z).setColor(argb).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
        consumer.addVertex(pose, v2.x, v2.y, v2.z).setColor(argb).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
        consumer.addVertex(pose, v2.x, v2.y, v2.z).setColor(argb).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);

        // 裏面
        consumer.addVertex(pose, v0.x, v0.y, v0.z).setColor(argb).setUv(0.5F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
        consumer.addVertex(pose, v2.x, v2.y, v2.z).setColor(argb).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
        consumer.addVertex(pose, v1.x, v1.y, v1.z).setColor(argb).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
        consumer.addVertex(pose, v1.x, v1.y, v1.z).setColor(argb).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
    }

    /**
     * エンダードラゴン撃破時と同じ RenderType.lightning() を使った放射線状の閃光
     */
    private void renderDragonStyleRays(PoseStack poseStack, MultiBufferSource bufferSource,
                                       float time, float seed, float scale) {
        VertexConsumer lightningConsumer = bufferSource.getBuffer(RenderType.lightning());
        RandomSource rand = RandomSource.create((long) (seed * 10000.0F));
        float spin = time * 0.018F;
        int rayCount = 14;

        poseStack.pushPose();
        for (int i = 0; i < rayCount; i++) {
            poseStack.mulPose(Axis.XP.rotationDegrees(rand.nextFloat() * 360.0F));
            poseStack.mulPose(Axis.YP.rotationDegrees(rand.nextFloat() * 360.0F));
            poseStack.mulPose(Axis.ZP.rotationDegrees(rand.nextFloat() * 360.0F + spin * 90.0F));

            float flicker = 0.75F + 0.25F * Mth.sin(time * 0.3F + i * 1.3F);
            float rayLength = scale * (1.75F + rand.nextFloat() * 1.15F) * flicker;
            float rayWidth = scale * (0.36F + rand.nextFloat() * 0.24F);

            Matrix4f pose = poseStack.last().pose();

            // 中心は眩い純白、先端に向かって淡い青白〜透明へフェードする三角錐ビーム
            lightningConsumer.addVertex(pose, 0.0F, 0.0F, 0.0F).setColor(255, 255, 255, 210);
            lightningConsumer.addVertex(pose, -SQRT3_HALF * rayWidth, rayLength, -0.5F * rayWidth).setColor(220, 235, 255, 0);
            lightningConsumer.addVertex(pose, SQRT3_HALF * rayWidth, rayLength, -0.5F * rayWidth).setColor(220, 235, 255, 0);

            lightningConsumer.addVertex(pose, 0.0F, 0.0F, 0.0F).setColor(255, 255, 255, 210);
            lightningConsumer.addVertex(pose, SQRT3_HALF * rayWidth, rayLength, -0.5F * rayWidth).setColor(220, 235, 255, 0);
            lightningConsumer.addVertex(pose, 0.0F, rayLength, rayWidth).setColor(220, 235, 255, 0);

            lightningConsumer.addVertex(pose, 0.0F, 0.0F, 0.0F).setColor(255, 255, 255, 210);
            lightningConsumer.addVertex(pose, 0.0F, rayLength, rayWidth).setColor(220, 235, 255, 0);
            lightningConsumer.addVertex(pose, -SQRT3_HALF * rayWidth, rayLength, -0.5F * rayWidth).setColor(220, 235, 255, 0);
        }
        poseStack.popPose();
    }

    @Override
    public ResourceLocation getTextureLocation(StarlightProjectileEntity entity) {
        return WHITE_TEXTURE;
    }
}