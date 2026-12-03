package net.hectare100.benthosbathos.event;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.WitherSkeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;

@EventBusSubscriber(modid = BenthosBathos.MODID, bus = EventBusSubscriber.Bus.GAME)
public class BlackSeaSpawnEvents {

    public static final ResourceKey<Biome> BLACK_SEA_KEY = ResourceKey.create(
            Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "black_sea")
    );

    @SubscribeEvent
    public static void onFinalizeSpawn(FinalizeSpawnEvent event) {
        // 黒い海バイオーム以外では処理しない
        if (!event.getLevel().getBiome(event.getEntity().blockPosition()).is(BLACK_SEA_KEY)) {
            return;
        }

        // 1. 水中デスポーン系モブ（イカ・光イカ・魚・ドラウンド等）の自然湧きを念押しキャンセル
        if (event.getSpawnType() == MobSpawnType.NATURAL || event.getSpawnType() == MobSpawnType.CHUNK_GENERATION) {
            if (event.getEntity() instanceof WaterAnimal || event.getEntity() instanceof Drowned) {
                event.setSpawnCancelled(true);
                return;
            }
        }

        // 2. ウィザースケルトンが自然スポーンした場合、35%の確率で弓を装備させる
        if (event.getEntity() instanceof WitherSkeleton witherSkeleton) {
            if (event.getSpawnType() == MobSpawnType.NATURAL || event.getSpawnType() == MobSpawnType.CHUNK_GENERATION) {
                if (event.getLevel().getRandom().nextFloat() < 0.35F) {
                    witherSkeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
                    // 装備変更後に近接AIから弓射撃AIへ即時更新
                    witherSkeleton.reassessWeaponGoal();
                }
            }
        }
    }
}