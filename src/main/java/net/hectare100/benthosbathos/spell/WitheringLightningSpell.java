package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.spells.*;
import io.redspace.ironsspellbooks.api.util.Utils;
import io.redspace.ironsspellbooks.damage.DamageSources;
import io.redspace.ironsspellbooks.registries.MobEffectRegistry;
import io.redspace.ironsspellbooks.registries.SoundRegistry;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.hectare100.benthosbathos.entity.innocent_abyss.WitheringLightningEntity;
import net.hectare100.benthosbathos.registry.ModSchools;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

public class WitheringLightningSpell extends AbstractSpell {
    private final ResourceLocation spellId = ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "withering_lightning");

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.LEGENDARY)
            .setSchoolResource(ModSchools.ABYSS_FORCE.getId())
            .setMaxLevel(1)
            .setCooldownSeconds(6)
            .build();

    public WitheringLightningSpell() {
        this.manaCostPerLevel = 0;
        this.baseSpellPower = 12;
        this.spellPowerPerLevel = 4;
        this.castTime = 24; // 1.2秒の槍構えチャージ
        this.baseManaCost = 35;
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
        return Optional.of(SoundEvents.TRIDENT_RIPTIDE_1.value());
    }

    @Override
    public Optional<SoundEvent> getCastFinishSound() {
        return Optional.of(SoundRegistry.LIGHTNING_LANCE_CAST.get());
    }

    @Override
    public void onCast(Level level, int spellLevel, LivingEntity entity, CastSource castSource, MagicData playerMagicData) {
        if (!level.isClientSide) {
            double range = 36.0;
            Vec3 startPos = entity.getEyePosition().add(entity.getLookAngle().scale(0.6));
            HitResult hitResult = Utils.raycastForEntity(level, entity, (float) range, true, 0.35F);
            Vec3 endPos = hitResult.getLocation();

            // 漆黒の雷エンティティをスポーン
            WitheringLightningEntity bolt = new WitheringLightningEntity(level, startPos, endPos);
            level.addFreshEntity(bolt);

            level.playSound(null, entity.blockPosition(), SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 0.9F, 0.55F);
            level.playSound(null, entity.blockPosition(), SoundEvents.TRIDENT_THROW.value(), SoundSource.PLAYERS, 1.0F, 0.85F);

            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.SQUID_INK, endPos.x, endPos.y, endPos.z, 24, 0.5, 0.5, 0.5, 0.12);
                serverLevel.sendParticles(ParticleTypes.WITCH, endPos.x, endPos.y, endPos.z, 18, 0.4, 0.4, 0.4, 0.08);
            }

            if (hitResult instanceof EntityHitResult entityHit) {
                Entity hitEntity = entityHit.getEntity();
                float damage = getDamage(spellLevel, entity);
                DamageSources.applyDamage(hitEntity, damage, getDamageSource(entity));

                if (hitEntity instanceof LivingEntity target) {
                    // 1. 強烈な6種のレベルXデバフを同時付与
                    applyWitheringDebuffs(target);

                    // 2. 無垢なる深淵に命中した場合：再生・反射効果を一定時間（10秒 = 200tick）無力化
                    if (target instanceof InnocentAbyssEntity innocentAbyss) {
                        innocentAbyss.nullifyHealAndAnti(200);
                        if (level instanceof ServerLevel serverLevel) {
                            serverLevel.sendParticles(ParticleTypes.SMOKE, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(), 40, 1.2, 1.2, 1.2, 0.05);
                        }
                    }
                }
            }
        }

        super.onCast(level, spellLevel, entity, castSource, playerMagicData);
    }

    private float getDamage(int spellLevel, LivingEntity caster) {
        return getSpellPower(spellLevel, caster) * 1.4F;
    }

    /**
     * 弱体化X・移動速度低下X・粉砕X（15秒）と疫病X・衰弱X・毒X（3秒）を付与する
     */
    private static void applyWitheringDebuffs(LivingEntity target) {
        int longDuration = 300;  // 15秒
        int shortDuration = 60;  // 3秒
        int levelX = 9;          // amplifier 9 = レベルX（10）

        // 15秒間の能力・装甲剥奪デバフ
        target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, longDuration, levelX));          // 弱体化 X
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, longDuration, levelX)); // 移動速度低下 X
        target.addEffect(new MobEffectInstance(MobEffectRegistry.REND, longDuration, levelX));       // 粉砕 X（ISS）

        // 3秒間の猛毒・衰弱デバフ
        target.addEffect(new MobEffectInstance(MobEffectRegistry.BLIGHT, shortDuration, levelX));    // 疫病 X（ISS）
        target.addEffect(new MobEffectInstance(MobEffects.WITHER, shortDuration, levelX));           // 衰弱 X
        target.addEffect(new MobEffectInstance(MobEffects.POISON, shortDuration, levelX));           // 毒 X
    }
}