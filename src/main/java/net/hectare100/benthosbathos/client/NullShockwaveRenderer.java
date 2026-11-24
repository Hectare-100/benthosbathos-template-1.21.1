package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.hectare100.benthosbathos.entity.NullShockwaveEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

public class NullShockwaveRenderer extends EntityRenderer<NullShockwaveEntity> {

    private static final ResourceLocation WHITE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    public NullShockwaveRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(NullShockwaveEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        float age = entity.tickCount + partialTick;
        float maxAge = entity.getMaxAge();
        float progress = Mth.clamp(age / maxAge, 0.0f, 1.0f);

        // 初速が速く一気に外側へ広がる衝撃波イージング (1 - (1 - t)^3)
        float easeOut = 1.0f - (float) Math.pow(1.0f - progress, 3.0);
        float outerRadius = Math.max(0.15f, entity.getMaxRadius() * easeOut);

        // 広がるにつれて透明に近づく減衰カーブ
        float alpha = (float) Math.pow(1.0f - progress, 1.65) * 0.85f;
        if (alpha <= 0.01f) return;

        poseStack.pushPose();
        Matrix4f matrix = poseStack.last().pose();
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(WHITE_TEXTURE));

        // 1. 水平方向に高速拡大する衝撃波リング（内縁は透明、外縁が淡い水色に発光）
        float innerRadius = outerRadius * Mth.lerp(progress, 0.45f, 0.82f);
        renderShockwaveRing(consumer, matrix, innerRadius, outerRadius, alpha);

        // 2. 立体的に広がる半透明の衝撃波ドームシェル
        renderShockwaveDome(consumer, matrix, outerRadius * 0.92f, alpha * 0.55f);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    private void renderShockwaveRing(VertexConsumer consumer, Matrix4f matrix,
                                     float innerRadius, float outerRadius, float alpha) {
        int segments = 48;
        // 淡い水色 (R:140, G:238, B:255)
        int r = 140;
        int g = 238;
        int b = 255;
        int outerAlpha = Mth.clamp((int) (alpha * 255.0f), 0, 255);

        for (int i = 0; i < segments; i++) {
            float a0 = (i / (float) segments) * Mth.TWO_PI;
            float a1 = ((i + 1) / (float) segments) * Mth.TWO_PI;

            float cos0 = Mth.cos(a0);
            float sin0 = Mth.sin(a0);
            float cos1 = Mth.cos(a1);
            float sin1 = Mth.sin(a1);

            // 上面・下面の両面を描画してどの角度からでも視認できるようにする
            addVertex(consumer, matrix, cos0 * innerRadius, 0.0f, sin0 * innerRadius, r, g, b, 0);
            addVertex(consumer, matrix, cos0 * outerRadius, 0.0f, sin0 * outerRadius, r, g, b, outerAlpha);
            addVertex(consumer, matrix, cos1 * outerRadius, 0.0f, sin1 * outerRadius, r, g, b, outerAlpha);
            addVertex(consumer, matrix, cos1 * innerRadius, 0.0f, sin1 * innerRadius, r, g, b, 0);

            addVertex(consumer, matrix, cos1 * innerRadius, 0.0f, sin1 * innerRadius, r, g, b, 0);
            addVertex(consumer, matrix, cos1 * outerRadius, 0.0f, sin1 * outerRadius, r, g, b, outerAlpha);
            addVertex(consumer, matrix, cos0 * outerRadius, 0.0f, sin0 * outerRadius, r, g, b, outerAlpha);
            addVertex(consumer, matrix, cos0 * innerRadius, 0.0f, sin0 * innerRadius, r, g, b, 0);
        }
    }

    private void renderShockwaveDome(VertexConsumer consumer, Matrix4f matrix, float radius, float alpha) {
        int slices = 24;
        int stacks = 10;
        int r = 165;
        int g = 244;
        int b = 255;

        for (int stack = 0; stack < stacks; stack++) {
            float v0 = stack / (float) stacks;
            float v1 = (stack + 1) / (float) stacks;

            // 赤道(0)から極(PI/2)まで上下対称の球殻を描画
            float phi0 = (v0 - 0.5f) * Mth.PI;
            float phi1 = (v1 - 0.5f) * Mth.PI;

            float y0 = Mth.sin(phi0) * radius;
            float r0 = Mth.cos(phi0) * radius;
            float y1 = Mth.sin(phi1) * radius;
            float r1 = Mth.cos(phi1) * radius;

            // 赤道付近ほど濃く、上下端に向かって透明になるグラデーション
            float bandAlpha0 = alpha * Mth.cos(phi0);
            float bandAlpha1 = alpha * Mth.cos(phi1);
            int a0Int = Mth.clamp((int) (bandAlpha0 * 255.0f), 0, 255);
            int a1Int = Mth.clamp((int) (bandAlpha1 * 255.0f), 0, 255);

            for (int slice = 0; slice < slices; slice++) {
                float u0 = (slice / (float) slices) * Mth.TWO_PI;
                float u1 = ((slice + 1) / (float) slices) * Mth.TWO_PI;

                float cos0 = Mth.cos(u0);
                float sin0 = Mth.sin(u0);
                float cos1 = Mth.cos(u1);
                float sin1 = Mth.sin(u1);

                addVertex(consumer, matrix, cos0 * r0, y0, sin0 * r0, r, g, b, a0Int);
                addVertex(consumer, matrix, cos0 * r1, y1, sin0 * r1, r, g, b, a1Int);
                addVertex(consumer, matrix, cos1 * r1, y1, sin1 * r1, r, g, b, a1Int);
                addVertex(consumer, matrix, cos1 * r0, y0, sin1 * r0, r, g, b, a0Int);
            }
        }
    }

    private static void addVertex(VertexConsumer consumer, Matrix4f matrix,
                                  float x, float y, float z, int r, int g, int b, int a) {
        consumer.addVertex(matrix, x, y, z)
                .setColor(r, g, b, a)
                .setUv(0.5f, 0.5f)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(0.0f, 1.0f, 0.0f);
    }

    @Override
    public ResourceLocation getTextureLocation(NullShockwaveEntity entity) {
        return WHITE_TEXTURE;
    }
}