package net.hectare100.benthosbathos.item;

import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.hectare100.benthosbathos.entity.SinkholeRitualEntity;
import net.hectare100.benthosbathos.registry.ModEntities;
import net.hectare100.benthosbathos.worldgen.BlackSeaCircleHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class CrimsonOceanChaliceItem extends Item {

    // シンクホール中心からの有効距離（半径 100m 以内）
    private static final double MAX_SUMMON_DISTANCE = 100.0D;
    // 長押しチャージ完了までの時間（80 tick = 4.0秒）
    private static final int CHARGE_DURATION_TICKS = 80;

    public CrimsonOceanChaliceItem(Properties properties) {
        super(properties);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return CHARGE_DURATION_TICKS;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (level instanceof ServerLevel serverLevel) {
            BlackSeaCircleHelper.SinkholeOrigin sinkhole = findValidSinkholeForPlayer(serverLevel, player);
            if (sinkhole == null) {
                player.displayClientMessage(
                        Component.translatable("message.benthosbathos.chalice.not_facing_sinkhole")
                                .withStyle(ChatFormatting.RED),
                        true
                );
                return InteractionResultHolder.fail(stack);
            }

            if (isBossOrRitualAlreadyActive(serverLevel, sinkhole)) {
                player.displayClientMessage(
                        Component.translatable("message.benthosbathos.chalice.already_active")
                                .withStyle(ChatFormatting.DARK_PURPLE),
                        true
                );
                return InteractionResultHolder.fail(stack);
            }
        }

        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity livingEntity, ItemStack stack, int remainingUseDuration) {
        if (!(livingEntity instanceof Player player) || !(level instanceof ServerLevel serverLevel)) {
            return;
        }

        int elapsed = CHARGE_DURATION_TICKS - remainingUseDuration;
        BlackSeaCircleHelper.SinkholeOrigin sinkhole = findValidSinkholeForPlayer(serverLevel, player);

        // チャージ中に100m外へ出た・またはシンクホールから視線を外した場合は中断
        if (sinkhole == null) {
            player.stopUsingItem();
            player.displayClientMessage(
                    Component.translatable("message.benthosbathos.chalice.interrupted")
                            .withStyle(ChatFormatting.GRAY),
                    true
            );
            return;
        }

        // チャージ中パーティクル（プレイヤーの手元からシンクホール中心へ赤い光の筋が飛ぶ）
        double targetX = sinkhole.centerX() + 0.5D;
        double targetY = 63.5D;
        double targetZ = sinkhole.centerZ() + 0.5D;
        Vec3 start = player.getEyePosition();
        Vec3 dir = new Vec3(targetX - start.x, targetY - start.y, targetZ - start.z);

        for (int i = 0; i < 3; i++) {
            double t = serverLevel.random.nextDouble() * 0.45D;
            serverLevel.sendParticles(ParticleTypes.CRIMSON_SPORE,
                    start.x + dir.x * t,
                    start.y + dir.y * t,
                    start.z + dir.z * t,
                    1, 0.12, 0.12, 0.12, 0.02);
        }

        // 1秒ごとに鼓動音＆進捗バー表示
        if (elapsed % 20 == 0 && elapsed > 0) {
            int percent = Mth.clamp((elapsed * 100) / CHARGE_DURATION_TICKS, 0, 100);
            player.displayClientMessage(
                    Component.translatable("message.benthosbathos.chalice.charging", percent)
                            .withStyle(ChatFormatting.DARK_RED),
                    true
            );
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 1.2F, 0.8F + (elapsed / 100.0F));
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity livingEntity) {
        if (!(livingEntity instanceof Player player) || !(level instanceof ServerLevel serverLevel)) {
            return stack;
        }

        BlackSeaCircleHelper.SinkholeOrigin sinkhole = findValidSinkholeForPlayer(serverLevel, player);
        if (sinkhole == null || isBossOrRitualAlreadyActive(serverLevel, sinkhole)) {
            return stack;
        }

        // シンクホール中心に召喚＆結界エンティティをスポーン
        SinkholeRitualEntity ritual = ModEntities.SINKHOLE_RITUAL.get().create(serverLevel);
        if (ritual != null) {
            ritual.initializeRitual(sinkhole.centerX(), sinkhole.centerZ(), sinkhole.sinkholeRadius());
            serverLevel.addFreshEntity(ritual);
        }

        player.displayClientMessage(
                Component.translatable("message.benthosbathos.chalice.summoned")
                        .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD),
                true
        );

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        return stack;
    }

    /**
     * プレイヤーがシンクホール中心から100m以内にあり、かつシンクホール方向を向いているかを判定
     */
    @Nullable
    private static BlackSeaCircleHelper.SinkholeOrigin findValidSinkholeForPlayer(ServerLevel level, Player player) {
        long worldSeed = level.getSeed();
        BlackSeaCircleHelper.syncWorldSeed(worldSeed);

        BlackSeaCircleHelper.SinkholeOrigin sinkhole = BlackSeaCircleHelper.findNearestSinkhole(
                player.getBlockX(),
                player.getBlockZ(),
                worldSeed,
                level.getChunkSource().getGenerator().getBiomeSource(),
                level.getChunkSource().randomState().sampler()
        );

        if (sinkhole == null) {
            return null;
        }

        double cx = sinkhole.centerX() + 0.5D;
        double cz = sinkhole.centerZ() + 0.5D;
        double dx = cx - player.getX();
        double dz = cz - player.getZ();
        double horizontalDist = Math.hypot(dx, dz);

        // 半径100m以内チェック
        if (horizontalDist > MAX_SUMMON_DISTANCE) {
            return null;
        }

        // すでに大穴の真上にいる場合は方向不問でOK
        if (horizontalDist <= sinkhole.sinkholeRadius() + 4.0D) {
            return sinkhole;
        }

        // 視線方向とシンクホール中心方向の水平内積で「シンクホールの方を見ているか」を判定（前方約45度以内）
        Vec3 look = player.getLookAngle();
        double lookHorizLen = Math.hypot(look.x, look.z);
        if (lookHorizLen < 0.05D) {
            return null;
        }

        double dot = (look.x / lookHorizLen) * (dx / horizontalDist)
                + (look.z / lookHorizLen) * (dz / horizontalDist);
        return (dot >= 0.70D) ? sinkhole : null;
    }

    /**
     * すでに同じシンクホールで召喚儀式または無垢なる深淵が活動中かチェック
     */
    private static boolean isBossOrRitualAlreadyActive(ServerLevel level, BlackSeaCircleHelper.SinkholeOrigin sinkhole) {
        double cx = sinkhole.centerX() + 0.5D;
        double cz = sinkhole.centerZ() + 0.5D;
        AABB area = new AABB(cx - 120.0, -64.0, cz - 120.0, cx + 120.0, 200.0, cz + 120.0);

        List<SinkholeRitualEntity> rituals = level.getEntitiesOfClass(SinkholeRitualEntity.class, area, Entity::isAlive);
        if (!rituals.isEmpty()) {
            return true;
        }

        List<InnocentAbyssEntity> bosses = level.getEntitiesOfClass(InnocentAbyssEntity.class, area, Entity::isAlive);
        return !bosses.isEmpty();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        tooltipComponents.add(Component.translatable("item.benthosbathos.crimson_ocean_chalice.desc")
                .withStyle(ChatFormatting.DARK_RED));
        tooltipComponents.add(Component.translatable("item.benthosbathos.crimson_ocean_chalice.usage")
                .withStyle(ChatFormatting.GRAY));
    }
}