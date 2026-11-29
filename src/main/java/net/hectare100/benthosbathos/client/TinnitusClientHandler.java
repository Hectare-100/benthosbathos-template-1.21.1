package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class TinnitusClientHandler {
    private static int remainingTicks = 0;
    private static int maxTicks = 1;
    private static float peakIntensity = 1.0F;

    public static void trigger(int durationTicks, float intensity) {
        int clampedTicks = Math.max(20, durationTicks);
        float clampedIntensity = Mth.clamp(intensity, 0.25F, 1.0F);

        if (clampedTicks > remainingTicks) {
            maxTicks = clampedTicks;
            remainingTicks = clampedTicks;
        }
        peakIntensity = Math.max(peakIntensity, clampedIntensity);

        playTinnitusBurst(1.0F * peakIntensity);
    }

    private static void playTinnitusBurst(float strength) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }

        float vol = Mth.clamp(strength, 0.05F, 1.0F);
        // 高周波の「キーン」という耳鳴りを多重高ピッチ音で再現
        mc.level.playLocalSound(
                player.getX(), player.getY(), player.getZ(),
                SoundEvents.BEACON_AMBIENT, SoundSource.MASTER,
                vol * 1.15F, 2.0F, false
        );
        mc.level.playLocalSound(
                player.getX(), player.getY(), player.getZ(),
                SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.MASTER,
                vol * 0.95F, 1.95F, false
        );
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        remainingTicks = 0;
        maxTicks = 1;
        peakIntensity = 1.0F;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (remainingTicks <= 0) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.player == null || mc.level == null) {
            return;
        }

        // 耳鳴りの持続残響を15 tickごとに減衰させながら鳴らし直す
        if (remainingTicks % 15 == 0) {
            float ratio = (float) remainingTicks / (float) Math.max(1, maxTicks);
            float fadeVol = (float) Math.pow(ratio, 1.35) * peakIntensity * 0.75F;
            if (fadeVol > 0.04F) {
                playTinnitusBurst(fadeVol);
            }
        }

        remainingTicks--;
        if (remainingTicks <= 0) {
            peakIntensity = 1.0F;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderWhiteoutOverlay(RenderGuiLayerEvent.Post event) {
        if (!event.getName().equals(VanillaGuiLayers.CAMERA_OVERLAYS)) {
            return;
        }
        if (remainingTicks <= 0) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }

        float partialTick = mc.getTimer().getGameTimeDeltaPartialTick(true);
        float smoothRemaining = Math.max(0.0F, remainingTicks - partialTick);
        float ratio = Mth.clamp(smoothRemaining / (float) Math.max(1, maxTicks), 0.0F, 1.0F);

        // 直後は真っ白に白飛びし、後半に向かって視界が徐々に晴れていくカーブ
        float whiteoutCurve = (float) Math.pow(ratio, 1.45);
        float alpha = Mth.clamp(whiteoutCurve * 0.90F * peakIntensity, 0.0F, 0.92F);
        if (alpha <= 0.01F) {
            return;
        }

        int a = (int) (alpha * 255.0F) & 0xFF;
        // わずかに青みを帯びた純白オーバーレイ（#F5FAFF）
        int argb = (a << 24) | 0x00F5FAFF;

        GuiGraphics guiGraphics = event.getGuiGraphics();
        int width = guiGraphics.guiWidth();
        int height = guiGraphics.guiHeight();

        RenderSystem.enableBlend();
        guiGraphics.fill(0, 0, width, height, argb);
        RenderSystem.disableBlend();
    }
}