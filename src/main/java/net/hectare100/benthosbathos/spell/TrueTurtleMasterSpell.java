package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.spells.*;
import io.redspace.ironsspellbooks.api.util.Utils;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.effect.TrueTurtleMasterEffect;
import net.hectare100.benthosbathos.registry.ModEffects;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Optional;

public class TrueTurtleMasterSpell extends AbstractSpell {
    private final ResourceLocation spellId =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "true_turtle_master");

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.EPIC)
            .setSchoolResource(ModSchools.BENTHOS_BATHOS.getId())
            .setMaxLevel(5)
            .setCooldownSeconds(60)
            .build();

    public TrueTurtleMasterSpell() {
        this.baseManaCost = 160;
        this.manaCostPerLevel = 45;
        this.baseSpellPower = 1;
        this.spellPowerPerLevel = 1;
        this.castTime = 20; // 1.0秒詠唱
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
        return Optional.of(SoundEvents.ARMOR_EQUIP_TURTLE.value());
    }

    @Override
    public Optional<SoundEvent> getCastFinishSound() {
        return Optional.of(SoundEvents.SHIELD_BLOCK);
    }

    @Override
    public void onCast(Level level, int spellLevel, LivingEntity entity, CastSource castSource, MagicData playerMagicData) {
        if (!level.isClientSide) {
            int durationTicks = getDurationTicks(spellLevel, entity);

            entity.addEffect(new MobEffectInstance(
                    ModEffects.TRUE_TURTLE_MASTER,
                    durationTicks,
                    0,
                    false,
                    true,
                    true
            ));
            TrueTurtleMasterEffect.setStanceActive(entity, false);

            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.NAUTILUS,
                        entity.getX(), entity.getY() + 1.0, entity.getZ(),
                        32, 0.65, 0.75, 0.65, 0.10);
                serverLevel.sendParticles(ParticleTypes.BUBBLE_POP,
                        entity.getX(), entity.getY() + 1.0, entity.getZ(),
                        18, 0.55, 0.65, 0.55, 0.04);
            }

            level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                    SoundEvents.CONDUIT_ACTIVATE, SoundSource.PLAYERS, 0.85f, 0.85f);
        }

        super.onCast(level, spellLevel, entity, castSource, playerMagicData);
    }

    // 効果時間：Lv1 = 45秒(900t) ～ Lv5 = 2分30秒(3000t)
    private int getDurationTicks(int spellLevel, LivingEntity entity) {
        int baseTicks = 600 + 300 * spellLevel;
        float powerMultiplier = (entity != null) ? (getSpellPower(spellLevel, entity) / (float) spellLevel) : 1.0f;
        int scaled = Math.round(baseTicks * Math.max(1.0f, powerMultiplier));
        return Math.min(6000, scaled);
    }

    @Override
    public List<MutableComponent> getUniqueInfo(int spellLevel, LivingEntity caster) {
        return List.of(
                Component.translatable("ui.irons_spellbooks.effect_length", Utils.timeFromTicks(getDurationTicks(spellLevel, caster), 1)),
                Component.literal("構え中: 耐性 III（被ダメ -60%）"),
                Component.literal("構え中: 移動速度 20%"),
                Component.literal("発動: スニーク＋ジャンプ同時押し")
        );
    }
}