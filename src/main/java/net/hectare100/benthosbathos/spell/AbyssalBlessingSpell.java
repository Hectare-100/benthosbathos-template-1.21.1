package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.spells.*;
import io.redspace.ironsspellbooks.api.util.Utils;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.event.AbyssalBlessingEvents;
import net.hectare100.benthosbathos.network.SyncLandAirPayload;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.hectare100.benthosbathos.registry.ModSchools;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Optional;

public class AbyssalBlessingSpell extends AbstractSpell {
    private final ResourceLocation spellId =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "abyssal_blessing");

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.RARE)
            .setSchoolResource(ModSchools.BENTHOS_BATHOS.getId())
            .setMaxLevel(10)
            .setCooldownSeconds(30)
            .build();

    public AbyssalBlessingSpell() {
        this.baseManaCost = 60;
        this.manaCostPerLevel = 15;
        this.baseSpellPower = 1;
        this.spellPowerPerLevel = 1;
        this.castTime = 0;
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
        return CastType.INSTANT;
    }

    @Override
    public Optional<SoundEvent> getCastStartSound() {
        return Optional.empty();
    }

    @Override
    public Optional<SoundEvent> getCastFinishSound() {
        return Optional.of(SoundEvents.CONDUIT_ACTIVATE);
    }

    @Override
    public void onCast(Level level, int spellLevel, LivingEntity entity, CastSource castSource, MagicData playerMagicData) {
        if (!level.isClientSide) {
            int durationTicks = getDurationTicks(spellLevel, entity);

            entity.addEffect(new MobEffectInstance(
                    ModEffects.ABYSSAL_BLESSING,
                    durationTicks,
                    0,
                    false,
                    true,
                    true
            ));

            // 独自陸上空気ゲージを満タン（900）に回復し、クライアントへ即時同期
            entity.getPersistentData().putInt(AbyssalBlessingEvents.NBT_LAND_AIR, AbyssalBlessingEvents.MAX_LAND_AIR);
            entity.setAirSupply(entity.getMaxAirSupply());
            if (entity instanceof ServerPlayer serverPlayer) {
                PacketDistributor.sendToPlayer(serverPlayer, new SyncLandAirPayload(AbyssalBlessingEvents.MAX_LAND_AIR, true));
            }

            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.NAUTILUS,
                        entity.getX(), entity.getY() + 1.0, entity.getZ(),
                        28, 0.7, 0.8, 0.7, 0.12);
                serverLevel.sendParticles(ParticleTypes.BUBBLE_POP,
                        entity.getX(), entity.getY() + 1.0, entity.getZ(),
                        20, 0.6, 0.7, 0.6, 0.05);
            }

            level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                    SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.PLAYERS, 1.0f, 1.15f);
        }

        super.onCast(level, spellLevel, entity, castSource, playerMagicData);
    }

    // 効果時間：Lv1 = 3分(3600t) ～ Lv10 = 30分(36000t)
    private int getDurationTicks(int spellLevel, LivingEntity entity) {
        int baseTicks = 3600 * spellLevel;
        float powerMultiplier = (entity != null) ? (getSpellPower(spellLevel, entity) / (float) spellLevel) : 1.0f;
        int scaled = Math.round(baseTicks * Math.max(1.0f, powerMultiplier));
        return Math.min(36000, scaled);
    }

    @Override
    public List<MutableComponent> getUniqueInfo(int spellLevel, LivingEntity caster) {
        return List.of(
                Component.translatable("ui.irons_spellbooks.effect_length", Utils.timeFromTicks(getDurationTicks(spellLevel, caster), 1)),
                Component.literal("地上空気容量: 300%（45秒）"),
                Component.literal("水中泳速・採掘速度を大幅強化")
        );
    }
}