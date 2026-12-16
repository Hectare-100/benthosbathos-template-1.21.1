package net.hectare100.benthosbathos.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.hectare100.benthosbathos.world.starfall.StarfallDimensions;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.WritableLevelData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Supplier;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin extends Level {

    /**
     * Y軸方向のシミュレーション制限半径（セクション単位: 1セクション = 16ブロック）
     * 8セクション = 上下128ブロック
     */
    @Unique
    private static final int STARFALL_VERTICAL_SIM_RADIUS_SECTIONS = 3;

    @Shadow
    @Final
    List<ServerPlayer> players;

    protected ServerLevelMixin(
            WritableLevelData levelData,
            ResourceKey<Level> dimension,
            RegistryAccess registryAccess,
            Holder<DimensionType> dimensionTypeRegistration,
            Supplier<ProfilerFiller> profiler,
            boolean isClientSide,
            boolean isDebug,
            long biomeZoomSeed,
            int maxChainedNeighborUpdates
    ) {
        super(levelData, dimension, registryAccess, dimensionTypeRegistration, profiler, isClientSide, isDebug, biomeZoomSeed, maxChainedNeighborUpdates);
    }

    /**
     * どのプレイヤーからもY軸方向に離れすぎているチャンクセクションのランダムティックをスキップ
     */
    @WrapOperation(
            method = "tickChunk",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;isRandomlyTicking()Z"
            )
    )
    private boolean benthosbathos$limitVerticalRandomTick(
            LevelChunkSection section,
            Operation<Boolean> original,
            @Local(argsOnly = true) LevelChunk chunk,
            @Local(ordinal = 3) int sectionIndex
    ) {
        if (!original.call(section)) {
            return false;
        }
        if (!StarfallDimensions.isStarfall(this)) {
            return true;
        }

        int sectionY = chunk.getSectionYFromSectionIndex(sectionIndex);
        for (ServerPlayer player : this.players) {
            int playerSectionY = SectionPos.blockToSectionCoord(player.getBlockY());
            if (Math.abs(sectionY - playerSectionY) <= STARFALL_VERTICAL_SIM_RADIUS_SECTIONS) {
                return true;
            }
        }
        return false;
    }
}