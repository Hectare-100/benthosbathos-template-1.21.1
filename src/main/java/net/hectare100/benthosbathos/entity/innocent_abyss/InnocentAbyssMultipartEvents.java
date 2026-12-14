package net.hectare100.benthosbathos.entity.innocent_abyss;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.InnocentAbyssPartEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class InnocentAbyssMultipartEvents {

    @Nullable
    private static final Method PROJECTILE_ON_HIT_METHOD = resolveProjectileOnHitMethod();

    @Nullable
    private static Method resolveProjectileOnHitMethod() {
        try {
            Method m = Projectile.class.getDeclaredMethod("onHit", HitResult.class);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            BenthosBathos.LOGGER.error("Failed to resolve Projectile#onHit(HitResult)", e);
            return null;
        }
    }

    /**
     * 矢・トライデント・魔法弾などが緑のマルチパート判定に当たった際、
     * 元のヒットをキャンセルして親の InnocentAbyssEntity への onHit を直接実行する
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (event.getRayTraceResult() instanceof EntityHitResult entityHit
                && entityHit.getEntity() instanceof InnocentAbyssPartEntity part) {
            event.setCanceled(true);
            if (PROJECTILE_ON_HIT_METHOD != null) {
                try {
                    PROJECTILE_ON_HIT_METHOD.invoke(
                            event.getProjectile(),
                            new EntityHitResult(part.getParent(), entityHit.getLocation())
                    );
                } catch (ReflectiveOperationException e) {
                    BenthosBathos.LOGGER.error("Failed to redirect projectile hit to InnocentAbyssEntity", e);
                }
            }
        }
    }

    /**
     * 近接攻撃で緑のマルチパート判定を直接殴った際も、
     * 親の InnocentAbyssEntity への攻撃へリダイレクトして白判定と完全に同じイベントを発火させる
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPlayerAttackPart(AttackEntityEvent event) {
        if (event.getTarget() instanceof InnocentAbyssPartEntity part) {
            event.setCanceled(true);
            event.getEntity().attack(part.getParent());
        }
    }
}