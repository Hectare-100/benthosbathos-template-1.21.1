package net.hectare100.benthosbathos.network;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.client.starfall.StarfallClientTransitionHandler;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class ModNetworking {
    private static boolean registered = false;

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        if (registered) {
            return;
        }
        registered = true;

        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(
                ToggleTrueTurtleMasterPayload.TYPE,
                ToggleTrueTurtleMasterPayload.STREAM_CODEC,
                ToggleTrueTurtleMasterPayload::handleOnServer
        );
        registrar.playToClient(
                SyncLandAirPayload.TYPE,
                SyncLandAirPayload.STREAM_CODEC,
                SyncLandAirPayload::handleOnClient
        );
        registrar.playToClient(
                TriggerTinnitusPayload.TYPE,
                TriggerTinnitusPayload.STREAM_CODEC,
                TriggerTinnitusPayload::handleOnClient
        );
        registrar.playToServer(
                MeteorRainSwingPacket.TYPE,
                MeteorRainSwingPacket.STREAM_CODEC,
                MeteorRainSwingPacket::handle
        );
        registrar.playToClient(
                SeamlessTransitionPreparePayload.TYPE,
                SeamlessTransitionPreparePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(StarfallClientTransitionHandler::markSeamlessTransition)
        );
    }
}