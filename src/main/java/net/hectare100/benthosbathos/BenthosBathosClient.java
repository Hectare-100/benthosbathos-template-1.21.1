package net.hectare100.benthosbathos;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import net.hectare100.benthosbathos.client.BlackWaterDarknessRenderer;
import net.hectare100.benthosbathos.client.BlackWaterVisualConfig;
import net.hectare100.benthosbathos.client.ImplosionBubbleRenderer;
import net.hectare100.benthosbathos.client.PhantasmalJellyfishRenderer;
import net.hectare100.benthosbathos.client.SmallFishRenderer;
import net.hectare100.benthosbathos.client.SwordfishDuelistRenderer;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.hectare100.benthosbathos.registry.ModEntities;
import net.hectare100.benthosbathos.registry.ModFluidTypes;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Vector3f;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class BenthosBathosClient {

    // =========================================================================
    // 1. カスタムエンティティ（魔法召喚・投射物）のレンダラー登録
    // =========================================================================
    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        // 命の奔流（小魚弾）
        event.registerEntityRenderer(ModEntities.SMALL_FISH.get(), SmallFishRenderer::new);
        // 深淵の決闘者（メカジキ）
        event.registerEntityRenderer(ModEntities.SWORDFISH_DUELIST.get(), SwordfishDuelistRenderer::new);
        // 爆縮崩壊（爆縮バブル）
        event.registerEntityRenderer(ModEntities.IMPLOSION_BUBBLE.get(), ImplosionBubbleRenderer::new);
        // 幻想の光軸（幻想の海月）
        event.registerEntityRenderer(ModEntities.PHANTASMAL_JELLYFISH.get(), PhantasmalJellyfishRenderer::new);
    }

    // =========================================================================
    // 2. 黒い水（Black Water）のクライアント描画・フォグ拡張登録
    // =========================================================================
    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerFluidType(new IClientFluidTypeExtensions() {
            @Override
            public ResourceLocation getStillTexture() {
                return ModFluidTypes.WATER_STILL_RL;
            }

            @Override
            public ResourceLocation getFlowingTexture() {
                return ModFluidTypes.WATER_FLOWING_RL;
            }

            @Override
            public ResourceLocation getOverlayTexture() {
                return ModFluidTypes.WATER_OVERLAY_RL;
            }

            @Override
            public int getTintColor() {
                Minecraft mc = Minecraft.getInstance();
                if (mc.gameRenderer != null
                        && BlackWaterDarknessRenderer.isCameraInBlackWater(mc.gameRenderer.getMainCamera())) {
                    // 液体の中から見上げたときはマット感をなくして透過させる
                    return BlackWaterVisualConfig.UNDERWATER_SURFACE_TINT_COLOR;
                }
                // 外から見るときは完全不透明なマット漆黒
                return BlackWaterVisualConfig.SURFACE_TINT_COLOR;
            }

            @Override
            public Vector3f modifyFogColor(Camera camera, float partialTick, ClientLevel level,
                                           int renderDistance, float darkenWorldAmount, Vector3f fluidFogColor) {
                return new Vector3f(BlackWaterVisualConfig.BASE_FOG_COLOR);
            }

            @Override
            public void modifyFogRender(Camera camera, FogRenderer.FogMode mode, float renderDistance,
                                        float partialTick, float nearDistance, float farDistance, FogShape shape) {
                Player player = Minecraft.getInstance().player;
                float start = BlackWaterVisualConfig.FOG_START_NORMAL;
                float end = BlackWaterVisualConfig.FOG_END_NORMAL;

                if (player != null) {
                    if (player.hasEffect(ModEffects.ABYSSAL_BLESSING)) {
                        start = BlackWaterVisualConfig.FOG_START_ABYSSAL_BLESSING;
                        end = BlackWaterVisualConfig.FOG_END_ABYSSAL_BLESSING;
                    } else if (player.hasEffect(MobEffects.NIGHT_VISION)) {
                        start = BlackWaterVisualConfig.FOG_START_NIGHT_VISION;
                        end = BlackWaterVisualConfig.FOG_END_NIGHT_VISION;
                    }
                }

                RenderSystem.setShaderFogStart(start);
                RenderSystem.setShaderFogEnd(end);
                RenderSystem.setShaderFogShape(FogShape.SPHERE);
            }
        }, ModFluidTypes.BLACK_WATER_FLUID_TYPE.get());
    }
}