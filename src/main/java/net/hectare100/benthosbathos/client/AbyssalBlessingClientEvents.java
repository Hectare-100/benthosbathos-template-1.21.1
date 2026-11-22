package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.effect.TrueTurtleMasterEffect;
import net.hectare100.benthosbathos.event.AbyssalBlessingEvents;
import net.hectare100.benthosbathos.network.ToggleTrueTurtleMasterPayload;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FogType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class AbyssalBlessingClientEvents {
    private static final ResourceLocation AIR_SPRITE =
            ResourceLocation.withDefaultNamespace("hud/air");
    private static final ResourceLocation AIR_BURSTING_SPRITE =
            ResourceLocation.withDefaultNamespace("hud/air_bursting");

    // 同時押し判定許容幅（5 tick = 0.25秒）
    private static final int SIMULTANEOUS_WINDOW_TICKS = 5;

    // サーバーから同期された独自陸上空気ゲージ状態
    private static int clientLandAir = AbyssalBlessingEvents.MAX_LAND_AIR;
    private static boolean clientHasBlessing = false;

    private static boolean wasShiftDown = false;
    private static boolean wasJumpDown = false;
    private static long lastShiftPressTick = -100L;
    private static long lastJumpPressTick = -100L;

    public static void updateClientLandAir(int landAir, boolean hasBlessing) {
        clientLandAir = Mth.clamp(landAir, 0, AbyssalBlessingEvents.MAX_LAND_AIR);
        clientHasBlessing = hasBlessing;
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clientLandAir = AbyssalBlessingEvents.MAX_LAND_AIR;
        clientHasBlessing = false;
        wasShiftDown = false;
        wasJumpDown = false;
    }

    // 1. スニーク＋ジャンプ同時押し検出 ＆ スニーク維持監視
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            wasShiftDown = false;
            wasJumpDown = false;
            return;
        }

        boolean shiftDown = mc.options.keyShift.isDown();
        boolean jumpDown = mc.options.keyJump.isDown();

        if (player.hasEffect(ModEffects.TRUE_TURTLE_MASTER)) {
            long gameTime = mc.level.getGameTime();
            boolean shiftJustPressed = shiftDown && !wasShiftDown;
            boolean jumpJustPressed = jumpDown && !wasJumpDown;

            if (shiftJustPressed) {
                lastShiftPressTick = gameTime;
            }
            if (jumpJustPressed) {
                lastJumpPressTick = gameTime;
            }

            // 短い間の同時押し成立 ＆ スニークが押されている間「真のタートルマスター」の構えを発動
            if ((shiftJustPressed || jumpJustPressed)
                    && shiftDown
                    && Math.abs(lastShiftPressTick - lastJumpPressTick) <= SIMULTANEOUS_WINDOW_TICKS) {
                lastShiftPressTick = -100L;
                lastJumpPressTick = -100L;
                if (!TrueTurtleMasterEffect.isStanceActive(player)) {
                    PacketDistributor.sendToServer(new ToggleTrueTurtleMasterPayload(true));
                }
            }

            // スニークを離したら解除パケットを送信
            if (!shiftDown && wasShiftDown) {
                PacketDistributor.sendToServer(new ToggleTrueTurtleMasterPayload(false));
            }
        } else {
            lastShiftPressTick = -100L;
            lastJumpPressTick = -100L;
        }

        wasShiftDown = shiftDown;
        wasJumpDown = jumpDown;
    }

    // 2. コンジットパワー相当の水中視界クリア（水の霧の完全無力化）
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.hasEffect(ModEffects.ABYSSAL_BLESSING)) {
            return;
        }

        if (event.getCamera().getFluidInCamera() == FogType.WATER) {
            float renderDist = mc.options.getEffectiveRenderDistance() * 16.0F;
            event.setNearPlaneDistance(-8.0F);
            event.setFarPlaneDistance(renderDist);
            event.setCanceled(true);
        }
    }

    // 3. 効果中はバニラの水中空気ゲージを完全に無効化（非表示）にする
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onCancelVanillaAirGui(RenderGuiLayerEvent.Pre event) {
        if (!event.getName().equals(VanillaGuiLayers.AIR_LEVEL)) {
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && (player.hasEffect(ModEffects.ABYSSAL_BLESSING) || clientHasBlessing)) {
            event.setCanceled(true);
        }
    }

    // 4. 独自定義した「陸上空気ゲージ（3倍容量：最大900）」を満腹度バーの上に描画
    @SubscribeEvent
    public static void onRenderCustomLandAirGui(RenderGuiLayerEvent.Post event) {
        if (!event.getName().equals(VanillaGuiLayers.FOOD_LEVEL)) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui) {
            return;
        }

        if (!player.hasEffect(ModEffects.ABYSSAL_BLESSING) && !clientHasBlessing) {
            return;
        }

        if (player.isCreative() || player.isSpectator()) {
            return;
        }

        int air = Mth.clamp(clientLandAir, 0, AbyssalBlessingEvents.MAX_LAND_AIR);
        int maxAir = AbyssalBlessingEvents.MAX_LAND_AIR;

        boolean touchingWater = player.isInWater()
                || player.isInWaterOrBubble()
                || player.level().getBlockState(player.blockPosition()).is(Blocks.WATER_CAULDRON);

        // 水に触れていて既に満タンのときは非表示、陸上に出ている間または水中で回復途中の間は表示する
        if (touchingWater && air >= maxAir) {
            return;
        }

        GuiGraphics guiGraphics = event.getGuiGraphics();
        int left = guiGraphics.guiWidth() / 2 + 91;
        int top = guiGraphics.guiHeight() - mc.gui.rightHeight;

        int fullBubbles = Mth.ceil((double) (air - 2) * 10.0 / (double) maxAir);
        int burstingBubbles = Mth.ceil((double) air * 10.0 / (double) maxAir) - fullBubbles;

        // 残量帯（3倍〜2倍：エメラルド / 2倍〜1倍：シアン / 1倍以下：通常白）
        if (air > 600) {
            RenderSystem.setShaderColor(0.42f, 1.0f, 0.86f, 1.0f);
        } else if (air > 300) {
            RenderSystem.setShaderColor(0.62f, 0.92f, 1.0f, 1.0f);
        } else {
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        }

        RenderSystem.enableBlend();
        for (int i = 0; i < fullBubbles + burstingBubbles; i++) {
            int x = left - i * 8 - 9;
            if (i < fullBubbles) {
                guiGraphics.blitSprite(AIR_SPRITE, x, top, 9, 9);
            } else {
                guiGraphics.blitSprite(AIR_BURSTING_SPRITE, x, top, 9, 9);
            }
        }
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);

        mc.gui.rightHeight += 10;
    }
}