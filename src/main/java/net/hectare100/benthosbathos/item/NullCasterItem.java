package net.hectare100.benthosbathos.item;

import io.redspace.ironsspellbooks.api.events.SpellPreCastEvent;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.registry.AttributeRegistry;
import io.redspace.ironsspellbooks.item.CastingItem;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.client.item.NullCasterRenderer;
import net.hectare100.benthosbathos.entity.NullShockwaveEntity;
import net.hectare100.benthosbathos.registry.ModAttributes;
import net.hectare100.benthosbathos.registry.ModDataComponents;
import net.hectare100.benthosbathos.registry.ModDataComponents.NullCasterData;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.SingletonGeoAnimatable;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.*;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class NullCasterItem extends CastingItem implements GeoItem {

    public static final int MODE_STAFF = 0;
    public static final int MODE_GREATSWORD = 1;
    public static final int MODE_BUFF = 2;

    public static final int TRANSFORM_TICKS = 25; // 変形所要時間: 1.25秒 (25.0 tick)

    // アニメーション制御定数 (20.0 tick = 1.00秒)
    public static final double STAFF_IDLE_TICK = 0.20;      // 1. 杖アイドル: 0.01秒で固定
    public static final double TRANSFORM_END_TICK = 25.00;  // 2. 杖→剣移行: 0.00秒〜1.25秒まで正再生
    public static final double SWORD_IDLE_TICK = 26.00;     // 3. 剣アイドル: 1.30秒で固定
    public static final double REVERSE_START_TICK = 25.00;  // 4. 剣→杖移行: 1.25秒〜0.00秒まで逆再生

    public static final double REQUIRED_MAX_MANA = 666.0;
    public static final double INITIAL_BURN_RATIO = 0.34;

    // 攻撃力・消耗計算定数
    public static final double BASE_GREATSWORD_DAMAGE = 1.3;
    public static final double HIT_GROWTH_EXPONENT = 1.3;
    public static final double HIT_GROWTH_COEFFICIENT = 0.66;
    public static final double CARRYOVER_BONUS_RATIO = 0.50;       // 持ち越しhitPのボーナスアタック変換率

    public static final double BASE_DRAIN_PER_TICK = 0.20;         // 基本毎ティック消費量: 0.2
    public static final double DRAIN_INCREASE_PER_10SEC = 0.25;    // 10秒(200tick)ごとの毎ティック消費増加量: +0.25
    public static final double TICKS_PER_10SEC = 200.0;

    // 魔力還元（hitPバフ）倍率定数（全魔法威力5倍・マナ再生3倍）
    public static final double BUFF_POWER_PER_HITP = 0.00175;      // 100 hitP で全魔法威力 +17.5% (15 hitP で +2.625%)
    public static final double BUFF_REGEN_PER_HITP = 0.00150;      // 100 hitP でマナ再生 +15.0%   (15 hitP で +2.250%)
    public static final double SPELL_LEVEL_PER_HIT = 0.50;         // ヒット回数 × 0.5（切り捨て）の魔法レベル上乗せ

    private static final String MANA_POOL_KEY = "bb_null_mana_pool";
    private static final String BUFF_REM_KEY = "bb_null_buff_rem";
    private static final String LAST_MANA_KEY = "bb_null_last_mana";

    public static final ResourceLocation GREATSWORD_NO_REGEN_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "null_caster_greatsword_no_regen");
    public static final ResourceLocation BUFF_MANA_REGEN_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "null_caster_buff_mana_regen");
    public static final ResourceLocation BUFF_SPELL_POWER_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "null_caster_buff_spell_power");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private static final RawAnimation ANIM_TRANSFORM = RawAnimation.begin().thenLoop("Transform_to_Sword");

    private enum VisualAnimPhase {
        IDLE_STAFF,
        TRANSFORMING_TO_SWORD,
        HOLD_SWORD,
        REVERSING_TO_STAFF
    }

    private static class AnimTracker {
        double baseTick = Double.NaN;
    }

    private final Map<Long, AnimTracker> clientTrackers = new ConcurrentHashMap<>();

    public NullCasterItem(Properties properties) {
        super(properties.attributes(createBaseStaffModifiers()));
        SingletonGeoAnimatable.registerSyncedAnimatable(this);
    }

    private static ItemAttributeModifiers createBaseStaffModifiers() {
        return ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE,
                        new AttributeModifier(BASE_ATTACK_DAMAGE_ID, 0.0, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND)
                .add(Attributes.ATTACK_SPEED,
                        new AttributeModifier(BASE_ATTACK_SPEED_ID, -2.4, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND)
                // ベントスバトス魔法威力 +25%
                .add(ModAttributes.BENTHOS_SPELL_POWER,
                        new AttributeModifier(ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "null_caster_benthos_power"),
                                0.25, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
                        EquipmentSlotGroup.MAINHAND)
                // 魔法威力 +25%
                .add(AttributeRegistry.SPELL_POWER,
                        new AttributeModifier(ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "null_caster_spell_power"),
                                0.25, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
                        EquipmentSlotGroup.MAINHAND)
                // 詠唱時間の短縮 +20%
                .add(AttributeRegistry.CAST_TIME_REDUCTION,
                        new AttributeModifier(ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "null_caster_cast_time"),
                                0.20, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
                        EquipmentSlotGroup.MAINHAND)
                // クールダウンの短縮 +25%
                .add(AttributeRegistry.COOLDOWN_REDUCTION,
                        new AttributeModifier(ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "null_caster_cooldown"),
                                0.25, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
                        EquipmentSlotGroup.MAINHAND)
                // マナ回復 +10%
                .add(AttributeRegistry.MANA_REGEN,
                        new AttributeModifier(ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "null_caster_mana_regen"),
                                0.10, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
                        EquipmentSlotGroup.MAINHAND)
                .build();
    }

    public static NullCasterData getData(ItemStack stack) {
        return stack.getOrDefault(ModDataComponents.NULL_CASTER_DATA.get(), NullCasterData.DEFAULT);
    }

    public static void setData(ItemStack stack, NullCasterData data) {
        stack.set(ModDataComponents.NULL_CASTER_DATA.get(), data);
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged;
    }

    // ==================== スニーク時最優先変形オーバーライド ====================

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickItemPriority(PlayerInteractEvent.RightClickItem event) {
        ItemStack stack = event.getItemStack();
        if (!(stack.getItem() instanceof NullCasterItem)) return;

        Player player = event.getEntity();
        Level level = event.getLevel();
        InteractionHand hand = event.getHand();
        NullCasterData data = getData(stack);

        if (player.isShiftKeyDown()) {
            InteractionResultHolder<ItemStack> result = handleTransformUse(level, player, hand, stack);
            event.setCancellationResult(result.getResult());
            event.setCanceled(true);
            return;
        }

        if (data.mode() == MODE_GREATSWORD) {
            event.setCancellationResult(InteractionResult.PASS);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onSpellPreCast(SpellPreCastEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        ItemStack mainHand = player.getMainHandItem();
        ItemStack offHand = player.getOffhandItem();
        boolean holdingNullCaster = (mainHand.getItem() instanceof NullCasterItem)
                || (offHand.getItem() instanceof NullCasterItem);

        if (!holdingNullCaster) return;

        if (player.isShiftKeyDown()) {
            event.setCanceled(true);
            return;
        }

        if ((mainHand.getItem() instanceof NullCasterItem && getData(mainHand).mode() == MODE_GREATSWORD)
                || (offHand.getItem() instanceof NullCasterItem && getData(offHand).mode() == MODE_GREATSWORD)) {
            event.setCanceled(true);
        }
    }

    private static InteractionResultHolder<ItemStack> handleTransformUse(Level level, Player player, InteractionHand hand, ItemStack stack) {
        if (player.isUsingItem() && player.getUseItem() == stack) {
            return InteractionResultHolder.consume(stack);
        }

        NullCasterData data = getData(stack);

        if (data.mode() == MODE_STAFF || data.mode() == MODE_BUFF) {
            double maxMana = player.getAttributeValue(AttributeRegistry.MAX_MANA);
            double currentMana = MagicData.getPlayerMagicData(player).getMana();

            if (maxMana < REQUIRED_MAX_MANA || currentMana < maxMana - 0.01) {
                if (!level.isClientSide) {
                    player.displayClientMessage(
                            Component.literal("起動条件未達: 最大マナ666以上 かつ マナ満タンが必要です")
                                    .withStyle(ChatFormatting.RED), true);
                    level.playSound(null, player.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.8f, 0.6f);
                }
                return InteractionResultHolder.fail(stack);
            }

            if (!level.isClientSide) {
                level.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.0f, 1.3f);
            }
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);

        } else if (data.mode() == MODE_GREATSWORD) {
            if (!level.isClientSide) {
                level.playSound(null, player.blockPosition(), SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), SoundSource.PLAYERS, 0.9f, 1.1f);
            }
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }

        return InteractionResultHolder.pass(stack);
    }

    // ==================== 使用・変形チャージ＆ISS純正詠唱委譲 ====================

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        if (entity instanceof Player player && player.isShiftKeyDown()) {
            return 72000;
        }
        return super.getUseDuration(stack, entity);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        NullCasterData data = getData(stack);
        if (data.mode() == MODE_GREATSWORD) {
            return UseAnim.BOW;
        }
        return super.getUseAnimation(stack);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        NullCasterData data = getData(stack);

        if (player.isShiftKeyDown()) {
            return handleTransformUse(level, player, hand, stack);
        }

        if (data.mode() == MODE_GREATSWORD) {
            return InteractionResultHolder.pass(stack);
        }

        return super.use(level, player, hand);
    }

    @Override
    public void onUseTick(Level level, LivingEntity livingEntity, ItemStack stack, int remainingUseDuration) {
        if (!(livingEntity instanceof Player player)) {
            super.onUseTick(level, livingEntity, stack, remainingUseDuration);
            return;
        }

        if (!player.isShiftKeyDown()) {
            super.onUseTick(level, livingEntity, stack, remainingUseDuration);
            return;
        }

        int elapsed = getUseDuration(stack, livingEntity) - remainingUseDuration;
        NullCasterData data = getData(stack);

        if (!level.isClientSide && elapsed <= TRANSFORM_TICKS) {
            int progress = Math.min(20, (elapsed * 20) / TRANSFORM_TICKS);
            String bar = "■".repeat(progress) + "□".repeat(20 - progress);
            String label = (data.mode() == MODE_STAFF || data.mode() == MODE_BUFF) ? "大剣展開チャージ" : "マナ強制排出";
            player.displayClientMessage(
                    Component.literal("§b[" + label + "] §3" + bar + " §f" + ((elapsed * 100) / TRANSFORM_TICKS) + "%"),
                    true
            );
        }

        if (elapsed == TRANSFORM_TICKS && !level.isClientSide) {
            if (data.mode() == MODE_STAFF || data.mode() == MODE_BUFF) {
                double maxMana = player.getAttributeValue(AttributeRegistry.MAX_MANA);
                MagicData magicData = MagicData.getPlayerMagicData(player);
                double currentMana = magicData.getMana();

                if (maxMana >= REQUIRED_MAX_MANA && currentMana >= maxMana - 0.01) {
                    var pData = player.getPersistentData();

                    // 持ち越したヒットポイントをボーナスアタックへ加算
                    double nextBonusAttack = data.bonusAttack();
                    if (data.mode() == MODE_BUFF) {
                        int remTicks = (!data.paused() && pData.contains(BUFF_REM_KEY))
                                ? pData.getInt(BUFF_REM_KEY)
                                : data.buffTicksRemaining();
                        double ratio = (double) Math.max(0, remTicks) / Math.max(1, data.buffMaxTicks());
                        double currentRemainingHp = data.maxHitPoints() * ratio;
                        double carriedOverHp = currentRemainingHp * CARRYOVER_BONUS_RATIO;
                        nextBonusAttack += carriedOverHp;

                        pData.remove(BUFF_REM_KEY);
                        clearBuffModifiers(player);
                    }

                    // 変形時の初回マナ消費（34%）を実行。消耗蓄積量・基礎攻撃力・経過ティック・ヒット数は変形完了後から開始
                    double burned = currentMana * INITIAL_BURN_RATIO;
                    double remaining66 = currentMana - burned;
                    magicData.setMana((float) remaining66);

                    applyGreatswordNoRegenModifier(player);
                    pData.putDouble(MANA_POOL_KEY, 0.0);
                    pData.putDouble(LAST_MANA_KEY, remaining66);

                    setData(stack, new NullCasterData(
                            MODE_GREATSWORD,
                            0.0,
                            0.0,
                            0.0,
                            0,
                            0,
                            false,
                            -1000L,
                            false,
                            BASE_GREATSWORD_DAMAGE,
                            0,
                            nextBonusAttack,
                            0
                    ));

                    level.playSound(null, player.blockPosition(), SoundEvents.TRIDENT_THUNDER.value(), SoundSource.PLAYERS, 1.0f, 1.4f);
                    if (level instanceof ServerLevel serverLevel) {
                        NullShockwaveEntity.spawnAtPlayer(serverLevel, player, 12, 7.0f);
                    }
                }
                player.stopUsingItem();

            } else if (data.mode() == MODE_GREATSWORD) {
                finishGreatswordMode(level, player, stack, data, true);
                player.stopUsingItem();
            }
        }
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity livingEntity, int timeCharged) {
        if (livingEntity instanceof Player player && player.isShiftKeyDown()) {
            return;
        }
        super.releaseUsing(stack, level, livingEntity, timeCharged);
    }

    // ==================== 毎tick処理（一次関数パッシブ消費＋小数端数プール制御） ====================

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (level.isClientSide) return;

        if (level instanceof ServerLevel serverLevel && !isTransformingUse(entity, stack)) {
            GeoItem.getOrAssignId(stack, serverLevel);
        }

        NullCasterData data = getData(stack);

        boolean isHeldOrHotbar = false;
        Player player = null;
        if (entity instanceof Player p && p.isAlive()) {
            player = p;
            boolean inHotbar = (slotId >= 0 && slotId < 9);
            boolean inOffhand = (p.getOffhandItem() == stack);
            isHeldOrHotbar = inHotbar || inOffhand || isSelected;
        }

        if (!isHeldOrHotbar || player == null) {
            if (data.mode() == MODE_BUFF && !data.paused()) {
                setData(stack, new NullCasterData(
                        data.mode(), data.consumedMana(), data.hitPoints(), data.maxHitPoints(),
                        data.buffTicksRemaining(), data.buffMaxTicks(), true,
                        data.animStartGameTime(), data.animReverse(),
                        data.currentAttackDamage(), data.swordActiveTicks(), data.bonusAttack(),
                        data.hitCount()
                ));
            }
            if (player != null) {
                clearBuffModifiers(player);
            }
            return;
        }

        // ---------- モード1: 大剣モード中 ----------
        if (data.mode() == MODE_GREATSWORD) {
            removeBuffOnlyModifiers(player);
            applyGreatswordNoRegenModifier(player);

            var pData = player.getPersistentData();
            MagicData magicData = MagicData.getPlayerMagicData(player);
            double currentMana = magicData.getMana();

            if (pData.contains(LAST_MANA_KEY)) {
                double lastMana = pData.getDouble(LAST_MANA_KEY);
                if (currentMana > lastMana) {
                    currentMana = lastMana;
                    magicData.setMana((float) currentMana);
                }
            }

            if (currentMana <= 0.01) {
                magicData.setMana(0f);
                finishGreatswordMode(level, player, stack, data, false);
                return;
            }

            if (isTransformingUse(player, stack)) {
                pData.putDouble(LAST_MANA_KEY, currentMana);
                return;
            }

            int activeTicks = data.swordActiveTicks();
            double passiveDrainThisTick = calculatePassiveDrainRate(activeTicks);
            double pool = pData.getDouble(MANA_POOL_KEY) + passiveDrainThisTick;
            int nextActiveTicks = activeTicks + 1;

            double newConsumed = data.consumedMana();
            if (pool >= 1.0) {
                int wholeDrain = (int) Math.floor(pool);
                double remainderPool = pool - wholeDrain;
                pData.putDouble(MANA_POOL_KEY, remainderPool);

                double actualDrain = Math.min(currentMana, (double) wholeDrain);
                double nextMana = Math.max(0.0, currentMana - actualDrain);
                magicData.setMana((float) nextMana);
                pData.putDouble(LAST_MANA_KEY, nextMana);

                newConsumed += actualDrain;
                pool = remainderPool;
            } else {
                pData.putDouble(MANA_POOL_KEY, pool);
                pData.putDouble(LAST_MANA_KEY, currentMana);
            }

            NullCasterData updated = new NullCasterData(
                    MODE_GREATSWORD,
                    newConsumed,
                    data.hitPoints(),
                    data.hitPoints(),
                    0,
                    0,
                    false,
                    data.animStartGameTime(),
                    data.animReverse(),
                    data.currentAttackDamage(),
                    nextActiveTicks,
                    data.bonusAttack(),
                    data.hitCount()
            );
            setData(stack, updated);

            double baseAtk = updated.currentAttackDamage();
            double bonusAtk = calculateBonusAttack(updated);
            double nextPassiveRate = calculatePassiveDrainRate(nextActiveTicks);
            double activeHitCost = calculateActiveHitManaCost(baseAtk, nextPassiveRate);
            double totalAccumulatedDisplay = newConsumed + pool;

            player.displayClientMessage(
                    buildGreatswordActionBar(baseAtk, bonusAtk, totalAccumulatedDisplay, nextPassiveRate, activeHitCost, updated.hitPoints(), updated.hitCount()),
                    true
            );
            return;
        }

        clearGreatswordNoRegenModifier(player);
        player.getPersistentData().remove(LAST_MANA_KEY);

        // ---------- モード2: 解除後一時強化バフ中 ----------
        if (data.mode() == MODE_BUFF) {
            var pData = player.getPersistentData();
            int remaining = pData.contains(BUFF_REM_KEY) ? pData.getInt(BUFF_REM_KEY) : data.buffTicksRemaining();

            if (data.paused()) {
                remaining = data.buffTicksRemaining();
                pData.putInt(BUFF_REM_KEY, remaining);
            }

            if (remaining <= 0) {
                pData.remove(BUFF_REM_KEY);
                clearBuffModifiers(player);
                setData(stack, NullCasterData.DEFAULT);
                player.displayClientMessage(Component.literal("§7[ヌルキャスター] 魔力還元の効果が終了しました"), true);
                return;
            }

            applyBuffModifiers(player, data.maxHitPoints());
            int nextRemaining = remaining - 1;
            pData.putInt(BUFF_REM_KEY, nextRemaining);

            if (!isTransformingUse(player, stack) && (nextRemaining % 20 == 0 || data.paused())) {
                double ratio = (double) nextRemaining / Math.max(1, data.buffMaxTicks());
                double remainingHpDisplay = data.maxHitPoints() * ratio;

                setData(stack, new NullCasterData(
                        MODE_BUFF,
                        0.0,
                        remainingHpDisplay,
                        data.maxHitPoints(),
                        nextRemaining,
                        data.buffMaxTicks(),
                        false,
                        data.animStartGameTime(),
                        data.animReverse(),
                        BASE_GREATSWORD_DAMAGE,
                        0,
                        0.0,
                        data.hitCount()
                ));
            }

            if (nextRemaining % 10 == 0 && !isTransformingUse(player, stack)) {
                double sec = nextRemaining / 20.0;
                double ratio = (double) nextRemaining / Math.max(1, data.buffMaxTicks());
                double remHp = data.maxHitPoints() * ratio;
                int bonusSpellLv = calculateBonusSpellLevel(data.hitCount());
                player.displayClientMessage(
                        Component.literal(String.format(Locale.ROOT, "§3[魔力還元] §b残%.1fs §7| §fhitP:§e%s §7(威力+%.0f%% / §d魔法Lv+%d§7)",
                                sec, formatCompact(remHp),
                                data.maxHitPoints() * BUFF_POWER_PER_HITP * 100.0,
                                bonusSpellLv)),
                        true
                );
            }
            return;
        }

        // ---------- モード0: 通常杖モード ----------
        clearBuffModifiers(player);
    }

    /**
     * 横幅を抑えるコンパクト数値フォーマッタ（K / M / B 短縮表記）
     */
    public static String formatCompact(double value) {
        double abs = Math.abs(value);
        if (abs >= 1_000_000_000.0) {
            return String.format(Locale.ROOT, "%.2fB", value / 1_000_000_000.0);
        } else if (abs >= 1_000_000.0) {
            return String.format(Locale.ROOT, "%.2fM", value / 1_000_000.0);
        } else if (abs >= 10_000.0) {
            return String.format(Locale.ROOT, "%.1fK", value / 1_000.0);
        } else if (abs >= 1_000.0) {
            return String.format(Locale.ROOT, "%.2fK", value / 1_000.0);
        } else if (abs >= 100.0) {
            return String.format(Locale.ROOT, "%.0f", value);
        } else {
            return String.format(Locale.ROOT, "%.1f", value);
        }
    }

    private static Component buildGreatswordActionBar(double baseAtk, double bonusAtk, double accumulatedDrain,
                                                      double passivePerTick, double activeHitCost, double hitPoints, int hitCount) {
        var msg = Component.literal("§b[大剣] §fATK:")
                .append(Component.literal("§a" + formatCompact(baseAtk)));

        if (bonusAtk > 0.01) {
            msg = msg.append(Component.literal("§d(+" + formatCompact(bonusAtk) + ")"));
        }

        int bonusSpellLv = calculateBonusSpellLevel(hitCount);

        return msg
                .append(Component.literal(" §7| §f消耗:"))
                .append(Component.literal("§3" + formatCompact(accumulatedDrain)))
                .append(Component.literal(" §7| §fP:"))
                .append(formatDrainRateComponent(passivePerTick))
                .append(Component.literal(" §fA:"))
                .append(Component.literal("§c" + formatCompact(activeHitCost)))
                .append(Component.literal(" §7| §fhitP:"))
                .append(Component.literal("§e" + formatCompact(hitPoints)))
                .append(Component.literal(" §7(§d+Lv." + bonusSpellLv + "§7)"));
    }

    private static Component formatDrainRateComponent(double rawDrainPerTick) {
        double multiplier = rawDrainPerTick / BASE_DRAIN_PER_TICK;
        float danger = (float) Mth.clamp((multiplier - 1.0) / 8.0, 0.0, 1.0);

        int r;
        int g;
        int b;
        if (danger < 0.45f) {
            float t = danger / 0.45f;
            r = Mth.lerpInt(t, 0x55, 0xFF);
            g = Mth.lerpInt(t, 0xFF, 0xE6);
            b = Mth.lerpInt(t, 0xAA, 0x33);
        } else {
            float t = (danger - 0.45f) / 0.55f;
            r = 0xFF;
            g = Mth.lerpInt(t, 0xE6, 0x1A);
            b = Mth.lerpInt(t, 0x33, 0x1A);
        }
        int rgb = (r << 16) | (g << 8) | b;
        boolean highDanger = multiplier >= 6.0;

        return Component.literal(String.format(Locale.ROOT, "%.2f/t", rawDrainPerTick))
                .withStyle(style -> style.withColor(rgb).withBold(highDanger));
    }

    private static boolean isTransformingUse(Entity entity, ItemStack stack) {
        return entity instanceof Player p && p.isShiftKeyDown() && p.isUsingItem() && p.getUseItem() == stack;
    }

    /**
     * 基本の消耗量増加関数（パッシブ：ティック当たりのマナ消費）
     * 初期値 0.2/tick、10秒(200tick)ごとに +0.25 増加する一次関数
     */
    public static double calculatePassiveDrainRate(int swordActiveTicks) {
        int ticks = Math.max(0, swordActiveTicks);
        return BASE_DRAIN_PER_TICK + DRAIN_INCREASE_PER_10SEC * (ticks / TICKS_PER_10SEC);
    }

    /**
     * 攻撃命中時のアクティブ消費マナ: [基礎攻撃力^2] × [消耗量増加関数^2]
     * ※ボーナスアタックはここには含まれない
     */
    public static double calculateActiveHitManaCost(double baseAttackDamage, double passiveDrainRate) {
        return (baseAttackDamage * baseAttackDamage) * (passiveDrainRate * passiveDrainRate);
    }

    /**
     * 攻撃命中時の基礎攻撃力成長式: [現在の基礎攻撃力] + [(現在の基礎攻撃力^1.3) × 0.66]
     */
    public static double calculateNextAttackDamage(double currentAttackDamage) {
        double base = Math.max(BASE_GREATSWORD_DAMAGE, currentAttackDamage);
        return base + (Math.pow(base, HIT_GROWTH_EXPONENT) * HIT_GROWTH_COEFFICIENT);
    }

    /**
     * 持ち越しhitPから蓄積されたボーナスアタック値（計算終了後の最終値に加算される）
     */
    public static double calculateBonusAttack(NullCasterData data) {
        return Math.max(0.0, data.bonusAttack());
    }

    /**
     * ボーナスアタックを最後に加算した最終攻撃力
     */
    public static double calculateFinalAttackDamage(NullCasterData data) {
        return Math.max(BASE_GREATSWORD_DAMAGE, data.currentAttackDamage()) + calculateBonusAttack(data);
    }

    /**
     * ヒット回数の 0.5 倍切り捨てによる魔法レベル上乗せ量
     */
    public static int calculateBonusSpellLevel(int hitCount) {
        return (int) Math.floor(Math.max(0, hitCount) * SPELL_LEVEL_PER_HIT);
    }

    private static void finishGreatswordMode(Level level, Player player, ItemStack stack, NullCasterData data, boolean fromManualDischarge) {
        double hp = data.hitPoints();
        var pData = player.getPersistentData();
        pData.remove(MANA_POOL_KEY);
        pData.remove(LAST_MANA_KEY);
        clearGreatswordNoRegenModifier(player);
        level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.2f, 0.8f);

        long reverseStart = fromManualDischarge ? -1000L : level.getGameTime();
        boolean playReverse = !fromManualDischarge;

        if (hp <= 0.5) {
            pData.remove(BUFF_REM_KEY);
            setData(stack, new NullCasterData(
                    MODE_STAFF, 0.0, 0.0, 0.0, 0, 0, false, reverseStart, playReverse, BASE_GREATSWORD_DAMAGE, 0, 0.0, 0
            ));
            player.displayClientMessage(Component.literal("§7[ヌルキャスター] 大剣モード解除（累計hitPなし）"), true);
            return;
        }

        int durationTicks = Math.max(200, (int) ((10.0 + hp * 0.15) * 20.0));
        int bonusSpellLv = calculateBonusSpellLevel(data.hitCount());
        pData.putInt(BUFF_REM_KEY, durationTicks);
        setData(stack, new NullCasterData(
                MODE_BUFF,
                0.0,
                hp,
                hp,
                durationTicks,
                durationTicks,
                false,
                reverseStart,
                playReverse,
                BASE_GREATSWORD_DAMAGE,
                0,
                0.0,
                data.hitCount()
        ));

        player.displayClientMessage(
                Component.literal(String.format(Locale.ROOT, "§b[魔力還元] §fhitP:§e%s §7→ §3全魔法威力+%.0f%% / 再生+%.0f%% / §d魔法Lv+%d §7(%.1fs)",
                        formatCompact(hp),
                        hp * BUFF_POWER_PER_HITP * 100.0,
                        hp * BUFF_REGEN_PER_HITP * 100.0,
                        bonusSpellLv,
                        durationTicks / 20.0)),
                true
        );
    }

    // ==================== 属性バフ適用・安全解除（全魔法威力増加＋マナ再生） ====================

    public static void applyGreatswordNoRegenModifier(Player player) {
        AttributeInstance instance = player.getAttribute(AttributeRegistry.MANA_REGEN);
        if (instance == null) return;
        AttributeModifier existing = instance.getModifier(GREATSWORD_NO_REGEN_ID);
        if (existing == null || Math.abs(existing.amount() + 1.0) > 0.00001) {
            instance.removeModifier(GREATSWORD_NO_REGEN_ID);
            instance.addTransientModifier(new AttributeModifier(
                    GREATSWORD_NO_REGEN_ID, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    public static void clearGreatswordNoRegenModifier(Player player) {
        removeModifierIfPresent(player, AttributeRegistry.MANA_REGEN, GREATSWORD_NO_REGEN_ID);
    }

    public static void applyBuffModifiers(Player player, double hitPoints) {
        double powerBonus = hitPoints * BUFF_POWER_PER_HITP;
        double regenBonus = hitPoints * BUFF_REGEN_PER_HITP;

        updateTransientModifier(player, AttributeRegistry.MANA_REGEN, BUFF_MANA_REGEN_ID, regenBonus);
        updateTransientModifier(player, AttributeRegistry.SPELL_POWER, BUFF_SPELL_POWER_ID, powerBonus);
    }

    private static void removeBuffOnlyModifiers(Player player) {
        removeModifierIfPresent(player, AttributeRegistry.MANA_REGEN, BUFF_MANA_REGEN_ID);
        removeModifierIfPresent(player, AttributeRegistry.SPELL_POWER, BUFF_SPELL_POWER_ID);
    }

    public static void clearBuffModifiers(Player player) {
        removeBuffOnlyModifiers(player);
        clearGreatswordNoRegenModifier(player);
    }

    private static void updateTransientModifier(Player player, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr, ResourceLocation id, double amount) {
        AttributeInstance instance = player.getAttribute(attr);
        if (instance == null) return;
        AttributeModifier existing = instance.getModifier(id);
        if (existing == null || Math.abs(existing.amount() - amount) > 0.00001) {
            instance.removeModifier(id);
            instance.addTransientModifier(new AttributeModifier(id, amount, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        }
    }

    private static void removeModifierIfPresent(Player player, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr, ResourceLocation id) {
        AttributeInstance instance = player.getAttribute(attr);
        if (instance != null && instance.getModifier(id) != null) {
            instance.removeModifier(id);
        }
    }

    // ==================== 攻撃命中時処理（アクティブマナ消費・hitP蓄積・基礎攻撃力成長・ヒット数カウント） ====================

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        NullCasterData data = getData(stack);
        if (data.mode() == MODE_GREATSWORD && attacker instanceof Player player && !attacker.level().isClientSide) {
            double baseAtk = data.currentAttackDamage();
            double bonusAtk = calculateBonusAttack(data);
            double finalAtkBeforeGrowth = baseAtk + bonusAtk;
            double passiveRate = calculatePassiveDrainRate(data.swordActiveTicks());

            // 1. アクティブマナ消費はボーナスアタックを含まない基礎攻撃力で計算: [基礎攻撃力^2] × [消耗量増加関数^2]
            double activeHitCost = calculateActiveHitManaCost(baseAtk, passiveRate);

            MagicData magicData = MagicData.getPlayerMagicData(player);
            double currentMana = magicData.getMana();
            var pData = player.getPersistentData();
            double pool = pData.getDouble(MANA_POOL_KEY) + activeHitCost;

            double actualHitCost = 0.0;
            double nextMana = currentMana;
            if (pool >= 1.0) {
                int wholeHitDrain = (int) Math.floor(pool);
                pool -= wholeHitDrain;
                pData.putDouble(MANA_POOL_KEY, pool);
                actualHitCost = Math.min(currentMana, (double) wholeHitDrain);
                nextMana = Math.max(0.0, currentMana - actualHitCost);
                magicData.setMana((float) nextMana);
            } else {
                pData.putDouble(MANA_POOL_KEY, pool);
            }
            pData.putDouble(LAST_MANA_KEY, nextMana);

            // 2. 累計hitPの加算（最終攻撃力ベースで蓄積）＆ヒット回数カウント
            double gainedHp = 10.0 + Math.pow(Math.max(1.0, finalAtkBeforeGrowth), 0.82) * 1.15;
            double newHp = data.hitPoints() + gainedHp;
            int nextHitCount = data.hitCount() + 1;

            // 3. 基礎攻撃力の成長更新: [現在の基礎攻撃力] + [(現在の基礎攻撃力^1.3) × 0.66]
            double nextBaseAtk = calculateNextAttackDamage(baseAtk);
            double newConsumed = data.consumedMana() + actualHitCost;

            NullCasterData updated = new NullCasterData(
                    data.mode(),
                    newConsumed,
                    newHp,
                    newHp,
                    data.buffTicksRemaining(),
                    data.buffMaxTicks(),
                    data.paused(),
                    data.animStartGameTime(),
                    data.animReverse(),
                    nextBaseAtk,
                    data.swordActiveTicks(),
                    data.bonusAttack(),
                    nextHitCount
            );
            setData(stack, updated);

            double nextActiveCost = calculateActiveHitManaCost(nextBaseAtk, passiveRate);
            player.displayClientMessage(
                    buildGreatswordActionBar(nextBaseAtk, bonusAtk, newConsumed + pool, passiveRate, nextActiveCost, newHp, nextHitCount),
                    true
            );

            if (attacker.level() instanceof ServerLevel serverLevel) {
                NullShockwaveEntity.spawnHitBurst(serverLevel,
                        target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ());
            }
            attacker.level().playSound(null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.9f, 1.35f);
        }
        return true;
    }

    // ==================== 独自色の耐久値バー ====================

    @Override
    public boolean isBarVisible(ItemStack stack) {
        NullCasterData data = getData(stack);
        if (data.mode() == MODE_GREATSWORD) {
            return data.hitPoints() > 0.0;
        }
        return data.mode() == MODE_BUFF && data.maxHitPoints() > 0.0;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        NullCasterData data = getData(stack);
        if (data.mode() == MODE_GREATSWORD) {
            return data.hitPoints() > 0.0 ? 13 : 0;
        } else if (data.mode() == MODE_BUFF) {
            double ratio = data.hitPoints() / Math.max(0.0001, data.maxHitPoints());
            return Math.round((float) Mth.clamp(ratio, 0.0, 1.0) * 13.0f);
        }
        return 0;
    }

    @Override
    public int getBarColor(ItemStack stack) {
        NullCasterData data = getData(stack);
        if (data.paused()) {
            return 0x7A9E9F;
        }
        return 0x18F2B2;
    }

    // ==================== ツールチップ ====================

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
        NullCasterData data = getData(stack);

        if (data.mode() == MODE_STAFF) {
            tooltipComponents.add(Component.literal("形態: 虚無の杖 [物理攻撃封印]").withStyle(ChatFormatting.AQUA));
            tooltipComponents.add(Component.literal("スニーク＋右クリック長押し(1.25秒)で大剣展開").withStyle(ChatFormatting.GRAY));
            tooltipComponents.add(Component.literal("条件: 最大マナ666以上 ＆ マナ100%").withStyle(ChatFormatting.DARK_AQUA));
        } else if (data.mode() == MODE_GREATSWORD) {
            double passive = calculatePassiveDrainRate(data.swordActiveTicks());
            double active = calculateActiveHitManaCost(data.currentAttackDamage(), passive);
            double bonus = calculateBonusAttack(data);
            int bonusSpellLv = calculateBonusSpellLevel(data.hitCount());
            tooltipComponents.add(Component.literal("形態: 碧緑の大剣【展開中】").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
            if (bonus > 0.01) {
                tooltipComponents.add(Component.literal(String.format(Locale.ROOT, "基礎ATK: %s + ボーナスATK: +%s",
                        formatCompact(data.currentAttackDamage()), formatCompact(bonus))).withStyle(ChatFormatting.LIGHT_PURPLE));
            }
            tooltipComponents.add(Component.literal(String.format(Locale.ROOT, "消耗蓄積: %s (P: %.2f/t | A: %s)",
                    formatCompact(data.consumedMana()), passive, formatCompact(active))).withStyle(ChatFormatting.AQUA));
            tooltipComponents.add(Component.literal(String.format(Locale.ROOT, "累計hitP: %s | 命中: %d回 (還元時 魔法Lv+%d)",
                    formatCompact(data.hitPoints()), data.hitCount(), bonusSpellLv)).withStyle(ChatFormatting.YELLOW));
            tooltipComponents.add(Component.literal("スニーク＋右クリック長押しで強制排出").withStyle(ChatFormatting.GRAY));
        } else if (data.mode() == MODE_BUFF) {
            double sec = data.buffTicksRemaining() / 20.0;
            int bonusSpellLv = calculateBonusSpellLevel(data.hitCount());
            if (data.paused()) {
                tooltipComponents.add(Component.literal(String.format(Locale.ROOT, "状態: 魔力還元 [停止中] (残 %.1fs)", sec))
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
                tooltipComponents.add(Component.literal("※ホットバーまたは手に持つと再開").withStyle(ChatFormatting.GRAY));
            } else {
                tooltipComponents.add(Component.literal(String.format(Locale.ROOT, "状態: 魔力還元【発動中】 (残 %.1fs)", sec))
                        .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
            }
            tooltipComponents.add(Component.literal(String.format(Locale.ROOT, "累計hitP: %s / %s (全魔法威力+%.1f%% / 再生+%.1f%%)",
                            formatCompact(data.hitPoints()), formatCompact(data.maxHitPoints()),
                            data.maxHitPoints() * BUFF_POWER_PER_HITP * 100.0,
                            data.maxHitPoints() * BUFF_REGEN_PER_HITP * 100.0))
                    .withStyle(ChatFormatting.GREEN));
            tooltipComponents.add(Component.literal(String.format(Locale.ROOT, "使用魔法レベル上乗せ: +%d Lv (大剣命中 %d回)",
                            bonusSpellLv, data.hitCount()))
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
            tooltipComponents.add(Component.literal("※還元中の再展開で残hitPの50%をボーナスATKへ変換")
                    .withStyle(ChatFormatting.DARK_AQUA));
        }
    }

    // ==================== GeckoLib アニメーション登録 ====================

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        consumer.accept(new GeoRenderProvider() {
            private NullCasterRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getGeoItemRenderer() {
                if (this.renderer == null) {
                    this.renderer = new NullCasterRenderer();
                }
                return this.renderer;
            }
        });
    }

    private static VisualAnimPhase determineVisualPhase(ItemStack stack, NullCasterData data) {
        Minecraft mc = Minecraft.getInstance();
        boolean isClientTransforming = mc.player != null
                && mc.player.isShiftKeyDown()
                && mc.player.isUsingItem()
                && mc.player.getUseItem() == stack;

        if (isClientTransforming) {
            if (data.mode() == MODE_STAFF || data.mode() == MODE_BUFF) {
                return VisualAnimPhase.TRANSFORMING_TO_SWORD;
            } else if (data.mode() == MODE_GREATSWORD) {
                return VisualAnimPhase.REVERSING_TO_STAFF;
            }
        }

        if (mc.level != null && data.animReverse()) {
            long elapsed = mc.level.getGameTime() - data.animStartGameTime();
            if (elapsed >= 0 && elapsed < TRANSFORM_TICKS) {
                return VisualAnimPhase.REVERSING_TO_STAFF;
            }
        }

        return (data.mode() == MODE_GREATSWORD) ? VisualAnimPhase.HOLD_SWORD : VisualAnimPhase.IDLE_STAFF;
    }

    private static double computeTargetTick(VisualAnimPhase phase, ItemStack stack, NullCasterData data) {
        Minecraft mc = Minecraft.getInstance();
        return switch (phase) {
            case IDLE_STAFF -> STAFF_IDLE_TICK;
            case TRANSFORMING_TO_SWORD -> {
                if (mc.player != null && mc.player.isShiftKeyDown() && mc.player.isUsingItem() && mc.player.getUseItem() == stack) {
                    int usedTicks = 72000 - mc.player.getUseItemRemainingTicks();
                    yield Mth.clamp((double) usedTicks, 0.0, TRANSFORM_END_TICK);
                }
                yield 0.0;
            }
            case HOLD_SWORD -> SWORD_IDLE_TICK;
            case REVERSING_TO_STAFF -> {
                double elapsed = 0.0;
                if (mc.player != null && mc.player.isShiftKeyDown() && mc.player.isUsingItem() && mc.player.getUseItem() == stack) {
                    elapsed = 72000 - mc.player.getUseItemRemainingTicks();
                } else if (mc.level != null && data.animReverse()) {
                    elapsed = mc.level.getGameTime() - data.animStartGameTime();
                }
                yield Mth.clamp(REVERSE_START_TICK - elapsed, 0.0, REVERSE_START_TICK);
            }
        };
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "transform_controller", 0, state -> {
            ItemStack stack = state.getData(DataTickets.ITEMSTACK);
            NullCasterData data = (stack != null) ? getData(stack) : NullCasterData.DEFAULT;
            long instanceId = (stack != null) ? GeoItem.getId(stack) : Long.MAX_VALUE;

            AnimationController<?> controller = state.getController();
            state.setAnimation(ANIM_TRANSFORM);

            double animTick = state.getAnimationTick();
            AnimTracker tracker = clientTrackers.computeIfAbsent(instanceId, id -> new AnimTracker());

            if (Double.isNaN(tracker.baseTick) || animTick < tracker.baseTick) {
                controller.forceAnimationReset();
                tracker.baseTick = animTick;
                controller.setAnimationSpeed(0.0);
                return PlayState.CONTINUE;
            }

            double elapsedSinceBase = animTick - tracker.baseTick;
            if (elapsedSinceBase <= 0.0001) {
                controller.setAnimationSpeed(0.0);
                return PlayState.CONTINUE;
            }

            VisualAnimPhase phase = (stack != null) ? determineVisualPhase(stack, data) : VisualAnimPhase.IDLE_STAFF;
            double targetTick = computeTargetTick(phase, stack, data);

            controller.setAnimationSpeed(targetTick / elapsedSinceBase);

            return PlayState.CONTINUE;
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}