package net.hectare100.benthosbathos.client;

import net.hectare100.benthosbathos.registry.ModItems;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

@EventBusSubscriber(modid = "benthosbathos", value = Dist.CLIENT)
public class ModItemColors {

    @SubscribeEvent
    public static void registerItemColors(RegisterColorHandlersEvent.Item event) {
        event.register((stack, tintIndex) -> {
            if (tintIndex != 1) {
                return 0xFFFFFFFF;
            }

            double time = System.currentTimeMillis() / 4000.0 * Math.PI * 2.0;
            float wave = (float) ((Math.sin(time) + 1.0) * 0.5);
            float brightness = Mth.lerp(wave, 0.30f, 1.0f);

            int channel = (int) (brightness * 255.0f);
            return FastColor.ARGB32.color(255, channel, channel, channel);

        }, ModItems.BENTHOS_UPGRADE_ORB.get());
    }
}