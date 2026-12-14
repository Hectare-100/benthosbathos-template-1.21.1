package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.hectare100.benthosbathos.entity.GateRitualEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Matrix4f;

public class GateRitualRenderer extends EntityRenderer<GateRitualEntity> {

    private static final ResourceLocation BEACON_BEAM_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/entity/beacon_beam.png");
    private static final ResourceLocation MATTE_WHITE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    // ビーコンビームが天高く突き抜ける最大高さ
    private static final float MAX_BEAM_HEIGHT = 110.0F;
    // 亀裂から真上に立ち昇る光の壁の高さ（約2マス）
    private static final float MAX_LIGHT_WALL_HEIGHT = 2.2F;

    // 収束中のコアアイテムから放つミニ・エンダードラゴン死亡閃光の回転軸定義
    private static final float[][] DRAGON_FLARE_PLANES = {
            {  0.0F,   0.0F,   0.0F, 0.0F},
            { 48.0F,  34.0F, -22.0F, 1.1F},
            {-62.0F, -41.0F,  38.0F, 2.3F},
            { 95.0F,  68.0F,  15.0F, 3.7F},
            {-125.0F, 24.0F, -56.0F, 4.9F}
    };

    public GateRitualRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(GateRitualEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        return true;
    }

    @Override
    public void render(GateRitualEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        float age = entity.getRitualAge() + partialTick;
        int beamStart = GateRitualEntity.GATHER_TICKS;
        int shockwaveStart = beamStart + GateRitualEntity.BEAM_TICKS;
        int fissureStart = shockwaveStart + GateRitualEntity.SHOCKWAVE_TICKS;
        int clearStart = fissureStart + GateRitualEntity.FISSURE_TICKS;

        // 1. 浮遊・回転するコアアイテム＆収束中のミニ・エンダードラゴン死亡閃光の描画
        if (age <= shockwaveStart) {
            poseStack.pushPose();
            float spinAngle;
            float itemScale;
            if (age <= beamStart) {
                float gatherRatio = age / GateRitualEntity.GATHER_TICKS;
                spinAngle = age * (6.0F + gatherRatio * 24.0F);
                itemScale = 1.25F + gatherRatio * 0.45F + (float) Math.sin(age * 0.4F) * 0.08F;
            } else {
                float beamRatio = (age - beamStart) / GateRitualEntity.BEAM_TICKS;
                spinAngle = age * 36.0F;
                itemScale = Math.max(0.01F, 1.7F * (1.0F - (float) Math.pow(beamRatio, 1.5)));
            }

            poseStack.translate(0.0, 0.35, 0.0);

            if (age <= beamStart) {
                float gatherRatio = Mth.clamp(age / GateRitualEntity.GATHER_TICKS, 0.0F, 1.0F);
                VertexConsumer rayConsumer = bufferSource.getBuffer(RenderType.entityTranslucent(MATTE_WHITE_TEXTURE));
                renderMiniDragonDeathRays(poseStack, rayConsumer, age, gatherRatio);
            }

            poseStack.mulPose(Axis.YP.rotationDegrees(spinAngle));
            poseStack.scale(itemScale, itemScale, itemScale);

            Minecraft.getInstance().getItemRenderer().renderStatic(
                    entity.getDisplayItem(),
                    ItemDisplayContext.GROUND,
                    LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY,
                    poseStack,
                    bufferSource,
                    entity.level(),
                    entity.getId()
            );
            poseStack.popPose();
        }

        BlockPos centerPos = entity.getCenterPos();
        BlockPos originPos = !centerPos.equals(BlockPos.ZERO) ? centerPos : entity.blockPosition();
        double baseX = !centerPos.equals(BlockPos.ZERO) ? (centerPos.getX() + 0.5 - entity.getX()) : 0.0;
        double baseY = !centerPos.equals(BlockPos.ZERO) ? (centerPos.getY() + 0.05 - entity.getY()) : -1.0;
        double baseZ = !centerPos.equals(BlockPos.ZERO) ? (centerPos.getZ() + 0.5 - entity.getZ()) : 0.0;

        // 2. 第2〜5段階：ひび割れ発生までは維持し、それ以降はゆっくりフェードアウトして光の壁と同時に消える
        if (age > beamStart) {
            float beamRatio = (age - beamStart) / (float) GateRitualEntity.BEAM_TICKS;

            float riseCurve = Mth.clamp(beamRatio / 0.45F, 0.0F, 1.0F);
            float beamHeight = (1.0F - (float) Math.pow(1.0F - riseCurve, 2.5)) * MAX_BEAM_HEIGHT;

            float diffuseRatio = beamRatio < 0.50F ? 0.0F : (beamRatio - 0.50F) / 0.50F;
            float innerRadius = 0.32F + diffuseRatio * 3.8F;
            float outerRadius = 0.68F + diffuseRatio * 6.5F;

            float alpha;
            if (age <= fissureStart) {
                alpha = 0.72F;
            } else {
                float fadeDuration = (float) (GateRitualEntity.FISSURE_TICKS + GateRitualEntity.CLEAR_TICKS);
                float fadeProgress = Mth.clamp((age - fissureStart) / fadeDuration, 0.0F, 1.0F);
                alpha = Mth.lerp(fadeProgress, 0.72F, 0.0F);
            }

            if (alpha > 0.005F && beamHeight > 0.1F) {
                poseStack.pushPose();
                poseStack.translate(baseX, baseY, baseZ);

                VertexConsumer beamConsumer = bufferSource.getBuffer(RenderType.beaconBeam(BEACON_BEAM_TEXTURE, true));

                poseStack.pushPose();
                poseStack.mulPose(Axis.YP.rotationDegrees(age * 4.5F));
                renderBeaconCylinder(beamConsumer, poseStack.last().pose(), innerRadius, beamHeight, age,
                        0.58F, 0.18F, 0.96F, alpha);
                poseStack.popPose();

                poseStack.pushPose();
                poseStack.mulPose(Axis.YP.rotationDegrees(-age * 3.2F));
                renderBeaconCylinder(beamConsumer, poseStack.last().pose(), outerRadius, beamHeight, age * 0.75F,
                        0.16F, 0.05F, 0.32F, alpha * 0.65F);
                poseStack.popPose();

                poseStack.popPose();
            }
        }

        // 3. 第3段階：ひび割れ発生直前に空間をゆがめる衝撃波が拡散
        if (age > shockwaveStart && age <= fissureStart + 3.0F) {
            float shockRatio = Mth.clamp((age - shockwaveStart) / (float) GateRitualEntity.SHOCKWAVE_TICKS, 0.0F, 1.0F);
            float waveRadius = (float) ((1.0 - Math.pow(1.0 - shockRatio, 2.0)) * GateRitualEntity.MAX_RIFT_RADIUS);
            float waveAlpha = shockRatio < 0.65F
                    ? 0.85F
                    : Mth.lerp((shockRatio - 0.65F) / 0.35F, 0.85F, 0.0F);

            if (waveAlpha > 0.01F && waveRadius > 0.2F) {
                poseStack.pushPose();
                poseStack.translate(baseX, baseY + 0.10, baseZ);

                VertexConsumer distortConsumer = bufferSource.getBuffer(RenderType.entityTranslucent(MATTE_WHITE_TEXTURE));
                renderSpatialDistortionShockwave(distortConsumer, poseStack.last().pose(), waveRadius, shockRatio, waveAlpha);

                VertexConsumer lineConsumer = bufferSource.getBuffer(RenderType.lines());
                renderSpatialDistortionLines(lineConsumer, poseStack.last().pose(), waveRadius, shockRatio, waveAlpha);

                poseStack.popPose();
            }
        }

        // 4. 第4〜5段階：不規則円ポータル＋不均一12芒星スパイクのブロック生成と完全連動する光の壁＆地表亀裂
        if (age > fissureStart) {
            float totalAfterShock = age - fissureStart;
            float fissureRatio = Mth.clamp(totalAfterShock / (float) GateRitualEntity.FISSURE_TICKS, 0.0F, 1.0F);
            float clearRatio = age <= clearStart
                    ? 0.0F
                    : Mth.clamp((age - clearStart) / (float) GateRitualEntity.CLEAR_TICKS, 0.0F, 1.0F);

            float currentWaveRadius = (float) ((1.0 - Math.pow(1.0 - fissureRatio, 2.2)) * GateRitualEntity.MAX_RIFT_RADIUS);

            float wallGrow = Mth.clamp(fissureRatio / 0.35F, 0.0F, 1.0F);
            float wallHeight = (1.0F - (float) Math.pow(1.0F - wallGrow, 2.2)) * MAX_LIGHT_WALL_HEIGHT;
            float wallAlpha = age <= clearStart
                    ? 0.88F
                    : Mth.lerp(clearRatio, 0.88F, 0.0F);

            if (wallAlpha > 0.01F && currentWaveRadius > 0.2F) {
                GateRitualEntity.DodecagramProfile dodeca = GateRitualEntity.createDodecagramProfile(originPos);

                poseStack.pushPose();
                poseStack.translate(baseX, baseY + 0.03, baseZ);
                Matrix4f pose = poseStack.last().pose();

                // パス1：不均一12芒星スパイクに沿って立ち昇る垂直光の壁
                VertexConsumer beamConsumer = bufferSource.getBuffer(RenderType.beaconBeam(BEACON_BEAM_TEXTURE, true));
                renderStarRiftLightWallsBeamLayer(beamConsumer, pose, dodeca, currentWaveRadius, wallHeight, age, wallAlpha);

                // パス2：漆黒〜深紫の次元カーテン層＋12芒星スパイク＆不規則円ポータルの地表亀裂
                VertexConsumer veilConsumer = bufferSource.getBuffer(RenderType.entityTranslucent(MATTE_WHITE_TEXTURE));
                renderStarRiftLightWallsVeilLayer(veilConsumer, pose, dodeca, currentWaveRadius, wallHeight * 0.85F, wallAlpha * 0.78F);
                renderStarRiftGroundVeins(veilConsumer, pose, originPos, dodeca, currentWaveRadius, wallAlpha);

                poseStack.popPose();
            }
        }

        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    private static void renderMiniDragonDeathRays(
            PoseStack poseStack, VertexConsumer consumer,
            float age, float gatherRatio
    ) {
        float maxRayLen = 1.1F + gatherRatio * 2.3F;
        float baseAlpha = 0.22F + gatherRatio * 0.52F;

        for (int p = 0; p < DRAGON_FLARE_PLANES.length; p++) {
            float[] cfg = DRAGON_FLARE_PLANES[p];
            poseStack.pushPose();
            poseStack.mulPose(Axis.YP.rotationDegrees(cfg[0] + age * (5.5F + p * 1.4F)));
            poseStack.mulPose(Axis.XP.rotationDegrees(cfg[1] + age * (3.8F - p * 0.9F)));
            poseStack.mulPose(Axis.ZP.rotationDegrees(cfg[2] + age * 4.2F));

            Matrix4f pose = poseStack.last().pose();
            int raysInPlane = 5;
            for (int r = 0; r < raysInPlane; r++) {
                float baseAngle = (Mth.TWO_PI * r / raysInPlane) + cfg[3];
                float pulse = 0.65F + 0.35F * Mth.sin(age * 0.45F + r * 1.7F + cfg[3]);
                float len = maxRayLen * pulse;
                float halfSpreadAngle = 0.14F + gatherRatio * 0.06F;

                float x1 = Mth.cos(baseAngle - halfSpreadAngle) * len;
                float y1 = Mth.sin(baseAngle - halfSpreadAngle) * len;
                float x2 = Mth.cos(baseAngle + halfSpreadAngle) * len;
                float y2 = Mth.sin(baseAngle + halfSpreadAngle) * len;

                addVertex(consumer, pose, 0.0F, 0.0F, 0.0F, 0.5F, 0.0F, 0.92F, 0.72F, 1.00F, baseAlpha);
                addVertex(consumer, pose, x1,   y1,   0.0F, 0.0F, 1.0F, 0.55F, 0.14F, 0.96F, 0.0F);
                addVertex(consumer, pose, x2,   y2,   0.0F, 1.0F, 1.0F, 0.55F, 0.14F, 0.96F, 0.0F);
                addVertex(consumer, pose, x2,   y2,   0.0F, 1.0F, 1.0F, 0.55F, 0.14F, 0.96F, 0.0F);

                addVertex(consumer, pose, x2,   y2,   0.0F, 1.0F, 1.0F, 0.55F, 0.14F, 0.96F, 0.0F);
                addVertex(consumer, pose, x1,   y1,   0.0F, 0.0F, 1.0F, 0.55F, 0.14F, 0.96F, 0.0F);
                addVertex(consumer, pose, 0.0F, 0.0F, 0.0F, 0.5F, 0.0F, 0.92F, 0.72F, 1.00F, baseAlpha);
                addVertex(consumer, pose, 0.0F, 0.0F, 0.0F, 0.5F, 0.0F, 0.92F, 0.72F, 1.00F, baseAlpha);
            }
            poseStack.popPose();
        }
    }

    private static void renderSpatialDistortionShockwave(
            VertexConsumer consumer, Matrix4f pose,
            float radius, float shockRatio, float alpha
    ) {
        int segments = 40;
        float domeHeight = Math.max(1.2F, 4.8F * (1.0F - shockRatio * 0.55F));
        float innerBandR = Math.max(0.1F, radius * 0.78F);

        for (int s = 0; s < segments; s++) {
            float a0 = (Mth.TWO_PI * s) / segments;
            float a1 = (Mth.TWO_PI * (s + 1)) / segments;

            float warp0 = 1.0F + 0.045F * Mth.sin(a0 * 6.0F + shockRatio * 14.0F);
            float warp1 = 1.0F + 0.045F * Mth.sin(a1 * 6.0F + shockRatio * 14.0F);

            float ox0 = Mth.cos(a0) * radius * warp0;
            float oz0 = Mth.sin(a0) * radius * warp0;
            float ox1 = Mth.cos(a1) * radius * warp1;
            float oz1 = Mth.sin(a1) * radius * warp1;

            float ix0 = Mth.cos(a0) * innerBandR * warp0;
            float iz0 = Mth.sin(a0) * innerBandR * warp0;
            float ix1 = Mth.cos(a1) * innerBandR * warp1;
            float iz1 = Mth.sin(a1) * innerBandR * warp1;

            addQuadDoubleSided(
                    consumer, pose,
                    ix0, domeHeight, iz0, 0.0F, 0.05F, 0.14F, 0.0F,
                    ox0, 0.05F,      oz0, 0.68F, 0.28F, 1.00F, alpha * 0.72F,
                    ox1, 0.05F,      oz1, 0.68F, 0.28F, 1.00F, alpha * 0.72F,
                    ix1, domeHeight, iz1, 0.0F, 0.05F, 0.14F, 0.0F
            );

            float darkOuterR = Math.max(0.1F, radius * 0.94F);
            float darkInnerR = Math.max(0.05F, radius * 0.84F);
            addQuadDoubleSided(
                    consumer, pose,
                    Mth.cos(a0) * darkInnerR, 0.14F, Mth.sin(a0) * darkInnerR, 0.02F, 0.01F, 0.05F, 0.0F,
                    Mth.cos(a0) * darkOuterR, 0.14F, Mth.sin(a0) * darkOuterR, 0.03F, 0.01F, 0.08F, alpha * 0.82F,
                    Mth.cos(a1) * darkOuterR, 0.14F, Mth.sin(a1) * darkOuterR, 0.03F, 0.01F, 0.08F, alpha * 0.82F,
                    Mth.cos(a1) * darkInnerR, 0.14F, Mth.sin(a1) * darkInnerR, 0.02F, 0.01F, 0.05F, 0.0F
            );
        }
    }

    private static void renderSpatialDistortionLines(
            VertexConsumer lineConsumer, Matrix4f pose,
            float radius, float shockRatio, float alpha
    ) {
        int segments = 48;
        float lineAlpha = Mth.clamp(alpha, 0.0F, 1.0F);
        for (int s = 0; s < segments; s++) {
            float a0 = (Mth.TWO_PI * s) / segments;
            float a1 = (Mth.TWO_PI * (s + 1)) / segments;

            float warp0 = 1.0F + 0.045F * Mth.sin(a0 * 6.0F + shockRatio * 14.0F);
            float warp1 = 1.0F + 0.045F * Mth.sin(a1 * 6.0F + shockRatio * 14.0F);

            emitLine(lineConsumer, pose,
                    Mth.cos(a0) * radius * warp0, 0.12F, Mth.sin(a0) * radius * warp0,
                    Mth.cos(a1) * radius * warp1, 0.12F, Mth.sin(a1) * radius * warp1,
                    0.82F, 0.48F, 1.00F, lineAlpha);

            float upperR = radius * 0.90F;
            emitLine(lineConsumer, pose,
                    Mth.cos(a0) * upperR * warp0, 1.35F, Mth.sin(a0) * upperR * warp0,
                    Mth.cos(a1) * upperR * warp1, 1.35F, Mth.sin(a1) * upperR * warp1,
                    0.48F, 0.14F, 0.88F, lineAlpha * 0.78F);
        }
    }

    private static void renderBeaconCylinder(
            VertexConsumer consumer, Matrix4f pose,
            float r, float height, float age,
            float red, float green, float blue, float alpha
    ) {
        float vScroll = -(age * 0.08F) % 1.0F;
        float vBottom = vScroll;
        float vTop = vScroll + (height * 0.25F);

        float[][] corners = {
                {-r, -r},
                { r, -r},
                { r,  r},
                {-r,  r}
        };

        for (int i = 0; i < 4; i++) {
            float[] c0 = corners[i];
            float[] c1 = corners[(i + 1) % 4];

            addVertex(consumer, pose, c0[0], 0.0F,   c0[1], 0.0F, vBottom, red, green, blue, alpha);
            addVertex(consumer, pose, c1[0], 0.0F,   c1[1], 1.0F, vBottom, red, green, blue, alpha);
            addVertex(consumer, pose, c1[0], height, c1[1], 1.0F, vTop,    red, green, blue, alpha * 0.25F);
            addVertex(consumer, pose, c0[0], height, c0[1], 0.0F, vTop,    red, green, blue, alpha * 0.25F);

            addVertex(consumer, pose, c0[0], height, c0[1], 0.0F, vTop,    red, green, blue, alpha * 0.25F);
            addVertex(consumer, pose, c1[0], height, c1[1], 1.0F, vTop,    red, green, blue, alpha * 0.25F);
            addVertex(consumer, pose, c1[0], 0.0F,   c1[1], 1.0F, vBottom, red, green, blue, alpha);
            addVertex(consumer, pose, c0[0], 0.0F,   c0[1], 0.0F, vBottom, red, green, blue, alpha);
        }
    }

    private static void renderStarRiftLightWallsBeamLayer(
            VertexConsumer consumer, Matrix4f pose,
            GateRitualEntity.DodecagramProfile dodeca,
            float currentWaveRadius, float maxHeight, float age, float alpha
    ) {
        float vScroll = -(age * 0.06F) % 1.0F;
        double sector = Math.PI / 6.0;

        for (int i = 0; i < 12; i++) {
            float angle = (float) (dodeca.rotOffset() + sector * i);
            float reach = Math.min(currentWaveRadius, (float) dodeca.outerRadii()[i]);
            float startR = 1.0F;
            if (reach <= startR) continue;

            float dirX = Mth.cos(angle);
            float dirZ = Mth.sin(angle);
            emitVerticalLightWallSegment(
                    consumer, pose,
                    dirX * startR, dirZ * startR,
                    dirX * reach,  dirZ * reach,
                    maxHeight, maxHeight * 0.25F,
                    vScroll, alpha
            );
        }

        for (int i = 0; i < 24; i++) {
            float a0 = (float) (dodeca.rotOffset() + (Math.PI / 12.0) * i);
            float a1 = (float) (dodeca.rotOffset() + (Math.PI / 12.0) * (i + 1));

            float r0 = Math.min(currentWaveRadius, (float) dodeca.getRadiusAt(a0));
            float r1 = Math.min(currentWaveRadius, (float) dodeca.getRadiusAt(a1));

            float h0 = (i % 2 == 0) ? maxHeight : maxHeight * 0.58F;
            float h1 = ((i + 1) % 2 == 0) ? maxHeight : maxHeight * 0.58F;

            emitVerticalLightWallSegment(
                    consumer, pose,
                    Mth.cos(a0) * r0, Mth.sin(a0) * r0,
                    Mth.cos(a1) * r1, Mth.sin(a1) * r1,
                    h0, h1,
                    vScroll, alpha * 0.90F
            );
        }
    }

    private static void renderStarRiftLightWallsVeilLayer(
            VertexConsumer consumer, Matrix4f pose,
            GateRitualEntity.DodecagramProfile dodeca,
            float currentWaveRadius, float maxHeight, float alpha
    ) {
        double sector = Math.PI / 6.0;

        for (int i = 0; i < 12; i++) {
            float angle = (float) (dodeca.rotOffset() + sector * i);
            float reach = Math.min(currentWaveRadius, (float) dodeca.outerRadii()[i]);
            float startR = 1.0F;
            if (reach <= startR) continue;

            float dirX = Mth.cos(angle);
            float dirZ = Mth.sin(angle);
            emitVerticalVeilSegment(
                    consumer, pose,
                    dirX * startR, dirZ * startR,
                    dirX * reach,  dirZ * reach,
                    maxHeight, maxHeight * 0.22F,
                    alpha
            );
        }

        for (int i = 0; i < 24; i++) {
            float a0 = (float) (dodeca.rotOffset() + (Math.PI / 12.0) * i);
            float a1 = (float) (dodeca.rotOffset() + (Math.PI / 12.0) * (i + 1));

            float r0 = Math.min(currentWaveRadius, (float) dodeca.getRadiusAt(a0));
            float r1 = Math.min(currentWaveRadius, (float) dodeca.getRadiusAt(a1));

            float h0 = (i % 2 == 0) ? maxHeight : maxHeight * 0.58F;
            float h1 = ((i + 1) % 2 == 0) ? maxHeight : maxHeight * 0.58F;

            emitVerticalVeilSegment(
                    consumer, pose,
                    Mth.cos(a0) * r0, Mth.sin(a0) * r0,
                    Mth.cos(a1) * r1, Mth.sin(a1) * r1,
                    h0, h1,
                    alpha
            );
        }
    }

    /**
     * 地面に沿って走り抜ける不均一12芒星スパイク＆不規則円ポータルの亀裂ライン
     */
    private static void renderStarRiftGroundVeins(
            VertexConsumer consumer, Matrix4f pose,
            BlockPos originPos,
            GateRitualEntity.DodecagramProfile dodeca,
            float currentWaveRadius, float alpha
    ) {
        double sector = Math.PI / 6.0;

        // 1. 不均一12芒星の12本のスパイク先端へ伸びる鋭角亀裂
        for (int i = 0; i < 12; i++) {
            float angle = (float) (dodeca.rotOffset() + sector * i);
            float reach = Math.min(currentWaveRadius, (float) dodeca.outerRadii()[i]);
            float startR = 1.0F;
            if (reach <= startR) continue;

            float dirX = Mth.cos(angle);
            float dirZ = Mth.sin(angle);
            float perpX = -dirZ;
            float perpZ = dirX;
            float baseHalfWidth = 0.72F;

            float sx0 = dirX * startR + perpX * baseHalfWidth;
            float sz0 = dirZ * startR + perpZ * baseHalfWidth;
            float sx1 = dirX * startR - perpX * baseHalfWidth;
            float sz1 = dirZ * startR - perpZ * baseHalfWidth;
            float tipX = dirX * reach;
            float tipZ = dirZ * reach;

            addFissureTri(consumer, pose, sx0, 0.02F, sz0, sx1, 0.02F, sz1, tipX, 0.02F, tipZ,
                    0.03F, 0.01F, 0.06F, alpha);

            float innerW = baseHalfWidth * 0.36F;
            addFissureTri(consumer, pose,
                    dirX * startR + perpX * innerW, 0.04F, dirZ * startR + perpZ * innerW,
                    dirX * startR - perpX * innerW, 0.04F, dirZ * startR - perpZ * innerW,
                    tipX, 0.04F, tipZ,
                    0.68F, 0.22F, 1.00F, alpha * 0.95F);
        }

        // 2. 中央の不規則円ポータル輪郭に沿う発光縁取りライン（48分割）
        int ringSegments = 48;
        for (int i = 0; i < ringSegments; i++) {
            float a0 = (Mth.TWO_PI * i) / (float) ringSegments;
            float a1 = (Mth.TWO_PI * (i + 1)) / (float) ringSegments;

            float rOuter0 = Math.min(currentWaveRadius, (float) GateRitualEntity.getJaggedPortalRadius(originPos, a0));
            float rOuter1 = Math.min(currentWaveRadius, (float) GateRitualEntity.getJaggedPortalRadius(originPos, a1));
            float rInner0 = Math.max(0.2F, rOuter0 - 0.55F);
            float rInner1 = Math.max(0.2F, rOuter1 - 0.55F);

            addQuadDoubleSided(
                    consumer, pose,
                    Mth.cos(a0) * rInner0, 0.035F, Mth.sin(a0) * rInner0, 0.72F, 0.28F, 1.00F, alpha * 0.92F,
                    Mth.cos(a0) * rOuter0, 0.035F, Mth.sin(a0) * rOuter0, 0.04F, 0.01F, 0.08F, alpha * 0.95F,
                    Mth.cos(a1) * rOuter1, 0.035F, Mth.sin(a1) * rOuter1, 0.04F, 0.01F, 0.08F, alpha * 0.95F,
                    Mth.cos(a1) * rInner1, 0.035F, Mth.sin(a1) * rInner1, 0.72F, 0.28F, 1.00F, alpha * 0.92F
            );
        }
    }

    private static void emitVerticalLightWallSegment(
            VertexConsumer consumer, Matrix4f pose,
            float x0, float z0, float x1, float z1,
            float h0, float h1, float vScroll, float alpha
    ) {
        float segLen = Mth.sqrt((x1 - x0) * (x1 - x0) + (z1 - z0) * (z1 - z0));
        if (segLen < 0.05F) return;

        float uMax = segLen * 0.35F;
        float vTop = vScroll + Math.max(h0, h1) * 0.45F;

        addVertex(consumer, pose, x0, 0.0F, z0, 0.0F, vScroll, 0.68F, 0.20F, 1.00F, alpha);
        addVertex(consumer, pose, x1, 0.0F, z1, uMax, vScroll, 0.56F, 0.14F, 0.94F, alpha * 0.85F);
        addVertex(consumer, pose, x1, h1,   z1, uMax, vTop,    0.35F, 0.06F, 0.68F, 0.0F);
        addVertex(consumer, pose, x0, h0,   z0, 0.0F, vTop,    0.45F, 0.10F, 0.85F, 0.0F);

        addVertex(consumer, pose, x0, h0,   z0, 0.0F, vTop,    0.45F, 0.10F, 0.85F, 0.0F);
        addVertex(consumer, pose, x1, h1,   z1, uMax, vTop,    0.35F, 0.06F, 0.68F, 0.0F);
        addVertex(consumer, pose, x1, 0.0F, z1, uMax, vScroll, 0.56F, 0.14F, 0.94F, alpha * 0.85F);
        addVertex(consumer, pose, x0, 0.0F, z0, 0.0F, vScroll, 0.68F, 0.20F, 1.00F, alpha);
    }

    private static void emitVerticalVeilSegment(
            VertexConsumer consumer, Matrix4f pose,
            float x0, float z0, float x1, float z1,
            float h0, float h1, float alpha
    ) {
        addVertex(consumer, pose, x0, 0.0F, z0, 0.0F, 0.0F, 0.03F, 0.01F, 0.06F, alpha);
        addVertex(consumer, pose, x1, 0.0F, z1, 1.0F, 0.0F, 0.04F, 0.01F, 0.08F, alpha * 0.85F);
        addVertex(consumer, pose, x1, h1,   z1, 1.0F, 1.0F, 0.25F, 0.05F, 0.48F, 0.0F);
        addVertex(consumer, pose, x0, h0,   z0, 0.0F, 1.0F, 0.28F, 0.06F, 0.52F, 0.0F);

        addVertex(consumer, pose, x0, h0,   z0, 0.0F, 1.0F, 0.28F, 0.06F, 0.52F, 0.0F);
        addVertex(consumer, pose, x1, h1,   z1, 1.0F, 1.0F, 0.25F, 0.05F, 0.48F, 0.0F);
        addVertex(consumer, pose, x1, 0.0F, z1, 1.0F, 0.0F, 0.04F, 0.01F, 0.08F, alpha * 0.85F);
        addVertex(consumer, pose, x0, 0.0F, z0, 0.0F, 0.0F, 0.03F, 0.01F, 0.06F, alpha);
    }

    private static void addQuadDoubleSided(
            VertexConsumer consumer, Matrix4f pose,
            float x0, float y0, float z0, float r0, float g0, float b0, float a0,
            float x1, float y1, float z1, float r1, float g1, float b1, float a1,
            float x2, float y2, float z2, float r2, float g2, float b2, float a2,
            float x3, float y3, float z3, float r3, float g3, float b3, float a3
    ) {
        addVertex(consumer, pose, x0, y0, z0, 0.0F, 0.0F, r0, g0, b0, a0);
        addVertex(consumer, pose, x1, y1, z1, 1.0F, 0.0F, r1, g1, b1, a1);
        addVertex(consumer, pose, x2, y2, z2, 1.0F, 1.0F, r2, g2, b2, a2);
        addVertex(consumer, pose, x3, y3, z3, 0.0F, 1.0F, r3, g3, b3, a3);

        addVertex(consumer, pose, x3, y3, z3, 0.0F, 1.0F, r3, g3, b3, a3);
        addVertex(consumer, pose, x2, y2, z2, 1.0F, 1.0F, r2, g2, b2, a2);
        addVertex(consumer, pose, x1, y1, z1, 1.0F, 0.0F, r1, g1, b1, a1);
        addVertex(consumer, pose, x0, y0, z0, 0.0F, 0.0F, r0, g0, b0, a0);
    }

    private static void addFissureTri(
            VertexConsumer consumer, Matrix4f pose,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float r, float g, float b, float a
    ) {
        addVertex(consumer, pose, x0, y0, z0, 0.0F, 0.0F, r, g, b, a);
        addVertex(consumer, pose, x1, y1, z1, 1.0F, 0.0F, r, g, b, a);
        addVertex(consumer, pose, x2, y2, z2, 1.0F, 1.0F, r, g, b, a);
        addVertex(consumer, pose, x2, y2, z2, 0.0F, 1.0F, r, g, b, a);

        addVertex(consumer, pose, x2, y2, z2, 0.0F, 1.0F, r, g, b, a);
        addVertex(consumer, pose, x1, y1, z1, 1.0F, 1.0F, r, g, b, a);
        addVertex(consumer, pose, x0, y0, z0, 0.0F, 0.0F, r, g, b, a);
        addVertex(consumer, pose, x0, y0, z0, 0.0F, 0.0F, r, g, b, a);
    }

    private static void emitLine(
            VertexConsumer consumer, Matrix4f pose,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float r, float g, float b, float a
    ) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dz = z1 - z0;
        float len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
        float nx = len > 1.0E-5F ? dx / len : 0.0F;
        float ny = len > 1.0E-5F ? dy / len : 1.0F;
        float nz = len > 1.0E-5F ? dz / len : 0.0F;

        consumer.addVertex(pose, x0, y0, z0).setColor(r, g, b, a).setNormal(nx, ny, nz);
        consumer.addVertex(pose, x1, y1, z1).setColor(r, g, b, a).setNormal(nx, ny, nz);
    }

    private static void addVertex(
            VertexConsumer consumer, Matrix4f pose,
            float x, float y, float z,
            float u, float v,
            float r, float g, float b, float a
    ) {
        consumer.addVertex(pose, x, y, z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(0.0F, 1.0F, 0.0F);
    }

    @Override
    public ResourceLocation getTextureLocation(GateRitualEntity entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}