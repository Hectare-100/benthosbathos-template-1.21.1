package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.hectare100.benthosbathos.entity.AbyssalImplosionBubbleEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.Vec3;

public class AbyssalImplosionBubbleRenderer extends EntityRenderer<AbyssalImplosionBubbleEntity> {

    public AbyssalImplosionBubbleRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(AbyssalImplosionBubbleEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        return true;
    }

    @Override
    public void render(AbyssalImplosionBubbleEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        float radius = entity.getRadius();
        float alpha = entity.getAlpha();
        if (radius <= 0.05F || alpha <= 0.01F) {
            return;
        }

        int mode = entity.getMode();
        float age = entity.tickCount + partialTick;


        poseStack.pushPose();
        PoseStack.Pose pose = poseStack.last();

        if (mode == AbyssalImplosionBubbleEntity.MODE_IMPLOSION) {
            // 5連続・64mまで広がる極薄の半透明純白バブル（重なっても視界を塞がない透明度）
            float wobble = 1.0F + 0.015F * Mth.sin(age * 0.28F);
            int outerAlpha = Mth.clamp(Math.round(alpha * 95.0F), 4, 140);
            int innerAlpha = Mth.clamp(Math.round(alpha * 55.0F), 3, 100);

            VertexConsumer consumer = bufferSource.getBuffer(RenderType.debugQuads());
            renderDoubleSidedWhiteSphere(consumer, pose, radius * wobble, 24, 32, 255, 255, 255, outerAlpha);
            renderDoubleSidedWhiteSphere(consumer, pose, radius * 0.72F, 16, 22, 255, 255, 255, innerAlpha);
        } else {
            // フィナーレ大爆発の「ほぼ不透明な純白の泡」：消え入りながら高速で超広範囲へ膨張
            int mainAlpha = Mth.clamp(Math.round(alpha * 245.0F), 0, 250);
            int coreAlpha = Mth.clamp(Math.round(alpha * 210.0F), 0, 240);

            VertexConsumer consumer = bufferSource.getBuffer(RenderType.debugQuads());
            renderDoubleSidedWhiteSphere(consumer, pose, radius, 26, 36, 255, 255, 255, mainAlpha);
            if (coreAlpha > 4) {
                renderDoubleSidedWhiteSphere(consumer, pose, radius * 0.86F, 18, 24, 255, 255, 255, coreAlpha);
            }
        }

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    /**
     * 泡の外側からも内側（飲み込まれた状態）からも純白に見える両面球体シェルを描画
     */
    private static void renderDoubleSidedWhiteSphere(
            VertexConsumer consumer, PoseStack.Pose pose,
            float r, int stacks, int slices,
            int red, int green, int blue, int alpha
    ) {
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

                // 外向き面
                consumer.addVertex(pose, (float) p1.x, (float) p1.y, (float) p1.z).setColor(red, green, blue, alpha);
                consumer.addVertex(pose, (float) p2.x, (float) p2.y, (float) p2.z).setColor(red, green, blue, alpha);
                consumer.addVertex(pose, (float) p3.x, (float) p3.y, (float) p3.z).setColor(red, green, blue, alpha);
                consumer.addVertex(pose, (float) p4.x, (float) p4.y, (float) p4.z).setColor(red, green, blue, alpha);

                // 内向き面
                consumer.addVertex(pose, (float) p4.x, (float) p4.y, (float) p4.z).setColor(red, green, blue, alpha);
                consumer.addVertex(pose, (float) p3.x, (float) p3.y, (float) p3.z).setColor(red, green, blue, alpha);
                consumer.addVertex(pose, (float) p2.x, (float) p2.y, (float) p2.z).setColor(red, green, blue, alpha);
                consumer.addVertex(pose, (float) p1.x, (float) p1.y, (float) p1.z).setColor(red, green, blue, alpha);
            }
        }
    }

    @Override
    public ResourceLocation getTextureLocation(AbyssalImplosionBubbleEntity entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}