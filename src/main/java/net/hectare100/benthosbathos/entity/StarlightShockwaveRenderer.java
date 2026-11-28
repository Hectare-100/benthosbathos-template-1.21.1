package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.hectare100.benthosbathos.entity.StarlightShockwaveEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

public class StarlightShockwaveRenderer extends EntityRenderer<StarlightShockwaveEntity> {
    private static final ResourceLocation WHITE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final int SEGMENTS = 64;

    public StarlightShockwaveRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(StarlightShockwaveEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        return true;
    }

    @Override
    public void render(StarlightShockwaveEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        float maxRadius = Math.max(1.0F, entity.getMaxRadius());
        float radius = Mth.clamp(entity.getCurrentRadius() + partialTick * 3.85F, 1.0F, maxRadius);
        float progress = Mth.clamp(radius / maxRadius, 0.0F, 1.0F);

        // あまり透明になりすぎないよう終盤まで高い不透明度を維持（235 -> 95）
        int outerAlpha = (int) Mth.lerp(progress * progress, 235.0F, 95.0F);
        int innerAlpha = (int) Mth.lerp(progress * progress, 175.0F, 55.0F);

        int coreColor = FastColor.ARGB32.color(outerAlpha, 255, 255, 255);
        int trailColor = FastColor.ARGB32.color(innerAlpha, 195, 230, 255);
        int fadeColor = FastColor.ARGB32.color(0, 160, 210, 255);

        poseStack.pushPose();
        Matrix4f pose = poseStack.last().pose();
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(WHITE_TEXTURE));
        int light = LightTexture.FULL_BRIGHT;

        float wallHeight = 5.5F * (1.0F - progress * 0.35F);
        float trailWidth = Math.min(radius * 0.45F, 7.5F);
        float innerRadius = Math.max(0.2F, radius - trailWidth);

        for (int i = 0; i < SEGMENTS; i++) {
            float a0 = (float) (Math.PI * 2.0D * i / SEGMENTS);
            float a1 = (float) (Math.PI * 2.0D * (i + 1) / SEGMENTS);

            float cos0 = Mth.cos(a0);
            float sin0 = Mth.sin(a0);
            float cos1 = Mth.cos(a1);
            float sin1 = Mth.sin(a1);

            float ox0 = cos0 * radius;
            float oz0 = sin0 * radius;
            float ox1 = cos1 * radius;
            float oz1 = sin1 * radius;

            float ix0 = cos0 * innerRadius;
            float iz0 = sin0 * innerRadius;
            float ix1 = cos1 * innerRadius;
            float iz1 = sin1 * innerRadius;

            // 1. 外周の立ち上がり衝撃壁（表裏両面描画でどこから見ても濃く見える）
            emitDoubleSidedQuad(
                    consumer, pose,
                    ox0, 0.05F, oz0, coreColor,
                    ox1, 0.05F, oz1, coreColor,
                    ox1, wallHeight, oz1, fadeColor,
                    ox0, wallHeight, oz0, fadeColor,
                    light
            );

            // 2. 地面を這う厚い衝撃波リング帯
            emitDoubleSidedQuad(
                    consumer, pose,
                    ix0, 0.15F, iz0, fadeColor,
                    ix1, 0.15F, iz1, fadeColor,
                    ox1, 0.25F, oz1, trailColor,
                    ox0, 0.25F, oz0, trailColor,
                    light
            );
        }

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    private void emitDoubleSidedQuad(VertexConsumer consumer, Matrix4f pose,
                                     float x0, float y0, float z0, int c0,
                                     float x1, float y1, float z1, int c1,
                                     float x2, float y2, float z2, int c2,
                                     float x3, float y3, float z3, int c3,
                                     int light) {
        // 表面
        consumer.addVertex(pose, x0, y0, z0).setColor(c0).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 1.0F, 0.0F);
        consumer.addVertex(pose, x1, y1, z1).setColor(c1).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 1.0F, 0.0F);
        consumer.addVertex(pose, x2, y2, z2).setColor(c2).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 1.0F, 0.0F);
        consumer.addVertex(pose, x3, y3, z3).setColor(c3).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 1.0F, 0.0F);

        // 裏面
        consumer.addVertex(pose, x0, y0, z0).setColor(c0).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, -1.0F, 0.0F);
        consumer.addVertex(pose, x3, y3, z3).setColor(c3).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, -1.0F, 0.0F);
        consumer.addVertex(pose, x2, y2, z2).setColor(c2).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, -1.0F, 0.0F);
        consumer.addVertex(pose, x1, y1, z1).setColor(c1).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, -1.0F, 0.0F);
    }

    @Override
    public ResourceLocation getTextureLocation(StarlightShockwaveEntity entity) {
        return WHITE_TEXTURE;
    }
}