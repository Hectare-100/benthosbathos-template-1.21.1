package net.hectare100.benthosbathos.world.starfall;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

import java.util.List;
import java.util.stream.Stream;

/**
 * 星卸し（Starfall）専用の均等バイオームソース。
 * biomes リストに追加したバイオームを、すべて同じ確率・同じ規模でボロノイ状に配置する。
 */
public class StarfallBiomeSource extends BiomeSource {

    public static final MapCodec<StarfallBiomeSource> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Biome.CODEC.listOf().fieldOf("biomes").forGetter(s -> s.biomes)
            ).apply(instance, StarfallBiomeSource::new)
    );

    /**
     * 1つのバイオーム領域のおおよその規模（ブロック単位）。
     * 後から規模を大きくしたい場合は、この数値だけを大きくすればOK。
     * - 96  : テスト用の小さめサイズ（現在）
     * - 256 : 中規模
     * - 512 : 大規模
     */
    private static final int BIOME_CELL_SIZE = 256;

    /** 境界線を少し有機的に揺らす強さ（0.0 で直線的、0.25 程度で自然な曲線） */
    private static final double BORDER_JITTER = 0.25;

    private final List<Holder<Biome>> biomes;

    public StarfallBiomeSource(List<Holder<Biome>> biomes) {
        if (biomes.isEmpty()) {
            throw new IllegalArgumentException("StarfallBiomeSource requires at least one biome.");
        }
        this.biomes = List.copyOf(biomes);
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return biomes.stream();
    }

    @Override
    public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ, Climate.Sampler sampler) {
        if (biomes.size() == 1) {
            return biomes.get(0);
        }

        int wx = QuartPos.toBlock(quartX);
        int wz = QuartPos.toBlock(quartZ);

        // 周囲 3×3 セルの中で最も近い中心点（母点）を持つセルのバイオームを採用
        int baseCellX = Math.floorDiv(wx, BIOME_CELL_SIZE);
        int baseCellZ = Math.floorDiv(wz, BIOME_CELL_SIZE);

        double bestDistSq = Double.POSITIVE_INFINITY;
        int bestCellHash = 0;

        for (int cx = baseCellX - 1; cx <= baseCellX + 1; cx++) {
            for (int cz = baseCellZ - 1; cz <= baseCellZ + 1; cz++) {
                int hash = posHash(cx * 37 + 17, cz * 59 + 31);

                // セル内の中心点を少しランダムにずらして自然な形にする
                double offsetX = 0.5 + (((hash & 0xFF) / 255.0) - 0.5) * (1.0 - BORDER_JITTER);
                double offsetZ = 0.5 + ((((hash >>> 8) & 0xFF) / 255.0) - 0.5) * (1.0 - BORDER_JITTER);

                double centerX = (cx + offsetX) * BIOME_CELL_SIZE;
                double centerZ = (cz + offsetZ) * BIOME_CELL_SIZE;

                double dx = wx - centerX;
                double dz = wz - centerZ;
                double distSq = dx * dx + dz * dz;

                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    bestCellHash = hash;
                }
            }
        }

        // 登録された全バイオームから完全に均等な確率で選択
        int index = Math.floorMod(bestCellHash >>> 16, biomes.size());
        return biomes.get(index);
    }

    private static int posHash(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ (h >> 13)) * 1274126177;
        return h ^ (h >> 16);
    }
}