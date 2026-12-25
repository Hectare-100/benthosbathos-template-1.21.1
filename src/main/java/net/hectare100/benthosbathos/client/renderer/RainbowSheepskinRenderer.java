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

public class RainbowSheepskinRenderer extends BlockEntityWithoutLevelRenderer {

    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
            BenthosBathos.MODID, "textures/item/rainbow_sheepskin.png"
    );

    public RainbowSheepskinRenderer() {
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
        poseStack.pushPose();

        // 4秒周期で斜めに流れる時間ベースの色相（数値を大きくするとゆっくり変化）
        float baseHue = (System.currentTimeMillis() % 4000L) / 4000.0F;

        // 淡い虹色（彩度 0.42F、明度 1.0F）。もっと淡くしたい場合は 0.30F〜0.35F に下げる
        float saturation = 0.85F;
        float brightness = 1.0F;

        // 4隅の色相を少しずつずらして、斜めに推移するグラデーションを作る
        int cBL = Color.HSBtoRGB((baseHue + 0.00F) % 1.0F, saturation, brightness); // 左下
        int cBR = Color.HSBtoRGB((baseHue + 0.16F) % 1.0F, saturation, brightness); // 右下
        int cTR = Color.HSBtoRGB((baseHue + 0.32F) % 1.0F, saturation, brightness); // 右上
        int cTL = Color.HSBtoRGB((baseHue + 0.16F) % 1.0F, saturation, brightness); // 左上

        PoseStack.Pose pose = poseStack.last();

        // 1層目：発光ベースの描画（フルブライト）
        VertexConsumer base = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(TEXTURE));
        drawDoubleSidedQuad(pose, base, 0.5F, cBL, cBR, cTR, cTL, 255);

        // 2層目：少し手前と奥に淡い光の膜を重ねて「光っている感」を強調
        VertexConsumer glow = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(TEXTURE));
        float pulse = 0.35F + 0.15F * (float) Math.sin((System.currentTimeMillis() % 2000L) / 2000.0 * Math.PI * 2.0);
        int glowAlpha = Math.round(pulse * 255.0F);
        drawDoubleSidedQuad(pose, glow, 0.52F, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF, glowAlpha);

        poseStack.popPose();
    }

    private static void drawDoubleSidedQuad(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float z,
            int cBL, int cBR, int cTR, int cTL,
            int alpha
    ) {
        // 表面
        addVertex(pose, vc, 0.0F, 0.0F, z, 0.0F, 1.0F, cBL, alpha, 1.0F);
        addVertex(pose, vc, 1.0F, 0.0F, z, 1.0F, 1.0F, cBR, alpha, 1.0F);
        addVertex(pose, vc, 1.0F, 1.0F, z, 1.0F, 0.0F, cTR, alpha, 1.0F);
        addVertex(pose, vc, 0.0F, 1.0F, z, 0.0F, 0.0F, cTL, alpha, 1.0F);

        // 裏面
        float backZ = 1.0F - z;
        addVertex(pose, vc, 0.0F, 1.0F, backZ, 0.0F, 0.0F, cTL, alpha, -1.0F);
        addVertex(pose, vc, 1.0F, 1.0F, backZ, 1.0F, 0.0F, cTR, alpha, -1.0F);
        addVertex(pose, vc, 1.0F, 0.0F, backZ, 1.0F, 1.0F, cBR, alpha, -1.0F);
        addVertex(pose, vc, 0.0F, 0.0F, backZ, 0.0F, 1.0F, cBL, alpha, -1.0F);
    }

    private static void addVertex(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float x, float y, float z,
            float u, float v,
            int rgb,
            int alpha,
            float normalZ
    ) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        vc.addVertex(pose, x, y, z)
                .setColor(r, g, b, alpha)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0.0F, 0.0F, normalZ);
    }
}