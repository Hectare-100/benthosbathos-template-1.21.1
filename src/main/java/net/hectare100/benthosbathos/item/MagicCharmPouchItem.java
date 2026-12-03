package net.hectare100.benthosbathos.item;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import io.redspace.ironsspellbooks.item.UpgradeOrbItem;
import io.redspace.ironsspellbooks.item.armor.UpgradeOrbType;
import io.redspace.ironsspellbooks.registries.ComponentRegistry;
import net.hectare100.benthosbathos.registry.ModDataComponents;
import net.hectare100.benthosbathos.registry.ModDataComponents.CharmPouchData;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.type.capability.ICurioItem;

import java.util.*;

public class MagicCharmPouchItem extends Item implements ICurioItem {
    public static final int MAX_RUNES = 5;

    private static final ResourceKey<Registry<UpgradeOrbType>> UPGRADE_ORB_REGISTRY =
            ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "upgrade_orb_type"));

    // ルーンItem -> 対応するUpgradeOrbのItemStack（Component付き）のキャッシュ
    private static Map<Item, ItemStack> RUNE_TO_ORB_CACHE = null;

    public MagicCharmPouchItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    private static CharmPouchData getData(ItemStack stack) {
        return stack.getOrDefault(ModDataComponents.CHARM_POUCH_DATA.get(), CharmPouchData.EMPTY);
    }

    private static void setData(ItemStack stack, CharmPouchData data) {
        stack.set(ModDataComponents.CHARM_POUCH_DATA.get(), data);
    }

    // 1. 手に持って虚空をクリックしたときに開封/封印を切り替える
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        HitResult hitResult = getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE);
        if (hitResult.getType() != HitResult.Type.MISS) {
            return InteractionResultHolder.pass(stack);
        }

        if (!level.isClientSide) {
            CharmPouchData current = getData(stack);
            boolean nextSealed = !current.sealed();
            setData(stack, new CharmPouchData(nextSealed, current.runes()));

            if (nextSealed) {
                level.playSound(null, player.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 0.8F, 1.3F);
                player.displayClientMessage(Component.translatable("message.benthosbathos.pouch_sealed").withStyle(ChatFormatting.DARK_PURPLE), true);
            } else {
                level.playSound(null, player.blockPosition(), SoundEvents.BUNDLE_DROP_CONTENTS, SoundSource.PLAYERS, 0.8F, 1.0F);
                player.displayClientMessage(Component.translatable("message.benthosbathos.pouch_unsealed").withStyle(ChatFormatting.AQUA), true);
            }
        }

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    // 2. バンドル風のアイテム出し入れ（カーソルにアイテムを持って袋をクリック）
    @Override
    public boolean overrideStackedOnOther(ItemStack pouch, Slot slot, ClickAction action, Player player) {
        if (action != ClickAction.SECONDARY) return false;

        CharmPouchData data = getData(pouch);
        if (data.sealed()) {
            return false;
        }

        ItemStack slotStack = slot.getItem();
        List<ItemStack> runes = new ArrayList<>(data.runes());

        if (slotStack.isEmpty()) {
            if (!runes.isEmpty()) {
                ItemStack removed = runes.remove(runes.size() - 1);
                ItemStack remainder = slot.safeInsert(removed);
                if (!remainder.isEmpty()) {
                    runes.add(remainder);
                } else {
                    player.playSound(SoundEvents.BUNDLE_REMOVE_ONE, 0.8F, 0.8F + player.level().getRandom().nextFloat() * 0.4F);
                }
                setData(pouch, new CharmPouchData(false, runes));
                return true;
            }
        } else if (isValidRune(slotStack, player.level()) && runes.size() < MAX_RUNES) {
            ItemStack taken = slot.safeTake(slotStack.getCount(), 1, player);
            if (!taken.isEmpty()) {
                runes.add(taken.copyWithCount(1));
                setData(pouch, new CharmPouchData(false, runes));
                player.playSound(SoundEvents.BUNDLE_INSERT, 0.8F, 0.8F + player.level().getRandom().nextFloat() * 0.4F);
                return true;
            }
        }
        return false;
    }

    // 3. バンドル風のアイテム出し入れ（袋に対してアイテムを持ってクリック / 右クリック取り出し）
    @Override
    public boolean overrideOtherStackedOnMe(ItemStack pouch, ItemStack carried, Slot slot, ClickAction action, Player player, SlotAccess access) {
        if (action != ClickAction.SECONDARY || !slot.allowModification(player)) return false;

        CharmPouchData data = getData(pouch);
        if (data.sealed()) {
            return false;
        }

        List<ItemStack> runes = new ArrayList<>(data.runes());

        if (carried.isEmpty()) {
            if (!runes.isEmpty()) {
                ItemStack removed = runes.remove(runes.size() - 1);
                access.set(removed);
                setData(pouch, new CharmPouchData(false, runes));
                player.playSound(SoundEvents.BUNDLE_REMOVE_ONE, 0.8F, 0.8F + player.level().getRandom().nextFloat() * 0.4F);
                return true;
            }
        } else if (isValidRune(carried, player.level()) && runes.size() < MAX_RUNES) {
            runes.add(carried.copyWithCount(1));
            carried.shrink(1);
            setData(pouch, new CharmPouchData(false, runes));
            player.playSound(SoundEvents.BUNDLE_INSERT, 0.8F, 0.8F + player.level().getRandom().nextFloat() * 0.4F);
            return true;
        }
        return false;
    }

    // 4. Curios連携：封印状態でのみ装備可能
    @Override
    public boolean canEquip(SlotContext slotContext, ItemStack stack) {
        return getData(stack).sealed();
    }

    // 5. Curios連携：封印状態で装備中、収納された全ルーンのアップグレードオーブ効果を合算付与
    @Override
    public Multimap<Holder<Attribute>, AttributeModifier> getAttributeModifiers(SlotContext slotContext, ResourceLocation id, ItemStack stack) {
        Multimap<Holder<Attribute>, AttributeModifier> modifiers = HashMultimap.create();
        CharmPouchData data = getData(stack);

        if (!data.sealed() || data.runes().isEmpty()) {
            return modifiers;
        }

        Level level = slotContext.entity() != null ? slotContext.entity().level() : null;
        if (level == null) return modifiers;

        Map<Holder<Attribute>, Map<AttributeModifier.Operation, Double>> summed = new HashMap<>();

        for (ItemStack runeStack : data.runes()) {
            ItemStack orbStack = getOrbStackForRune(runeStack.getItem(), level);
            if (!orbStack.isEmpty()) {
                ResourceKey<UpgradeOrbType> orbKey = orbStack.get(ComponentRegistry.UPGRADE_ORB_TYPE.get());
                if (orbKey != null) {
                    UpgradeOrbType orbType = level.registryAccess()
                            .registry(UPGRADE_ORB_REGISTRY)
                            .flatMap(reg -> reg.getOptional(orbKey))
                            .orElse(null);
                    if (orbType != null) {
                        Holder<Attribute> attr = orbType.attribute();
                        AttributeModifier.Operation op = orbType.operation();
                        double amount = orbType.amount();

                        summed.computeIfAbsent(attr, k -> new EnumMap<>(AttributeModifier.Operation.class))
                                .merge(op, amount, Double::sum);
                    }
                }
            }
        }

        int index = 0;
        for (var attrEntry : summed.entrySet()) {
            Holder<Attribute> attr = attrEntry.getKey();
            for (var opEntry : attrEntry.getValue().entrySet()) {
                ResourceLocation modId = ResourceLocation.fromNamespaceAndPath(
                        "benthosbathos",
                        "charm_pouch_" + slotContext.identifier() + "_" + slotContext.index() + "_" + (index++)
                );
                modifiers.put(attr, new AttributeModifier(modId, opEntry.getValue(), opEntry.getKey()));
            }
        }

        return modifiers;
    }

    // 6. ツールチップ表示
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        CharmPouchData data = getData(stack);

        if (data.sealed()) {
            tooltip.add(Component.translatable("tooltip.benthosbathos.pouch.state_sealed").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD));
        } else {
            tooltip.add(Component.translatable("tooltip.benthosbathos.pouch.state_unsealed").withStyle(ChatFormatting.AQUA));
            tooltip.add(Component.translatable("tooltip.benthosbathos.pouch.hint").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        }

        tooltip.add(Component.translatable("tooltip.benthosbathos.pouch.capacity", data.runes().size(), MAX_RUNES)
                .withStyle(ChatFormatting.GRAY));

        for (ItemStack rune : data.runes()) {
            tooltip.add(Component.literal(" ・").append(rune.getHoverName()).withStyle(ChatFormatting.LIGHT_PURPLE));
        }

        super.appendHoverText(stack, context, tooltip, flag);
    }

    public static boolean isValidRune(ItemStack stack, Level level) {
        if (stack.isEmpty() || level == null) return false;
        return !getOrbStackForRune(stack.getItem(), level).isEmpty();
    }

    public static ItemStack getOrbStackForRune(Item runeItem, Level level) {
        if (RUNE_TO_ORB_CACHE == null) {
            RUNE_TO_ORB_CACHE = buildRuneToOrbMap(level);
        }
        return RUNE_TO_ORB_CACHE.getOrDefault(runeItem, ItemStack.EMPTY);
    }

    private static Map<Item, ItemStack> buildRuneToOrbMap(Level level) {
        Map<Item, ItemStack> map = new HashMap<>();
        if (level == null) return map;

        for (RecipeHolder<CraftingRecipe> holder : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            CraftingRecipe recipe = holder.value();
            ItemStack result = recipe.getResultItem(level.registryAccess());
            if (result.getItem() instanceof UpgradeOrbItem) {
                for (Ingredient ing : recipe.getIngredients()) {
                    for (ItemStack matching : ing.getItems()) {
                        if (!(matching.getItem() instanceof UpgradeOrbItem)) {
                            map.put(matching.getItem(), result.copy());
                        }
                    }
                }
            }
        }
        return map;
    }
}