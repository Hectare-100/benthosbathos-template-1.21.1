package net.hectare100.benthosbathos.worldgen;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.SurfaceRules;

public class BlackSeaSurfaceRules {
    private static final SurfaceRules.RuleSource DEEPSLATE = makeStateRule(Blocks.DEEPSLATE);
    private static final SurfaceRules.RuleSource OBSIDIAN = makeStateRule(Blocks.OBSIDIAN);

    public static SurfaceRules.RuleSource makeRules() {
        SurfaceRules.ConditionSource obsidianPatch = SurfaceRules.noiseCondition(Noises.SURFACE, 0.25, 1.0);

        SurfaceRules.RuleSource seaFloorSurface = SurfaceRules.sequence(
                SurfaceRules.ifTrue(obsidianPatch, OBSIDIAN),
                DEEPSLATE
        );

        return SurfaceRules.sequence(
                SurfaceRules.ifTrue(
                        SurfaceRules.isBiome(ModBiomes.BLACK_SEA),
                        SurfaceRules.sequence(
                                SurfaceRules.ifTrue(SurfaceRules.ON_FLOOR, seaFloorSurface),
                                SurfaceRules.ifTrue(SurfaceRules.UNDER_FLOOR, DEEPSLATE)
                        )
                )
        );
    }

    private static SurfaceRules.RuleSource makeStateRule(Block block) {
        return SurfaceRules.state(block.defaultBlockState());
    }
}