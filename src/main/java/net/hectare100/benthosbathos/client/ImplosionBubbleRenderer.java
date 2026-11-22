package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.hectare100.benthosbathos.entity.ImplosionBubbleEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

public class ImplosionBubbleRenderer extends EntityRenderer<ImplosionBubbleEntity> {
    private static final ResourceLocation WHITE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    public ImplosionBubbleRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(ImplosionBubbleEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        return true;
    }

    @Override
    public void render(ImplosionBubbleEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        float coreRadius = entity.getInterpolatedCoreRadius(partialTick);
        float outerRadius = entity.getInterpolatedOuterRadius(partialTick);
        if (coreRadius <= 0.02f && outerRadius <= 0.02f) {
            return;
        }

        float implosionProgress = entity.getImplosionProgress(partialTick);

        // コアは早めに白くなり、外側の泡は白くなっていく速度を遅く設定（3乗カーブ）
        float coreWhiteT = 1.0f - (float) Math.pow(1.0f - implosionProgress, 2.2);
        float outerWhiteT = implosionProgress * implosionProgress * implosionProgress;

        float age = entity.tickCount + partialTick;
        float wobbleFade = 1.0f - coreWhiteT;

        // コア外層のサイズ：膨張期から少し大きめ（1.14倍）に設定し、爆発直前の反転膨張でさらに大きく広がる
        float reboundFactor = implosionProgress > 0.75f
                ? Mth.clamp((implosionProgress - 0.75f) / 0.25f, 0.0f, 1.0f)
                : 0.0f;
        float coreOuterScale = Mth.lerp(coreWhiteT, 1.14f + 0.035f * Mth.sin(age * 0.25f), 1.16f) + 0.14f * reboundFactor;
        float renderCoreOuterR = coreRadius * coreOuterScale;

        // コア内層（内核）：収縮前半で中心へ鋭く凝縮し、爆発直前に反転して一気に膨張する
        float innerRatio;
        if (implosionProgress <= 0.0f) {
            innerRatio = 0.42f;
        } else if (implosionProgress < 0.75f) {
            float shrinkT = implosionProgress / 0.75f;
            innerRatio = Mth.lerp(shrinkT * shrinkT, 0.42f, 0.18f);
        } else {
            float easedRebound = 1.0f - (1.0f - reboundFactor) * (1.0f - reboundFactor);
            innerRatio = Mth.lerp(easedRebound, 0.18f, 0.96f);
        }
        float renderCoreInnerR = coreRadius * innerRatio;

        // 外側の泡（爆縮影響範囲）
        float outerWobble = 1.0f + (0.018f * Mth.cos(age * 0.18f)) * wobbleFade;
        float renderOuterR = outerRadius * outerWobble;

        double entityX = Mth.lerp(partialTick, entity.xo, entity.getX());
        double entityY = Mth.lerp(partialTick, entity.yo, entity.getY()) + coreRadius;
        double entityZ = Mth.lerp(partialTick, entity.zo, entity.getZ());
        Vec3 centerWorld = new Vec3(entityX, entityY, entityZ);
        Vec3 camPos = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();

        boolean cameraInsideOuter = renderOuterR > 0.08f && camPos.distanceToSqr(centerWorld) < (renderOuterR * renderOuterR);

        poseStack.pushPose();
        // 足元基準から球体の中心高さ（コア中心）へ移動
        poseStack.translate(0.0, coreRadius, 0.0);

        PoseStack.Pose pose = poseStack.last();

        // 深度書き込み無効＋通常アルファブレンド（背後の水・アイテム・エンティティが消えずに透ける）
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(WHITE_TEXTURE, false));

        // 2層構造のコアの色と不透明度（収縮とともに透明度が下がり、濃密な純白へと変化する）
        int innerR = Mth.lerpInt(coreWhiteT, 185, 255);
        int innerG = Mth.lerpInt(coreWhiteT, 242, 255);
        int innerB = Mth.lerpInt(coreWhiteT, 255, 255);
        int innerA = Mth.lerpInt(coreWhiteT, 85, 248);

        int coreOuterR = Mth.lerpInt(coreWhiteT, 65, 252);
        int coreOuterG = Mth.lerpInt(coreWhiteT, 196, 254);
        int coreOuterB = Mth.lerpInt(coreWhiteT, 255, 255);
        int coreOuterA = Mth.lerpInt(coreWhiteT, 48, 175);

        // 外側の泡の色（白くなる速度を遅く設定し、水色の余韻を残しながら収縮）
        int outerR = Mth.lerpInt(outerWhiteT, 60, 242);
        int outerG = Mth.lerpInt(outerWhiteT, 190, 248);
        int outerB = Mth.lerpInt(outerWhiteT, 250, 255);
        int outerA = Mth.lerpInt(outerWhiteT, 18, 34);

        int rimR = Mth.lerpInt(outerWhiteT, 15, 250);
        int rimG = Mth.lerpInt(outerWhiteT, 105, 252);
        int rimB = Mth.lerpInt(outerWhiteT, 185, 255);
        int maxRimAlpha = Mth.lerpInt(outerWhiteT, 165, 200);

        // 外側の泡は収縮速度が速いため、コアより大きいか小さいかで描画順（内側→外側）を切り替えて透過を保つ
        boolean outerIsLargerThanCore = renderOuterR >= renderCoreOuterR;

        // 1. コア内層（最も内側）
        renderSphereShell(consumer, pose, renderCoreInnerR, 14, 20, innerR, innerG, innerB, innerA, false);

        if (outerIsLargerThanCore) {
            // 2. コア外層
            renderSphereShell(consumer, pose, renderCoreOuterR, 20, 28, coreOuterR, coreOuterG, coreOuterB, coreOuterA, false);

            // 3. 外側の泡の膜 ＋ 輪郭線
            if (renderOuterR > 0.08f) {
                renderSphereShell(consumer, pose, renderOuterR, 20, 28, outerR, outerG, outerB, outerA, cameraInsideOuter);
                renderFresnelRimSphere(consumer, pose, centerWorld, camPos, renderOuterR, 24, 36, rimR, rimG, rimB, maxRimAlpha, cameraInsideOuter);
            }
        } else {
            // 外側の泡が急速収縮してコアの内側まで縮んだ場合：外側の泡 → コア外層の順に描画
            if (renderOuterR > 0.08f) {
                renderSphereShell(consumer, pose, renderOuterR, 18, 24, outerR, outerG, outerB, outerA, cameraInsideOuter);
                renderFresnelRimSphere(consumer, pose, centerWorld, camPos, renderOuterR, 20, 28, rimR, rimG, rimB, maxRimAlpha, cameraInsideOuter);
            }
            renderSphereShell(consumer, pose, renderCoreOuterR, 20, 28, coreOuterR, coreOuterG, coreOuterB, coreOuterA, false);
        }

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    // 3D球面上の各頂点の法線と視線ベクトルの内積から、縁（輪郭線）だけをグラデーション描画する
    private static void renderFresnelRimSphere(VertexConsumer consumer, PoseStack.Pose pose, Vec3 centerWorld, Vec3 camPos, float r, int stacks, int slices, int red, int green, int blue, int maxAlpha, boolean insideOut) {
        for (int i = 0; i < stacks; i++) {
            float phi1 = (float) (Math.PI * i / stacks);
            float phi2 = (float) (Math.PI * (i + 1) / stacks);

            float y1 = Mth.cos(phi1) * r;
            float y2 = Mth.cos(phi2) * r;
            float r1 = Mth.sin(phi1) * r;
            float r2 = Mth.sin(phi2) * r;

            for (int j = 0; j < slices; j++) {
                float theta1 = (float) (2.0 * Math.PI * j / slices);
                float theta2 = (float) (2.0 * Math.PI * (j + 1) / slices);

                Vec3 p1 = new Vec3(Mth.cos(theta1) * r1, y1, Mth.sin(theta1) * r1);
                Vec3 p2 = new Vec3(Mth.cos(theta2) * r1, y1, Mth.sin(theta2) * r1);
                Vec3 p3 = new Vec3(Mth.cos(theta2) * r2, y2, Mth.sin(theta2) * r2);
                Vec3 p4 = new Vec3(Mth.cos(theta1) * r2, y2, Mth.sin(theta1) * r2);

                int a1 = computeRimAlpha(p1, centerWorld, camPos, maxAlpha);
                int a2 = computeRimAlpha(p2, centerWorld, camPos, maxAlpha);
                int a3 = computeRimAlpha(p3, centerWorld, camPos, maxAlpha);
                int a4 = computeRimAlpha(p4, centerWorld, camPos, maxAlpha);

                if (a1 == 0 && a2 == 0 && a3 == 0 && a4 == 0) {
                    continue;
                }

                if (!insideOut) {
                    emitVertex(consumer, pose, p1, red, green, blue, a1, false);
                    emitVertex(consumer, pose, p2, red, green, blue, a2, false);
                    emitVertex(consumer, pose, p3, red, green, blue, a3, false);
                    emitVertex(consumer, pose, p4, red, green, blue, a4, false);
                } else {
                    emitVertex(consumer, pose, p4, red, green, blue, a4, true);
                    emitVertex(consumer, pose, p3, red, green, blue, a3, true);
                    emitVertex(consumer, pose, p2, red, green, blue, a2, true);
                    emitVertex(consumer, pose, p1, red, green, blue, a1, true);
                }
            }
        }
    }

    private static int computeRimAlpha(Vec3 localPos, Vec3 centerWorld, Vec3 camPos, int maxAlpha) {
        double lenSqr = localPos.lengthSqr();
        if (lenSqr < 1.0E-6) {
            return 0;
        }
        Vec3 normal = localPos.scale(1.0 / Math.sqrt(lenSqr));
        Vec3 toCam = camPos.subtract(centerWorld.add(localPos));
        double toCamLenSqr = toCam.lengthSqr();
        if (toCamLenSqr < 1.0E-6) {
            return 0;
        }
        Vec3 viewDir = toCam.scale(1.0 / Math.sqrt(toCamLenSqr));

        double ndotv = Math.abs(normal.dot(viewDir));
        double rimThreshold = 0.34;
        if (ndotv >= rimThreshold) {
            return 0;
        }
        double rimFactor = Math.pow(1.0 - (ndotv / rimThreshold), 1.85);
        return Mth.clamp((int) Math.round(rimFactor * maxAlpha), 0, 255);
    }

    private static void renderSphereShell(VertexConsumer consumer, PoseStack.Pose pose, float r, int stacks, int slices, int red, int green, int blue, int alpha, boolean insideOut) {
        for (int i = 0; i < stacks; i++) {
            float phi1 = (float) (Math.PI * i / stacks);
            float phi2 = (float) (Math.PI * (i + 1) / stacks);

            float y1 = Mth.cos(phi1) * r;
            float y2 = Mth.cos(phi2) * r;
            float r1 = Mth.sin(phi1) * r;
            float r2 = Mth.sin(phi2) * r;

            for (int j = 0; j < slices; j++) {
                float theta1 = (float) (2.0 * Math.PI * j / slices);
                float theta2 = (float) (2.0 * Math.PI * (j + 1) / slices);

                Vec3 p1 = new Vec3(Mth.cos(theta1) * r1, y1, Mth.sin(theta1) * r1);
                Vec3 p2 = new Vec3(Mth.cos(theta2) * r1, y1, Mth.sin(theta2) * r1);
                Vec3 p3 = new Vec3(Mth.cos(theta2) * r2, y2, Mth.sin(theta2) * r2);
                Vec3 p4 = new Vec3(Mth.cos(theta1) * r2, y2, Mth.sin(theta1) * r2);

                if (!insideOut) {
                    emitVertex(consumer, pose, p1, red, green, blue, alpha, false);
                    emitVertex(consumer, pose, p2, red, green, blue, alpha, false);
                    emitVertex(consumer, pose, p3, red, green, blue, alpha, false);
                    emitVertex(consumer, pose, p4, red, green, blue, alpha, false);
                } else {
                    emitVertex(consumer, pose, p4, red, green, blue, alpha, true);
                    emitVertex(consumer, pose, p3, red, green, blue, alpha, true);
                    emitVertex(consumer, pose, p2, red, green, blue, alpha, true);
                    emitVertex(consumer, pose, p1, red, green, blue, alpha, true);
                }
            }
        }
    }

    private static void emitVertex(VertexConsumer consumer, PoseStack.Pose pose, Vec3 pos, int r, int g, int b, int a, boolean invertNormal) {
        double lenSqr = pos.lengthSqr();
        float nx = 0.0f;
        float ny = 1.0f;
        float nz = 0.0f;
        if (lenSqr > 1.0E-6) {
            float invLen = (float) (1.0 / Math.sqrt(lenSqr)) * (invertNormal ? -1.0f : 1.0f);
            nx = (float) pos.x * invLen;
            ny = (float) pos.y * invLen;
            nz = (float) pos.z * invLen;
        }

        consumer.addVertex(pose, (float) pos.x, (float) pos.y, (float) pos.z)
                .setColor(r, g, b, a)
                .setUv(0.5f, 0.5f)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, nx, ny, nz);
    }

    @Override
    public ResourceLocation getTextureLocation(ImplosionBubbleEntity entity) {
        return WHITE_TEXTURE;
    }
}