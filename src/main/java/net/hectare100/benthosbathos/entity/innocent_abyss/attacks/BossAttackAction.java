package net.hectare100.benthosbathos.entity.innocent_abyss.attacks;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;

public interface BossAttackAction {

    String getId();

    InnocentAbyssAttackConfig.AttackSpec getSpec();

    default String getTranslationKey() {
        return "attack." + BenthosBathos.MODID + ".innocent_abyss." + getId();
    }

    default Component getDisplayName() {
        return Component.translatable(getTranslationKey());
    }

    String getAnimationName();

    default boolean canUse(InnocentAbyssEntity boss, LivingEntity target, double distanceSqr) {
        if (!getSpec().isAllowedInCurrentPhase(boss)) {
            return false;
        }
        return getSpec().isWithinRange(distanceSqr);
    }

    default int getWeight(InnocentAbyssEntity boss, LivingEntity target, double distanceSqr) {
        return getSpec().weight();
    }

    /**
     * 直前と同じ技が連続で抽選される際の重み倍率（0.0 = 他に候補があれば選ばない）
     */
    default double getRepeatWeightMultiplier(InnocentAbyssEntity boss) {
        return getSpec().repeatMultiplier();
    }

    default int getTelegraphTicks(InnocentAbyssEntity boss) {
        return getSpec().resolveTelegraph(boss);
    }

    default int getStunTicks(InnocentAbyssEntity boss) {
        return getSpec().resolveStun(boss);
    }

    default int getCooldownTicks(InnocentAbyssEntity boss) {
        return getSpec().resolveCooldown(boss);
    }

    default boolean shouldReroll(InnocentAbyssEntity boss) {
        return false;
    }

    default void onTelegraphStart(InnocentAbyssEntity boss, LivingEntity target) {
    }

    default void onTelegraphTick(InnocentAbyssEntity boss, LivingEntity target, int telegraphTick, int maxTelegraphTicks) {
        boss.getLookControl().setLookAt(target, 25.0F, 25.0F);
        boss.setDeltaMovement(boss.getDeltaMovement().scale(0.75D));
    }

    void start(InnocentAbyssEntity boss, LivingEntity target);

    void tick(InnocentAbyssEntity boss, LivingEntity target, int tick);

    boolean isFinished(InnocentAbyssEntity boss, int tick);

    default void onStunTick(InnocentAbyssEntity boss, int stunTick, int maxStunTicks) {
        boss.setDeltaMovement(boss.getDeltaMovement().scale(0.70D));
    }

    default void stop(InnocentAbyssEntity boss) {
        boss.setAttackAnimation("");
    }
}