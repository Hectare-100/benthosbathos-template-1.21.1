package net.hectare100.benthosbathos.item;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.hectare100.benthosbathos.entity.innocent_abyss.InnocentAbyssCombatGoal;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;

public class AbyssAttackDebuggerItem extends Item {

    private static final String TAG_SELECTED_INDEX = "SelectedAttackIndex";
    private static final double BOSS_SEARCH_RADIUS = 64.0D;
    private static final double TARGET_SEARCH_RADIUS = 48.0D;

    @Nullable
    private static List<String> cachedAttackIds = null;

    public AbyssAttackDebuggerItem(Properties properties) {
        super(properties);
    }

    private static List<String> getAttackIds() {
        if (cachedAttackIds == null) {
            cachedAttackIds = InnocentAbyssCombatGoal.getRegisteredAttackIds();
        }
        return cachedAttackIds;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand) {
        ItemStack stack = player.getItemInHand(usedHand);

        if (player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                cycleAttack(stack, player);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
            triggerBossAttack(serverLevel, player, stack, null);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity interactionTarget, InteractionHand usedHand) {
        if (player.isShiftKeyDown()) {
            if (!player.level().isClientSide) {
                cycleAttack(stack, player);
            }
            return InteractionResult.sidedSuccess(player.level().isClientSide);
        }

        if (!player.level().isClientSide && player.level() instanceof ServerLevel serverLevel) {
            LivingEntity preferredTarget = (interactionTarget instanceof InnocentAbyssEntity) ? null : interactionTarget;
            triggerBossAttack(serverLevel, player, stack, preferredTarget);
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    private void cycleAttack(ItemStack stack, Player player) {
        List<String> ids = getAttackIds();
        if (ids.isEmpty()) {
            player.displayClientMessage(
                    Component.literal("登録されている攻撃技がありません").withStyle(ChatFormatting.RED),
                    true
            );
            return;
        }

        int nextIndex = (getSelectedIndex(stack, ids.size()) + 1) % ids.size();
        setSelectedIndex(stack, nextIndex);

        String attackId = ids.get(nextIndex);
        Component attackName = getAttackDisplayName(attackId);

        player.displayClientMessage(
                Component.literal("[" + (nextIndex + 1) + "/" + ids.size() + "] 選択技: ")
                        .withStyle(ChatFormatting.AQUA)
                        .append(attackName.copy().withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                        .append(Component.literal(" (" + attackId + ")").withStyle(ChatFormatting.GRAY)),
                true
        );

        player.level().playSound(
                null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS,
                0.7F, 1.35F
        );
    }

    private void triggerBossAttack(ServerLevel level, Player player, ItemStack stack, @Nullable LivingEntity explicitTarget) {
        InnocentAbyssEntity nearestBoss = findNearestBoss(level, player);
        if (nearestBoss == null) {
            player.displayClientMessage(
                    Component.literal("周囲 64m 以内に無垢なる深淵の分解者が見つかりません").withStyle(ChatFormatting.RED),
                    true
            );
            return;
        }

        LivingEntity targetMob = explicitTarget;
        if (targetMob == null || !targetMob.isAlive()) {
            targetMob = findNearestTargetMob(level, nearestBoss, player);
        }

        if (targetMob == null) {
            player.displayClientMessage(
                    Component.literal("対象にできる近くのモブが見つかりません（周囲にモブを召喚してください）").withStyle(ChatFormatting.RED),
                    true
            );
            return;
        }

        String attackId = getSelectedAttackId(stack);
        if (attackId.isEmpty()) {
            return;
        }

        boolean started = nearestBoss.forceTriggerAttack(attackId, targetMob);

        if (started) {
            Component attackName = getAttackDisplayName(attackId);
            player.displayClientMessage(
                    Component.literal("強制発動: ").withStyle(ChatFormatting.GREEN)
                            .append(attackName.copy().withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                            .append(Component.literal(" → 対象: ").withStyle(ChatFormatting.GRAY))
                            .append(targetMob.getDisplayName().copy().withStyle(ChatFormatting.YELLOW)),
                    true
            );
            level.playSound(
                    null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS,
                    0.8F, 1.2F
            );
        } else {
            player.displayClientMessage(
                    Component.literal("技ID '" + attackId + "' の発動に失敗しました").withStyle(ChatFormatting.RED),
                    true
            );
        }
    }

    @Nullable
    private InnocentAbyssEntity findNearestBoss(ServerLevel level, Player player) {
        AABB searchBox = player.getBoundingBox().inflate(BOSS_SEARCH_RADIUS);
        List<InnocentAbyssEntity> bosses = level.getEntitiesOfClass(
                InnocentAbyssEntity.class,
                searchBox,
                LivingEntity::isAlive
        );
        return bosses.stream()
                .min(Comparator.comparingDouble(b -> b.distanceToSqr(player)))
                .orElse(null);
    }

    @Nullable
    private LivingEntity findNearestTargetMob(ServerLevel level, InnocentAbyssEntity boss, Player player) {
        AABB bossArea = boss.getBoundingBox().inflate(TARGET_SEARCH_RADIUS);
        List<LivingEntity> mobsNearBoss = level.getEntitiesOfClass(
                LivingEntity.class,
                bossArea,
                e -> e.isAlive() && e != boss && !(e instanceof InnocentAbyssEntity) && !(e instanceof Player) && !boss.isAlliedTo(e)
        );
        if (!mobsNearBoss.isEmpty()) {
            return mobsNearBoss.stream()
                    .min(Comparator.comparingDouble(e -> e.distanceToSqr(boss)))
                    .orElse(null);
        }

        AABB playerArea = player.getBoundingBox().inflate(TARGET_SEARCH_RADIUS);
        List<LivingEntity> mobsNearPlayer = level.getEntitiesOfClass(
                LivingEntity.class,
                playerArea,
                e -> e.isAlive() && e != boss && !(e instanceof InnocentAbyssEntity) && !(e instanceof Player) && !boss.isAlliedTo(e)
        );
        return mobsNearPlayer.stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(player)))
                .orElse(null);
    }

    public static String getSelectedAttackId(ItemStack stack) {
        List<String> ids = getAttackIds();
        if (ids.isEmpty()) {
            return "";
        }
        int index = getSelectedIndex(stack, ids.size());
        return ids.get(index);
    }

    private static int getSelectedIndex(ItemStack stack, int size) {
        CustomData customData = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = customData.copyTag();
        int idx = tag.getInt(TAG_SELECTED_INDEX);
        if (idx < 0 || idx >= size) {
            return 0;
        }
        return idx;
    }

    private static void setSelectedIndex(ItemStack stack, int index) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(TAG_SELECTED_INDEX, index));
    }

    private static Component getAttackDisplayName(String attackId) {
        return Component.translatable("attack." + BenthosBathos.MODID + ".innocent_abyss." + attackId);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        String attackId = getSelectedAttackId(stack);
        tooltipComponents.add(
                Component.literal("選択中の技: ").withStyle(ChatFormatting.GRAY)
                        .append(getAttackDisplayName(attackId).copy().withStyle(ChatFormatting.GOLD))
        );
        tooltipComponents.add(
                Component.literal("ID: " + attackId).withStyle(ChatFormatting.DARK_GRAY)
        );
        tooltipComponents.add(
                Component.literal("スニーク+右クリック: 技切り替え").withStyle(ChatFormatting.AQUA)
        );
        tooltipComponents.add(
                Component.literal("右クリック: 近くのボスに強制発動").withStyle(ChatFormatting.GREEN)
        );
    }
}