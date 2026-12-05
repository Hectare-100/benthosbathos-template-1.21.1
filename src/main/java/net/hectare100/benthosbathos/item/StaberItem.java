package net.hectare100.benthosbathos.item;

import io.redspace.ironsspellbooks.api.registry.AttributeRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.spells.CastSource;
import io.redspace.ironsspellbooks.api.spells.ISpellContainer;
import io.redspace.ironsspellbooks.api.spells.ISpellContainerMutable;
import io.redspace.ironsspellbooks.api.spells.SpellData;
import io.redspace.ironsspellbooks.registries.ComponentRegistry;
import io.redspace.ironsspellbooks.registries.ItemRegistry;
import io.redspace.ironsspellbooks.util.ParticleHelper;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.event.StaberHandler;
import net.hectare100.benthosbathos.registry.ModSpells;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.SimpleTier;

import java.util.List;

public class StaberItem extends SwordItem {

    private static final int MIN_THRUST_CHARGE_TICKS = 5; // 0.25秒チャージで突進可能
    private static final int THRUST_COOLDOWN_TICKS = 20;  // 突進クールダウン 1.0秒

    // ネザライト同等性能で、修理素材を「血入りビン」のみに限定した専用Tier
    private static final Tier STABER_TIER = new SimpleTier(
            BlockTags.INCORRECT_FOR_NETHERITE_TOOL,
            2031,
            9.0F,
            4.0F,
            15,
            () -> Ingredient.of(ItemRegistry.BLOOD_VIAL.get())
    );

    public StaberItem() {
        super(STABER_TIER, new Properties()
                .stacksTo(1)
                .rarity(Rarity.EPIC)
                .fireResistant()
                .attributes(createStaberAttributes()));
    }

    private static ItemAttributeModifiers createStaberAttributes() {
        ItemAttributeModifiers base = SwordItem.createAttributes(STABER_TIER, 3, -2.4F);
        return base
                .withModifierAdded(
                        AttributeRegistry.BLOOD_SPELL_POWER,
                        new AttributeModifier(
                                ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "staber_blood_power"),
                                0.15D,
                                AttributeModifier.Operation.ADD_MULTIPLIED_BASE
                        ),
                        EquipmentSlotGroup.MAINHAND
                )
                .withModifierAdded(
                        AttributeRegistry.ELDRITCH_SPELL_POWER,
                        new AttributeModifier(
                                ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "staber_eldritch_power"),
                                0.05D,
                                AttributeModifier.Operation.ADD_MULTIPLIED_BASE
                        ),
                        EquipmentSlotGroup.MAINHAND
                );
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
            container.addSpell(ModSpells.ANCIENT_BLOOD_PACT.get(), 1, true);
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

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        ensureSpellImbued(stack);

        if (player.isShiftKeyDown()) {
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
            if (player.getCooldowns().isOnCooldown(this)) {
                return InteractionResultHolder.fail(stack);
            }
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity livingEntity, int timeLeft) {
        if (!(livingEntity instanceof Player player)) {
            return;
        }
        if (player.isShiftKeyDown()) {
            return;
        }
        if (player.getCooldowns().isOnCooldown(this)) {
            return;
        }

        int charge = this.getUseDuration(stack, livingEntity) - timeLeft;
        if (charge < MIN_THRUST_CHARGE_TICKS) {
            return;
        }

        Vec3 look = player.getLookAngle().normalize();
        double dashSpeed = 1.65D;
        double vy = Math.max(0.18D, look.y * 1.15D);
        player.setDeltaMovement(look.x * dashSpeed, vy, look.z * dashSpeed);
        player.hurtMarked = true;
        player.fallDistance = 0.0F;

        player.getCooldowns().addCooldown(this, THRUST_COOLDOWN_TICKS);
        player.swing(player.getUsedItemHand(), true);

        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            StaberHandler.startThrustDash(serverPlayer);

            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(
                        ParticleHelper.BLOOD,
                        player.getX(), player.getY() + 1.0, player.getZ(),
                        16, 0.35, 0.35, 0.35, 0.12
                );
            }
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.TRIDENT_RIPTIDE_2.value(), SoundSource.PLAYERS, 0.9F, 1.35F);
        }

        player.awardStat(Stats.ITEM_USED.get(this));
    }

    // =========================================================================
    // 通常攻撃のダメージを血魔法威力倍率に応じて増加させる
    // =========================================================================
    @Override
    public float getAttackDamageBonus(Entity target, float damage, DamageSource damageSource) {
        if (damageSource.getEntity() instanceof LivingEntity attacker
                && attacker.getAttributes().hasAttribute(AttributeRegistry.BLOOD_SPELL_POWER)) {
            double bloodPower = attacker.getAttributeValue(AttributeRegistry.BLOOD_SPELL_POWER);
            if (bloodPower > 1.0D) {
                // 血魔法威力100%超過分をそのまま基礎攻撃力に乗算（例：血魔法威力150%ならダメージ1.5倍）
                return (float) (damage * (bloodPower - 1.0D));
            }
        }
        return 0.0F;
    }



    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        tooltipComponents.add(Component.literal("「針穿血」の名を冠する禁忌の血槍").withStyle(ChatFormatting.DARK_RED, ChatFormatting.ITALIC));
        tooltipComponents.add(Component.literal("右クリック長押し(0.25秒)→離す：前方突進刺突").withStyle(ChatFormatting.GRAY));
        tooltipComponents.add(Component.literal("スニーク＋右クリック長押し：『古き血の契約』詠唱").withStyle(ChatFormatting.GRAY));
        tooltipComponents.add(Component.literal("契約中刺突：対象に『血の契約』(30秒後最大HP10%魔法ダメージ)").withStyle(ChatFormatting.RED));
        tooltipComponents.add(Component.literal("契約敵撃破：『満ちる血潮』獲得（最大3段階・武器固定呪縛）").withStyle(ChatFormatting.LIGHT_PURPLE));
        tooltipComponents.add(Component.literal("撃破時：周囲の敵に血のサクリファイス爆発を誘発").withStyle(ChatFormatting.DARK_PURPLE));
        tooltipComponents.add(Component.literal("血脈共振：近接攻撃力が血魔法威力に応じて上昇").withStyle(ChatFormatting.DARK_RED));
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
    }

    @Override
    public boolean isValidRepairItem(ItemStack toRepair, ItemStack repair) {
        return repair.is(ItemRegistry.BLOOD_VIAL.get());
    }
}