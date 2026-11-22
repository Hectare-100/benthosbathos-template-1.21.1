package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.SwordfishDuelistEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

public class SwordfishDuelistRenderer extends EntityRenderer<SwordfishDuelistEntity> {
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "textures/entity/abyssal_duelist.png");

    public SwordfishDuelistRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(SwordfishDuelistEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        poseStack.pushPose();
        poseStack.translate(0.0, 0.35, 0.0);

        // 進行方向（Yaw・Pitch）と個体ごとのロール角を適用
        float yRot = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
        float xRot = Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(yRot - 90.0F));
        poseStack.mulPose(Axis.ZP.rotationDegrees(xRot));
        poseStack.mulPose(Axis.XP.rotationDegrees(entity.getRollAngle()));

        // 16x32（縦1 : 横2）の横長テクスチャ比率に合わせて全長 2.6m × 幅 1.3m で描画
        float halfLength = 1.30f; // 進行方向（X軸）の半径 -> 全長 2.6m
        float halfWidth = 0.65f;  // 高さ・幅（Y軸）の半径 -> 幅 1.3m

        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityCutoutNoCull(getTextureLocation(entity)));
        PoseStack.Pose pose = poseStack.last();

        addVertex(consumer, pose, -halfLength, -halfWidth, 0.0f, 0.0f, 1.0f, packedLight);
        addVertex(consumer, pose,  halfLength, -halfWidth, 0.0f, 1.0f, 1.0f, packedLight);
        addVertex(consumer, pose,  halfLength,  halfWidth, 0.0f, 1.0f, 0.0f, packedLight);
        addVertex(consumer, pose, -halfLength,  halfWidth, 0.0f, 0.0f, 0.0f, packedLight);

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
    public ResourceLocation getTextureLocation(SwordfishDuelistEntity entity) {
        return TEXTURE;
    }
}