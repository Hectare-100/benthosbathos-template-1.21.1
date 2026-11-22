package net.hectare100.benthosbathos;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

// This class will not load on dedicated servers. Accessing client side code from here is safe.
@Mod(value = BenthosBathos.MODID, dist = Dist.CLIENT)
// You can use EventBusSubscriber to automatically register all static methods in the class annotated with @SubscribeEvent
@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class BenthosBathosClient {
    public BenthosBathosClient(ModContainer container) {
        // Allows NeoForge to create a config screen for this mod's configs.
        // The config screen is accessed by going to the Mods screen > clicking on your mod > clicking on config.
        // Do not forget to add translations for your config options to the en_us.json file.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        // Some client setup code
        BenthosBathos.LOGGER.info("HELLO FROM CLIENT SETUP");
        BenthosBathos.LOGGER.info("MINECRAFT NAME >> {}", Minecraft.getInstance().getUser().getName());
    }
    @SubscribeEvent
    public static void registerRenderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(
                net.hectare100.benthosbathos.registry.ModEntities.SMALL_FISH.get(),
                net.hectare100.benthosbathos.client.SmallFishRenderer::new
        );
        event.registerEntityRenderer(
                net.hectare100.benthosbathos.registry.ModEntities.SWORDFISH_DUELIST.get(),
                net.hectare100.benthosbathos.client.SwordfishDuelistRenderer::new
        );
        event.registerEntityRenderer(
                net.hectare100.benthosbathos.registry.ModEntities.PHANTASMAL_JELLYFISH.get(),
                net.hectare100.benthosbathos.client.PhantasmalJellyfishRenderer::new
        );
        event.registerEntityRenderer(
                net.hectare100.benthosbathos.registry.ModEntities.IMPLOSION_BUBBLE.get(),
                net.hectare100.benthosbathos.client.ImplosionBubbleRenderer::new
        );

    }
}


