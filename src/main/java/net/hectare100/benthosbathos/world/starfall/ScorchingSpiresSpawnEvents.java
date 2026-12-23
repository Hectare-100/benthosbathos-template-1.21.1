package net.hectare100.benthosbathos.world.starfall;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.biome.Biome;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public final class ScorchingSpiresSpawnEvents {

    private static final ResourceKey<Biome> SCORCHING_SPIRES = ResourceKey.create(
            Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "scorching_spires")
    );

    private static final ResourceLocation WITHER_SKELETON_ID =
            ResourceLocation.fromNamespaceAndPath("minecraft", "wither_skeleton");
    private static final ResourceLocation KEEPER_ID =
            ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "keeper");

    private ScorchingSpiresSpawnEvents() {
    }

    /**
     * 灼熱の尖壌では、昼間やマグマブロックの明るさに関係なく
     * ウィザースケルトンと古代の騎士を自然スポーンさせる。
     */
    @SubscribeEvent
    public static void onPositionCheck(MobSpawnEvent.PositionCheck event) {
        if (event.getSpawnType() != MobSpawnType.NATURAL) {
            return;
        }

        ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(event.getEntity().getType());
        if (!WITHER_SKELETON_ID.equals(entityId) && !KEEPER_ID.equals(entityId)) {
            return;
        }

        BlockPos pos = BlockPos.containing(event.getX(), event.getY(), event.getZ());
        if (!event.getLevel().getBiome(pos).is(SCORCHING_SPIRES)) {
            return;
        }

        // 足元が空気でなく、空間が埋まっていない場合のみ明るさ制限をバイパスして許可
        if (!event.getLevel().getBlockState(pos.below()).isAir()
                && event.getLevel().getBlockState(pos).isAir()) {
            event.setResult(MobSpawnEvent.PositionCheck.Result.SUCCEED);
        }
    }
}