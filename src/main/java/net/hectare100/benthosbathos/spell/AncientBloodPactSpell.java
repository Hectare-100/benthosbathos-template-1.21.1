package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.spells.*;
import io.redspace.ironsspellbooks.registries.SoundRegistry;
import io.redspace.ironsspellbooks.util.ParticleHelper;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.hectare100.benthosbathos.registry.ModSchools;
import net.minecraft.core.particles.DustParticleOptions;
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
import org.joml.Vector3f;

import java.util.List;
import java.util.Optional;

public class AncientBloodPactSpell extends AbstractSpell {
    private final ResourceLocation spellId = ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "ancient_blood_pact");

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.LEGENDARY)
            .setSchoolResource(ModSchools.ABYSS_FORCE.getId())
            .setMaxLevel(1)
            .setCooldownSeconds(66) // クールダウン 66秒
            .build();

    public static final int BASE_DURATION_TICKS = 20 * 60 * 3; // 3分（3600 tick）
    public static final int EXTEND_DURATION_TICKS = 20 * 30;   // 重複延長 +30秒（600 tick）
    private static final DustParticleOptions DARK_BLOOD_MIST = new DustParticleOptions(new Vector3f(0.55F, 0.02F, 0.02F), 1.4F);

    public AncientBloodPactSpell() {
        this.baseManaCost = 0;       // マナ消費 0
        this.manaCostPerLevel = 0;
        this.baseSpellPower = 1;
        this.spellPowerPerLevel = 0;
        this.castTime = 20;          // 詠唱時間 1.0秒（20 tick）
    }

    @Override
    public boolean allowCrafting() {
        // 遺物「人工遺物-針穿血（ステイバー）」専用スペルのため通常クラフト不可
        return false;
    }

    @Override
    public SchoolType getSchoolType() {
        return ModSchools.ABYSS_FORCE.get();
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
        return Optional.of(SoundRegistry.BLOOD_CAST.get());
    }

    @Override
    public Optional<SoundEvent> getCastFinishSound() {
        return Optional.of(SoundEvents.WARDEN_HEARTBEAT);
    }

    @Override
    public void onServerCastTick(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData) {
        if (level instanceof ServerLevel serverLevel && entity.tickCount % 4 == 0) {
            serverLevel.sendParticles(
                    ParticleHelper.BLOOD,
                    entity.getX(), entity.getY() + 1.0, entity.getZ(),
                    4, 0.35, 0.4, 0.35, 0.04
            );
        }
    }

    @Override
    public void onCast(Level level, int spellLevel, LivingEntity entity, CastSource castSource, MagicData playerMagicData) {
        if (!level.isClientSide) {
            MobEffectInstance existing = entity.getEffect(ModEffects.THIRSTY_CONTRACTOR);
            int newDuration = (existing != null)
                    ? existing.getDuration() + EXTEND_DURATION_TICKS
                    : BASE_DURATION_TICKS;

            entity.addEffect(new MobEffectInstance(
                    ModEffects.THIRSTY_CONTRACTOR,
                    newDuration,
                    0,
                    false,
                    true,
                    true
            ));

            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(
                        DARK_BLOOD_MIST,
                        entity.getX(), entity.getY() + 0.15, entity.getZ(),
                        16, 0.5, 0.1, 0.5, 0.02
                );
                serverLevel.sendParticles(
                        ParticleHelper.BLOOD,
                        entity.getX(), entity.getY() + 1.0, entity.getZ(),
                        24, 0.45, 0.5, 0.45, 0.08
                );
                serverLevel.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                        SoundEvents.ZOMBIE_VILLAGER_CURE, SoundSource.PLAYERS, 0.6f, 0.55f);
            }
        }

        super.onCast(level, spellLevel, entity, castSource, playerMagicData);
    }

    @Override
    public List<MutableComponent> getUniqueInfo(int spellLevel, LivingEntity caster) {
        return List.of(
                Component.literal("効果時間: 3分00秒（重複時 +30秒）"),
                Component.literal("突進刺突時に対象へ『血の契約』(30秒)を付与")
        );
    }
}