package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.AbyssalFallAnchorEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Vector3f;

import java.util.List;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class AbyssalFallClientHandler {

    private static final DustParticleOptions FALL_STREAK_PURPLE =
            new DustParticleOptions(new Vector3f(0.62F, 0.16F, 0.98F), 1.25F);
    private static final DustParticleOptions FALL_STREAK_BLACK =
            new DustParticleOptions(new Vector3f(0.03F, 0.01F, 0.06F), 1.55F);

    public static AbyssalFallAnchorEntity getActiveTracker() {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) return null;

        List<AbyssalFallAnchorEntity> anchors = mc.level.getEntitiesOfClass(
                AbyssalFallAnchorEntity.class,
                player.getBoundingBox().inflate(16.0),
                a -> a.getTrackedPlayerId() == player.getId()
        );
        return anchors.isEmpty() ? null : anchors.get(0);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.getMainRenderTarget().isStencilEnabled()) {
            mc.getMainRenderTarget().enableStencil();
        }
        if (getActiveTracker() == null) return;

        RandomSource random = mc.level.random;
        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();

        for (int i = 0; i < 12; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = 1.2 + random.nextDouble() * 2.2;
            double sx = px + Math.cos(angle) * radius;
            double sz = pz + Math.sin(angle) * radius;
            double sy = py - 8.0 + random.nextDouble() * 14.0;

            mc.level.addParticle(
                    (i % 2 == 0) ? FALL_STREAK_PURPLE : FALL_STREAK_BLACK,
                    true, sx, sy, sz, 0.0, 0.45, 0.0
            );
        }
    }

    @SubscribeEvent
    public static void onFogColors(ViewportEvent.ComputeFogColor event) {
        if (getActiveTracker() == null) return;
        event.setRed(0.055F);
        event.setGreen(0.012F);
        event.setBlue(0.115F);
    }

    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (getActiveTracker() == null) return;
        // 深い位置までブロック壁が見え、44マス先で黒〜深紫へフェードアウトさせる
        event.setNearPlaneDistance(6.0F);
        event.setFarPlaneDistance(44.0F);
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRenderGuiOverlay(RenderGuiLayerEvent.Post event) {
        AbyssalFallAnchorEntity tracker = getActiveTracker();
        if (tracker == null) return;

        int ticks = tracker.getFallTicks();
        if (ticks < AbyssalFallAnchorEntity.VORTEX_START_TICK) return;

        Minecraft mc = Minecraft.getInstance();
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        float duration = (float) (AbyssalFallAnchorEntity.TOTAL_FALL_TICKS - AbyssalFallAnchorEntity.VORTEX_START_TICK);
        float progress = Mth.clamp((ticks + partialTick - AbyssalFallAnchorEntity.VORTEX_START_TICK) / duration, 0.0F, 1.0F);
        float eased = progress * progress;

        GuiGraphics graphics = event.getGuiGraphics();
        RenderSystem.enableBlend();

        float violetFlash = Mth.sin(progress * Mth.PI) * 0.72F;
        int violetAlpha = Mth.clamp((int) (violetFlash * 255.0F), 0, 255);
        if (violetAlpha > 0) {
            int violetColor = (violetAlpha << 24) | 0x4A1288;
            graphics.fill(0, 0, width, height, violetColor);
        }

        int blackAlpha = Mth.clamp((int) (eased * 255.0F), 0, 255);
        int blackColor = (blackAlpha << 24) | 0x030108;
        graphics.fill(0, 0, width, height, blackColor);

        RenderSystem.disableBlend();
    }
}