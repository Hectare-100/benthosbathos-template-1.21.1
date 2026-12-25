package net.hectare100.benthosbathos.item;

import io.redspace.ironsspellbooks.api.spells.SpellRarity;
import net.hectare100.benthosbathos.registry.ModDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;
import java.util.Locale;

public class RainbowParchmentItem extends Item {

    public static final String DEFAULT_RARITY = "common";

    public RainbowParchmentItem(Properties properties) {
        super(properties);
    }

    public static String getRarityKey(ItemStack stack) {
        String key = stack.get(ModDataComponents.PARCHMENT_RARITY.get());
        return (key == null || key.isEmpty()) ? DEFAULT_RARITY : key.toLowerCase(Locale.ROOT);
    }

    public static void setRarityKey(ItemStack stack, String rarityKey) {
        stack.set(ModDataComponents.PARCHMENT_RARITY.get(), rarityKey.toLowerCase(Locale.ROOT));
    }

    public static SpellRarity getSpellRarity(ItemStack stack) {
        return switch (getRarityKey(stack)) {
            case "uncommon" -> SpellRarity.UNCOMMON;
            case "rare" -> SpellRarity.RARE;
            case "epic" -> SpellRarity.EPIC;
            case "legendary" -> SpellRarity.LEGENDARY;
            default -> SpellRarity.COMMON;
        };
    }

    public static ItemStack createForRarity(Item item, SpellRarity rarity) {
        ItemStack stack = new ItemStack(item);
        setRarityKey(stack, rarity.name().toLowerCase(Locale.ROOT));
        return stack;
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            List<Component> tooltipComponents,
            TooltipFlag tooltipFlag
    ) {
        SpellRarity rarity = getSpellRarity(stack);
        tooltipComponents.add(
                Component.translatable("item.benthosbathos.rainbow_parchment.rarity", rarity.getDisplayName())
                        .withStyle(rarity.getChatFormatting())
        );
        tooltipComponents.add(
                Component.translatable("item.benthosbathos.rainbow_parchment.desc")
                        .withStyle(ChatFormatting.GRAY)
        );
    }
}