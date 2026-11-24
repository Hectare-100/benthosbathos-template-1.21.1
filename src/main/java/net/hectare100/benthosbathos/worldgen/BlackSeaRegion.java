package net.hectare100.benthosbathos.worldgen;

import com.mojang.datafixers.util.Pair;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import terrablender.api.ParameterUtils.Depth;
import terrablender.api.ParameterUtils.ParameterPointListBuilder;
import terrablender.api.Region;
import terrablender.api.RegionType;
import terrablender.api.VanillaParameterOverlayBuilder;

import java.util.function.Consumer;

public class BlackSeaRegion extends Region {
    public BlackSeaRegion(ResourceLocation name, int weight) {
        super(name, RegionType.OVERWORLD, weight);
    }

    @Override
    public void addBiomes(Registry<Biome> registry, Consumer<Pair<Climate.ParameterPoint, ResourceKey<Biome>>> mapper) {
        VanillaParameterOverlayBuilder builder = new VanillaParameterOverlayBuilder();

        // 深海〜外洋帯（continentalness: -1.20 〜 -0.455）の全気候・全侵食・全奇抜度帯域を隙間なく割り当て、
        // 細かいパッチに分断されない超巨大な大洋規模のまとまりとして生成させる
        Climate.Parameter fullRange = Climate.Parameter.span(-1.0F, 1.0F);

        new ParameterPointListBuilder()
                .temperature(fullRange)
                .humidity(fullRange)
                .continentalness(Climate.Parameter.span(-1.20F, -0.455F))
                .erosion(fullRange)
                .depth(Depth.SURFACE, Depth.FLOOR)
                .weirdness(fullRange)
                .build()
                .forEach(point -> builder.add(point, ModBiomes.BLACK_SEA));

        builder.build().forEach(mapper);
    }
}