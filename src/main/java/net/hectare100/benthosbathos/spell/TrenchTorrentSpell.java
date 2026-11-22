package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.registry.AttributeRegistry;
import io.redspace.ironsspellbooks.api.spells.*;
import io.redspace.ironsspellbooks.api.util.Utils;
import io.redspace.ironsspellbooks.capabilities.magic.MagicManager;
import io.redspace.ironsspellbooks.capabilities.magic.PlayerCooldowns;
import io.redspace.ironsspellbooks.network.SyncManaPacket;
import net.hectare100.benthosbathos.registry.ModSchools;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TrenchTorrentSpell extends AbstractSpell {
    private final ResourceLocation spellId = ResourceLocation.fromNamespaceAndPath("benthosbathos", "trench_torrent");

    // onCast と onServerCastComplete の間で排水率を受け渡すマップ
    private final Map<UUID, Float> pendingRefundRatios = new ConcurrentHashMap<>();

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.COMMON)
            .setSchoolResource(ModSchools.BENTHOS_BATHOS.getId())
            .setMaxLevel(5)
            .setCooldownSeconds(2)
            .build();

    public TrenchTorrentSpell() {
        this.baseManaCost = 30;
        this.manaCostPerLevel = 15;
        this.baseSpellPower = 3;      // Lv1で 3x3x3 スタート
        this.spellPowerPerLevel = 2;  // レベルごとに +2（3 -> 5 -> 7 -> 9 -> 11）
        this.castTime = 0;            // 即時発動（CastType.INSTANT）
    }

    @Override
    public boolean allowCrafting() {
        return true;
    }

    @Override
    public SchoolType getSchoolType() {
        return ModSchools.BENTHOS_BATHOS.get();
    }

    @Override
    public ResourceLocation getSpellResource() {
        return spellId;
    }

    @Override
    public DefaultConfig getDefaultConfig() {
        return defaultConfig;
    }

    @Override
    public CastType getCastType() {
        return CastType.INSTANT;
    }

    @Override
    public Optional<SoundEvent> getCastFinishSound() {
        return Optional.empty();
    }

    // 発動前チェック：スニーク時は周囲に液体がなければ失敗、通常時は視線先にターゲットがなければ失敗
    @Override
    public boolean checkPreCastConditions(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData) {
        if (isSelfCenteredMode(entity)) {
            if (!hasLiquidAroundSelf(level, spellLevel, entity)) {
                if (entity instanceof ServerPlayer serverPlayer) {
                    serverPlayer.displayClientMessage(
                            Component.literal("周囲に除去できる液体がありません").withStyle(ChatFormatting.RED),
                            true
                    );
                }
                return false;
            }
            return true;
        }

        BlockHitResult hitResult = raycastWithFluids(level, entity, getReach(spellLevel));
        if (hitResult.getType() != HitResult.Type.BLOCK) {
            if (entity instanceof ServerPlayer serverPlayer) {
                serverPlayer.displayClientMessage(
                        Component.translatable("ui.irons_spellbooks.cast_error_target").withStyle(ChatFormatting.RED),
                        true
                );
            }
            return false;
        }
        return true;
    }

    @Override
    public void onCast(Level level, int spellLevel, LivingEntity entity, CastSource castSource, MagicData playerMagicData) {
        if (!level.isClientSide) {
            boolean selfMode = isSelfCenteredMode(entity);
            int size = getCubeSize(spellLevel, entity);
            int minOffset = -(size / 2);
            int maxOffset = minOffset + size - 1;

            int removedCount = 0;
            int maxBlocks = size * size * size;
            Vec3 effectCenter = null;
            BlockPos.MutableBlockPos targetPos = new BlockPos.MutableBlockPos();

            if (selfMode) {
                // --- スニーク時：自分を中心とした立方体範囲 ---
                BlockPos centerPos = getSelfCenterPos(entity);
                effectCenter = Vec3.atCenterOf(centerPos);

                for (int dx = minOffset; dx <= maxOffset; dx++) {
                    for (int dy = minOffset; dy <= maxOffset; dy++) {
                        for (int dz = minOffset; dz <= maxOffset; dz++) {
                            targetPos.set(centerPos.getX() + dx, centerPos.getY() + dy, centerPos.getZ() + dz);
                            if (tryDrainBlock(level, targetPos)) {
                                removedCount++;
                            }
                        }
                    }
                }
            } else {
                // --- 通常時：視線先のブロックを起点に奥側への立方体範囲 ---
                BlockHitResult hitResult = raycastWithFluids(level, entity, getReach(spellLevel));
                if (hitResult.getType() == HitResult.Type.BLOCK) {
                    BlockPos startPos = hitResult.getBlockPos();
                    Direction depthDir = hitResult.getDirection().getOpposite();
                    effectCenter = Vec3.atCenterOf(startPos.relative(depthDir, size / 2));

                    for (int d = 0; d < size; d++) {
                        for (int u = minOffset; u <= maxOffset; u++) {
                            for (int v = minOffset; v <= maxOffset; v++) {
                                setCubicPosition(targetPos, startPos, depthDir, d, u, v);
                                if (tryDrainBlock(level, targetPos)) {
                                    removedCount++;
                                }
                            }
                        }
                    }
                }
            }

            // 演出（サウンド＆パーティクル）
            if (effectCenter != null && level instanceof ServerLevel serverLevel) {
                level.playSound(null, effectCenter.x, effectCenter.y, effectCenter.z,
                        SoundEvents.PLAYER_SPLASH_HIGH_SPEED, SoundSource.PLAYERS, 1.0f, 0.75f);
                level.playSound(null, effectCenter.x, effectCenter.y, effectCenter.z,
                        SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.PLAYERS, 1.1f, 0.9f);

                int particleCount = Math.min(80, Math.max(12, removedCount / 2));
                double spread = size * 0.45;
                serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, effectCenter.x, effectCenter.y, effectCenter.z, particleCount, spread, spread, spread, 0.08);
                serverLevel.sendParticles(ParticleTypes.CLOUD, effectCenter.x, effectCenter.y, effectCenter.z, particleCount / 2, spread, spread, spread, 0.05);
            }

            // 置き換えた割合に応じたマナ回復＆クールダウンスキップ予約
            if (removedCount > 0 && castSource != CastSource.SCROLL && entity instanceof ServerPlayer serverPlayer) {
                float ratio = Math.min(1.0f, (float) removedCount / maxBlocks);
                pendingRefundRatios.put(serverPlayer.getUUID(), ratio);

                int manaCost = getManaCost(spellLevel);
                boolean isBonus = ratio >= 0.5f;

                // 50%以上なら「排水率 × 魔法レベル × 必要マナ」のボーナスマナ、50%未満なら通常の割合還元
                float refundMana = isBonus
                        ? getBonusMana(spellLevel, ratio)
                        : (ratio * manaCost);

                float maxMana = (float) serverPlayer.getAttributeValue(AttributeRegistry.MAX_MANA);
                float newMana = Math.min(playerMagicData.getMana() + refundMana, maxMana + manaCost);
                playerMagicData.setMana(newMana);
                PacketDistributor.sendToPlayer(serverPlayer, new SyncManaPacket(playerMagicData));

                int percent = Math.round(ratio * 100.0f);
                if (removedCount >= maxBlocks) {
                    // 100%完全排水（ゴールド表示＋経験値音）
                    level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                            SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.4f);
                    serverPlayer.displayClientMessage(
                            Component.literal(String.format("★完全排水 (100%%) : ボーナスマナ+%d & CDスキップ", Math.round(refundMana)))
                                    .withStyle(ChatFormatting.GOLD),
                            true
                    );
                } else if (isBonus) {
                    // 50%以上〜99%（明るいアクア表示＋軽めの達成音）
                    level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                            SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.45f, 1.1f);
                    serverPlayer.displayClientMessage(
                            Component.literal(String.format("◆高効率排水 %d%% (%d/%d) : ボーナスマナ+%.1f / CD-%d%%", percent, removedCount, maxBlocks, refundMana, percent))
                                    .withStyle(ChatFormatting.AQUA),
                            true
                    );
                } else {
                    // 50%未満（通常のダークアクア表示）
                    serverPlayer.displayClientMessage(
                            Component.literal(String.format("排水率 %d%% (%d/%d) : マナ+%.1f / CD-%d%%", percent, removedCount, maxBlocks, refundMana, percent))
                                    .withStyle(ChatFormatting.DARK_AQUA),
                            true
                    );
                }
            }
        }

        super.onCast(level, spellLevel, entity, castSource, playerMagicData);
    }

    // クールダウンが付与された直後に呼ばれるメソッドで、排水率に応じてクールダウンを短縮・解除する
    @Override
    public void onServerCastComplete(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData, boolean cancelled) {
        super.onServerCastComplete(level, spellLevel, entity, playerMagicData, cancelled);

        if (!level.isClientSide && entity instanceof ServerPlayer serverPlayer) {
            Float ratio = pendingRefundRatios.remove(serverPlayer.getUUID());
            if (!cancelled && ratio != null && ratio > 0.0f) {
                int fullCooldown = MagicManager.getEffectiveSpellCooldown(this, serverPlayer, playerMagicData.getCastSource());
                int remainingCooldown = Math.round(fullCooldown * (1.0f - ratio));

                PlayerCooldowns cooldowns = playerMagicData.getPlayerCooldowns();
                if (remainingCooldown <= 0) {
                    cooldowns.removeCooldown(getSpellId());
                } else {
                    cooldowns.addCooldown(getSpellId(), remainingCooldown);
                }
                cooldowns.syncToPlayer(serverPlayer);
            }
        }
    }

    // --- 判定・ブロック置換ヘルパー ---

    // 水中泳ぎ中のShift押下も確実に検知する
    private boolean isSelfCenteredMode(LivingEntity entity) {
        return entity.isShiftKeyDown() || entity.isCrouching();
    }

    private BlockPos getSelfCenterPos(LivingEntity entity) {
        return BlockPos.containing(entity.getX(), entity.getY() + 0.5, entity.getZ());
    }

    // 自分中心の範囲内に除去可能な液体が1つでも存在するか確認
    private boolean hasLiquidAroundSelf(Level level, int spellLevel, LivingEntity entity) {
        BlockPos centerPos = getSelfCenterPos(entity);
        int size = getCubeSize(spellLevel, entity);
        int minOffset = -(size / 2);
        int maxOffset = minOffset + size - 1;
        BlockPos.MutableBlockPos checkPos = new BlockPos.MutableBlockPos();

        for (int dx = minOffset; dx <= maxOffset; dx++) {
            for (int dy = minOffset; dy <= maxOffset; dy++) {
                for (int dz = minOffset; dz <= maxOffset; dz++) {
                    checkPos.set(centerPos.getX() + dx, centerPos.getY() + dy, centerPos.getZ() + dz);
                    if (level.isInWorldBounds(checkPos) && isRemovableFluidBlock(level.getBlockState(checkPos))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // 液体タグを持つ流体または水没ブロックであるか判定
    private boolean isRemovableFluidBlock(BlockState state) {
        FluidState fluidState = state.getFluidState();
        if (fluidState.isEmpty() || fluidState.getTags().findAny().isEmpty()) {
            return false;
        }
        boolean isWaterlogged = state.hasProperty(BlockStateProperties.WATERLOGGED)
                && state.getValue(BlockStateProperties.WATERLOGGED);
        return isWaterlogged || state.getBlock() instanceof LiquidBlock || state.canBeReplaced();
    }

    // 指定座標の液体を空気へ置換する（置換できたら true）
    private boolean tryDrainBlock(Level level, BlockPos pos) {
        if (!level.isInWorldBounds(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (!isRemovableFluidBlock(state)) {
            return false;
        }

        if (state.hasProperty(BlockStateProperties.WATERLOGGED)
                && state.getValue(BlockStateProperties.WATERLOGGED)) {
            level.setBlock(pos, state.setValue(BlockStateProperties.WATERLOGGED, false), Block.UPDATE_CLIENTS);
            return true;
        } else if (state.getBlock() instanceof LiquidBlock || state.canBeReplaced()) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            return true;
        }
        return false;
    }

    // 液体を含めて視線先のブロックを検出するレイキャスト
    private BlockHitResult raycastWithFluids(Level level, LivingEntity entity, double reach) {
        Vec3 eyePos = entity.getEyePosition(1.0F);
        Vec3 lookVec = entity.getViewVector(1.0F);
        Vec3 endPos = eyePos.add(lookVec.scale(reach));
        return level.clip(new ClipContext(eyePos, endPos, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, entity));
    }

    // 視線の向きに応じた立方体座標の計算
    private void setCubicPosition(BlockPos.MutableBlockPos pos, BlockPos origin, Direction depthDir, int depth, int u, int v) {
        switch (depthDir.getAxis()) {
            case X -> pos.set(
                    origin.getX() + depth * depthDir.getStepX(),
                    origin.getY() + u,
                    origin.getZ() + v
            );
            case Y -> pos.set(
                    origin.getX() + u,
                    origin.getY() + depth * depthDir.getStepY(),
                    origin.getZ() + v
            );
            case Z -> pos.set(
                    origin.getX() + u,
                    origin.getY() + v,
                    origin.getZ() + depth * depthDir.getStepZ()
            );
        }
    }

    // --- 数値計算ヘルパー ---

    // 魔法威力ベースで立方体の一辺の長さを計算（Lv1: 3x3x3 スタート）
    private int getCubeSize(int spellLevel, LivingEntity entity) {
        float power = getSpellPower(spellLevel, entity);
        return Mth.clamp(Math.round(power), 3, 25);
    }

    // 視線射程距離（Lv1: 10m ～ Lv5: 18m）
    private double getReach(int spellLevel) {
        return 8.0 + (spellLevel * 2.0);
    }

    // ボーナスマナ計算（排水率 × 魔法レベル × 必要マナ）
    private float getBonusMana(int spellLevel, float ratio) {
        return ratio * spellLevel * getManaCost(spellLevel);
    }

    @Override
    public List<MutableComponent> getUniqueInfo(int spellLevel, LivingEntity caster) {
        int size = getCubeSize(spellLevel, caster);
        float halfBonus = getBonusMana(spellLevel, 0.5f);   // 50%排水時のボーナスマナ
        float fullBonus = getBonusMana(spellLevel, 1.0f);   // 100%排水時のボーナスマナ

        return List.of(
                Component.literal(size + "x" + size + "x" + size + " ブロック"),
                Component.translatable("ui.irons_spellbooks.distance", Utils.stringTruncation(getReach(spellLevel), 1)),
                Component.literal("50%ボーナス: +" + Utils.stringTruncation(halfBonus, 1) + " マナ").withStyle(ChatFormatting.AQUA),
                Component.literal("100%ボーナス: +" + Utils.stringTruncation(fullBonus, 1) + " マナ").withStyle(ChatFormatting.GOLD)
        );
    }
}