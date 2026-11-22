package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.spells.*;
import io.redspace.ironsspellbooks.api.util.Utils;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.ImplosionBubbleEntity;
import net.hectare100.benthosbathos.registry.ModSchools;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;

public class ImplosionCollapseSpell extends AbstractSpell {
    private final ResourceLocation spellId = ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "implosion_collapse");

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.LEGENDARY)
            .setSchoolResource(ModSchools.BENTHOS_BATHOS.getId())
            .setMaxLevel(3)
            .setCooldownSeconds(28)
            .build();

    public ImplosionCollapseSpell() {
        this.baseManaCost = 420;
        this.manaCostPerLevel = 115;
        this.baseSpellPower = 1;
        this.spellPowerPerLevel = 1;
        this.castTime = 20; // 1.0秒（20tick）の重厚詠唱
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
        return Optional.of(SoundEvents.TRIDENT_THUNDER.value());
    }

    @Override
    public Optional<SoundEvent> getCastFinishSound() {
        return Optional.of(SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT);
    }

    @Override
    public void onCast(Level level, int spellLevel, LivingEntity entity, CastSource castSource, MagicData playerMagicData) {
        if (!level.isClientSide) {
            float maxCoreRadius = getMaxCoreRadius(spellLevel);
            float maxOuterRadius = getMaxOuterRadius(spellLevel);
            int expandTicks = getExpandDurationTicks(spellLevel);
            float damage = getExplosionDamage(spellLevel, entity);
            float knockback = getKnockbackStrength(spellLevel);

            Vec3 look = entity.getLookAngle().normalize();
            Vec3 spawnPos = entity.getEyePosition().add(look.scale(1.35)).subtract(0.0, 0.5, 0.0);

            ImplosionBubbleEntity bubble = new ImplosionBubbleEntity(
                    level,
                    entity,
                    maxCoreRadius,
                    maxOuterRadius,
                    expandTicks,
                    damage,
                    knockback
            );
            bubble.setPos(spawnPos.x, spawnPos.y, spawnPos.z);

            double launchSpeed = 0.44;
            bubble.setDeltaMovement(look.x * launchSpeed, look.y * launchSpeed + 0.08, look.z * launchSpeed);

            level.addFreshEntity(bubble);
            level.playSound(null, spawnPos.x, spawnPos.y, spawnPos.z,
                    SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.PLAYERS, 1.2f, 0.75f);
        }

        super.onCast(level, spellLevel, entity, castSource, playerMagicData);
    }

    // --- 数値計算ヘルパー ---

    // コア（内側の泡）の最大膨張半径（Lv1: 3.0m / Lv2: 5.2m / Lv3: 7.4m）
    private float getMaxCoreRadius(int spellLevel) {
        return 1.8f + spellLevel * 2.05f;
    }

    // 外側バブル層（爆縮影響範囲）の最大膨張半径
    private float getMaxOuterRadius(int spellLevel) {
        return getMaxCoreRadius(spellLevel) * 2.15f;
    }

    // 膨張にかかる時間（Lv1: 3.75秒=75t / Lv2: 4.75秒=95t / Lv3: 5.75秒=115t）
    private int getExpandDurationTicks(int spellLevel) {
        return 55 + spellLevel * 20;
    }

    // 爆縮大爆発ダメージ（無補正 Lv1: 24.0 / Lv2: 32.0 / Lv3: 40.0 × 魔法威力倍率）
    private float getExplosionDamage(int spellLevel, LivingEntity entity) {
        float baseDamage = 16.0f + spellLevel * 8.0f;
        float powerMultiplier = getSpellPower(spellLevel, entity) / (float) spellLevel;
        return baseDamage * Math.max(0.1f, powerMultiplier);
    }

    // ノックバック強度（Lv1: 2.4 / Lv2: 2.9 / Lv3: 3.4）
    private float getKnockbackStrength(int spellLevel) {
        return 1.9f + spellLevel * 0.5f;
    }

    @Override
    public List<MutableComponent> getUniqueInfo(int spellLevel, LivingEntity caster) {
        return List.of(
                Component.translatable("ui.irons_spellbooks.damage", Utils.stringTruncation(getExplosionDamage(spellLevel, caster), 1)),
                Component.literal("コア半径: " + Utils.stringTruncation(getMaxCoreRadius(spellLevel), 1) + "m"),
                Component.literal("影響半径: " + Utils.stringTruncation(getMaxOuterRadius(spellLevel), 1) + "m"),
                Component.literal("膨張時間: " + Utils.timeFromTicks(getExpandDurationTicks(spellLevel), 1))
        );
    }
}