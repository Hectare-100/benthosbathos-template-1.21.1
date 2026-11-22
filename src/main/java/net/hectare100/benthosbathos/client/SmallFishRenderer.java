package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.SmallFishProjectile;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

public class SmallFishRenderer extends EntityRenderer<SmallFishProjectile> {
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "textures/entity/torrent_of_life.png");

    public SmallFishRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(SmallFishProjectile entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        poseStack.pushPose();

        // 進行方向（Yaw・Pitch）と個体ごとのロール角に回転を合わせる
        float yRot = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
        float xRot = Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(yRot - 90.0F));
        poseStack.mulPose(Axis.ZP.rotationDegrees(xRot));
        poseStack.mulPose(Axis.XP.rotationDegrees(entity.getRollAngle()));

        // 個体ごとのランダムサイズを適用
        float scale = entity.getFishScale() * 3.35F;
        poseStack.scale(scale, scale, scale);

        // entityCutoutNoCull を使うことで1枚の板（4頂点）だけで表裏両面から視認できる
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityCutoutNoCull(getTextureLocation(entity)));
        PoseStack.Pose pose = poseStack.last();

        addVertex(consumer, pose, -0.5f, -0.5f, 0.0f, 0.0f, 1.0f, packedLight);
        addVertex(consumer, pose,  0.5f, -0.5f, 0.0f, 1.0f, 1.0f, packedLight);
        addVertex(consumer, pose,  0.5f,  0.5f, 0.0f, 1.0f, 0.0f, packedLight);
        addVertex(consumer, pose, -0.5f,  0.5f, 0.0f, 0.0f, 0.0f, packedLight);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    private static void addVertex(VertexConsumer consumer, PoseStack.Pose pose, float x, float y, float z, float u, float v, int light) {
        consumer.addVertex(pose, x, y, z)
                .setColor(255, 255, 255, 255)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, 0.0f, 1.0f, 0.0f);
    }

    @Override
    public ResourceLocation getTextureLocation(SmallFishProjectile entity) {
        return TEXTURE;
    }
}