package net.hectare100.benthosbathos.client.starfall;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class StarfallClientTransitionHandler {
    private static boolean pendingSeamlessTransition = false;
    private static long transitionExpireTick = 0;

    public static void markSeamlessTransition() {
        pendingSeamlessTransition = true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            transitionExpireTick = mc.level.getGameTime() + 40;
        }
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!pendingSeamlessTransition) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.getGameTime() > transitionExpireTick) {
            pendingSeamlessTransition = false;
            return;
        }

        if (event.getNewScreen() instanceof ReceivingLevelScreen) {
            event.setCanceled(true);
            pendingSeamlessTransition = false;
        }
    }
}