package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.hectare100.benthosbathos.entity.BlazeLeapExplosionEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public class BlazeLeapExplosionRenderer extends EntityRenderer<BlazeLeapExplosionEntity> {
    private static final ResourceLocation WHITE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    // メイン演出用の最適化メッシュ分割数（従来比 55% 頂点削減）
    private static final int RINGS = 6;
    private static final int SECTORS = 8;

    // 飛翔体トレイル・小煙塊用の超軽量メッシュ分割数（従来比 78% 頂点削減）
    private static final int LOW_RINGS = 4;
    private static final int LOW_SECTORS = 6;

    // 2D衝撃波リングの事前計算済み単位円テーブル（16分割）
    private static final int RING_SEGMENTS = 16;
    private static final float[] RING_COS = new float[RING_SEGMENTS + 1];
    private static final float[] RING_SIN = new float[RING_SEGMENTS + 1];

    static {
        for (int i = 0; i <= RING_SEGMENTS; i++) {
            float angle = (i / (float) RING_SEGMENTS) * Mth.TWO_PI;
            RING_COS[i] = Mth.cos(angle);
            RING_SIN[i] = Mth.sin(angle);
        }
    }

    public BlazeLeapExplosionRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(BlazeLeapExplosionEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        float age = entity.tickCount + partialTick;
        float maxLife = BlazeLeapExplosionEntity.MAX_LIFE_TICKS;
        if (age > maxLife) return;

        float scale = entity.getExplosionScale();
        float seed = entity.getSeed();

        poseStack.pushPose();

        // --- 【フェーズA：Emissive（発光）レイヤー一括描画】 ---
        renderGroundShockwaveAndSparks(poseStack, bufferSource, age, scale, seed);
        renderVerticalEllipticalOrangeBubbles(poseStack, bufferSource, age, scale, seed);
        renderProjectileOrangeCores(poseStack, bufferSource, age, scale, seed);

        // --- 【フェーズB：Translucent（煙）レイヤー一括描画】 ---
        renderProjectileSmokeTrails(poseStack, bufferSource, age, scale, seed, packedLight);
        renderDelayedVolumetricGraySmoke(poseStack, bufferSource, age, maxLife, scale, seed, packedLight);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    /**
     * ① 地面から地面を這うオレンジの飛び散る火花と衝撃波（0〜9.5 tick）
     */
    private void renderGroundShockwaveAndSparks(PoseStack poseStack, MultiBufferSource bufferSource,
                                                float age, float scale, float seed) {
        if (age > 9.5F) return;

        float t = age / 9.5F;
        float invT = 1.0F - t;
        float easeOut = 1.0F - invT * invT * invT;
        VertexConsumer emissive = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(WHITE_TEXTURE));

        poseStack.pushPose();
        poseStack.translate(0.0D, 0.04D * scale, 0.0D);

        float outerR = scale * (0.40F + 3.60F * easeOut);
        float innerR = outerR * Mth.lerp(t, 0.35F, 0.85F);
        int ringAlpha = (int) (215 * (1.0F - t * t));
        drawHorizontal2DRing(emissive, poseStack.last(), innerR, outerR, 255, 130, 14, ringAlpha);

        if (age < 5.0F) {
            float tCore = age / 5.0F;
            float invCore = 1.0F - tCore;
            float easeCore = 1.0F - invCore * invCore;
            float coreOuterR = scale * (0.25F + 2.40F * easeCore);
            float coreInnerR = coreOuterR * Mth.lerp(tCore, 0.20F, 0.78F);
            int coreAlpha = (int) (250 * (1.0F - tCore * tCore));
            poseStack.translate(0.0D, 0.015D * scale, 0.0D);
            drawHorizontal2DRing(emissive, poseStack.last(), coreInnerR, coreOuterR, 255, 225, 95, coreAlpha);
        }
        poseStack.popPose();

        int sparkAlpha = (int) (245 * (1.0F - t * t));
        if (sparkAlpha <= 4) return;

        PoseStack.Pose currentPose = poseStack.last();
        Matrix4f poseMat = currentPose.pose();
        Vector3f camDir = new Vector3f(0.0F, 0.0F, 1.0F);
        poseMat.transformDirection(camDir).normalize();

        int hr = 255, hg = (int) Mth.lerp(t, 220, 145), hb = (int) Mth.lerp(t, 95, 12);
        int tr = 255, tg = (int) Mth.lerp(t, 115, 45), tb = 5;
        int tailAlpha = (int) (sparkAlpha * 0.12F);
        float halfWidth = scale * (0.038F + 0.028F * invT);

        // 本数を 24 -> 18 に最適化しつつ1本あたりの長さ・視認性を維持
        int sparkCount = 18;
        float stepDeg = 360.0F / sparkCount;
        Vector3f dirVec = new Vector3f();
        Vector3f sideVec = new Vector3f();

        for (int i = 0; i < sparkCount; i++) {
            float angle = (i * stepDeg + Mth.sin(seed * 2.1F + i * 3.1F) * 12.0F) * Mth.DEG_TO_RAD;
            float speedMul = 0.72F + 0.54F * Mth.abs(Mth.sin(seed + i * 2.7F));
            float crawlLift = 0.015F + 0.045F * ((i % 3) * 0.5F);

            float dx = Mth.cos(angle);
            float dz = Mth.sin(angle);

            float headDist = scale * (0.30F + 3.85F * easeOut * speedMul);
            float len = scale * (0.45F + 1.10F * (1.0F - t * 0.60F)) * speedMul;
            float tailDist = Math.max(0.08F * scale, headDist - len);

            float hx = dx * headDist;
            float hy = scale * (0.04F + headDist * crawlLift);
            float hz = dz * headDist;

            float tx = dx * tailDist;
            float ty = scale * (0.03F + tailDist * crawlLift);
            float tz = dz * tailDist;

            dirVec.set(hx - tx, hy - ty, hz - tz);
            if (dirVec.lengthSquared() < 1.0E-5F) continue;
            dirVec.normalize();

            sideVec.set(dirVec).cross(camDir);
            if (sideVec.lengthSquared() < 1.0E-5F) {
                sideVec.set(0.0F, 1.0F, 0.0F);
            } else {
                sideVec.normalize();
            }

            float wx = sideVec.x * halfWidth;
            float wy = sideVec.y * halfWidth;
            float wz = sideVec.z * halfWidth;

            emissive.addVertex(currentPose, hx - wx * 0.22F, hy - wy * 0.22F, hz - wz * 0.22F)
                    .setColor(hr, hg, hb, sparkAlpha).setUv(1.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(currentPose, 0.0F, 1.0F, 0.0F);
            emissive.addVertex(currentPose, hx + wx * 0.22F, hy + wy * 0.22F, hz + wz * 0.22F)
                    .setColor(hr, hg, hb, sparkAlpha).setUv(1.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(currentPose, 0.0F, 1.0F, 0.0F);
            emissive.addVertex(currentPose, tx + wx, ty + wy, tz + wz)
                    .setColor(tr, tg, tb, tailAlpha).setUv(0.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(currentPose, 0.0F, 1.0F, 0.0F);
            emissive.addVertex(currentPose, tx - wx, ty - wy, tz - wz)
                    .setColor(tr, tg, tb, tailAlpha).setUv(0.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(currentPose, 0.0F, 1.0F, 0.0F);
        }
    }

    /**
     * ② 上方に長い楕円状に広がるバブル状のオレンジ色スパーク（0〜11 tick）
     */
    private void renderVerticalEllipticalOrangeBubbles(PoseStack poseStack, MultiBufferSource bufferSource,
                                                       float age, float scale, float seed) {
        if (age > 11.0F) return;

        float t = age / 11.0F;
        float jet = 1.0F - (float) Math.pow(1.0F - t, 2.3);
        int baseAlpha = (int) (205 * (1.0F - t * t));
        if (baseAlpha <= 4) return;

        VertexConsumer emissive = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(WHITE_TEXTURE));

        float mainWidth = scale * (0.42F + 0.48F * jet) * (1.0F - t * 0.25F);
        float mainHeight = scale * (1.25F + 2.95F * jet);

        poseStack.pushPose();
        poseStack.translate(0.0D, mainHeight * 0.52F, 0.0D);
        poseStack.mulPose(Axis.YP.rotationDegrees(seed * 41.0F + age * 6.0F));
        poseStack.scale(mainWidth, mainHeight, mainWidth);
        drawTurbulentSphere(emissive, poseStack.last(), 255, 148, 18, (int) (baseAlpha * 0.85F),
                LightTexture.FULL_BRIGHT, false, 0.16F, seed, age * 0.28F, RINGS, SECTORS);
        poseStack.popPose();

        // バブル塊を 10 -> 7 に最適化しつつ個々のボリュームを微増
        int bubbleCount = 7;
        for (int i = 0; i < bubbleCount; i++) {
            float hRatio = i / (float) (bubbleCount - 1);
            float yaw = (i * 137.5F + seed * 29.0F) * Mth.DEG_TO_RAD;

            float radialEnvelope = Mth.sin(Mth.clamp(hRatio * 0.92F + 0.08F, 0.0F, 1.0F) * Mth.PI);
            float spread = scale * (0.12F + 0.42F * radialEnvelope) * (0.45F + 0.65F * jet);
            float ox = Mth.cos(yaw) * spread;
            float oz = Mth.sin(yaw) * spread;
            float oy = scale * (0.35F + 4.45F * hRatio * jet + 0.25F * jet);

            float bRadiusXZ = scale * (0.27F + 0.24F * radialEnvelope) * (0.55F + 0.60F * jet);
            float bRadiusY = bRadiusXZ * (2.05F + 0.45F * (1.0F - hRatio));

            float heat = (1.0F - hRatio * 0.55F) * (1.0F - t * 0.45F);
            int g = Mth.clamp((int) (72 + heat * 145), 0, 255);
            int b = Mth.clamp((int) (8 + Math.max(0.0F, heat - 0.5F) * 85), 0, 255);

            poseStack.pushPose();
            poseStack.translate(ox, oy, oz);
            poseStack.mulPose(Axis.YP.rotationDegrees(i * 36.0F + age * 8.0F));
            poseStack.scale(bRadiusXZ, bRadiusY, bRadiusXZ);

            drawTurbulentSphere(emissive, poseStack.last(), 255, g, b, baseAlpha,
                    LightTexture.FULL_BRIGHT, false, 0.14F, seed + i * 3.3F, age * 0.22F, LOW_RINGS, LOW_SECTORS);
            poseStack.popPose();
        }
    }

    /**
     * ③-A 斜めかなり上方へ吹っ飛ぶ5つの飛翔体のオレンジ発光核
     */
    private void renderProjectileOrangeCores(PoseStack poseStack, MultiBufferSource bufferSource,
                                             float age, float scale, float seed) {
        if (age > 18.0F) return;

        float t = age / 18.0F;
        float coreLife = 1.0F - (float) Math.pow(t, 1.6);
        int coreAlpha = (int) (250 * coreLife);
        if (coreAlpha <= 4) return;

        VertexConsumer emissive = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(WHITE_TEXTURE));
        int coreG = (int) Mth.lerp(t, 190, 95);
        float coreRadius = scale * (0.20F + 0.06F * (1.0F - t)) * (0.45F + 0.55F * coreLife);
        float gravity = scale * 2.2F;

        int projectileCount = 5;
        for (int i = 0; i < projectileCount; i++) {
            float yaw = (i * 72.0F + seed * 31.0F + Mth.sin(seed + i * 4.1F) * 18.0F) * Mth.DEG_TO_RAD;
            float horizSpeed = scale * (2.6F + 0.9F * ((i % 3) * 0.45F));
            float vertSpeed = scale * (6.8F + 1.6F * ((i % 2) * 0.6F));

            float px = Mth.cos(yaw) * horizSpeed * t;
            float pz = Mth.sin(yaw) * horizSpeed * t;
            float py = scale * 0.35F + vertSpeed * t - gravity * t * t;

            poseStack.pushPose();
            poseStack.translate(px, py, pz);
            poseStack.scale(coreRadius, coreRadius, coreRadius);
            drawTurbulentSphere(emissive, poseStack.last(), 255, coreG, 16, coreAlpha,
                    LightTexture.FULL_BRIGHT, false, 0.12F, seed + i * 5.0F, age * 0.4F, LOW_RINGS, LOW_SECTORS);
            poseStack.popPose();
        }
    }

    /**
     * ③-B 斜めかなり上方へ吹っ飛ぶ5つの飛翔体が残す黒い煙の軌跡（超軽量メッシュで高速描画）
     */
    private void renderProjectileSmokeTrails(PoseStack poseStack, MultiBufferSource bufferSource,
                                             float age, float scale, float seed, int packedLight) {
        if (age > 18.0F) return;

        float t = age / 18.0F;
        VertexConsumer translucent = bufferSource.getBuffer(RenderType.entityTranslucent(WHITE_TEXTURE));
        float gravity = scale * 2.2F;

        int projectileCount = 5;
        for (int i = 0; i < projectileCount; i++) {
            float yaw = (i * 72.0F + seed * 31.0F + Mth.sin(seed + i * 4.1F) * 18.0F) * Mth.DEG_TO_RAD;
            float cosYaw = Mth.cos(yaw);
            float sinYaw = Mth.sin(yaw);
            float horizSpeed = scale * (2.6F + 0.9F * ((i % 3) * 0.45F));
            float vertSpeed = scale * (6.8F + 1.6F * ((i % 2) * 0.6F));

            // 軌跡ノードを 6 -> 4 に最適化（間隔を少し広げて途切れない長さを維持）
            int trailNodes = 4;
            for (int step = 1; step <= trailNodes; step++) {
                float lag = step * 0.12F;
                float pastT = t - lag;
                if (pastT <= 0.0F) continue;

                float tx = cosYaw * horizSpeed * pastT;
                float tz = sinYaw * horizSpeed * pastT;
                float ty = scale * 0.35F + vertSpeed * pastT - gravity * pastT * pastT;

                float nodeAgeRatio = Mth.clamp(lag / 0.55F, 0.0F, 1.0F);
                float trailAlphaFactor = (1.0F - t * 0.85F) * (1.0F - nodeAgeRatio * 0.55F);
                int smokeAlpha = (int) (145 * trailAlphaFactor);
                if (smokeAlpha <= 3) continue;

                float smokeRadius = scale * (0.17F + 0.25F * nodeAgeRatio + 0.12F * t);
                float ember = (step == 1) ? (1.0F - t) * 0.75F : 0.0F;
                int shade = 20 + (step % 3) * 6;
                int sr = Mth.clamp((int) (shade + ember * 120), 0, 255);
                int sg = Mth.clamp((int) (shade + ember * 32), 0, 255);
                int sb = Mth.clamp(shade, 0, 255);

                poseStack.pushPose();
                poseStack.translate(tx, ty, tz);
                poseStack.mulPose(Axis.YP.rotationDegrees(step * 47.0F + seed * 19.0F));
                poseStack.scale(smokeRadius, smokeRadius * 1.15F, smokeRadius);
                drawTurbulentSphere(translucent, poseStack.last(), sr, sg, sb, smokeAlpha,
                        packedLight, true, 0.26F, seed + i * 7.0F + step, age * 0.18F, LOW_RINGS, LOW_SECTORS);
                poseStack.popPose();
            }
        }
    }

    /**
     * ④ ちょっと後から立体的に拡散するグレーの煙（4.0〜26 tick）
     */
    private void renderDelayedVolumetricGraySmoke(PoseStack poseStack, MultiBufferSource bufferSource,
                                                  float age, float maxLife, float scale, float seed, int packedLight) {
        if (age < 4.0F) return;

        float smokeAge = age - 4.0F;
        float duration = maxLife - 4.0F;
        float t = smokeAge / duration;

        float expand = 1.0F - (float) Math.pow(1.0F - t, 1.7);
        float fadeIn = Mth.clamp(smokeAge / 4.5F, 0.0F, 1.0F);
        float fadeOut = 1.0F - (float) Math.pow(t, 1.35);
        int baseAlpha = (int) (135 * fadeIn * fadeOut);
        if (baseAlpha <= 3) return;

        VertexConsumer translucent = bufferSource.getBuffer(RenderType.entityTranslucent(WHITE_TEXTURE));

        // 煙塊数を 14 -> 9 に最適化し、1つあたりのサイズを微増してボリュームを維持
        int puffCount = 9;
        for (int i = 0; i < puffCount; i++) {
            float layer = i / (float) (puffCount - 1);
            float swirl = t * 0.42F * ((i % 2 == 0) ? 1.0F : -1.0F);
            float yaw = (i * 137.5F + seed * 23.0F) * Mth.DEG_TO_RAD + swirl;
            float pitch = (0.12F + 0.78F * (1.0F - layer) + Mth.sin(seed + i * 2.1F) * 0.18F);

            float dist = scale * (0.35F + 1.85F * expand) * (0.65F + 0.55F * layer);
            float cosPitch = Mth.cos(pitch);
            float ox = Mth.cos(yaw) * cosPitch * dist;
            float oz = Mth.sin(yaw) * cosPitch * dist;
            float oy = scale * 0.25F + Mth.sin(pitch) * dist * 1.15F + scale * 0.95F * t;

            float sizeVar = 0.84F + 0.42F * Mth.abs(Mth.sin(seed * 1.5F + i * 3.2F));
            float puffRadius = scale * (0.65F + 0.56F * expand) * sizeVar;

            int grayTone = 96 + (i % 5) * 11;
            int puffAlpha = Mth.clamp((int) (baseAlpha * (1.02F - layer * 0.28F)), 0, 255);

            poseStack.pushPose();
            poseStack.translate(ox, oy, oz);
            poseStack.mulPose(Axis.YP.rotationDegrees(swirl * Mth.RAD_TO_DEG * 1.8F + i * 29.0F));
            poseStack.scale(puffRadius, puffRadius * 0.92F, puffRadius);

            drawTurbulentSphere(translucent, poseStack.last(), grayTone, grayTone, grayTone + 3, puffAlpha,
                    packedLight, true, 0.28F, seed + i * 4.7F, age * 0.14F, RINGS, SECTORS);
            poseStack.popPose();
        }
    }

    private static void drawHorizontal2DRing(VertexConsumer consumer, PoseStack.Pose pose,
                                             float innerRadius, float outerRadius,
                                             int r, int g, int b, int alpha) {
        if (alpha <= 3) return;
        int outerA = (int) (alpha * 0.22F);

        for (int i = 0; i < RING_SEGMENTS; i++) {
            float c0 = RING_COS[i], s0 = RING_SIN[i];
            float c1 = RING_COS[i + 1], s1 = RING_SIN[i + 1];

            float ix0 = c0 * innerRadius, iz0 = s0 * innerRadius;
            float ox0 = c0 * outerRadius, oz0 = s0 * outerRadius;
            float ox1 = c1 * outerRadius, oz1 = s1 * outerRadius;
            float ix1 = c1 * innerRadius, iz1 = s1 * innerRadius;

            consumer.addVertex(pose, ix0, 0.0F, iz0).setColor(r, g, b, alpha).setUv(0.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
            consumer.addVertex(pose, ox0, 0.0F, oz0).setColor(r, g, b, outerA).setUv(1.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
            consumer.addVertex(pose, ox1, 0.0F, oz1).setColor(r, g, b, outerA).setUv(1.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
            consumer.addVertex(pose, ix1, 0.0F, iz1).setColor(r, g, b, alpha).setUv(0.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);

            consumer.addVertex(pose, ix1, 0.0F, iz1).setColor(r, g, b, alpha).setUv(0.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0.0F, -1.0F, 0.0F);
            consumer.addVertex(pose, ox1, 0.0F, oz1).setColor(r, g, b, outerA).setUv(1.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0.0F, -1.0F, 0.0F);
            consumer.addVertex(pose, ox0, 0.0F, oz0).setColor(r, g, b, outerA).setUv(1.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0.0F, -1.0F, 0.0F);
            consumer.addVertex(pose, ix0, 0.0F, iz0).setColor(r, g, b, alpha).setUv(0.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0.0F, -1.0F, 0.0F);
        }
    }

    private static void drawTurbulentSphere(VertexConsumer consumer, PoseStack.Pose pose,
                                            int r, int g, int b, int a, int light,
                                            boolean shaded, float roughness, float seed, float phase,
                                            int rings, int sectors) {
        for (int i = 0; i < rings; i++) {
            float v0 = (float) i / rings;
            float v1 = (float) (i + 1) / rings;
            float phi0 = (v0 - 0.5F) * Mth.PI;
            float phi1 = (v1 - 0.5F) * Mth.PI;

            float y0 = Mth.sin(phi0);
            float r0 = Mth.cos(phi0);
            float y1 = Mth.sin(phi1);
            float r1 = Mth.cos(phi1);

            for (int j = 0; j < sectors; j++) {
                float u0 = (float) j / sectors;
                float u1 = (float) (j + 1) / sectors;
                float theta0 = u0 * Mth.TWO_PI;
                float theta1 = u1 * Mth.TWO_PI;

                float cosT0 = Mth.cos(theta0), sinT0 = Mth.sin(theta0);
                float cosT1 = Mth.cos(theta1), sinT1 = Mth.sin(theta1);

                putTurbulentVertex(consumer, pose, r0 * cosT0, y0, r0 * sinT0, u0, v0, r, g, b, a, light, shaded, roughness, seed, phase);
                putTurbulentVertex(consumer, pose, r0 * cosT1, y0, r0 * sinT1, u1, v0, r, g, b, a, light, shaded, roughness, seed, phase);
                putTurbulentVertex(consumer, pose, r1 * cosT1, y1, r1 * sinT1, u1, v1, r, g, b, a, light, shaded, roughness, seed, phase);
                putTurbulentVertex(consumer, pose, r1 * cosT0, y1, r1 * sinT0, u0, v1, r, g, b, a, light, shaded, roughness, seed, phase);
            }
        }
    }

    private static void putTurbulentVertex(VertexConsumer consumer, PoseStack.Pose pose,
                                           float nx, float ny, float nz, float u, float v,
                                           int r, int g, int b, int a, int light,
                                           boolean shaded, float roughness, float seed, float phase) {
        float wave1 = Mth.sin(nx * 3.4F + ny * 2.7F + seed + phase);
        float wave2 = Mth.cos(ny * 4.1F - nz * 3.6F + seed * 1.7F - phase * 1.3F);
        float disp = 1.0F + roughness * (wave1 * 0.62F + wave2 * 0.38F);

        int vr = r, vg = g, vb = b;
        if (shaded) {
            float heightShade = 0.72F + 0.34F * (ny * 0.5F + 0.5F);
            float creviceShade = 0.88F + 0.16F * wave1;
            float shade = heightShade * creviceShade;
            vr = Mth.clamp((int) (r * shade), 0, 255);
            vg = Mth.clamp((int) (g * shade), 0, 255);
            vb = Mth.clamp((int) (b * shade), 0, 255);
        }

        consumer.addVertex(pose, nx * disp, ny * disp, nz * disp)
                .setColor(vr, vg, vb, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, nx, ny, nz);
    }

    @Override
    public ResourceLocation getTextureLocation(BlazeLeapExplosionEntity entity) {
        return WHITE_TEXTURE;
    }
}