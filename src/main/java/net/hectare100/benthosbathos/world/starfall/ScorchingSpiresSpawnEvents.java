package net.hectare100.benthosbathos.world.starfall;

import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public final class ScorchingSpiresSpawnEvents {

    private static final ResourceKey<Biome> SCORCHING_SPIRES = ResourceKey.create(
            Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "scorching_spires")
    );

    private static final ResourceLocation KEEPER_ID =
            ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "citadel_keeper");

    private static final ResourceLocation SCALE_MOD_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "scorching_spires_keeper_scale");
    private static final ResourceLocation HEALTH_MOD_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "scorching_spires_keeper_health");
    private static final ResourceLocation DAMAGE_MOD_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "scorching_spires_keeper_damage");

    // スポーン頻度の制限パラメータ
    /** 1回のスポーン試行が通る確率（0.05 = 5%） */
    private static final float SPAWN_CHANCE = 0.05f;
    /** 周囲チェックの半径（ブロック単位） */
    private static final double NEARBY_CHECK_RADIUS = 64.0;
    /** 上記の半径内に存在できる古代の騎士の上限数 */
    private static final int MAX_NEARBY_KEEPERS = 2;

    private ScorchingSpiresSpawnEvents() {
    }

    /**
     * 灼熱の尖壌では、足元がブラックストーンの場合のみ・低確率・周囲上限ありで
     * 明るさに関係なく古代の騎士を自然スポーンさせる。
     */
    @SubscribeEvent
    public static void onPositionCheck(MobSpawnEvent.PositionCheck event) {
        if (event.getSpawnType() != MobSpawnType.NATURAL) {
            return;
        }

        ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(event.getEntity().getType());
        if (!KEEPER_ID.equals(entityId)) {
            return;
        }

        BlockPos pos = BlockPos.containing(event.getX(), event.getY(), event.getZ());
        if (!event.getLevel().getBiome(pos).is(SCORCHING_SPIRES)) {
            return;
        }

        // 足元がブラックストーン以外ならスポーンを拒否
        if (!event.getLevel().getBlockState(pos.below()).is(Blocks.BLACKSTONE)
                || !event.getLevel().getBlockState(pos).isAir()) {
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
            return;
        }

        // 確率で間引き
        if (event.getLevel().getRandom().nextFloat() >= SPAWN_CHANCE) {
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
            return;
        }

        // 周囲にすでに一定数以上いる場合はスポーンを拒否
        AABB checkBox = new AABB(pos).inflate(NEARBY_CHECK_RADIUS);
        int nearbyCount = event.getLevel().getEntitiesOfClass(
                LivingEntity.class,
                checkBox,
                e -> KEEPER_ID.equals(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()))
        ).size();

        if (nearbyCount >= MAX_NEARBY_KEEPERS) {
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
            return;
        }

        event.setResult(MobSpawnEvent.PositionCheck.Result.SUCCEED);
    }

    /**
     * 灼熱の尖壌で自然スポーンした古代の騎士を強化する。
     * - サイズ 2倍 (ADD_MULTIPLIED_TOTAL +1.0)
     * - 最大体力 3倍 (ADD_MULTIPLIED_TOTAL +2.0)
     * - 攻撃力 1.5倍 (ADD_MULTIPLIED_TOTAL +0.5)
     */
    @SubscribeEvent
    public static void onFinalizeSpawn(FinalizeSpawnEvent event) {
        if (event.getSpawnType() != MobSpawnType.NATURAL) {
            return;
        }

        LivingEntity entity = event.getEntity();
        ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (!KEEPER_ID.equals(entityId)) {
            return;
        }

        BlockPos pos = BlockPos.containing(event.getX(), event.getY(), event.getZ());
        if (!event.getLevel().getBiome(pos).is(SCORCHING_SPIRES)) {
            return;
        }

        // サイズ 2倍
        AttributeInstance scale = entity.getAttribute(Attributes.SCALE);
        if (scale != null && !scale.hasModifier(SCALE_MOD_ID)) {
            scale.addPermanentModifier(new AttributeModifier(
                    SCALE_MOD_ID, 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
            ));
        }

        // 体力 3倍（現在HPも最大値に合わせる）
        AttributeInstance maxHealth = entity.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null && !maxHealth.hasModifier(HEALTH_MOD_ID)) {
            maxHealth.addPermanentModifier(new AttributeModifier(
                    HEALTH_MOD_ID, 2.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
            ));
            entity.setHealth(entity.getMaxHealth());
        }

        // 攻撃力 1.5倍
        AttributeInstance attackDamage = entity.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attackDamage != null && !attackDamage.hasModifier(DAMAGE_MOD_ID)) {
            attackDamage.addPermanentModifier(new AttributeModifier(
                    DAMAGE_MOD_ID, 0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
            ));
        }
    }
}