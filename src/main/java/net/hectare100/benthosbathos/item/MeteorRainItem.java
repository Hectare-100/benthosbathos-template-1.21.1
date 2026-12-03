package net.hectare100.benthosbathos.item;

import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.spells.CastSource;
import io.redspace.ironsspellbooks.api.spells.ISpellContainer;
import io.redspace.ironsspellbooks.api.spells.ISpellContainerMutable;
import io.redspace.ironsspellbooks.api.spells.SpellData;
import io.redspace.ironsspellbooks.registries.ComponentRegistry;
import net.hectare100.benthosbathos.event.MeteorRainHandler;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.hectare100.benthosbathos.registry.ModSpells;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public class MeteorRainItem extends PickaxeItem {

    public MeteorRainItem() {
        // ネザライト級ツルハシベース・攻撃力ボーナス 0.0F（素手相当）・攻撃速度 -2.8F
        super(Tiers.NETHERITE, new Properties()
                .stacksTo(1)
                .rarity(Rarity.EPIC)
                .fireResistant()
                .attributes(PickaxeItem.createAttributes(Tiers.NETHERITE, -4.0F, -2.8F)));
    }

    /**
     * クリエイティブタブやドロップで生成された時点で『無尽の起爆』を注入済みにする
     */
    @Override
    public ItemStack getDefaultInstance() {
        ItemStack stack = super.getDefaultInstance();
        ensureSpellImbued(stack);
        return stack;
    }

    /**
     * コマンド(/give)やクラフト等で入手した場合も確実にスペルが注入された状態にする
     */
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        super.inventoryTick(stack, level, entity, slotId, isSelected);
        if (!level.isClientSide) {
            ensureSpellImbued(stack);
        }
    }

    private void ensureSpellImbued(ItemStack stack) {
        if (!ISpellContainer.isSpellContainer(stack)) {
            ISpellContainerMutable container = ISpellContainer.create(1, true, false).mutableCopy();
            container.addSpell(ModSpells.ENDLESS_DETONATION.get(), 1, true);
            stack.set(ComponentRegistry.SPELL_CONTAINER, container.toImmutable());
        }
    }

    /**
     * 平常時はネザライト適正ブロックを即時破壊（速度200.0F）できるようにする
     */
    @Override
    public float getDestroySpeed(ItemStack stack, BlockState state) {
        if (state.is(BlockTags.MINEABLE_WITH_PICKAXE)) {
            return 200.0F;
        }
        return super.getDestroySpeed(stack, state);
    }

    /**
     * シルクタッチのエンチャント付与を完全に拒否
     */
    @Override
    public boolean supportsEnchantment(ItemStack stack, Holder<Enchantment> enchantment) {
        if (enchantment.is(Enchantments.SILK_TOUCH)) {
            return false;
        }
        return super.supportsEnchantment(stack, enchantment);
    }

    @Override
    public boolean isBookEnchantable(ItemStack stack, ItemStack book) {
        var enchantments = book.getTagEnchantments();
        for (var entry : enchantments.entrySet()) {
            if (entry.getKey().is(Enchantments.SILK_TOUCH)) {
                return false;
            }
        }
        return super.isBookEnchantable(stack, book);
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        // 無尽の起爆中はブロック破壊不可
        if (hasEndlessDetonation(player)) {
            return false;
        }
        return super.canAttackBlock(state, level, pos, player);
    }

    /**
     * ブロックに対して右クリックしたときの処理
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        Level level = context.getLevel();
        if (player == null) return InteractionResult.PASS;

        // 1. スニーク中：注入された魔法『無尽の起爆』の詠唱を開始
        if (player.isShiftKeyDown()) {
            if (castImbuedSpell(level, player, context.getHand())) {
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
            return InteractionResult.FAIL;
        }

        // 2. 非スニーク ＆「無尽の起爆」有効中：地面への扇形連鎖爆発を発動
        if (hasEndlessDetonation(player)) {
            if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
                Vec3 origin = context.getClickLocation();
                MeteorRainHandler.triggerFanExplosion(serverPlayer, origin);
                player.getCooldowns().addCooldown(this, 12);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        return super.useOn(context);
    }

    /**
     * 空中（ブロック以外）で右クリックしたときの処理
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        // スニーク＋右クリック長押しで注入された魔法『無尽の起爆』の詠唱を開始
        if (player.isShiftKeyDown()) {
            if (castImbuedSpell(level, player, hand)) {
                return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
            }
            return InteractionResultHolder.fail(stack);
        }

        return InteractionResultHolder.pass(stack);
    }

    /**
     * 注入済みスペルを取得し、ISS標準の attemptInitiateCast でクライアント・サーバー両方の詠唱を開始する
     */
    private boolean castImbuedSpell(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        ensureSpellImbued(stack);

        ISpellContainer container = ISpellContainer.get(stack);
        if (container == null || container.isEmpty()) {
            return false;
        }

        SpellData spellData = container.getSpellAtIndex(0);
        if (spellData == null || spellData == SpellData.EMPTY) {
            return false;
        }

        AbstractSpell spell = spellData.getSpell();
        int spellLevel = spellData.getLevel();

        // ISS標準の詠唱開始判定＆クライアント同期（CastSource.SWORD として詠唱バーを表示）
        return spell.attemptInitiateCast(stack, spellLevel, level, player, CastSource.SWORD, true, hand.name());
    }

    public static boolean hasEndlessDetonation(LivingEntity entity) {
        return entity != null && entity.hasEffect(ModEffects.ENDLESS_DETONATION);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        tooltipComponents.add(Component.literal("「無尽槌」の名を冠する深淵の遺物").withStyle(ChatFormatting.GOLD, ChatFormatting.ITALIC));
        tooltipComponents.add(Component.literal("スニーク＋右クリック長押し：『無尽の起爆』を装填 (3秒)").withStyle(ChatFormatting.GRAY));
        tooltipComponents.add(Component.literal("起爆中・敵打撃：0.75秒毎に現在HPの33%連鎖爆発").withStyle(ChatFormatting.RED));
        tooltipComponents.add(Component.literal("起爆中・地面右クリック：前方16m・60°扇形に33%連続爆破").withStyle(ChatFormatting.RED));
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
    }
}