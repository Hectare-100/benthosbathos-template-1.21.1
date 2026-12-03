package net.hectare100.benthosbathos.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryFixedCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

import java.util.Objects;
import java.util.stream.Stream;

public class BlackSeaBiomeSource extends BiomeSource {

    public static final ResourceKey<Biome> BLACK_SEA_KEY = ResourceKey.create(
            Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath("benthosbathos", "black_sea")
    );

    public static final MapCodec<BlackSeaBiomeSource> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            BiomeSource.CODEC.fieldOf("delegate").forGetter(BlackSeaBiomeSource::delegate),
            RegistryFixedCodec.create(Registries.BIOME).fieldOf("black_sea").forGetter(BlackSeaBiomeSource::blackSeaBiome)
    ).apply(instance, BlackSeaBiomeSource::new));

    private final BiomeSource delegate;
    private final Holder<Biome> blackSeaBiome;

    public BlackSeaBiomeSource(BiomeSource delegate, Holder<Biome> blackSeaBiome) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.blackSeaBiome = Objects.requireNonNull(blackSeaBiome, "blackSeaBiome must not be null");

        if (this.blackSeaBiome.kind() != Holder.Kind.REFERENCE) {
            throw new IllegalArgumentException(
                    "blackSeaBiome must be a registered Holder.Reference, but got: " + this.blackSeaBiome
            );
        }
    }

    /**
     * RegistryAccess や HolderLookup.Provider から登録済みの Holder を取得して安全に生成するヘルパー
     */
    public static BlackSeaBiomeSource create(BiomeSource delegate, HolderLookup.Provider registries) {
        Holder<Biome> registeredBiome = registries
                .lookupOrThrow(Registries.BIOME)
                .getOrThrow(BLACK_SEA_KEY);
        return new BlackSeaBiomeSource(delegate, registeredBiome);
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