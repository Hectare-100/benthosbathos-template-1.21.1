package net.hectare100.benthosbathos.client;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.ImplosionBubbleEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

import java.util.List;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class BubbleFogClientEvents {

    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        float immersion = getBubbleImmersionFactor((float) event.getPartialTick());
        if (immersion <= 0.001f) {
            return;
        }

        // 泡の奥へ入るほどバニラの水中のような濃密な霧になる
        float targetNear = Mth.lerp(immersion, 1.5f, -4.0f);
        float targetFar = Mth.lerp(immersion, 26.0f, 9.5f);

        float near = Mth.lerp(immersion, event.getNearPlaneDistance(), targetNear);
        float far = Math.min(event.getFarPlaneDistance(), Mth.lerp(immersion, event.getFarPlaneDistance(), targetFar));

        event.setNearPlaneDistance(near);
        event.setFarPlaneDistance(far);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        float immersion = getBubbleImmersionFactor((float) event.getPartialTick());
        if (immersion <= 0.001f) {
            return;
        }

        // 深海の水色フォグカラー（R: 0.06, G: 0.38, B: 0.58）へ滑らかにブレンド
        float waterR = 0.06f;
        float waterG = 0.38f;
        float waterB = 0.58f;

        event.setRed(Mth.lerp(immersion, event.getRed(), waterR));
        event.setGreen(Mth.lerp(immersion, event.getGreen(), waterG));
        event.setBlue(Mth.lerp(immersion, event.getBlue(), waterB));
    }

    // カメラが泡の範囲内にどの程度入っているか（0.0 = 範囲外 ～ 1.0 = コア中心付近）を計算
    private static float getBubbleImmersionFactor(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return 0.0f;
        }

        Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
        AABB searchBox = new AABB(camPos, camPos).inflate(24.0);
        List<ImplosionBubbleEntity> bubbles = level.getEntitiesOfClass(ImplosionBubbleEntity.class, searchBox);

        float maxImmersion = 0.0f;
        for (ImplosionBubbleEntity bubble : bubbles) {
            float coreR = bubble.getInterpolatedCoreRadius(partialTick);
            float outerR = bubble.getInterpolatedOuterRadius(partialTick);
            float effectiveR = Math.max(coreR, outerR);
            if (effectiveR <= 0.05f) {
                continue;
            }

            double bx = Mth.lerp(partialTick, bubble.xo, bubble.getX());
            double by = Mth.lerp(partialTick, bubble.yo, bubble.getY()) + coreR;
            double bz = Mth.lerp(partialTick, bubble.zo, bubble.getZ());

            double dist = camPos.distanceTo(new Vec3(bx, by, bz));
            if (dist <= effectiveR) {
                float factor;
                if (dist <= coreR) {
                    // コア範囲内：濃い水中フォグ（0.82 ～ 1.0）
                    float coreRatio = (float) (dist / Math.max(0.05, coreR));
                    factor = Mth.lerp(coreRatio, 1.0f, 0.82f);
                } else {
                    // 外側バブル範囲内：境界から滑らかに立ち上がり、コアに近づくほど濃くなる（0.0 ～ 0.82）
                    float outerRatio = (float) ((dist - coreR) / Math.max(0.05, effectiveR - coreR));
                    factor = Mth.lerp(Mth.clamp(outerRatio, 0.0f, 1.0f), 0.82f, 0.15f);
                }
                if (factor > maxImmersion) {
                    maxImmersion = factor;
                }
            }
        }

        return maxImmersion;
    }
}