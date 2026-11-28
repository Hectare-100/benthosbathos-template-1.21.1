package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.hectare100.benthosbathos.entity.ToxicAbyssBubbleEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public class ToxicAbyssBubbleRenderer extends EntityRenderer<ToxicAbyssBubbleEntity> {
    private static final ResourceLocation WHITE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    private static final int LAT_BANDS = 14;
    private static final int LON_BANDS = 18;

    public ToxicAbyssBubbleRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(ToxicAbyssBubbleEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        float alphaFloat = entity.getCurrentAlpha(partialTick);
        if (alphaFloat <= 0.01F) {
            return;
        }

        float scale = entity.getCurrentVisualScale(partialTick);
        float time = (entity.tickCount + partialTick) * 0.14F + entity.getWobbleSeed();
        float seed = entity.getWobbleSeed();

        poseStack.pushPose();
        poseStack.translate(0.0D, entity.getBbHeight() * 0.5D, 0.0D);
        // 個体ごとに不揃いな楕円比率を与える
        float stretchX = 1.0F + 0.16F * Mth.sin(seed * 1.3F);
        float stretchY = 1.0F + 0.16F * Mth.cos(seed * 1.7F);
        float stretchZ = 1.0F + 0.16F * Mth.sin(seed * 2.1F);
        poseStack.scale(scale * 0.65F * stretchX, scale * 0.65F * stretchY, scale * 0.65F * stretchZ);

        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityTranslucent(WHITE_TEXTURE));
        Matrix4f pose = poseStack.last().pose();
        int alpha = Mth.clamp(Math.round(alphaFloat * 255.0F), 0, 255);

        for (int i = 0; i < LAT_BANDS; i++) {
            float v0 = (float) i / LAT_BANDS;
            float v1 = (float) (i + 1) / LAT_BANDS;
            float theta0 = v0 * Mth.PI;
            float theta1 = v1 * Mth.PI;

            for (int j = 0; j < LON_BANDS; j++) {
                float u0 = (float) j / LON_BANDS;
                float u1 = (float) (j + 1) / LON_BANDS;
                float phi0 = u0 * Mth.TWO_PI;
                float phi1 = u1 * Mth.TWO_PI;

                Vector3f p00 = computeDeformedPoint(theta0, phi0, time, seed);
                Vector3f p10 = computeDeformedPoint(theta1, phi0, time, seed);
                Vector3f p11 = computeDeformedPoint(theta1, phi1, time, seed);
                Vector3f p01 = computeDeformedPoint(theta0, phi1, time, seed);

                int c00 = computeBubbleColor(theta0, phi0, time, alpha);
                int c10 = computeBubbleColor(theta1, phi0, time, alpha);
                int c11 = computeBubbleColor(theta1, phi1, time, alpha);
                int c01 = computeBubbleColor(theta0, phi1, time, alpha);

                addVertex(consumer, pose, p00, c00, u0, v0, packedLight);
                addVertex(consumer, pose, p10, c10, u0, v1, packedLight);
                addVertex(consumer, pose, p11, c11, u1, v1, packedLight);
                addVertex(consumer, pose, p01, c01, u1, v0, packedLight);
            }
        }

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    /**
     * 球面座標に複数のサイン波を重ねて、不揃いで柔らかい泡のうねりを生成
     */
    private Vector3f computeDeformedPoint(float theta, float phi, float time, float seed) {
        float sinT = Mth.sin(theta);
        float nx = sinT * Mth.cos(phi);
        float ny = Mth.cos(theta);
        float nz = sinT * Mth.sin(phi);

        float wobble1 = Mth.sin(nx * 3.2F + time + seed) * 0.09F;
        float wobble2 = Mth.cos(ny * 3.8F - time * 1.2F + seed * 0.5F) * 0.08F;
        float wobble3 = Mth.sin(nz * 4.1F + time * 0.8F) * 0.07F;
        float radius = 1.0F + wobble1 + wobble2 + wobble3;

        return new Vector3f(nx * radius, ny * radius, nz * radius);
    }

    /**
     * 深淵の濃緑をベースに、毒々しい黄緑のハイライトが揺らめく頂点カラー
     */
    private int computeBubbleColor(float theta, float phi, float time, int alpha) {
        float shimmer = 0.5F + 0.5F * Mth.sin(theta * 3.0F + phi * 2.0F + time);
        int r = Math.round(Mth.lerp(shimmer, 18.0F, 72.0F));
        int g = Math.round(Mth.lerp(shimmer, 115.0F, 215.0F));
        int b = Math.round(Mth.lerp(shimmer, 36.0F, 58.0F));
        return FastColor.ARGB32.color(alpha, r, g, b);
    }

    private void addVertex(VertexConsumer consumer, Matrix4f pose, Vector3f pos,
                           int argb, float u, float v, int light) {
        Vector3f normal = new Vector3f(pos).normalize();
        consumer.addVertex(pose, pos.x, pos.y, pos.z)
                .setColor(argb)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(normal.x, normal.y, normal.z);
    }

    @Override
    public ResourceLocation getTextureLocation(ToxicAbyssBubbleEntity entity) {
        return WHITE_TEXTURE;
    }
}