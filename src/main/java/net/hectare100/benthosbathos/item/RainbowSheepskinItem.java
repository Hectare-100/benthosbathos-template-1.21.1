package net.hectare100.benthosbathos.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

public class RainbowSheepskinItem extends Item {

    public RainbowSheepskinItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            List<Component> tooltipComponents,
            TooltipFlag tooltipFlag
    ) {
        tooltipComponents.add(
                Component.translatable("item.benthosbathos.rainbow_sheepskin.desc")
                        .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC)
        );
    }
}