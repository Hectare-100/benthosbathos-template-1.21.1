package net.hectare100.benthosbathos.effect;

import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.network.SyncManaPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;

public class MagicCrystallizationEffect extends MobEffect {

    private static final float MANA_DRAIN_PER_SECOND = 60.0f;
    private static final float FREEZE_DAMAGE_PER_SECOND = 1.0f;

    public MagicCrystallizationEffect() {
        // 定義上はデバフではなくバフ扱い（BENEFICIAL）
        super(MobEffectCategory.BENEFICIAL, 0x5CE1E6);
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        // 1秒（20 tick）に1回だけ処理を実行
        return duration % 20 == 0;
    }

    @Override
    public boolean applyEffectTick(LivingEntity entity, int amplifier) {
        if (entity.level().isClientSide) {
            return true;
        }

        // 1. 凍結メーター加算＋凍結ダメージ
        int nextFrozen = entity.getTicksFrozen() + 25;
        int maxFrozen = entity.getTicksRequiredToFreeze() + 40;
        entity.setTicksFrozen(Math.min(maxFrozen, nextFrozen));
        entity.hurt(entity.level().damageSources().freeze(), FREEZE_DAMAGE_PER_SECOND);

        // 2. マナを1秒あたり60減少（Iron's Spells 'n Spellbooks）
        if (entity instanceof ServerPlayer player) {
            MagicData magicData = MagicData.getPlayerMagicData(player);
            float newMana = Math.max(0.0f, magicData.getMana() - MANA_DRAIN_PER_SECOND);
            magicData.setMana(newMana);
            PacketDistributor.sendToPlayer(player, new SyncManaPacket(magicData));
        }

        return true;
    }
}