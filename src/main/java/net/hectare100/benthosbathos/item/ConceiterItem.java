package net.hectare100.benthosbathos.item;

import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.spells.CastSource;
import io.redspace.ironsspellbooks.api.spells.ISpellContainer;
import io.redspace.ironsspellbooks.api.spells.ISpellContainerMutable;
import io.redspace.ironsspellbooks.api.spells.SpellData;
import io.redspace.ironsspellbooks.registries.ComponentRegistry;
import net.hectare100.benthosbathos.entity.ConceiterProjectileEntity;
import net.hectare100.benthosbathos.registry.ModItems;
import net.hectare100.benthosbathos.registry.ModSpells;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.SimpleTier;

import java.util.List;

public class ConceiterItem extends SwordItem {

    private static final int MIN_THROW_CHARGE_TICKS = 5; // 0.25秒チャージで投擲可能

    // ネザライト同等性能で、修理素材を「アビスライトインゴット」のみに限定した専用Tier
    private static final Tier CONCEITER_TIER = new SimpleTier(
            BlockTags.INCORRECT_FOR_NETHERITE_TOOL,
            2031,
            9.0F,
            4.0F,
            15,
            () -> Ingredient.of(ModItems.ABYSSALITE_INGOT.get())
    );

    public ConceiterItem() {
        super(CONCEITER_TIER, new Properties()
                .stacksTo(1)
                .rarity(Rarity.EPIC)
                .fireResistant()
                .attributes(SwordItem.createAttributes(CONCEITER_TIER, 3, -2.5F)));
    }

    @Override
    public ItemStack getDefaultInstance() {
        ItemStack stack = super.getDefaultInstance();
        ensureSpellImbued(stack);
        return stack;
    }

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
            container.addSpell(ModSpells.WITHERING_LIGHTNING.get(), 1, true);
            stack.set(ComponentRegistry.SPELL_CONTAINER, container.toImmutable());
        }
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.SPEAR;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    // =========================================================================
    // 右クリック長押し開始：スニーク中なら魔法詠唱、非スニークなら投擲構え
    // =========================================================================
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        ensureSpellImbued(stack);

        if (player.isShiftKeyDown()) {
            // スニーク使用：内蔵魔法『凋落の稲妻』を発動
            ISpellContainer container = ISpellContainer.get(stack);
            if (container != null && !container.isEmpty()) {
                SpellData spellData = container.getSpellAtIndex(0);
                if (spellData != null && spellData != SpellData.EMPTY) {
                    AbstractSpell spell = spellData.getSpell();
                    if (spell.attemptInitiateCast(stack, spellData.getLevel(), level, player, CastSource.SWORD, true, hand.name())) {
                        player.startUsingItem(hand);
                        return InteractionResultHolder.consume(stack);
                    }
                }
            }
            return InteractionResultHolder.fail(stack);
        } else {
            // 通常使用：トライデント投擲の構えを開始（無限投擲）
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }
    }

    // =========================================================================
    // 右クリックを離したとき：非スニークの構え中であれば杭を投擲する
    // =========================================================================
    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity livingEntity, int timeLeft) {
        if (!(livingEntity instanceof Player player)) {
            return;
        }
        // スニーク詠唱開始後にキーを離した場合は投擲しない
        if (player.isShiftKeyDown()) {
            return;
        }

        int charge = this.getUseDuration(stack, livingEntity) - timeLeft;
        if (charge < MIN_THROW_CHARGE_TICKS) {
            return;
        }

        if (!level.isClientSide) {
            ConceiterProjectileEntity projectile = new ConceiterProjectileEntity(level, player);
            projectile.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, 2.6F, 1.0F);
            level.addFreshEntity(projectile);

            level.playSound(null, projectile, SoundEvents.TRIDENT_THROW.value(), SoundSource.PLAYERS, 1.0F, 0.9F);
        }

        player.awardStat(Stats.ITEM_USED.get(this));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        tooltipComponents.add(Component.translatable("item.benthosbathos.conceiter.desc")
                .withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.ITALIC));
        tooltipComponents.add(Component.translatable("item.benthosbathos.conceiter.throw_ability")
                .withStyle(ChatFormatting.GRAY));
        tooltipComponents.add(Component.translatable("item.benthosbathos.conceiter.spell_ability")
                .withStyle(ChatFormatting.GRAY));
        tooltipComponents.add(Component.translatable("item.benthosbathos.conceiter.boss_effect")
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
    }

    @Override
    public boolean isValidRepairItem(ItemStack toRepair, ItemStack repair) {
        return repair.is(ModItems.ABYSSALITE_INGOT.get());
    }
}