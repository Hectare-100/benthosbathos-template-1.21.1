package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.awt.Color;

public class RainbowParchmentRenderer extends BlockEntityWithoutLevelRenderer {

    private static final ResourceLocation PARCHMENT_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            BenthosBathos.MODID, "textures/item/rainbow_parchment.png"
    );

    public RainbowParchmentRenderer() {
        super(
                Minecraft.getInstance().getBlockEntityRenderDispatcher(),
                Minecraft.getInstance().getEntityModels()
        );
    }

    @Override
    public void renderByItem(
            ItemStack stack,
            ItemDisplayContext displayContext,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            int packedOverlay
    ) {
        PoseStack.Pose pose = poseStack.last();

        float baseHue = (System.currentTimeMillis() % 4000L) / 4000.0F;
        float saturation = 0.85F;
        float brightness = 1.0F;

        int cBL = Color.HSBtoRGB((baseHue + 0.00F) % 1.0F, saturation, brightness);
        int cBR = Color.HSBtoRGB((baseHue + 0.16F) % 1.0F, saturation, brightness);
        int cTR = Color.HSBtoRGB((baseHue + 0.32F) % 1.0F, saturation, brightness);
        int cTL = Color.HSBtoRGB((baseHue + 0.16F) % 1.0F, saturation, brightness);

        VertexConsumer base = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(PARCHMENT_TEXTURE));

        // 表面
        addVertex(pose, base, 0.0F, 0.0F, 0.5F, 0.0F, 1.0F, cBL, 1.0F);
        addVertex(pose, base, 1.0F, 0.0F, 0.5F, 1.0F, 1.0F, cBR, 1.0F);
        addVertex(pose, base, 1.0F, 1.0F, 0.5F, 1.0F, 0.0F, cTR, 1.0F);
        addVertex(pose, base, 0.0F, 1.0F, 0.5F, 0.0F, 0.0F, cTL, 1.0F);

        // 裏面
        addVertex(pose, base, 0.0F, 1.0F, 0.5F, 0.0F, 0.0F, cTL, -1.0F);
        addVertex(pose, base, 1.0F, 1.0F, 0.5F, 1.0F, 0.0F, cTR, -1.0F);
        addVertex(pose, base, 1.0F, 0.0F, 0.5F, 1.0F, 1.0F, cBR, -1.0F);
        addVertex(pose, base, 0.0F, 0.0F, 0.5F, 0.0F, 1.0F, cBL, -1.0F);
    }

    private static void addVertex(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float x, float y, float z,
            float u, float v,
            int rgb,
            float normalZ
    ) {
        vc.addVertex(pose, x, y, z)
                .setColor((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, 255)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0.0F, 0.0F, normalZ);
    }
}