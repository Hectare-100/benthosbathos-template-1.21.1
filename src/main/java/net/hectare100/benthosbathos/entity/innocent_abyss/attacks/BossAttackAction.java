package net.hectare100.benthosbathos.entity.innocent_abyss.attacks;

import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.minecraft.world.entity.LivingEntity;

public interface BossAttackAction {

    String getId();

    String getAnimationName();

    boolean canUse(InnocentAbyssEntity boss, LivingEntity target, double distanceSqr);

    int getWeight(InnocentAbyssEntity boss, LivingEntity target, double distanceSqr);

    /**
     * 抽選で選ばれた際、フィールドに残留物がある等の理由で「他の技を選び直すべきか」を返す。
     * 他に使用可能な技が存在する場合のみ、この技を除外して再抽選が行われる。
     */
    default boolean shouldReroll(InnocentAbyssEntity boss) {
        return false;
    }

    void start(InnocentAbyssEntity boss, LivingEntity target);

    void tick(InnocentAbyssEntity boss, LivingEntity target, int tick);

    boolean isFinished(InnocentAbyssEntity boss, int tick);

    default void stop(InnocentAbyssEntity boss) {
        boss.setAttackAnimation("");
    }
}