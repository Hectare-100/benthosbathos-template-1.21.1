package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.hectare100.benthosbathos.entity.AbyssalGroundWaveBlockEntity;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;

public class AbyssalGroundWaveBlockRenderer extends EntityRenderer<AbyssalGroundWaveBlockEntity> {

    private final BlockRenderDispatcher blockRenderer;

    public AbyssalGroundWaveBlockRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.blockRenderer = context.getBlockRenderDispatcher();
    }

    @Override
    public boolean shouldRender(AbyssalGroundWaveBlockEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        return true;
    }

    @Override
    public void render(AbyssalGroundWaveBlockEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        BlockState state = entity.getBlockState();
        if (state.getRenderShape() == RenderShape.INVISIBLE) {
            return;
        }

        float verticalOffset = entity.getVerticalOffset(partialTick);
        float tiltFactor = entity.getTiltFactor(partialTick);
        float scale = entity.getBlockScale();

        // 地中埋め込み時に真っ黒にならないよう、1ブロック上の空間の明るさを採用
        BlockPos lightPos = BlockPos.containing(entity.getX(), entity.getY() + 1.05D, entity.getZ());
        int worldLight = LevelRenderer.getLightColor(entity.level(), lightPos);

        poseStack.pushPose();

        // ブロック中心を回転ピボットにして隆起・傾倒・微拡大を適用
        poseStack.translate(0.0D, verticalOffset + 0.5D, 0.0D);
        poseStack.mulPose(Axis.XP.rotationDegrees(entity.getTiltX() * tiltFactor));
        poseStack.mulPose(Axis.ZP.rotationDegrees(entity.getTiltZ() * tiltFactor));
        poseStack.scale(scale, scale, scale);
        poseStack.translate(-0.5D, -0.5D, -0.5D);

        this.blockRenderer.renderSingleBlock(
                state,
                poseStack,
                bufferSource,
                worldLight,
                OverlayTexture.NO_OVERLAY
        );

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(AbyssalGroundWaveBlockEntity entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}