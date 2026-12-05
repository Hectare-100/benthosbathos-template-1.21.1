package net.hectare100.benthosbathos.item;

import net.hectare100.benthosbathos.util.ModTags;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.List;

public class DimensionalCompassItem extends Item {

    private static final int SEARCH_RADIUS_CHUNKS = 300; // 最大4,800ブロック先まで検索
    private static final int USE_COOLDOWN_TICKS = 30;    // 再使用クールダウン 1.5秒
    private static final DustParticleOptions ABYSS_TRAIL_DUST =
            new DustParticleOptions(new Vector3f(0.28F, 0.08F, 0.48F), 1.35F);

    public DimensionalCompassItem() {
        super(new Properties()
                .stacksTo(1)
                .rarity(Rarity.RARE));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (level instanceof ServerLevel serverLevel) {
            boolean forceRefresh = player.isShiftKeyDown();
            BlockPos targetPos = getOrFindSinkholePos(stack, serverLevel, player.blockPosition(), forceRefresh);

            if (targetPos != null) {
                spawnGuidingParticleStream(serverLevel, player, targetPos);

                double dist = Math.sqrt(player.blockPosition().distToCenterSqr(
                        targetPos.getX() + 0.5D, player.getY(), targetPos.getZ() + 0.5D));

                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.ENDER_EYE_LAUNCH, SoundSource.PLAYERS, 0.65F, 0.65F);
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.85F, 0.55F);

                if (forceRefresh) {
                    player.displayClientMessage(
                            Component.literal("異元の共鳴を再測定した（距離: 約" + (int) dist + "m）")
                                    .withStyle(ChatFormatting.DARK_PURPLE),
                            true
                    );
                }
            } else {
                // オーバーワールド以外や範囲内に存在しない場合
                serverLevel.sendParticles(
                        ParticleTypes.SMOKE,
                        player.getX(), player.getY() + 1.1D, player.getZ(),
                        12, 0.25D, 0.25D, 0.25D, 0.02D
                );
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.5F, 0.8F);
                player.displayClientMessage(
                        Component.literal("この次元では異元の気配を感じ取れない…")
                                .withStyle(ChatFormatting.GRAY),
                        true
                );
            }

            player.getCooldowns().addCooldown(this, USE_COOLDOWN_TICKS);
        }

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    /**
     * キャッシュされたダークネスシンクホール座標を取得し、未登録または再検索時は構造物タグから探索する
     */
    private BlockPos getOrFindSinkholePos(ItemStack stack, ServerLevel level, BlockPos origin, boolean forceRefresh) {
        String dimKey = level.dimension().location().toString();
        CustomData customData = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = customData.copyTag();

        if (!forceRefresh && tag.contains("TargetDim") && tag.getString("TargetDim").equals(dimKey) && tag.contains("TargetX")) {
            return new BlockPos(tag.getInt("TargetX"), tag.getInt("TargetY"), tag.getInt("TargetZ"));
        }

        BlockPos found = level.findNearestMapStructure(
                ModTags.Structures.DARKNESS_SINKHOLE,
                origin,
                SEARCH_RADIUS_CHUNKS,
                false
        );

        if (found != null) {
            tag.putString("TargetDim", dimKey);
            tag.putInt("TargetX", found.getX());
            tag.putInt("TargetY", found.getY());
            tag.putInt("TargetZ", found.getZ());
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }

        return found;
    }

    /**
     * 使用者の手元からダークネスシンクホールの方角へ進んでいくパーティクルの軌跡を生成する
     */
    private void spawnGuidingParticleStream(ServerLevel level, Player player, BlockPos targetPos) {
        Vec3 start = player.getEyePosition().add(0.0D, -0.25D, 0.0D);
        Vec3 targetCenter = new Vec3(targetPos.getX() + 0.5D, start.y, targetPos.getZ() + 0.5D);
        Vec3 toTarget = targetCenter.subtract(start);

        double horizontalDist = Math.hypot(toTarget.x, toTarget.z);
        if (horizontalDist < 1.0E-4D) {
            // すでに真上に到達している場合は周囲に渦を巻く演出
            level.sendParticles(ParticleTypes.REVERSE_PORTAL, start.x, start.y, start.z, 24, 0.6D, 0.5D, 0.6D, 0.05D);
            return;
        }

        Vec3 dir = new Vec3(toTarget.x / horizontalDist, 0.0D, toTarget.z / horizontalDist);
        double streamLength = Math.min(14.0D, horizontalDist);
        int steps = 28;

        for (int i = 1; i <= steps; i++) {
            double progress = (double) i / steps;
            double distAlong = streamLength * progress;

            // わずかに波打ちながら前方へ伸びる軌道
            double waveY = Math.sin(progress * Math.PI * 2.0D) * 0.18D + progress * 0.35D;
            Vec3 pos = start.add(dir.scale(distAlong)).add(0.0D, waveY, 0.0D);

            // 深淵の紫ダスト（位置固定の道標）
            level.sendParticles(
                    ABYSS_TRAIL_DUST,
                    pos.x, pos.y, pos.z,
                    1, 0.04D, 0.04D, 0.04D, 0.0D
            );

            // 進行方向へ流れるポータル粒子（count=0 で delta を速度ベクトルとして方向付け）
            if (i % 2 == 0) {
                double speed = 0.12D + progress * 0.18D;
                level.sendParticles(
                        ParticleTypes.REVERSE_PORTAL,
                        pos.x, pos.y, pos.z,
                        0,
                        dir.x * speed,
                        0.03D,
                        dir.z * speed,
                        1.0D
                );
            }
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        tooltipComponents.add(Component.literal("深淵に穿たれた異元の穴を指し示す羅針盤")
                .withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.ITALIC));
        tooltipComponents.add(Component.literal("右クリック：ダークネスシンクホールの方角へ導きの粒子を放つ")
                .withStyle(ChatFormatting.GRAY));
        tooltipComponents.add(Component.literal("スニーク＋右クリック：最寄りのシンクホールを再測定")
                .withStyle(ChatFormatting.DARK_GRAY));
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
    }
}