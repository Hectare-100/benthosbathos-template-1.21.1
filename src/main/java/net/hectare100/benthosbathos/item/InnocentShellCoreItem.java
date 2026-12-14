package net.hectare100.benthosbathos.item;

import io.redspace.ironsspellbooks.api.magic.MagicData;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public class InnocentShellCoreItem extends Item {
    public static final float REQUIRED_MANA = 200.0F;

    public InnocentShellCoreItem() {
        super(new Item.Properties().stacksTo(16).rarity(Rarity.EPIC));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;

        BlockPos basePos = context.getClickedPos().relative(context.getClickedFace());
        Direction facing = player.getDirection();
        Direction right = facing.getClockWise();

        // ゲート形成に必要な空間（幅3×高さ4）が空いているか確認
        if (!canBuildGate(level, basePos, right)) {
            if (!level.isClientSide) {
                player.displayClientMessage(
                        Component.translatable("message.benthosbathos.gate_blocked").withStyle(ChatFormatting.RED),
                        true
                );
            }
            return InteractionResult.FAIL;
        }

        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            MagicData magicData = MagicData.getPlayerMagicData(serverPlayer);
            if (!serverPlayer.isCreative() && magicData.getMana() < REQUIRED_MANA) {
                serverPlayer.displayClientMessage(
                        Component.translatable("message.benthosbathos.not_enough_mana", (int) REQUIRED_MANA)
                                .withStyle(ChatFormatting.AQUA),
                        true
                );
                return InteractionResult.FAIL;
            }

            // マナとアイテムを消費してゲート構造物を生成
            if (!serverPlayer.isCreative()) {
                magicData.addMana(-REQUIRED_MANA);
                context.getItemInHand().shrink(1);
            }

            buildGateStructure(level, basePos, right);
            level.playSound(null, basePos, SoundEvents.END_PORTAL_SPAWN, SoundSource.BLOCKS, 0.9F, 1.15F);
            serverPlayer.displayClientMessage(
                    Component.translatable("message.benthosbathos.starfall_gate_opened").withStyle(ChatFormatting.LIGHT_PURPLE),
                    true
            );
        }

        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private boolean canBuildGate(Level level, BlockPos basePos, Direction right) {
        for (int w = -1; w <= 1; w++) {
            for (int h = 0; h <= 3; h++) {
                BlockPos checkPos = basePos.relative(right, w).above(h);
                if (!level.getBlockState(checkPos).canBeReplaced()) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * 幅3×高さ4の「星卸し」ゲート構造物を生成（外枠：海淵石、内側：星卸しの裂け目）
     */
    public static void buildGateStructure(Level level, BlockPos basePos, Direction right) {
        BlockState frame = ModBlocks.ABYSSAL_STONE.get().defaultBlockState();
        BlockState portal = ModBlocks.STARFALL_PORTAL.get().defaultBlockState();

        for (int w = -1; w <= 1; w++) {
            for (int h = 0; h <= 3; h++) {
                BlockPos target = basePos.relative(right, w).above(h);
                boolean isFrame = (w == -1 || w == 1 || h == 0 || h == 3);
                level.setBlock(target, isFrame ? frame : portal, Block.UPDATE_ALL);
            }
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.benthosbathos.innocent_shell_core.desc")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.benthosbathos.innocent_shell_core.use", (int) REQUIRED_MANA)
                .withStyle(ChatFormatting.AQUA));
        super.appendHoverText(stack, context, tooltip, flag);
    }
}