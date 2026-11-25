package net.hectare100.benthosbathos.worldgen;

import com.mojang.datafixers.util.Pair;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import terrablender.api.Region;
import terrablender.api.RegionType;

import java.util.function.Consumer;

public class BlackSeaRegion extends Region {
    public BlackSeaRegion(ResourceLocation name, int weight) {
        super(name, RegionType.OVERWORLD, weight);
    }

    @Override
    public void addBiomes(Registry<Biome> registry, Consumer<Pair<Climate.ParameterPoint, ResourceKey<Biome>>> mapper) {
        // 1. バニラのオーバーワールド全バイオームをそのまま維持する
        //    （ここを空にすると Region 領域全体がダミー1点に塗りつぶされるため必須）
        this.addModifiedVanillaOverworldBiomes(mapper, builder -> {});

        // 2. 自然生成では絶対に最近傍にならない気候空間の外側（全軸 5.0f, offset 1.0f）に
        //    BLACK_SEA を1点だけ登録し、possibleBiomes()・featuresPerStep・SurfaceRules に確実に組み込む
        Climate.Parameter outOfBounds = Climate.Parameter.point(5.0f);
        Climate.ParameterPoint unreachableRegistrationPoint = Climate.parameters(
                outOfBounds, outOfBounds, outOfBounds, outOfBounds, outOfBounds, outOfBounds, 1.0f
        );
        mapper.accept(Pair.of(unreachableRegistrationPoint, ModBiomes.BLACK_SEA));
    }
}