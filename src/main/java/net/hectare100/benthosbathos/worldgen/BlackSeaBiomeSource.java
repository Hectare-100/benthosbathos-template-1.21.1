package net.hectare100.benthosbathos.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

import java.util.stream.Stream;

public class BlackSeaBiomeSource extends BiomeSource {

    public static final MapCodec<BlackSeaBiomeSource> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            BiomeSource.CODEC.fieldOf("delegate").forGetter(BlackSeaBiomeSource::delegate),
            Biome.CODEC.fieldOf("black_sea").forGetter(BlackSeaBiomeSource::blackSeaBiome)
    ).apply(instance, BlackSeaBiomeSource::new));

    private final BiomeSource delegate;
    private final Holder<Biome> blackSeaBiome;

    public BlackSeaBiomeSource(BiomeSource delegate, Holder<Biome> blackSeaBiome) {
        this.delegate = delegate;
        this.blackSeaBiome = blackSeaBiome;
    }

    public BiomeSource delegate() {
        return this.delegate;
    }

    public Holder<Biome> blackSeaBiome() {
        return this.blackSeaBiome;
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.concat(
                this.delegate.possibleBiomes().stream(),
                Stream.of(this.blackSeaBiome)
        ).distinct();
    }

    @Override
    public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ, Climate.Sampler sampler) {
        Holder<Biome> original = this.delegate.getNoiseBiome(quartX, quartY, quartZ, sampler);
        if (original == null) {
            return null;
        }
        return BlackSeaCircleHelper.resolveBiome(
                quartX, quartY, quartZ, sampler, this.blackSeaBiome, original
        );
    }
}