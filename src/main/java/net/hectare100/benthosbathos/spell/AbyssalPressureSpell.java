package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.spells.*;
import io.redspace.ironsspellbooks.api.util.Utils;
import io.redspace.ironsspellbooks.damage.DamageSources;
import io.redspace.ironsspellbooks.damage.SpellDamageSource;
import net.hectare100.benthosbathos.registry.ModSchools;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.Optional;

public class AbyssalPressureSpell extends AbstractSpell {
    private final ResourceLocation spellId = ResourceLocation.fromNamespaceAndPath("benthosbathos", "abyssal_pressure");

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.COMMON)
            .setSchoolResource(ModSchools.BENTHOS_BATHOS.getId())
            .setMaxLevel(9)
            .setCooldownSeconds(12)
            .build();

    public AbyssalPressureSpell() {
        this.baseManaCost = 25;
        this.manaCostPerLevel = 10;
        this.baseSpellPower = 6;
        this.spellPowerPerLevel = 3;
        this.castTime = 28; // 28tick = 1.4秒間のチャージ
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
        return CastType.LONG;
    }

    @Override
    public Optional<SoundEvent> getCastStartSound() {
        // チャージ開始時のデフォルト音を無効化し、エルダーガーディアンの呪い音を手動再生する
        return Optional.empty();
    }

    @Override
    public Optional<SoundEvent> getCastFinishSound() {
        return Optional.empty();
    }

    // 1. チャージ開始時の処理（エルダーガーディアンの呪い音を鳴らす）
    @Override
    public void onServerPreCast(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData) {
        super.onServerPreCast(level, spellLevel, entity, playerMagicData);
        level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                SoundEvents.ELDER_GUARDIAN_CURSE, SoundSource.PLAYERS, 0.9f, 0.85f);
    }

    // 2. チャージ中の毎tick演出（泡と水しぶきを周囲に発生させる）
    @Override
    public void onServerCastTick(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData) {
        super.onServerCastTick(level, spellLevel, entity, playerMagicData);
        if (level instanceof ServerLevel serverLevel) {
            float spread = Math.min(getRadius(spellLevel, entity) * 0.45f, 6.0f);
            serverLevel.sendParticles(
                    ParticleTypes.BUBBLE_POP,
                    entity.getX(), entity.getY() + 0.8, entity.getZ(),
                    6, spread, 0.5, spread, 0.05
            );
            serverLevel.sendParticles(
                    ParticleTypes.SPLASH,
                    entity.getX(), entity.getY() + 0.5, entity.getZ(),
                    8, spread, 0.3, spread, 0.1
            );
        }
    }

    // 3. チャージ完了・発動時の処理（重低音＋蒸気パーティクル＋ダメージ＆デバフ付与）
    @Override
    public void onCast(Level level, int spellLevel, LivingEntity entity, CastSource castSource, MagicData playerMagicData) {
        float radius = getRadius(spellLevel, entity);
        double radiusSq = radius * radius;
        float damage = getDamage(spellLevel, entity);
        int duration = getEffectDuration(spellLevel);
        int amplifier = Math.max(0, (spellLevel - 1) / 2);

        if (level instanceof ServerLevel serverLevel) {
            // バニラのピッチ下限(0.5f)に合わせた重厚な金床落下音＋水圧音
            level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                    SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.2f, 0.5f);
            level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                    SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1.1f, 0.5f);

            // 効果範囲の円周上に蒸気が弾けるパーティクルを展開（パケット負荷を抑えるため最大72分割）
            int ringPoints = Math.min(72, Math.max(24, (int) (radius * 5)));
            double angleStep = (2.0 * Math.PI) / ringPoints;
            for (int i = 0; i < ringPoints; i++) {
                double angle = angleStep * i;
                double px = entity.getX() + Math.cos(angle) * radius;
                double pz = entity.getZ() + Math.sin(angle) * radius;
                serverLevel.sendParticles(
                        ParticleTypes.CLOUD,
                        px, entity.getY() + 0.3, pz,
                        2, 0.2, 0.2, 0.2, 0.08
                );
            }

            // 円の内側全体に蒸気が噴き出す演出
            int poofCount = Math.min(110, (int) (radius * 6));
            serverLevel.sendParticles(
                    ParticleTypes.POOF,
                    entity.getX(), entity.getY() + 0.5, entity.getZ(),
                    poofCount, radius * 0.45, 0.4, radius * 0.45, 0.12
            );
        }

        // 使用者を中心とした水平円形（円柱）範囲内の攻撃可能なエンティティを取得
        AABB area = entity.getBoundingBox().inflate(radius, 3.5, radius);
        List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, area, target -> {
            if (target == entity || !target.isAlive() || !target.isAttackable()) {
                return false;
            }
            if (DamageSources.isFriendlyFireBetween(entity, target)) {
                return false;
            }
            double dx = target.getX() - entity.getX();
            double dz = target.getZ() - entity.getZ();
            return (dx * dx + dz * dz) <= radiusSq;
        });

        // ダメージソースをループ外で1回だけ生成して再利用
        SpellDamageSource damageSource = getDamageSource(entity);

        for (LivingEntity target : targets) {
            DamageSources.applyDamage(target, damage, damageSource);

            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, duration, amplifier + 1));
            target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, duration, amplifier));
            target.addEffect(new MobEffectInstance(MobEffects.DARKNESS, duration, 0));
            target.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, duration, 0));
        }

        super.onCast(level, spellLevel, entity, castSource, playerMagicData);
    }

    // --- 数値計算ヘルパー（ツールチップ表示と実処理で共通利用） ---

    private float getDamage(int spellLevel, LivingEntity entity) {
        return getSpellPower(spellLevel, entity);
    }

    // レベルに応じて段階的に範囲が拡大（Lv1: 5.0m ～ Lv9: 25.0m）
    private float getRadius(int spellLevel, LivingEntity entity) {
        return 2.5f + (spellLevel * 2.5f);
    }

    private int getEffectDuration(int spellLevel) {
        return (4 + spellLevel) * 20;
    }

    @Override
    public List<MutableComponent> getUniqueInfo(int spellLevel, LivingEntity caster) {
        return List.of(
                Component.translatable("ui.irons_spellbooks.damage", Utils.stringTruncation(getDamage(spellLevel, caster), 2)),
                Component.translatable("ui.irons_spellbooks.radius", Utils.stringTruncation(getRadius(spellLevel, caster), 2)),
                Component.translatable("ui.irons_spellbooks.effect_length", Utils.timeFromTicks(getEffectDuration(spellLevel), 1))
        );
    }
}