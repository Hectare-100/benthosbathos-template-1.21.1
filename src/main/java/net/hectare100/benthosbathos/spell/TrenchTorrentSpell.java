package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.registry.AttributeRegistry;
import io.redspace.ironsspellbooks.api.spells.*;
import io.redspace.ironsspellbooks.api.util.Utils;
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
import java.util.Optional;

public class TrenchTorrentSpell extends AbstractSpell {
    private final ResourceLocation spellId = ResourceLocation.fromNamespaceAndPath("benthosbathos", "trench_torrent");

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.COMMON)
            .setSchoolResource(ModSchools.BENTHOS_BATHOS.getId())
            .setMaxLevel(5)
            .setCooldownSeconds(2)
            .build();

    public TrenchTorrentSpell() {
        this.baseManaCost = 30;
        this.manaCostPerLevel = 15;
        this.baseSpellPower = 1;
        this.spellPowerPerLevel = 2;
        this.castTime = 0; // 即時発動（CastType.INSTANT）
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

    // 視線先にブロックまたは液体がない場合（空を向いている場合）は不発にしてマナ消費を防ぐ
    @Override
    public boolean checkPreCastConditions(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData) {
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
        BlockHitResult hitResult = raycastWithFluids(level, entity, getReach(spellLevel));

        if (!level.isClientSide && hitResult.getType() == HitResult.Type.BLOCK) {
            BlockPos startPos = hitResult.getBlockPos();
            // 当たった面から奥側（視線の進行方向）へ向かって立方体を展開
            Direction depthDir = hitResult.getDirection().getOpposite();
            int size = getCubeSize(spellLevel);
            int minOffset = -(size / 2);
            int maxOffset = minOffset + size - 1;

            int removedCount = 0;
            int maxBlocks = size * size * size;
            BlockPos.MutableBlockPos targetPos = new BlockPos.MutableBlockPos();

            for (int d = 0; d < size; d++) {
                for (int u = minOffset; u <= maxOffset; u++) {
                    for (int v = minOffset; v <= maxOffset; v++) {
                        setCubicPosition(targetPos, startPos, depthDir, d, u, v);

                        if (!level.isInWorldBounds(targetPos)) {
                            continue;
                        }

                        BlockState state = level.getBlockState(targetPos);
                        FluidState fluidState = state.getFluidState();

                        // 液体タグを持つ流体が含まれているか判定
                        if (!fluidState.isEmpty() && fluidState.getTags().findAny().isPresent()) {
                            // 1. 水没ブロック（階段・ハーフブロック・チェスト等）はブロックを壊さず水だけ抜く
                            if (state.hasProperty(BlockStateProperties.WATERLOGGED)
                                    && state.getValue(BlockStateProperties.WATERLOGGED)) {
                                level.setBlock(
                                        targetPos,
                                        state.setValue(BlockStateProperties.WATERLOGGED, false),
                                        Block.UPDATE_CLIENTS
                                );
                                removedCount++;
                            }
                            // 2. 純粋な液体ブロック、または置き換え可能な水中植物・気泡柱を空気に置換
                            else if (state.getBlock() instanceof LiquidBlock || state.canBeReplaced()) {
                                // Block.UPDATE_CLIENTS (2) を使うことで、周囲の水が即座に雪崩れ込まず水中空間を維持できる
                                level.setBlock(targetPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                                removedCount++;
                            }
                        }
                    }
                }
            }

            // 演出（サウンド＆パーティクル）
            if (level instanceof ServerLevel serverLevel) {
                Vec3 center = Vec3.atCenterOf(startPos.relative(depthDir, size / 2));
                level.playSound(null, center.x, center.y, center.z,
                        SoundEvents.PLAYER_SPLASH_HIGH_SPEED, SoundSource.PLAYERS, 1.0f, 0.75f);
                level.playSound(null, center.x, center.y, center.z,
                        SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.PLAYERS, 1.1f, 0.9f);

                int particleCount = Math.min(80, Math.max(12, removedCount / 2));
                double spread = size * 0.45;
                serverLevel.sendParticles(ParticleTypes.BUBBLE_POP, center.x, center.y, center.z, particleCount, spread, spread, spread, 0.08);
                serverLevel.sendParticles(ParticleTypes.CLOUD, center.x, center.y, center.z, particleCount / 2, spread, spread, spread, 0.05);
            }

            // 置き換えた割合に応じたマナ回復処理（100%で消費マナ全額回復）
            if (removedCount > 0 && castSource != CastSource.SCROLL && entity instanceof ServerPlayer serverPlayer) {
                float ratio = Math.min(1.0f, (float) removedCount / maxBlocks);
                int manaCost = getManaCost(spellLevel);
                float refundMana = manaCost * ratio;

                float maxMana = (float) serverPlayer.getAttributeValue(AttributeRegistry.MAX_MANA);
                // onCast前後のどちらでマナが引かれても正確に回復するよう上限に余裕を持たせて加算
                float newMana = Math.min(playerMagicData.getMana() + refundMana, maxMana + manaCost);
                playerMagicData.setMana(newMana);
                PacketDistributor.sendToPlayer(serverPlayer, new SyncManaPacket(playerMagicData));

                int percent = Math.round(ratio * 100.0f);
                if (removedCount >= maxBlocks) {
                    level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                            SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.4f);
                    serverPlayer.displayClientMessage(
                            Component.literal(String.format("完全排水 (100%%) : +%d マナ回復", Math.round(refundMana)))
                                    .withStyle(ChatFormatting.AQUA),
                            true
                    );
                } else {
                    serverPlayer.displayClientMessage(
                            Component.literal(String.format("排水率 %d%% (%d/%d) : +%.1f マナ回復", percent, removedCount, maxBlocks, refundMana))
                                    .withStyle(ChatFormatting.DARK_AQUA),
                            true
                    );
                }
            }
        }

        super.onCast(level, spellLevel, entity, castSource, playerMagicData);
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

    // 立方体の一辺の長さ（Lv1: 3x3x3 ～ Lv5: 7x7x7）
    private int getCubeSize(int spellLevel) {
        return 2 + spellLevel;
    }

    // 視線射程距離（Lv1: 10m ～ Lv5: 18m）
    private double getReach(int spellLevel) {
        return 8.0 + (spellLevel * 2.0);
    }

    @Override
    public List<MutableComponent> getUniqueInfo(int spellLevel, LivingEntity caster) {
        int size = getCubeSize(spellLevel);
        return List.of(
                Component.literal(size + "x" + size + "x" + size + " ブロック"),
                Component.translatable("ui.irons_spellbooks.distance", Utils.stringTruncation(getReach(spellLevel), 1))
        );
    }
}