package net.hectare100.benthosbathos.event;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.effect.TrueTurtleMasterEffect;
import net.hectare100.benthosbathos.network.SyncLandAirPayload;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class AbyssalBlessingEvents {
    public static final int MAX_LAND_AIR = 900; // 水中（300）の3倍 = 45秒
    public static final String NBT_LAND_AIR = "benthos_abyssal_land_air";
    private static final String NBT_DROWN_TICKS = "benthos_abyssal_drown_ticks";
    private static final String NBT_LAST_SYNCED_AIR = "benthos_abyssal_last_synced_air";

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        boolean hasBlessing = player.hasEffect(ModEffects.ABYSSAL_BLESSING);
        boolean inWater = player.isInWater() || player.isInWaterOrBubble();

        // 1. 強化版イルカの好意：水中泳速の大幅ブースト（水平移動 ＆ 水泳時の上下移動）
        if (hasBlessing && inWater && !player.getAbilities().flying && !player.isFallFlying()) {
            Vec3 vel = player.getDeltaMovement();
            double horizSpeedSqr = vel.x * vel.x + vel.z * vel.z;
            if (horizSpeedSqr > 1.0E-5) {
                double boost = player.isSprinting() ? 1.24 : 1.18;
                double nextX = vel.x * boost;
                double nextZ = vel.z * boost;
                double maxHorizSpeed = player.isSprinting() ? 0.85 : 0.55;
                double nextHorizSpeed = Math.sqrt(nextX * nextX + nextZ * nextZ);
                if (nextHorizSpeed > maxHorizSpeed) {
                    double scale = maxHorizSpeed / nextHorizSpeed;
                    nextX *= scale;
                    nextZ *= scale;
                }

                double nextY = vel.y;
                if (player.isSwimming() && Math.abs(nextY) > 1.0E-4) {
                    nextY = Mth.clamp(nextY * 1.12, -0.65, 0.65);
                }

                player.setDeltaMovement(nextX, nextY, nextZ);
            }
        }

        if (player.level().isClientSide) {
            return;
        }

        // --- 以下、サーバー側ロジック ---
        CompoundTag data = player.getPersistentData();

        // 旧仕様の飛行フラグが残っていた場合のクリーンアップ
        if (data.getBoolean("benthos_abyssal_swim_flight")) {
            data.remove("benthos_abyssal_swim_flight");
            if (!player.isCreative() && !player.isSpectator()) {
                player.getAbilities().flying = false;
                player.getAbilities().mayfly = false;
                player.onUpdateAbilities();
            }
        }

        // 真のタートルマスターの構え解除監視（エフェクト切れ or スニーク解除で非アクティブ化）
        if (!player.hasEffect(ModEffects.TRUE_TURTLE_MASTER) || !player.isShiftKeyDown()) {
            if (TrueTurtleMasterEffect.isStanceActive(player) || data.getBoolean("benthos_ttm_stance_active")) {
                TrueTurtleMasterEffect.setStanceActive(player, false);
            }
        }

        // 祝福が切れたときのクリーンアップ
        if (!hasBlessing) {
            if (data.contains(NBT_LAND_AIR)) {
                data.remove(NBT_LAND_AIR);
                data.remove(NBT_DROWN_TICKS);
                data.remove(NBT_LAST_SYNCED_AIR);
                if (player instanceof ServerPlayer serverPlayer) {
                    PacketDistributor.sendToPlayer(serverPlayer, new SyncLandAirPayload(MAX_LAND_AIR, false));
                }
            }
            return;
        }

        // 2. バニラの空気ゲージ処理を完全に停止（常に満タン固定で干渉を防止）
        if (player.getAirSupply() != player.getMaxAirSupply()) {
            player.setAirSupply(player.getMaxAirSupply());
        }

        // 3. 独自定義の「陸上空気ゲージ（最大 900 tick = 45秒）」管理
        int currentAir = data.contains(NBT_LAND_AIR) ? data.getInt(NBT_LAND_AIR) : MAX_LAND_AIR;
        int drownTicks = data.getInt(NBT_DROWN_TICKS);

        boolean touchingWater = inWater
                || player.level().getBlockState(player.blockPosition()).is(Blocks.WATER_CAULDRON);

        if (touchingWater || player.isCreative() || player.isSpectator()) {
            // 水に触れると急速回復（約3秒で満タン）
            currentAir = Math.min(MAX_LAND_AIR, currentAir + 15);
            drownTicks = 0;
        } else {
            // 陸上では1tickごとに消費
            if (currentAir > 0) {
                currentAir--;
                drownTicks = 0;
            } else {
                drownTicks++;
                if (drownTicks >= 20) {
                    drownTicks = 0;
                    player.hurt(player.damageSources().drown(), 2.0F);
                }
            }
        }

        data.putInt(NBT_LAND_AIR, currentAir);
        data.putInt(NBT_DROWN_TICKS, drownTicks);

        // クライアントへ独自陸上空気ゲージを同期
        int lastSynced = data.contains(NBT_LAST_SYNCED_AIR) ? data.getInt(NBT_LAST_SYNCED_AIR) : -1;
        if (player instanceof ServerPlayer serverPlayer && (currentAir != lastSynced || player.tickCount % 20 == 0)) {
            data.putInt(NBT_LAST_SYNCED_AIR, currentAir);
            PacketDistributor.sendToPlayer(serverPlayer, new SyncLandAirPayload(currentAir, true));
        }
    }

    // 強化版コンジットパワー：水中採掘速度 +50% ＆ 浮遊ペナルティ（1/5）完全相殺
    @SubscribeEvent
    public static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        Player player = event.getEntity();
        if (player.hasEffect(ModEffects.ABYSSAL_BLESSING) && player.isEyeInFluid(FluidTags.WATER)) {
            float multiplier = 1.50f;
            if (!player.onGround()) {
                multiplier *= 5.0f;
            }
            event.setNewSpeed(event.getNewSpeed() * multiplier);
        }
    }
}