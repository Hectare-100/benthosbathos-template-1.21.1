package net.hectare100.benthosbathos.client.event;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.item.MeteorRainItem;
import net.hectare100.benthosbathos.network.MeteorRainSwingPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class MeteorRainClientEvents {

    private static LivingEntity lockedTarget = null;
    private static boolean wasOriginallyGlowing = false;

    /**
     * 現在クライアント側でロックオン中のターゲットを返す
     */
    public static LivingEntity getLockedTarget() {
        return lockedTarget;
    }

    /**
     * メテオレイン保持 ＆「無尽の起爆」効果中、視点方向のモブをロックオンして発光マーカーを表示する
     * （プレイヤーのカメラ視点は強制移動させず自由操作を維持）
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            clearLockOn();
            return;
        }

        // 条件：メテオレインを手持ち かつ「無尽の起爆」効果中のみ有効
        if (!(player.getMainHandItem().getItem() instanceof MeteorRainItem)
                || !MeteorRainItem.hasEndlessDetonation(player)) {
            clearLockOn();
            return;
        }

        LivingEntity bestTarget = findTargetInSight(player, 24.0D, 0.80D); // cos(約36度) = 0.80

        if (bestTarget != lockedTarget) {
            clearLockOn();
            if (bestTarget != null && bestTarget.isAlive()) {
                lockedTarget = bestTarget;
                wasOriginallyGlowing = bestTarget.isCurrentlyGlowing();
                bestTarget.setGlowingTag(true);
            }
        } else if (lockedTarget != null && !lockedTarget.isAlive()) {
            clearLockOn();
        }
    }

    private static void clearLockOn() {
        if (lockedTarget != null) {
            if (!wasOriginallyGlowing) {
                lockedTarget.setGlowingTag(false);
            }
            lockedTarget = null;
            wasOriginallyGlowing = false;
        }
    }

    /**
     * 視線コーン内で最も照準線に近い生存モブを検索（壁越し除外）
     */
    private static LivingEntity findTargetInSight(Player player, double maxRange, double minDot) {
        Vec3 eyePos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle().normalize();
        AABB searchBox = player.getBoundingBox().inflate(maxRange);

        List<LivingEntity> candidates = player.level().getEntitiesOfClass(LivingEntity.class, searchBox,
                e -> e.isAlive() && e != player && !e.isSpectator());

        LivingEntity best = null;
        double bestScore = minDot;

        for (LivingEntity candidate : candidates) {
            Vec3 targetPos = candidate.getBoundingBox().getCenter();
            Vec3 toTarget = targetPos.subtract(eyePos);
            double dist = toTarget.length();
            if (dist > maxRange || dist < 0.1D) continue;

            double dot = lookVec.dot(toTarget.normalize());
            if (dot > bestScore) {
                HitResult clip = player.level().clip(new ClipContext(
                        eyePos, targetPos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                if (clip.getType() == HitResult.Type.MISS) {
                    bestScore = dot;
                    best = candidate;
                }
            }
        }
        return best;
    }

    /**
     * 虚空振り検知：メテオレイン保持 ＆「無尽の起爆」効果中のみサーバーへ通知
     */
    @SubscribeEvent
    public static void onLeftClickEmpty(PlayerInteractEvent.LeftClickEmpty event) {
        Player player = event.getEntity();
        if (player.getMainHandItem().getItem() instanceof MeteorRainItem
                && MeteorRainItem.hasEndlessDetonation(player)) {
            PacketDistributor.sendToServer(new MeteorRainSwingPacket());
        }
    }
}