package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.network.MagicBurningSync;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import org.joml.Matrix4f;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public final class MagicBurningClientEvents {

    private static final ResourceLocation FIRE_0 = ResourceLocation.fromNamespaceAndPath(
            BenthosBathos.MODID, "block/dynamic_magic_fire_0"
    );
    private static final ResourceLocation FIRE_1 = ResourceLocation.fromNamespaceAndPath(
            BenthosBathos.MODID, "block/dynamic_magic_fire_1"
    );

    private MagicBurningClientEvents() {
    }

    /**
     * 三人称・他エンティティ：魔性燃焼中のエンティティをバニラと同じ形でピンク色の炎で包む
     */
    @SubscribeEvent
    public static void onRenderLivingPost(RenderLivingEvent.Post<?, ?> event) {
        LivingEntity entity = event.getEntity();
        if (entity.isInvisible()) {
            return;
        }
        if (!entity.hasEffect(ModEffects.MAGIC_BURNING) && !MagicBurningSync.isClientBurning(entity.getId())) {
            return;
        }

        renderMagicFlame(
                event.getPoseStack(),
                event.getMultiBufferSource(),
                entity
        );
    }

    /**
     * 一人称視点：バニラの ScreenEffectRenderer#renderFire に合わせたピンク色の炎オーバーレイ
     */
    @SubscribeEvent
    public static void onRenderGuiPost(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.options.hideGui || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        if (player.isSpectator()) {
            return;
        }
        if (!player.hasEffect(ModEffects.MAGIC_BURNING) && !MagicBurningSync.isClientBurning(player.getId())) {
            return;
        }

        TextureAtlasSprite sprite = mc.getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(FIRE_1);
        int width = event.getGuiGraphics().guiWidth();
        int height = event.getGuiGraphics().guiHeight();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, sprite.atlasLocation());

        float u0 = sprite.getU0();
        float u1 = sprite.getU1();
        float v0 = sprite.getV0();
        float v1 = sprite.getV1();
        float uCenter = (u0 + u1) / 2.0F;
        float vCenter = (v0 + v1) / 2.0F;
        float shrink = sprite.uvShrinkRatio();
        float minU = net.minecraft.util.Mth.lerp(shrink, u0, uCenter);
        float maxU = net.minecraft.util.Mth.lerp(shrink, u1, uCenter);
        float minV = net.minecraft.util.Mth.lerp(shrink, v0, vCenter);
        float maxV = net.minecraft.util.Mth.lerp(shrink, v1, vCenter);

        float alpha = 0.9F;
        float size = Math.max(width, height) * 0.62F;
        PoseStack poseStack = event.getGuiGraphics().pose();

        for (int i = 0; i < 2; i++) {
            poseStack.pushPose();
            float side = (float) (i * 2 - 1);
            // バニラと同じく左右2枚を少し傾けて配置
            poseStack.translate(width * 0.5F + side * width * 0.24F, height * 0.85F, 0.0F);
            poseStack.mulPose(Axis.ZP.rotationDegrees(side * 2.5F));

            Matrix4f mat = poseStack.last().pose();
            float half = size * 0.5F;
            BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            builder.addVertex(mat, -half, half, 0.0F).setUv(maxU, maxV).setColor(1.0F, 1.0F, 1.0F, alpha);
            builder.addVertex(mat, half, half, 0.0F).setUv(minU, maxV).setColor(1.0F, 1.0F, 1.0F, alpha);
            builder.addVertex(mat, half, -half, 0.0F).setUv(minU, minV).setColor(1.0F, 1.0F, 1.0F, alpha);
            builder.addVertex(mat, -half, -half, 0.0F).setUv(maxU, minV).setColor(1.0F, 1.0F, 1.0F, alpha);
            BufferUploader.drawWithShader(builder.buildOrThrow());

            poseStack.popPose();
        }

        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    /**
     * バニラの EntityRenderDispatcher#renderFlame と同じ配置ロジックで描画
     */
    private static void renderMagicFlame(
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            LivingEntity entity
    ) {
        Minecraft mc = Minecraft.getInstance();
        TextureAtlasSprite sprite0 = mc.getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(FIRE_0);
        TextureAtlasSprite sprite1 = mc.getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(FIRE_1);

        poseStack.pushPose();
        float scale = entity.getBbWidth() * 1.4F;
        poseStack.scale(scale, scale, scale);

        float xOffset = 0.5F;
        float remainingHeight = entity.getBbHeight() / scale;
        float yOffset = 0.0F;

        // バニラ同様にカメラの水平回転に合わせる
        poseStack.mulPose(Axis.YP.rotationDegrees(-mc.gameRenderer.getMainCamera().getYRot()));
        poseStack.translate(0.0F, 0.0F, -0.3F + (float) ((int) remainingHeight) * 0.02F);

        float zOffset = 0.0F;
        int layer = 0;
        VertexConsumer consumer = bufferSource.getBuffer(Sheets.cutoutBlockSheet());
        PoseStack.Pose pose = poseStack.last();

        while (remainingHeight > 0.0F) {
            TextureAtlasSprite sprite = (layer % 2 == 0) ? sprite0 : sprite1;
            float u0 = sprite.getU0();
            float v0 = sprite.getV0();
            float u1 = sprite.getU1();
            float v1 = sprite.getV1();
            if (layer / 2 % 2 == 0) {
                float tmp = u1;
                u1 = u0;
                u0 = tmp;
            }

            addFlameVertex(pose, consumer, xOffset, 0.0F - yOffset, zOffset, u1, v1);
            addFlameVertex(pose, consumer, -xOffset, 0.0F - yOffset, zOffset, u0, v1);
            addFlameVertex(pose, consumer, -xOffset, 1.4F - yOffset, zOffset, u0, v0);
            addFlameVertex(pose, consumer, xOffset, 1.4F - yOffset, zOffset, u1, v0);

            remainingHeight -= 0.45F;
            yOffset -= 0.45F;
            xOffset *= 0.9F;
            zOffset += 0.03F;
            layer++;
        }

        poseStack.popPose();
    }

    private static void addFlameVertex(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            float x, float y, float z,
            float u, float v
    ) {
        consumer.addVertex(pose, x, y, z)
                .setColor(-1)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(240)
                .setNormal(pose, 0.0F, 1.0F, 0.0F);
    }
}