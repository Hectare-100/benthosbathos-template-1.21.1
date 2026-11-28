package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.hectare100.benthosbathos.entity.StarlightShardEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import org.joml.Matrix4f;

public class StarlightShardRenderer extends EntityRenderer<StarlightShardEntity> {
    private static final ResourceLocation WHITE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final float SQRT3_HALF = 0.8660254F;

    public StarlightShardRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(StarlightShardEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        float time = (entity.tickCount + partialTick) * 20.0F;

        poseStack.pushPose();
        poseStack.translate(0.0D, entity.getBbHeight() * 0.5D, 0.0D);
        // 子弾の描画スケールを 0.45F -> 1.50F に大型化
        poseStack.scale(1.50F, 1.50F, 1.50F);

        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(WHITE_TEXTURE));
        int color = FastColor.ARGB32.color(245, 255, 255, 255);
        int light = LightTexture.FULL_BRIGHT;

        for (int i = 0; i < 3; i++) {
            poseStack.pushPose();
            poseStack.mulPose(Axis.YP.rotationDegrees(time + i * 60.0F));
            poseStack.mulPose(Axis.XP.rotationDegrees(time * 0.85F + i * 45.0F));
            poseStack.mulPose(Axis.ZP.rotationDegrees(time * 0.65F + i * 30.0F));
            Matrix4f pose = poseStack.last().pose();

            consumer.addVertex(pose, 0.0F, 1.0F, 0.0F).setColor(color).setUv(0.5F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
            consumer.addVertex(pose, -SQRT3_HALF, -0.5F, 0.0F).setColor(color).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
            consumer.addVertex(pose, SQRT3_HALF, -0.5F, 0.0F).setColor(color).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);
            consumer.addVertex(pose, SQRT3_HALF, -0.5F, 0.0F).setColor(color).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, 1.0F);

            consumer.addVertex(pose, 0.0F, 1.0F, 0.0F).setColor(color).setUv(0.5F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
            consumer.addVertex(pose, SQRT3_HALF, -0.5F, 0.0F).setColor(color).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
            consumer.addVertex(pose, -SQRT3_HALF, -0.5F, 0.0F).setColor(color).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
            consumer.addVertex(pose, -SQRT3_HALF, -0.5F, 0.0F).setColor(color).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0F, 0.0F, -1.0F);
            poseStack.popPose();
        }

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(StarlightShardEntity entity) {
        return WHITE_TEXTURE;
    }
}