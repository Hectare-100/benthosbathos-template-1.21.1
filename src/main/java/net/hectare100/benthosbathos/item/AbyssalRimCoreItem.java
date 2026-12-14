package net.hectare100.benthosbathos.item;

import io.redspace.ironsspellbooks.api.magic.MagicData;
import net.hectare100.benthosbathos.entity.GateRitualEntity;
import net.hectare100.benthosbathos.registry.ModEntities;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.List;

public class AbyssalRimCoreItem extends Item {
    public static final float REQUIRED_MANA = 200.0F;

    public AbyssalRimCoreItem() {
        super(new Item.Properties().rarity(Rarity.EPIC));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;

        // クリックしたブロックの上面（地表）を儀式の中心にする
        BlockPos surfacePos = context.getClickedPos().relative(context.getClickedFace());

        // すでに近くで儀式が進行中なら重複発動を防止
        if (!level.getEntitiesOfClass(GateRitualEntity.class, new AABB(surfacePos).inflate(5.0)).isEmpty()) {
            return InteractionResult.FAIL;
        }

        if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
            MagicData magicData = MagicData.getPlayerMagicData(serverPlayer);
            if (!serverPlayer.isCreative() && magicData.getMana() < REQUIRED_MANA) {
                serverPlayer.displayClientMessage(
                        Component.translatable("message.benthosbathos.not_enough_mana", (int) REQUIRED_MANA)
                                .withStyle(ChatFormatting.AQUA),
                        true
                );
                return InteractionResult.FAIL;
            }

            ItemStack heldStack = context.getItemInHand();
            ItemStack visualStack = heldStack.copyWithCount(1);

            if (!serverPlayer.isCreative()) {
                magicData.addMana(-REQUIRED_MANA);
                heldStack.shrink(1);
            }

            // 地表の1.2ブロック上に浮遊する儀式エンティティを召喚
            GateRitualEntity ritual = new GateRitualEntity(ModEntities.GATE_RITUAL.get(), serverLevel);
            ritual.setPos(surfacePos.getX() + 0.5, surfacePos.getY() + 1.2, surfacePos.getZ() + 0.5);
            ritual.setCenterPos(surfacePos);
            ritual.setDisplayItem(visualStack);
            serverLevel.addFreshEntity(ritual);

            serverLevel.playSound(null, surfacePos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.35F);
        }

        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.benthosbathos.abyssal_rim_core.desc")
                .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        tooltip.add(Component.translatable("tooltip.benthosbathos.abyssal_rim_core.use", (int) REQUIRED_MANA)
                .withStyle(ChatFormatting.AQUA));
        super.appendHoverText(stack, context, tooltip, flag);
    }
}