package net.hectare100.benthosbathos.client.starfall;

import com.mojang.blaze3d.shaders.FogShape;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.world.starfall.StarfallDimensions;
import net.hectare100.benthosbathos.world.starfall.StarfallLayers;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public final class StarfallVerticalFogHandler {

    /** LevelRendererMixin の描画制限半径（10セクション = 160ブロック）より少し手前で霧を濃くする */
    private static final float MAX_VERTICAL_VIEW_DISTANCE = 144.0f;

    private StarfallVerticalFogHandler() {
    }

    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !StarfallDimensions.isStarfall(mc.level)) {
            return;
        }

        Entity camera = event.getCamera().getEntity();
        if (camera == null) {
            return;
        }

        // 視線の上下角度（真上 = -90°, 水平 = 0°, 真下 = +90°）から垂直方向の成分を取得
        float pitchRad = camera.getXRot() * Mth.DEG_TO_RAD;
        float verticalLookRatio = Math.abs(Mth.sin(pitchRad));

        // 上下を向くほどフォグの終了距離を MAX_VERTICAL_VIEW_DISTANCE 以内に引き寄せる
        float defaultFar = event.getFarPlaneDistance();
        float effectiveFar = Mth.lerp(verticalLookRatio * verticalLookRatio, defaultFar, MAX_VERTICAL_VIEW_DISTANCE);

        // 終端領域（最上部・最下部）に近づくほどさらに視界を狭める
        ResourceKey<Level> dimension = mc.level.dimension();
        int floorY = Mth.floor(camera.getY());
        if (StarfallLayers.isBottomTerminal(dimension, floorY) || StarfallLayers.isTopTerminal(dimension, floorY)) {
            effectiveFar = Math.min(effectiveFar, 72.0f);
        }

        if (effectiveFar < defaultFar) {
            event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), effectiveFar * 0.25f));
            event.setFarPlaneDistance(effectiveFar);
            event.setFogShape(FogShape.SPHERE);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !StarfallDimensions.isStarfall(mc.level)) {
            return;
        }

        Entity camera = event.getCamera().getEntity();
        if (camera == null) {
            return;
        }

        ResourceKey<Level> dimension = mc.level.dimension();
        int y = camera.getBlockY();
        int layer = StarfallLayers.getLayerIndex(dimension, y);

        // 下層・最下部（奈落側）に向かうほど深く暗い藍〜黒色の霧へ変化
        if (StarfallLayers.isBottomTerminal(dimension, y) || layer <= -4) {
            event.setRed(0.02f);
            event.setGreen(0.03f);
            event.setBlue(0.07f);
        } else if (StarfallLayers.isTopTerminal(dimension, y) || layer >= 4) {
            // 上層・最上部に向かうほど蒼白い星屑の霞へ変化
            event.setRed(0.10f);
            event.setGreen(0.14f);
            event.setBlue(0.24f);
        }
    }
}