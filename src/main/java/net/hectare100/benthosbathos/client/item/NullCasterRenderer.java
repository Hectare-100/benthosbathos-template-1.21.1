package net.hectare100.benthosbathos.client.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.hectare100.benthosbathos.item.NullCasterItem;
import net.hectare100.benthosbathos.registry.ModDataComponents.NullCasterData;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;
import software.bernie.geckolib.util.Color;

public class NullCasterRenderer extends GeoItemRenderer<NullCasterItem> {

    public NullCasterRenderer() {
        super(new NullCasterModel());
        this.addRenderLayer(new NullCasterOutlineLayer(this));
    }

    @Override
    public RenderType getRenderType(NullCasterItem animatable, ResourceLocation texture,
                                    @Nullable MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityTranslucentEmissive(texture);
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext transformType, PoseStack poseStack,
                             MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        poseStack.pushPose();

        if (transformType == ItemDisplayContext.GUI) {
            poseStack.scale(0.68f, 0.68f, 0.68f);
            poseStack.translate(0.24, 0.10, 0.0);
        } else {
            // モデルサイズを 45% (0.45f) に調整し、グリップ位置を手に合わせる
            poseStack.scale(0.45f, 0.45f, 0.45f);
            poseStack.translate(0.62, 0.78, 0.62);
        }

        super.renderByItem(stack, transformType, poseStack, bufferSource, LightTexture.FULL_BRIGHT, packedOverlay);

        poseStack.popPose();
    }

    private static class NullCasterOutlineLayer extends GeoRenderLayer<NullCasterItem> {
        public NullCasterOutlineLayer(NullCasterRenderer renderer) {
            super(renderer);
        }

        @Override
        public void render(PoseStack poseStack, NullCasterItem animatable, BakedGeoModel bakedModel,
                           @Nullable RenderType renderType, MultiBufferSource bufferSource,
                           @Nullable VertexConsumer buffer, float partialTick, int packedLight, int packedOverlay) {
            ItemStack stack = ((NullCasterRenderer) this.renderer).getCurrentItemStack();
            NullCasterData data = stack != null ? NullCasterItem.getData(stack) : NullCasterData.DEFAULT;

            float outlineScale = (data.mode() == NullCasterItem.MODE_GREATSWORD) ? 1.028f : 1.020f;
            int outlineColor = (data.mode() == NullCasterItem.MODE_GREATSWORD)
                    ? Color.ofRGBA(0.15f, 1.0f, 0.78f, 0.42f).argbInt()
                    : Color.ofRGBA(0.25f, 0.92f, 0.85f, 0.28f).argbInt();

            ResourceLocation tex = getTextureResource(animatable);
            RenderType outlineRenderType = RenderType.entityTranslucentEmissive(tex);
            VertexConsumer outlineBuffer = bufferSource.getBuffer(outlineRenderType);

            poseStack.pushPose();
            poseStack.scale(outlineScale, outlineScale, outlineScale);

            getRenderer().reRender(bakedModel, poseStack, bufferSource, animatable, outlineRenderType,
                    outlineBuffer, partialTick, LightTexture.FULL_BRIGHT, packedOverlay, outlineColor);

            poseStack.popPose();
        }
    }
}