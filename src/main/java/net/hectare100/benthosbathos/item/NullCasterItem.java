package net.hectare100.benthosbathos.item;

import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.magic.SpellSelectionManager;
import io.redspace.ironsspellbooks.api.registry.AttributeRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.spells.SpellData;
import io.redspace.ironsspellbooks.api.util.Utils;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.client.item.NullCasterRenderer;
import net.hectare100.benthosbathos.registry.ModAttributes;
import net.hectare100.benthosbathos.registry.ModDataComponents;
import net.hectare100.benthosbathos.registry.ModDataComponents.NullCasterData;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.SingletonGeoAnimatable;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.*;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class NullCasterItem extends Item implements GeoItem {

    public static final int MODE_STAFF = 0;
    public static final int MODE_GREATSWORD = 1;
    public static final int MODE_BUFF = 2;

    public static final int TRANSFORM_TICKS = 25; // 1.25秒
    public static final double REQUIRED_MAX_MANA = 666.0;
    // 大剣展開時の初期マナ消費割合 (34%)
    public static final double INITIAL_BURN_RATIO = 0.34;
    // 大剣モードの消費マナのベース値：1ティックあたり 0.05
    public static final double BASE_DRAIN_PER_TICK = 0.05;
    // 消費マナの増え具合の増減に使う定数係数（13%以下では完全に0に打ち消される）
    public static final double EXTRA_DRAIN_COEFFICIENT = 2.5;
    // 攻撃命中時の追加マナ消費（ヒットコスト）倍率
    public static final double HIT_COST_MULTIPLIER = 0.85;

    private static final String MANA_POOL_KEY = "bb_null_mana_pool";
    private static final String BUFF_REM_KEY = "bb_null_buff_rem";

    public static final ResourceLocation BUFF_MANA_REGEN_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "null_caster_buff_mana_regen");
    public static final ResourceLocation BUFF_SPELL_POWER_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "null_caster_buff_spell_power");
    public static final ResourceLocation BUFF_BENTHOS_POWER_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "null_caster_buff_benthos_power");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private static final RawAnimation ANIM_TRANSFORM_HOLD = RawAnimation.begin().thenPlayAndHold("Transform_to_Sword");

    private enum VisualAnimPhase {
        IDLE_STAFF,
        TRANSFORMING_TO_SWORD,
        HOLD_SWORD,
        REVERSING_TO_STAFF
    }

    private final Map<Long, VisualAnimPhase> clientAnimPhases = new ConcurrentHashMap<>();

    public NullCasterItem(Properties properties) {
        super(properties.attributes(createBaseStaffModifiers()));
        SingletonGeoAnimatable.registerSyncedAnimatable(this);
    }

    private static ItemAttributeModifiers createBaseStaffModifiers() {
        return ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE,
                        new AttributeModifier(BASE_ATTACK_DAMAGE_ID, 4.0, AttributeModifier.Operation.ADD_VALUE),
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

    /**
     * マナ消費やポイント更新でDataComponentが書き換わっても、
     * スロット変更でない限り手持ちアイテムの再装備（上下にガクガク動く痙攣）アニメーションを発生させない。
     */
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged;
    }

    // ==================== 使用・変形チャージ＆非スニーク時ISS魔法詠唱 ====================

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        NullCasterData data = getData(stack);

        // スニーク中は杖判定をなくし、変形チャージ操作のみを行う
        if (player.isShiftKeyDown()) {
            if (data.mode() == MODE_STAFF) {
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
            } else {
                return InteractionResultHolder.pass(stack);
            }
        }

        // 大剣モード中は杖判定を持たない
        if (data.mode() == MODE_GREATSWORD) {
            return InteractionResultHolder.pass(stack);
        }

        // 非スニーク かつ 杖状態（MODE_STAFF / MODE_BUFF）：ISSの杖として選択スペルを詠唱
        SpellSelectionManager selectionManager = new SpellSelectionManager(player);
        SpellSelectionManager.SelectionOption selection = selectionManager.getSelection();
        if (selection != null && selection.spellData != SpellData.EMPTY) {
            AbstractSpell spell = selection.spellData.getSpell();
            if (spell != null) {
                if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
                    Utils.serverSideInitiateCast(serverPlayer);
                }
                return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
            }
        }

        return InteractionResultHolder.pass(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity livingEntity, ItemStack stack, int remainingUseDuration) {
        if (!(livingEntity instanceof Player player)) return;

        int elapsed = getUseDuration(stack, livingEntity) - remainingUseDuration;
        NullCasterData data = getData(stack);

        if (!player.isShiftKeyDown()) {
            player.stopUsingItem();
            return;
        }

        if (!level.isClientSide && elapsed <= TRANSFORM_TICKS) {
            int progress = Math.min(20, (elapsed * 20) / TRANSFORM_TICKS);
            String bar = "■".repeat(progress) + "□".repeat(20 - progress);
            String label = data.mode() == MODE_STAFF ? "大剣展開チャージ" : "マナ強制排出";
            player.displayClientMessage(
                    Component.literal("§b[" + label + "] §3" + bar + " §f" + ((elapsed * 100) / TRANSFORM_TICKS) + "%"),
                    true
            );
        }

        if (elapsed == TRANSFORM_TICKS && !level.isClientSide) {
            if (data.mode() == MODE_STAFF) {
                double maxMana = player.getAttributeValue(AttributeRegistry.MAX_MANA);
                MagicData magicData = MagicData.getPlayerMagicData(player);
                double currentMana = magicData.getMana();

                if (maxMana >= REQUIRED_MAX_MANA && currentMana >= maxMana - 0.01) {
                    // 初期マナ消費を 34% に設定（残り 66%）
                    double burned = currentMana * INITIAL_BURN_RATIO;
                    double remaining66 = currentMana - burned;
                    magicData.setMana((float) remaining66);

                    player.getPersistentData().putDouble(MANA_POOL_KEY, 0.0);

                    setData(stack, new NullCasterData(
                            MODE_GREATSWORD,
                            burned,
                            0.0,
                            0.0,
                            0,
                            0,
                            false,
                            -1000L,
                            false
                    ));

                    level.playSound(null, player.blockPosition(), SoundEvents.TRIDENT_THUNDER.value(), SoundSource.PLAYERS, 1.0f, 1.4f);
                    if (level instanceof ServerLevel serverLevel) {
                        serverLevel.sendParticles(ParticleTypes.GLOW, player.getX(), player.getY() + 1.0, player.getZ(),
                                45, 0.7, 0.9, 0.7, 0.15);
                    }
                }
                player.stopUsingItem();

            } else if (data.mode() == MODE_GREATSWORD) {
                finishGreatswordMode(level, player, stack, data, true);
                player.stopUsingItem();
            }
        }
    }

    // ==================== 毎tick処理（1ティック当たり消費＋小数端数プール制御） ====================

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (level.isClientSide) return;

        if (level instanceof ServerLevel serverLevel && !playerIsUsingThis(entity, stack)) {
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
                        data.animStartGameTime(), data.animReverse()
                ));
            }
            if (player != null) {
                clearBuffModifiers(player);
            }
            return;
        }

        // ---------- モード1: 大剣モード中（毎ティック計算＋プール変数方式） ----------
        if (data.mode() == MODE_GREATSWORD) {
            clearBuffModifiers(player);
            MagicData magicData = MagicData.getPlayerMagicData(player);
            double currentMana = magicData.getMana();
            double maxMana = Math.max(1.0, player.getAttributeValue(AttributeRegistry.MAX_MANA));

            if (currentMana <= 0.01) {
                magicData.setMana(0f);
                finishGreatswordMode(level, player, stack, data, false);
                return;
            }

            if (player.isUsingItem() && player.getUseItem() == stack) {
                return;
            }

            var pData = player.getPersistentData();
            double drainThisTick = calculateGreatswordManaDrainPerTick(currentMana, maxMana);
            double pool = pData.getDouble(MANA_POOL_KEY) + drainThisTick;

            if (pool >= 1.0) {
                int wholeDrain = (int) Math.floor(pool);
                double remainderPool = pool - wholeDrain;
                pData.putDouble(MANA_POOL_KEY, remainderPool);

                double actualDrain = Math.min(currentMana, (double) wholeDrain);
                magicData.setMana((float) Math.max(0.0, currentMana - actualDrain));
                double newConsumed = data.consumedMana() + actualDrain;

                NullCasterData updated = new NullCasterData(
                        MODE_GREATSWORD,
                        newConsumed,
                        data.hitPoints(),
                        data.hitPoints(),
                        0,
                        0,
                        false,
                        data.animStartGameTime(),
                        data.animReverse()
                );
                setData(stack, updated);

                double currentAtk = calculateGreatswordAttackDamage(player, updated);
                player.displayClientMessage(
                        Component.literal(String.format("§b[大剣展開] §f攻撃力: §a%.1f §7| §f消費マナ: §3%.0f §7| §f蓄積Pt: §e%.0f",
                                currentAtk, newConsumed, data.hitPoints())),
                        true
                );
            } else {
                pData.putDouble(MANA_POOL_KEY, pool);

                double currentAtk = calculateGreatswordAttackDamage(player, data);
                player.displayClientMessage(
                        Component.literal(String.format("§b[大剣展開] §f攻撃力: §a%.1f §7| §f消費マナ: §3%.0f §7| §f蓄積Pt: §e%.0f",
                                currentAtk, data.consumedMana(), data.hitPoints())),
                        true
                );
            }
            return;
        }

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

            if (!player.isUsingItem() && (nextRemaining % 20 == 0 || data.paused())) {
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
                        data.animReverse()
                ));
            }

            if (nextRemaining % 10 == 0 && !player.isUsingItem()) {
                double sec = nextRemaining / 20.0;
                double ratio = (double) nextRemaining / Math.max(1, data.buffMaxTicks());
                player.displayClientMessage(
                        Component.literal(String.format("§3[魔力還元] §b残時間: %.1fs §7(残Pt: %.0f / %.0f)",
                                sec, data.maxHitPoints() * ratio, data.maxHitPoints())),
                        true
                );
            }
            return;
        }

        // ---------- モード0: 通常杖モード ----------
        clearBuffModifiers(player);
    }

    private static boolean playerIsUsingThis(Entity entity, ItemStack stack) {
        return entity instanceof Player p && p.isUsingItem() && p.getUseItem() == stack;
    }

    public static double calculateGreatswordManaDrainPerTick(double currentMana, double maxMana) {
        double baseDrain = BASE_DRAIN_PER_TICK;
        double pct = Mth.clamp(currentMana / Math.max(1.0, maxMana), 0.0, 1.0);
        double extraDrain = 0.0;
        if (pct > 0.13) {
            double excess = (pct - 0.13) / 0.87;
            extraDrain = EXTRA_DRAIN_COEFFICIENT * Math.pow(excess, 1.2);
        }
        return baseDrain + extraDrain;
    }

    public static double calculateGreatswordAttackDamage(LivingEntity attacker, NullCasterData data) {
        double baseBladeDamage = 8.0;
        double manaScale = Math.pow(Math.max(0.0, data.consumedMana()), 0.42) * 1.35;

        double potentialMultiplier = 1.0;
        if (attacker != null) {
            double maxMana = attacker.getAttributeValue(AttributeRegistry.MAX_MANA);
            double benthosPower = attacker.getAttributeValue(ModAttributes.BENTHOS_SPELL_POWER);
            double spellPower = attacker.getAttributeValue(AttributeRegistry.SPELL_POWER);
            double manaPotential = Math.max(0.0, (maxMana - 666.0) / 1000.0) * 0.28;
            potentialMultiplier = 1.0
                    + manaPotential
                    + Math.max(0.0, (benthosPower - 1.0) * 0.45)
                    + Math.max(0.0, (spellPower - 1.0) * 0.30);
        }

        return (baseBladeDamage + manaScale) * potentialMultiplier;
    }

    private static void finishGreatswordMode(Level level, Player player, ItemStack stack, NullCasterData data, boolean fromManualDischarge) {
        double hp = data.hitPoints();
        player.getPersistentData().remove(MANA_POOL_KEY);
        level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.2f, 0.8f);

        long reverseStart = fromManualDischarge ? -1000L : level.getGameTime();
        boolean playReverse = !fromManualDischarge;

        if (hp <= 0.5) {
            player.getPersistentData().remove(BUFF_REM_KEY);
            setData(stack, new NullCasterData(
                    MODE_STAFF, 0.0, 0.0, 0.0, 0, 0, false, reverseStart, playReverse
            ));
            player.displayClientMessage(Component.literal("§7[ヌルキャスター] 大剣モード解除（蓄積ポイントなし）"), true);
            return;
        }

        int durationTicks = Math.max(200, (int) ((10.0 + hp * 0.15) * 20.0));
        player.getPersistentData().putInt(BUFF_REM_KEY, durationTicks);
        setData(stack, new NullCasterData(
                MODE_BUFF,
                0.0,
                hp,
                hp,
                durationTicks,
                durationTicks,
                false,
                reverseStart,
                playReverse
        ));

        player.displayClientMessage(
                Component.literal(String.format("§b[魔力還元発動] §f蓄積Pt: §e%.0f §7→ §3真名再生＆魔法威力強化 (%.1f秒)",
                        hp, durationTicks / 20.0)),
                true
        );
    }

    // ==================== 属性バフ適用・安全解除 ====================

    public static void applyBuffModifiers(Player player, double hitPoints) {
        double powerBonus = hitPoints * 0.000125;
        double regenBonus = hitPoints * 0.000250;

        updateTransientModifier(player, AttributeRegistry.MANA_REGEN, BUFF_MANA_REGEN_ID, regenBonus);
        updateTransientModifier(player, AttributeRegistry.SPELL_POWER, BUFF_SPELL_POWER_ID, powerBonus);
        updateTransientModifier(player, ModAttributes.BENTHOS_SPELL_POWER, BUFF_BENTHOS_POWER_ID, powerBonus);
    }

    public static void clearBuffModifiers(Player player) {
        removeModifierIfPresent(player, AttributeRegistry.MANA_REGEN, BUFF_MANA_REGEN_ID);
        removeModifierIfPresent(player, AttributeRegistry.SPELL_POWER, BUFF_SPELL_POWER_ID);
        removeModifierIfPresent(player, ModAttributes.BENTHOS_SPELL_POWER, BUFF_BENTHOS_POWER_ID);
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

    // ==================== 攻撃命中時処理 ====================

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        NullCasterData data = getData(stack);
        if (data.mode() == MODE_GREATSWORD && attacker instanceof Player player && !attacker.level().isClientSide) {
            double currentAtk = calculateGreatswordAttackDamage(player, data);

            double gainedHp = 10.0 + Math.pow(Math.max(1.0, currentAtk), 0.82) * 1.15;
            double newHp = data.hitPoints() + gainedHp;

            MagicData magicData = MagicData.getPlayerMagicData(player);
            double currentMana = magicData.getMana();
            double maxMana = Math.max(1.0, player.getAttributeValue(AttributeRegistry.MAX_MANA));
            double currentPace = calculateGreatswordManaDrainPerTick(currentMana, maxMana);

            double hitCost = currentAtk * (currentPace * HIT_COST_MULTIPLIER);
            var pData = player.getPersistentData();
            double pool = pData.getDouble(MANA_POOL_KEY) + hitCost;

            double actualHitCost = 0.0;
            if (pool >= 1.0) {
                int wholeHitDrain = (int) Math.floor(pool);
                pData.putDouble(MANA_POOL_KEY, pool - wholeHitDrain);
                actualHitCost = Math.min(currentMana, (double) wholeHitDrain);
                magicData.setMana((float) Math.max(0.0, currentMana - actualHitCost));
            } else {
                pData.putDouble(MANA_POOL_KEY, pool);
            }

            setData(stack, new NullCasterData(
                    data.mode(),
                    data.consumedMana() + actualHitCost,
                    newHp,
                    newHp,
                    data.buffTicksRemaining(),
                    data.buffMaxTicks(),
                    data.paused(),
                    data.animStartGameTime(),
                    data.animReverse()
            ));

            if (attacker.level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.GLOW,
                        target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(),
                        22, 0.45, 0.45, 0.45, 0.12);
                serverLevel.sendParticles(ParticleTypes.NAUTILUS,
                        target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(),
                        12, 0.35, 0.35, 0.35, 0.08);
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
            tooltipComponents.add(Component.literal("形態: 虚無の杖").withStyle(ChatFormatting.AQUA));
            tooltipComponents.add(Component.literal("スニーク＋右クリック長押し(1.25秒)で大剣展開").withStyle(ChatFormatting.GRAY));
            tooltipComponents.add(Component.literal("条件: 最大マナ666以上 ＆ マナ100%").withStyle(ChatFormatting.DARK_AQUA));
        } else if (data.mode() == MODE_GREATSWORD) {
            tooltipComponents.add(Component.literal("形態: 碧緑の大剣【展開中】").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
            tooltipComponents.add(Component.literal(String.format("累計消費マナ: %.0f", data.consumedMana())).withStyle(ChatFormatting.AQUA));
            tooltipComponents.add(Component.literal(String.format("蓄積ヒットポイント: %.0f Pt", data.hitPoints())).withStyle(ChatFormatting.YELLOW));
            tooltipComponents.add(Component.literal("スニーク＋右クリック長押しで強制排出").withStyle(ChatFormatting.GRAY));
        } else if (data.mode() == MODE_BUFF) {
            double sec = data.buffTicksRemaining() / 20.0;
            if (data.paused()) {
                tooltipComponents.add(Component.literal(String.format("状態: 魔力還元 [停止中] (残り %.1f秒)", sec))
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
                tooltipComponents.add(Component.literal("※ホットバーまたは手に持つとタイマーが再開します").withStyle(ChatFormatting.GRAY));
            } else {
                tooltipComponents.add(Component.literal(String.format("状態: 魔力還元【発動中】 (残り %.1f秒)", sec))
                        .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
            }
            tooltipComponents.add(Component.literal(String.format("蓄積ポイント残量: %.0f / %.0f Pt", data.hitPoints(), data.maxHitPoints()))
                    .withStyle(ChatFormatting.GREEN));
        }
    }

    // ==================== GeckoLib アニメーション登録（変形時以外は完全停止描画） ====================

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
        boolean isClientUsingThis = mc.player != null
                && mc.player.isUsingItem()
                && mc.player.getUseItem() == stack;

        if (isClientUsingThis) {
            if (data.mode() == MODE_STAFF) {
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

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "transform_controller", 0, state -> {
            ItemStack stack = state.getData(DataTickets.ITEMSTACK);
            NullCasterData data = (stack != null) ? getData(stack) : NullCasterData.DEFAULT;
            long instanceId = (stack != null) ? GeoItem.getId(stack) : 0L;

            VisualAnimPhase targetPhase = (stack != null) ? determineVisualPhase(stack, data) : VisualAnimPhase.IDLE_STAFF;
            VisualAnimPhase prevPhase = clientAnimPhases.get(instanceId);
            boolean phaseChanged = (prevPhase != targetPhase);
            if (phaseChanged) {
                clientAnimPhases.put(instanceId, targetPhase);
            }

            AnimationController<?> controller = state.getController();
            var manager = this.cache.getManagerForId(instanceId);
            Minecraft mc = Minecraft.getInstance();
            long now = (mc.level != null) ? mc.level.getGameTime() : 0L;

            switch (targetPhase) {
                case IDLE_STAFF -> {
                    // 杖・バフ静止時：0フレーム目で完全停止（再生しない）
                    if (phaseChanged) {
                        controller.forceAnimationReset();
                    }
                    state.setAnimation(ANIM_TRANSFORM_HOLD);
                    controller.setAnimationSpeed(0.0);
                }
                case TRANSFORMING_TO_SWORD -> {
                    // 杖→大剣への変形チャージ中のみ1回再生し、最終フレームで自動停止保持(thenPlayAndHold)
                    if (phaseChanged) {
                        controller.forceAnimationReset();
                    }
                    state.setAnimation(ANIM_TRANSFORM_HOLD);
                    controller.setAnimationSpeed(1.0);
                }
                case HOLD_SWORD -> {
                    // 大剣展開中の静止保持：thenPlayAndHold の最終フレームで停止保持
                    state.setAnimation(ANIM_TRANSFORM_HOLD);
                    controller.setAnimationSpeed(1.0);
                    if (phaseChanged && prevPhase != VisualAnimPhase.TRANSFORMING_TO_SWORD && manager != null) {
                        // リログ直後など変形過程を経ずに大剣状態だった場合は即座に最終フレームへ固定
                        manager.startedAt(now - (TRANSFORM_TICKS + 10.0));
                    }
                }
                case REVERSING_TO_STAFF -> {
                    // 大剣→杖への逆変形中のみフレームを巻き戻して描画
                    state.setAnimation(ANIM_TRANSFORM_HOLD);
                    controller.setAnimationSpeed(1.0);
                    double reverseTick = 0.0;
                    if (mc.player != null && mc.player.isUsingItem() && mc.player.getUseItem() == stack) {
                        int usedTicks = 72000 - mc.player.getUseItemRemainingTicks();
                        reverseTick = Mth.clamp((double) TRANSFORM_TICKS - usedTicks, 0.0, (double) TRANSFORM_TICKS);
                    } else if (mc.level != null && data.animReverse()) {
                        long elapsed = mc.level.getGameTime() - data.animStartGameTime();
                        reverseTick = Mth.clamp((double) TRANSFORM_TICKS - elapsed, 0.0, (double) TRANSFORM_TICKS);
                    }
                    if (manager != null) {
                        manager.startedAt(now - reverseTick);
                    }
                }
            }

            return PlayState.CONTINUE;
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}