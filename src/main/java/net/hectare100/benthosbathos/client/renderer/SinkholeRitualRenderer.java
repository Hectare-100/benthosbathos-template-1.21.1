package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.hectare100.benthosbathos.entity.SinkholeRitualEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

public class SinkholeRitualRenderer extends EntityRenderer<SinkholeRitualEntity> {

    private static final ResourceLocation WHITE_TEX =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    private static final float RADIAL_SCALE = 3.0F;
    private static final float HEIGHT_SCALE = 5.0F;

    public SinkholeRitualRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(SinkholeRitualEntity entity) {
        return WHITE_TEX;
    }

    @Override
    public boolean shouldRender(SinkholeRitualEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        return !entity.isBossSpawned() && super.shouldRender(entity, frustum, camX, camY, camZ);
    }

    @Override
    public void render(SinkholeRitualEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        if (entity.isBossSpawned()) {
            return;
        }

        float time = entity.tickCount + partialTick;
        float radius = entity.getSinkholeRadius();
        float progress = Mth.clamp((entity.getRitualTick() + partialTick) / SinkholeRitualEntity.RITUAL_DURATION_TICKS, 0.0F, 1.0F);
        float intensity = Mth.clamp(progress * 1.35F, 0.15F, 1.0F);

        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityTranslucent(WHITE_TEX));

        poseStack.pushPose();
        PoseStack.Pose pose = poseStack.last();
        Matrix4f matrix = pose.pose();

        // 解像度（頂点数）はそのまま、径3倍・高さ5倍で描画
        renderDarkSmokePlume(matrix, pose, consumer, radius, progress, time, intensity);
        renderRisingSmokeSheets(matrix, pose, consumer, radius, progress, time, intensity);
        renderBossCocoonSmoke(matrix, pose, consumer, 14.0F, progress, time, intensity);

        poseStack.popPose();
    }

    /**
     * 底から上空へ吹き上がる2重のどす黒い煙柱（8角形×5段、径3倍・高さ5倍）
     */
    private void renderDarkSmokePlume(Matrix4f matrix, PoseStack.Pose pose, VertexConsumer consumer,
                                      float sinkholeRadius, float progress, float time, float intensity) {
        float maxHeight = Mth.lerp(progress, 6.0F, 24.0F) * HEIGHT_SCALE;
        int verticalStacks = 5;
        int radialSegments = 8;

        float[] baseRadii = {
                Mth.lerp(progress, 3.6F, 2.4F) * RADIAL_SCALE,
                Mth.lerp(progress, sinkholeRadius * 0.48F, 6.5F) * RADIAL_SCALE
        };
        float[] spinSpeeds = {0.13F, -0.07F};
        int[][] colors = {
                {5, 2, 8, 220},
                {22, 6, 20, 145}
        };

        for (int layer = 0; layer < 2; layer++) {
            float baseR = baseRadii[layer];
            float spin = time * spinSpeeds[layer];
            int rCol = colors[layer][0];
            int gCol = colors[layer][1];
            int bCol = colors[layer][2];
            int maxAlpha = (int) (colors[layer][3] * intensity);

            for (int s = 0; s < verticalStacks; s++) {
                float t0 = (float) s / verticalStacks;
                float t1 = (float) (s + 1) / verticalStacks;

                float y0 = t0 * maxHeight;
                float y1 = t1 * maxHeight;

                float flare0 = 1.0F + t0 * t0 * (0.45F + layer * 0.35F)
                        + 0.12F * Mth.sin(t0 * 6.0F - time * 0.2F + layer);
                float flare1 = 1.0F + t1 * t1 * (0.45F + layer * 0.35F)
                        + 0.12F * Mth.sin(t1 * 6.0F - time * 0.2F + layer);

                float rad0 = baseR * flare0;
                float rad1 = baseR * flare1;

                float edgeFade0 = Mth.sin(t0 * (float) Math.PI * 0.85F + 0.15F);
                float edgeFade1 = Mth.sin(t1 * (float) Math.PI * 0.85F + 0.15F);
                int alpha0 = Mth.clamp((int) (maxAlpha * edgeFade0), 0, 255);
                int alpha1 = Mth.clamp((int) (maxAlpha * edgeFade1), 0, 255);

                float twist0 = spin + t0 * 2.2F * (layer == 0 ? 1.0F : -1.0F);
                float twist1 = spin + t1 * 2.2F * (layer == 0 ? 1.0F : -1.0F);

                for (int i = 0; i < radialSegments; i++) {
                    float a0 = (float) (Math.PI * 2.0 * i / radialSegments);
                    float a1 = (float) (Math.PI * 2.0 * (i + 1) / radialSegments);

                    float wisp = 0.78F + 0.22F * Mth.sin(a0 * 3.0F + t0 * 4.0F - time * 0.18F);
                    int a0Mod = (int) (alpha0 * wisp);
                    int a1Mod = (int) (alpha1 * wisp);

                    float x00 = Mth.cos(a0 + twist0) * rad0;
                    float z00 = Mth.sin(a0 + twist0) * rad0;
                    float x10 = Mth.cos(a1 + twist0) * rad0;
                    float z10 = Mth.sin(a1 + twist0) * rad0;

                    float x11 = Mth.cos(a1 + twist1) * rad1;
                    float z11 = Mth.sin(a1 + twist1) * rad1;
                    float x01 = Mth.cos(a0 + twist1) * rad1;
                    float z01 = Mth.sin(a0 + twist1) * rad1;

                    addDoubleSidedQuad(
                            matrix, pose, consumer,
                            x00, y0, z00,
                            x10, y0, z10,
                            x11, y1, z11,
                            x01, y1, z01,
                            rCol, gCol, bCol, a0Mod,
                            rCol, gCol, bCol, a1Mod
                    );
                }
            }
        }
    }

    /**
     * 縦方向に立ち昇る黒煙のベール（6枚構成、径3倍・高さ5倍）
     */
    private void renderRisingSmokeSheets(Matrix4f matrix, PoseStack.Pose pose, VertexConsumer consumer,
                                         float sinkholeRadius, float progress, float time, float intensity) {
        int sheetCount = 6;
        float ceilingY = Mth.lerp(progress, 8.0F, 22.0F) * HEIGHT_SCALE;

        for (int i = 0; i < sheetCount; i++) {
            float seed = i * 2.09F;
            float cycle = ((time * 0.028F) + (i / (float) sheetCount)) % 1.0F;
            float sheetHeight = (6.5F + 2.5F * Mth.sin(seed)) * HEIGHT_SCALE;
            float yBottom = cycle * Math.max(1.0F, ceilingY - sheetHeight * 0.6F);
            float yTop = yBottom + sheetHeight;

            float orbitAngle = seed + time * (i % 2 == 0 ? 0.045F : -0.045F) + cycle * 1.8F;
            float orbitDist = Mth.lerp(progress, sinkholeRadius * 0.32F, 2.5F)
                    * (0.45F + 0.55F * ((i % 3) / 2.0F)) * RADIAL_SCALE;
            float cx = Mth.cos(orbitAngle) * orbitDist;
            float cz = Mth.sin(orbitAngle) * orbitDist;

            float halfWidth = (3.2F + 1.6F * cycle) * RADIAL_SCALE;
            float facing = orbitAngle + (float) (Math.PI * 0.5) + Mth.sin(time * 0.05F + seed) * 0.5F;
            float dx = Mth.cos(facing) * halfWidth;
            float dz = Mth.sin(facing) * halfWidth;

            float lifeFade = Mth.sin(cycle * (float) Math.PI);
            int alpha = Mth.clamp((int) (185 * lifeFade * intensity), 0, 255);

            addDoubleSidedQuad(
                    matrix, pose, consumer,
                    cx - dx, yBottom, cz - dz,
                    cx + dx, yBottom, cz + dz,
                    cx + dx * 1.25F, yTop, cz + dz * 1.25F,
                    cx - dx * 1.25F, yTop, cz - dz * 1.25F,
                    6, 3, 9, alpha,
                    18, 5, 14, (int) (alpha * 0.55F)
            );
        }
    }

    /**
     * ボス降臨地点（Y + 14m）を中心に形成される黒煙の繭（5枚構成、径3倍・高さ5倍）
     */
    private void renderBossCocoonSmoke(Matrix4f matrix, PoseStack.Pose pose, VertexConsumer consumer,
                                       float centerY, float progress, float time, float intensity) {
        if (progress < 0.25F) {
            return;
        }
        float build = Mth.clamp((progress - 0.25F) / 0.75F, 0.0F, 1.0F);
        int rings = 5;
        float baseCocoonRadius = Mth.lerp(build, 1.8F, 5.4F);
        float radialRadius = baseCocoonRadius * RADIAL_SCALE;

        for (int i = 0; i < rings; i++) {
            float angle = (float) (Math.PI * 2.0 * i / rings) + time * 0.09F * (i % 2 == 0 ? 1.0F : -1.0F);
            float tilt = (i - rings * 0.5F) * 0.35F;

            float cx = Mth.cos(angle) * (radialRadius * 0.5F);
            float cz = Mth.sin(angle) * (radialRadius * 0.5F);
            float cy = centerY + (Mth.sin(time * 0.12F + i) * 1.1F + tilt * 1.8F) * HEIGHT_SCALE;

            float w = radialRadius * 1.05F;
            float h = baseCocoonRadius * 1.05F * HEIGHT_SCALE;
            float nx = -Mth.sin(angle) * w;
            float nz = Mth.cos(angle) * w;

            int alpha = Mth.clamp((int) (210 * build * intensity), 0, 255);

            addDoubleSidedQuad(
                    matrix, pose, consumer,
                    cx - nx, cy - h, cz - nz,
                    cx + nx, cy - h, cz + nz,
                    cx + nx, cy + h, cz + nz,
                    cx - nx, cy + h, cz - nz,
                    3, 1, 5, alpha,
                    14, 4, 18, (int) (alpha * 0.75F)
            );
        }
    }

    private static void addDoubleSidedQuad(
            Matrix4f matrix, PoseStack.Pose pose, VertexConsumer consumer,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            int rBottom, int gBottom, int bBottom, int aBottom,
            int rTop, int gTop, int bTop, int aTop
    ) {
        if (aBottom <= 1 && aTop <= 1) {
            return;
        }
        int light = LightTexture.FULL_BRIGHT;
        int overlay = OverlayTexture.NO_OVERLAY;

        consumer.addVertex(matrix, x0, y0, z0).setColor(rBottom, gBottom, bBottom, aBottom).setUv(0.0F, 1.0F).setOverlay(overlay).setLight(light).setNormal(pose, 0.0F, 1.0F, 0.0F);
        consumer.addVertex(matrix, x1, y1, z1).setColor(rBottom, gBottom, bBottom, aBottom).setUv(1.0F, 1.0F).setOverlay(overlay).setLight(light).setNormal(pose, 0.0F, 1.0F, 0.0F);
        consumer.addVertex(matrix, x2, y2, z2).setColor(rTop, gTop, bTop, aTop).setUv(1.0F, 0.0F).setOverlay(overlay).setLight(light).setNormal(pose, 0.0F, 1.0F, 0.0F);
        consumer.addVertex(matrix, x3, y3, z3).setColor(rTop, gTop, bTop, aTop).setUv(0.0F, 0.0F).setOverlay(overlay).setLight(light).setNormal(pose, 0.0F, 1.0F, 0.0F);

        consumer.addVertex(matrix, x3, y3, z3).setColor(rTop, gTop, bTop, aTop).setUv(0.0F, 0.0F).setOverlay(overlay).setLight(light).setNormal(pose, 0.0F, 1.0F, 0.0F);
        consumer.addVertex(matrix, x2, y2, z2).setColor(rTop, gTop, bTop, aTop).setUv(1.0F, 0.0F).setOverlay(overlay).setLight(light).setNormal(pose, 0.0F, 1.0F, 0.0F);
        consumer.addVertex(matrix, x1, y1, z1).setColor(rBottom, gBottom, bBottom, aBottom).setUv(1.0F, 1.0F).setOverlay(overlay).setLight(light).setNormal(pose, 0.0F, 1.0F, 0.0F);
        consumer.addVertex(matrix, x0, y0, z0).setColor(rBottom, gBottom, bBottom, aBottom).setUv(0.0F, 1.0F).setOverlay(overlay).setLight(light).setNormal(pose, 0.0F, 1.0F, 0.0F);
    }
}