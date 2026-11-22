package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.spells.*;
import io.redspace.ironsspellbooks.api.util.Utils;
import net.hectare100.benthosbathos.entity.SmallFishProjectile;
import net.hectare100.benthosbathos.registry.ModSchools;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TorrentOfLifeSpell extends AbstractSpell {
    private final ResourceLocation spellId = ResourceLocation.fromNamespaceAndPath("benthosbathos", "torrent_of_life");

    // 小数レート（例: 0.07匹/tick）を毎tick蓄積して滑らかな指数関数放出を行うマップ
    private final Map<UUID, Float> spawnAccumulators = new ConcurrentHashMap<>();

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.EPIC)
            .setSchoolResource(ModSchools.BENTHOS_BATHOS.getId())
            .setMaxLevel(9)
            .setCooldownSeconds(14)
            .build();

    public TorrentOfLifeSpell() {
        this.baseManaCost = 12;       // 継続詠唱の定期消費マナ（Lv1）
        this.manaCostPerLevel = 4;    // レベルごとの追加消費マナ
        this.baseSpellPower = 1;
        this.spellPowerPerLevel = 1;
        this.castTime = 120;          // 上限参照値（実際は getEffectiveCastTime でレベル別制御）
    }

    @Override
    public boolean allowCrafting() {
        return true;
    }

    @Override
    public SchoolType getSchoolType() {
        return ModSchools.BENTHOS_BATHOS.get();
    }

    @Override
    public ResourceLocation getSpellResource() {
        return spellId;
    }

    @Override
    public DefaultConfig getDefaultConfig() {
        return defaultConfig;
    }

    @Override
    public CastType getCastType() {
        return CastType.CONTINUOUS;
    }

    // レベルに応じた最大詠唱持続時間（Lv1: 35tick=1.75秒 ～ Lv9: 75tick=3.75秒）
    @Override
    public int getEffectiveCastTime(int spellLevel, LivingEntity entity) {
        return 30 + (spellLevel * 5);
    }

    @Override
    public Optional<SoundEvent> getCastStartSound() {
        return Optional.of(SoundEvents.BUCKET_EMPTY_FISH);
    }

    @Override
    public Optional<SoundEvent> getCastFinishSound() {
        return Optional.empty();
    }

    @Override
    public void onServerPreCast(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData) {
        super.onServerPreCast(level, spellLevel, entity, playerMagicData);
        // 詠唱開始直後から最初の1匹目がすぐに出るよう初期値を 0.85 に設定
        spawnAccumulators.put(entity.getUUID(), 0.85f);
    }

    @Override
    public void onServerCastTick(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData) {
        super.onServerCastTick(level, spellLevel, entity, playerMagicData);
        if (level.isClientSide) {
            return;
        }

        UUID uuid = entity.getUUID();
        float acc = spawnAccumulators.getOrDefault(uuid, 0.0f) + getSpawnRatePerTick(spellLevel);

        int spawnCount = (int) acc;
        acc -= spawnCount;
        spawnAccumulators.put(uuid, acc);

        if (spawnCount > 0) {
            float damage = getFishDamage(spellLevel, entity);
            float width = getSpawnWidth(spellLevel);
            float height = getSpawnHeight(spellLevel);
            float depth = getSpawnDepth(spellLevel);
            float spreadDeg = getSpreadDegrees(spellLevel);

            Vec3 lookVec = entity.getLookAngle().normalize();
            Vec3 eyePos = entity.getEyePosition();
            RandomSource random = entity.getRandom();

            // プレイヤーの水平向きの「前方」と「右方向」ベクトルを算出（真上・真下向き時のゼロ除算も防止）
            Vec3 flatLook = new Vec3(lookVec.x, 0.0, lookVec.z);
            if (flatLook.lengthSqr() < 1.0E-4) {
                flatLook = Vec3.directionFromRotation(0.0f, entity.getYRot());
            } else {
                flatLook = flatLook.normalize();
            }
            Vec3 right = new Vec3(-flatLook.z, 0.0, flatLook.x);

            for (int i = 0; i < spawnCount; i++) {
                // 横幅(左右)は広く、高さ(足元から上)と奥行き(前後)は抑えた横長ボックス内に配置
                double offsetWidth = (random.nextDouble() - 0.5) * width;
                double offsetHeight = random.nextDouble() * height;
                double offsetDepth = (random.nextDouble() - 0.5) * depth;

                Vec3 spawnPos = new Vec3(entity.getX(), entity.getY() + offsetHeight, entity.getZ())
                        .add(right.scale(offsetWidth))
                        .add(flatLook.scale(offsetDepth));

                // 一人称カメラの目の前に直接重なって視界を塞ぐのを防ぐため少し前方へ逃がす
                if (spawnPos.distanceToSqr(eyePos) < 0.25) {
                    spawnPos = spawnPos.add(lookVec.scale(0.65));
                }

                SmallFishProjectile fish = new SmallFishProjectile(level, entity);
                fish.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
                fish.setDamage(damage);

                // 視線方向に対して spreadDeg 度の円錐内でランダム拡散＋速度ゆらぎ
                Vec3 shootDir = applyConeSpread(lookVec, spreadDeg, random);
                float speedMultiplier = 0.85f + random.nextFloat() * 0.30f;
                fish.shoot(shootDir.x, shootDir.y, shootDir.z, fish.getSpeed() * speedMultiplier, 0.0f);

                level.addFreshEntity(fish);
            }
        }

        // 詠唱中の水流・魚群サウンド（6tickごとに再生）
        if (entity.tickCount % 6 == 0) {
            level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                    SoundEvents.PUFFER_FISH_BLOW_UP, SoundSource.PLAYERS,
                    0.55f, 0.35f + entity.getRandom().nextFloat() * 0.15f);
        }
    }

    @Override
    public void onServerCastComplete(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData, boolean cancelled) {
        super.onServerCastComplete(level, spellLevel, entity, playerMagicData, cancelled);
        if (!level.isClientSide) {
            spawnAccumulators.remove(entity.getUUID());
        }
    }

    // 視線ベクトルに対して指定角度（度）の円錐状にランダムな傾きを与える
    private Vec3 applyConeSpread(Vec3 forward, float maxAngleDeg, RandomSource random) {
        double maxRad = Math.toRadians(maxAngleDeg);
        // 円錐内に均一に分布させるための角度サンプリング
        double angle = maxRad * Math.sqrt(random.nextDouble());
        double phi = random.nextDouble() * 2.0 * Math.PI;

        Vec3 up = Math.abs(forward.y) < 0.99 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        Vec3 right = forward.cross(up).normalize();
        Vec3 orthoUp = right.cross(forward).normalize();

        double sinA = Math.sin(angle);
        return forward.scale(Math.cos(angle))
                .add(right.scale(sinA * Math.cos(phi)))
                .add(orthoUp.scale(sinA * Math.sin(phi)))
                .normalize();
    }

    // --- 数値計算ヘルパー ---

    // 1tickあたりの期待放出数（従来の35%に調整：Lv1=0.07匹/t ～ Lv9=6.16匹/t）
    private float getSpawnRatePerTick(int spellLevel) {
        return (float) (0.20 * Math.pow(1.75, spellLevel - 1) * 0.35);
    }

    // 召喚エリアの横幅（左右に大きく広がる：Lv1: 1.2m ～ Lv9: 10.0m）
    private float getSpawnWidth(int spellLevel) {
        return 1.2f + (spellLevel - 1) * 1.1f;
    }

    // 召喚エリアの高さ（足元を底面として高さは控えめ：Lv1: 1.0m ～ Lv9: 3.0m）
    private float getSpawnHeight(int spellLevel) {
        return 1.0f + (spellLevel - 1) * 0.25f;
    }

    // 召喚エリアの奥行き（前後の厚みは薄め：Lv1: 0.6m ～ Lv9: 2.0m）
    private float getSpawnDepth(int spellLevel) {
        return 0.6f + (spellLevel - 1) * 0.175f;
    }

    // 拡散角（広がりやすく調整：Lv1: 8.0° ～ Lv9: 28.0°）
    private float getSpreadDegrees(int spellLevel) {
        return 8.0f + (spellLevel - 1) * 2.5f;
    }

    // 単発ダメージ（無補正 Lv1: 0.5 ～ Lv9: 3.0 に魔法威力倍率を乗算）
    private float getFishDamage(int spellLevel, LivingEntity entity) {
        float baseDamage = 2.5f + (spellLevel - 1) * (1.5f);
        float powerMultiplier = getSpellPower(spellLevel, entity) / (float) spellLevel;
        return baseDamage * Math.max(0.1f, powerMultiplier);
    }

    @Override
    public List<MutableComponent> getUniqueInfo(int spellLevel, LivingEntity caster) {
        float dpsRate = getSpawnRatePerTick(spellLevel) * 20.0f; // 1秒あたりの放出匹数
        int durationTicks = getEffectiveCastTime(spellLevel, caster);
        float width = getSpawnWidth(spellLevel);
        float height = getSpawnHeight(spellLevel);

        return List.of(
                Component.translatable("ui.irons_spellbooks.damage", Utils.stringTruncation(getFishDamage(spellLevel, caster), 2)),
                Component.literal("放出数: 約 " + Utils.stringTruncation(dpsRate, 1) + " 匹/秒"),
                Component.literal("魚群範囲: 幅" + Utils.stringTruncation(width, 1) + "m × 高さ" + Utils.stringTruncation(height, 1) + "m"),
                Component.translatable("ui.irons_spellbooks.effect_length", Utils.timeFromTicks(durationTicks, 1))
        );
    }
}