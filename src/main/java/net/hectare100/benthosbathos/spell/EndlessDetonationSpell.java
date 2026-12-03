package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.spells.*;
import net.hectare100.benthosbathos.BenthosBathos;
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

public class EndlessDetonationSpell extends AbstractSpell {
    private final ResourceLocation spellId = ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "endless_detonation");

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.LEGENDARY)
            .setSchoolResource(ModSchools.ABYSS_FORCE.getId())
            .setMaxLevel(1)
            .setCooldownSeconds(180) // クールダウン 3分（180秒）
            .build();

    // 効果時間：2分 = 2400 tick
    public static final int DURATION_TICKS = 20 * 60 * 2;

    public EndlessDetonationSpell() {
        this.baseManaCost = 0;       // マナ消費 0
        this.manaCostPerLevel = 0;
        this.baseSpellPower = 1;
        this.spellPowerPerLevel = 0;
        this.castTime = 60;          // チャージ時間 3.0秒（60 tick）
    }

    @Override
    public boolean allowCrafting() {
        // 遺物「メテオレイン」に封入された専用魔法のため通常クラフト不可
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
        // 内部火薬の装填・点火音
        return Optional.of(SoundEvents.FLINTANDSTEEL_USE);
    }

    @Override
    public Optional<SoundEvent> getCastFinishSound() {
        // 起爆準備完了の重厚な点火音
        return Optional.of(SoundEvents.BLAZE_SHOOT);
    }

    @Override
    public void onServerCastTick(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData) {
        // 3秒のチャージ中、武器周辺から火花が漏れ出す演出
        if (level instanceof ServerLevel serverLevel && entity.tickCount % 3 == 0) {
            serverLevel.sendParticles(
                    ParticleTypes.FLAME,
                    entity.getX(), entity.getY() + 1.0, entity.getZ(),
                    3, 0.35, 0.35, 0.35, 0.03
            );
            if (entity.tickCount % 9 == 0) {
                serverLevel.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                        SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.45f, 1.35f);
            }
        }
    }

    @Override
    public void onCast(Level level, int spellLevel, LivingEntity entity, CastSource castSource, MagicData playerMagicData) {
        if (!level.isClientSide) {
            // 使用者自身に「無尽の起爆」を2分間（2400 tick）付与
            entity.addEffect(new MobEffectInstance(
                    ModEffects.ENDLESS_DETONATION,
                    DURATION_TICKS,
                    0,
                    false,
                    true,
                    true
            ));

            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(
                        ParticleTypes.LAVA,
                        entity.getX(), entity.getY() + 1.0, entity.getZ(),
                        18, 0.45, 0.5, 0.45, 0.08
                );
                serverLevel.sendParticles(
                        ParticleTypes.LARGE_SMOKE,
                        entity.getX(), entity.getY() + 1.0, entity.getZ(),
                        12, 0.4, 0.4, 0.4, 0.04
                );
                serverLevel.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                        SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.8f, 1.5f);
            }
        }

        super.onCast(level, spellLevel, entity, castSource, playerMagicData);
    }

    @Override
    public List<MutableComponent> getUniqueInfo(int spellLevel, LivingEntity caster) {
        return List.of(
                Component.literal("効果時間: 2分00秒"),
                Component.literal("単体打撃: 0.75秒毎に現在HPの33%爆発"),
                Component.literal("地面使用: 前方16m・60°扇形に33%連鎖爆発")
        );
    }
}