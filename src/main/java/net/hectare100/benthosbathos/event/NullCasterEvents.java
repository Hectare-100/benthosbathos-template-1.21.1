package net.hectare100.benthosbathos.event;

import io.redspace.ironsspellbooks.api.events.ModifySpellLevelEvent;
import io.redspace.ironsspellbooks.api.events.SpellPreCastEvent;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.item.NullCasterItem;
import net.hectare100.benthosbathos.registry.ModDataComponents.NullCasterData;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class NullCasterEvents {

    private static final String SEAL_FX_TICK_KEY = "bb_null_seal_fx_tick";

    private static ItemStack getHeldNullCaster(Player player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof NullCasterItem) return main;
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof NullCasterItem) return off;
        return ItemStack.EMPTY;
    }

    /**
     * 魔力還元モード発動中にホットバーまたはオフハンドに所持している場合、
     * ヒット回数 × 0.5（切り捨て）分の魔法レベルを上乗せする
     */
    @SubscribeEvent
    public static void onModifySpellLevel(ModifySpellLevelEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        int maxBonusLevel = 0;

        // ホットバー（0〜8）をチェック
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.getItem() instanceof NullCasterItem) {
                NullCasterData data = NullCasterItem.getData(stack);
                if (data.mode() == NullCasterItem.MODE_BUFF && !data.paused() && data.buffTicksRemaining() > 0) {
                    maxBonusLevel = Math.max(maxBonusLevel, NullCasterItem.calculateBonusSpellLevel(data.hitCount()));
                }
            }
        }

        // オフハンドをチェック
        ItemStack offHand = player.getOffhandItem();
        if (offHand.getItem() instanceof NullCasterItem) {
            NullCasterData data = NullCasterItem.getData(offHand);
            if (data.mode() == NullCasterItem.MODE_BUFF && !data.paused() && data.buffTicksRemaining() > 0) {
                maxBonusLevel = Math.max(maxBonusLevel, NullCasterItem.calculateBonusSpellLevel(data.hitCount()));
            }
        }

        if (maxBonusLevel > 0) {
            event.addLevels(maxBonusLevel);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        Player player = event.getEntity();
        ItemStack casterStack = getHeldNullCaster(player);
        if (casterStack.isEmpty()) return;

        NullCasterData data = NullCasterItem.getData(casterStack);
        if (player.isShiftKeyDown() || data.mode() == NullCasterItem.MODE_GREATSWORD) {
            if (!(event.getItemStack().getItem() instanceof NullCasterItem)) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseItemStart(LivingEntityUseItemEvent.Start event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ItemStack casterStack = getHeldNullCaster(player);
        if (casterStack.isEmpty()) return;

        NullCasterData data = NullCasterItem.getData(casterStack);
        if (player.isShiftKeyDown() || data.mode() == NullCasterItem.MODE_GREATSWORD) {
            if (!(event.getItem().getItem() instanceof NullCasterItem)) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onSpellPreCast(SpellPreCastEvent event) {
        Player player = event.getEntity();
        if (player == null) return;

        ItemStack casterStack = getHeldNullCaster(player);
        if (!casterStack.isEmpty()) {
            NullCasterData data = NullCasterItem.getData(casterStack);
            if (player.isShiftKeyDown() || data.mode() == NullCasterItem.MODE_GREATSWORD) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttackEntity(AttackEntityEvent event) {
        Player player = event.getEntity();
        ItemStack mainHand = player.getMainHandItem();
        if (!(mainHand.getItem() instanceof NullCasterItem)) return;

        NullCasterData data = NullCasterItem.getData(mainHand);
        if (data.mode() != NullCasterItem.MODE_GREATSWORD) {
            event.setCanceled(true);

            if (player.level() instanceof ServerLevel serverLevel) {
                long now = serverLevel.getGameTime();
                long lastFx = player.getPersistentData().getLong(SEAL_FX_TICK_KEY);
                if (now - lastFx >= 4L) {
                    player.getPersistentData().putLong(SEAL_FX_TICK_KEY, now);
                    playCurseSealEffects(serverLevel, event.getTarget());
                }
            }
        }
    }

    private static void playCurseSealEffects(ServerLevel level, Entity target) {
        double x = target.getX();
        double y = target.getY() + target.getBbHeight() * 0.5;
        double z = target.getZ();
        double r = Math.max(0.35, target.getBbWidth() * 0.45);

        level.playSound(null, x, y, z,
                SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), SoundSource.PLAYERS, 0.95f, 0.52f);
        level.playSound(null, x, y, z,
                SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.85f, 0.50f);

        level.sendParticles(ParticleTypes.WITCH, x, y, z, 14, r, target.getBbHeight() * 0.35, r, 0.04);
        level.sendParticles(ParticleTypes.ENCHANT, x, y + 0.25, z, 18, r * 1.1, target.getBbHeight() * 0.4, r * 1.1, 0.35);
        level.sendParticles(ParticleTypes.SQUID_INK, x, y, z, 6, r * 0.7, target.getBbHeight() * 0.25, r * 0.7, 0.02);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.getSource().getEntity() instanceof Player player) {
            ItemStack mainHand = player.getMainHandItem();
            if (mainHand.getItem() instanceof NullCasterItem) {
                NullCasterData data = NullCasterItem.getData(mainHand);

                if (data.mode() != NullCasterItem.MODE_GREATSWORD) {
                    if (event.getSource().isDirect()) {
                        event.setAmount(0.0f);
                        event.setCanceled(true);
                    }
                } else {
                    if (event.getSource().isDirect()) {
                        // 最終的な攻撃力（基礎成長攻撃力 + ボーナスアタック）を適用
                        event.setAmount((float) NullCasterItem.calculateFinalAttackDamage(data));
                    }
                }
            }
        }
    }

    @SubscribeEvent
    public static void onItemToss(ItemTossEvent event) {
        ItemStack stack = event.getEntity().getItem();
        if (stack.getItem() instanceof NullCasterItem) {
            NullCasterData data = NullCasterItem.getData(stack);
            if (data.mode() == NullCasterItem.MODE_BUFF && !data.paused()) {
                NullCasterItem.setData(stack, new NullCasterData(
                        data.mode(), data.consumedMana(), data.hitPoints(), data.maxHitPoints(),
                        data.buffTicksRemaining(), data.buffMaxTicks(), true,
                        data.animStartGameTime(), data.animReverse(),
                        data.currentAttackDamage(), data.swordActiveTicks(), data.bonusAttack(),
                        data.hitCount()
                ));
            }
            NullCasterItem.clearBuffModifiers(event.getPlayer());
        }
    }

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof Player player) {
            NullCasterItem.clearBuffModifiers(player);
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                ItemStack stack = player.getInventory().getItem(i);
                if (stack.getItem() instanceof NullCasterItem) {
                    NullCasterData data = NullCasterItem.getData(stack);
                    if (data.mode() == NullCasterItem.MODE_BUFF && !data.paused()) {
                        NullCasterItem.setData(stack, new NullCasterData(
                                data.mode(), data.consumedMana(), data.hitPoints(), data.maxHitPoints(),
                                data.buffTicksRemaining(), data.buffMaxTicks(), true,
                                data.animStartGameTime(), data.animReverse(),
                                data.currentAttackDamage(), data.swordActiveTicks(), data.bonusAttack(),
                                data.hitCount()
                        ));
                    }
                }
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        NullCasterItem.clearBuffModifiers(event.getEntity());
    }
}