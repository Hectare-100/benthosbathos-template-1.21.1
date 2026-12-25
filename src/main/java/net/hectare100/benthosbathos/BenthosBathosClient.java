package net.hectare100.benthosbathos;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import net.hectare100.benthosbathos.client.*;
import net.hectare100.benthosbathos.client.particle.PaleAquaGlowParticle;
import net.hectare100.benthosbathos.client.renderer.*;
import net.hectare100.benthosbathos.item.NullCasterItem;
import net.hectare100.benthosbathos.item.RainbowParchmentItem;
import net.hectare100.benthosbathos.registry.*;
import net.hectare100.benthosbathos.registry.ModDataComponents.NullCasterData;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterItemDecorationsEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.IClientMobEffectExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import org.joml.Vector3f;

import java.util.List;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class BenthosBathosClient {

    private static boolean wasCameraInBlackWater = false;

    // =========================================================================
    // 1. 入水・出水の瞬間に周辺チャンクの水面カラーキャッシュを即時更新する
    // =========================================================================
    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.gameRenderer == null || mc.levelRenderer == null) {
            wasCameraInBlackWater = false;
            return;
        }

        Camera camera = mc.gameRenderer.getMainCamera();
        boolean isNowInBlackWater = BlackWaterDarknessRenderer.isCameraInBlackWater(camera);

        if (isNowInBlackWater != wasCameraInBlackWater) {
            wasCameraInBlackWater = isNowInBlackWater;
            markSurroundingSectionsDirty(mc, camera.getPosition(), 4, 3);
        }
    }

    private static void markSurroundingSectionsDirty(Minecraft mc, Vec3 camPos, int sectionRadius, int verticalRadius) {
        int centerSecX = SectionPos.blockToSectionCoord(camPos.x);
        int centerSecY = SectionPos.blockToSectionCoord(camPos.y);
        int centerSecZ = SectionPos.blockToSectionCoord(camPos.z);

        for (int dx = -sectionRadius; dx <= sectionRadius; dx++) {
            for (int dy = -verticalRadius; dy <= verticalRadius; dy++) {
                for (int dz = -sectionRadius; dz <= sectionRadius; dz++) {
                    mc.levelRenderer.setSectionDirty(
                            centerSecX + dx,
                            centerSecY + dy,
                            centerSecZ + dz
                    );
                }
            }
        }
    }

    // =========================================================================
    // 2. NullCaster ツールチップ表示のカスタマイズ
    // =========================================================================
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (!(stack.getItem() instanceof NullCasterItem)) return;

        NullCasterData data = NullCasterItem.getData(stack);
        List<Component> tooltip = event.getToolTip();

        for (int i = 0; i < tooltip.size(); i++) {
            if (containsAttackDamageAttribute(tooltip.get(i))) {
                if (data.mode() != NullCasterItem.MODE_GREATSWORD) {
                    tooltip.set(i, Component.literal(" ")
                            .append(Component.literal("Null").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD))
                            .append(Component.literal(" "))
                            .append(Component.translatable("attribute.name.generic.attack_damage").withStyle(ChatFormatting.DARK_GREEN)));
                } else {
                    double finalAtk = NullCasterItem.calculateFinalAttackDamage(data);
                    double bonusAtk = NullCasterItem.calculateBonusAttack(data);
                    var line = Component.literal(" ")
                            .append(Component.literal(NullCasterItem.formatCompact(finalAtk) + " ").withStyle(ChatFormatting.DARK_GREEN));
                    if (bonusAtk > 0.01) {
                        line = line.append(Component.literal("(+" + NullCasterItem.formatCompact(bonusAtk) + ") ")
                                .withStyle(ChatFormatting.LIGHT_PURPLE));
                    }
                    line = line.append(Component.translatable("attribute.name.generic.attack_damage").withStyle(ChatFormatting.DARK_GREEN));
                    tooltip.set(i, line);
                }
                break;
            }
        }
    }

    private static boolean containsAttackDamageAttribute(Component component) {
        if (component.getContents() instanceof TranslatableContents tc) {
            if ("attribute.name.generic.attack_damage".equals(tc.getKey())) {
                return true;
            }
            for (Object arg : tc.getArgs()) {
                if (arg instanceof Component argComp && containsAttackDamageAttribute(argComp)) {
                    return true;
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            if (containsAttackDamageAttribute(sibling)) {
                return true;
            }
        }
        return false;
    }

    // =========================================================================
    // 3. 『満ちる血潮』効果中のサバイバル限定スロット固定
    // =========================================================================
    private static final String BLOOD_TIDE_TEAM_NAME = "bb_blood_tide_highlight";
    private static final java.util.Set<Integer> HIGHLIGHTED_HOSTILE_IDS = new java.util.HashSet<>();

    /**
     * クライアント側でもサバイバル中のホットバー選択固定 ＆ Fキー（オフハンド入れ替え）を抑止
     */
    @SubscribeEvent
    public static void onClientTickBloodTideLock(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.gameMode == null) return;

        if (mc.gameMode.getPlayerMode() == net.minecraft.world.level.GameType.SURVIVAL
                && player.hasEffect(ModEffects.SWELLING_BLOOD_TIDE)) {
            mc.options.keySwapOffhand.setDown(false);
            while (mc.options.keySwapOffhand.consumeClick()) {
                // 入力破棄
            }

            var inv = player.getInventory();
            if (!(inv.getSelected().getItem() instanceof net.hectare100.benthosbathos.item.StaberItem)) {
                for (int i = 0; i < 9; i++) {
                    if (inv.getItem(i).getItem() instanceof net.hectare100.benthosbathos.item.StaberItem) {
                        inv.selected = i;
                        break;
                    }
                }
            }
        }
    }

    /**
     * インベントリ画面を開いている最中の Fキー（オフハンド入れ替え）も抑止
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScreenKeyPressedBloodTide(net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.gameMode == null) return;

        if (mc.gameMode.getPlayerMode() == net.minecraft.world.level.GameType.SURVIVAL
                && player.hasEffect(ModEffects.SWELLING_BLOOD_TIDE)
                && event.getScreen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) {
            if (mc.options.keySwapOffhand.matches(event.getKeyCode(), event.getScanCode())) {
                event.setCanceled(true);
            }
        }
    }

    // =========================================================================
    // 4. MOD バスイベント（レンダラー・パーティクル・拡張・アイテムプロパティ等）
    // =========================================================================
    @EventBusSubscriber(
            modid = BenthosBathos.MODID,
            bus = EventBusSubscriber.Bus.MOD,
            value = Dist.CLIENT
    )
    public static class ModBusClientEvents {

        // カスタムエンティティ（魔法召喚・投射物・ボス）のレンダラー登録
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
            // ヌルショックウェーブ
            event.registerEntityRenderer(ModEntities.NULL_SHOCKWAVE.get(), NullShockwaveRenderer::new);
            // 無垢なる深淵
            event.registerEntityRenderer(ModEntities.INNOCENT_ABYSS.get(), InnocentAbyssRenderer::new);
            // 無垢なる深淵の有毒な毒泡
            event.registerEntityRenderer(ModEntities.TOXIC_ABYSS_BUBBLE.get(), ToxicAbyssBubbleRenderer::new);
            // 無垢なる深淵のスターライト
            event.registerEntityRenderer(ModEntities.STARLIGHT_PROJECTILE.get(), StarlightProjectileRenderer::new);
            // 無垢なる深淵のスターライト破片・衝撃波
            event.registerEntityRenderer(ModEntities.STARLIGHT_SHARD.get(), StarlightShardRenderer::new);
            event.registerEntityRenderer(ModEntities.STARLIGHT_SHOCKWAVE.get(), StarlightShockwaveRenderer::new);
            // 無垢なる深淵：深淵の爆縮崩壊バブル
            event.registerEntityRenderer(
                    ModEntities.ABYSSAL_IMPLOSION_BUBBLE.get(),
                    AbyssalImplosionBubbleRenderer::new
            );
            // スペル「凋落の稲妻」の漆黒雷エフェクト
            event.registerEntityRenderer(
                    ModEntities.SPELL_WITHERING_LIGHTNING.get(),
                    WitheringLightningRenderer::new
            );
            // 無垢なる深淵：解体の光条
            event.registerEntityRenderer(
                    ModEntities.DISMANTLING_RAY.get(),
                    DismantlingRayRenderer::new
            );
            event.registerEntityRenderer(ModEntities.CONCEITER_PROJECTILE.get(), ConceiterProjectileRenderer::new);
            event.registerEntityRenderer(ModEntities.BLAZE_LEAP_EXPLOSION.get(), BlazeLeapExplosionRenderer::new);
            // 無垢なる深淵：シンクホール召喚儀式の暗黒煙柱・結界レンダラー
            event.registerEntityRenderer(
                    ModEntities.SINKHOLE_RITUAL.get(),
                    SinkholeRitualRenderer::new
            );
            // 無垢なる深淵：地割れ波打ちブロック演出
            event.registerEntityRenderer(
                    ModEntities.ABYSSAL_GROUND_WAVE_BLOCK.get(),
                    AbyssalGroundWaveBlockRenderer::new
            );
            // 凋落の稲妻
            event.registerEntityRenderer(
                    ModEntities.WITHERING_LIGHTNING.get(),
                    WitheringLightningRenderer::new
            );
            // 星卸しゲート召喚儀式
            event.registerEntityRenderer(
                    ModEntities.GATE_RITUAL.get(),
                    GateRitualRenderer::new
            );
            event.registerBlockEntityRenderer(
                    net.hectare100.benthosbathos.registry.ModBlockEntities.STARFALL_PORTAL.get(),
                    net.hectare100.benthosbathos.client.renderer.StarfallPortalBlockEntityRenderer::new
            );
            event.registerEntityRenderer(ModEntities.ABYSSAL_FALL_ANCHOR.get(), NoopRenderer::new);
        }

        // カスタムパーティクルのファクトリ登録
        @SubscribeEvent
        public static void registerParticleProviders(RegisterParticleProvidersEvent event) {
            event.registerSpriteSet(ModParticles.PALE_AQUA_GLOW.get(), PaleAquaGlowParticle.Provider::new);
            event.registerSpriteSet(ModParticles.ABYSSAL_SPARK.get(), net.hectare100.benthosbathos.client.particle.AbyssalSparkParticle.Provider::new);
        }

        // 黒い水 ＆ カスタムアイテム・エフェクトレンダラー拡張登録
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
                        return BlackWaterVisualConfig.UNDERWATER_SURFACE_TINT_COLOR;
                    }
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

            // アビスライトインゴット用カスタムレンダラーの復元
            event.registerItem(new IClientItemExtensions() {
                private AbyssaliteIngotRenderer renderer;

                @Override
                public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    if (this.renderer == null) {
                        this.renderer = new AbyssaliteIngotRenderer();
                    }
                    return this.renderer;
                }
            }, ModItems.ABYSSALITE_INGOT.get());

            // 虹色の羊皮用：斜めに推移するグラデーション＋発光レンダラー
            event.registerItem(new IClientItemExtensions() {
                private RainbowSheepskinRenderer renderer;

                @Override
                public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    if (this.renderer == null) {
                        this.renderer = new RainbowSheepskinRenderer();
                    }
                    return this.renderer;
                }
            }, ModItems.RAINBOW_SHEEPSKIN.get());

            // 虹色の羊皮紙用：本体のみ描画（右下のインク重ねは IItemDecorator で処理）
            event.registerItem(new IClientItemExtensions() {
                private RainbowParchmentRenderer renderer;

                @Override
                public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    if (this.renderer == null) {
                        this.renderer = new RainbowParchmentRenderer();
                    }
                    return this.renderer;
                }
            }, ModItems.RAINBOW_PARCHMENT.get());

            // 魔性燃焼のエフェクトアイコンに動的魔性炎テクスチャを直接流用
            event.registerMobEffect(new IClientMobEffectExtensions() {
                private static final ResourceLocation ICON_SPRITE = ResourceLocation.fromNamespaceAndPath(
                        BenthosBathos.MODID, "block/dynamic_magic_fire_0"
                );

                @Override
                public boolean renderInventoryIcon(
                        MobEffectInstance instance,
                        EffectRenderingInventoryScreen<?> screen,
                        GuiGraphics guiGraphics,
                        int x, int y, int blitOffset
                ) {
                    var sprite = Minecraft.getInstance()
                            .getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
                            .apply(ICON_SPRITE);
                    guiGraphics.blit(x + 1, y + 7, blitOffset, 16, 16, sprite);
                    return true;
                }

                @Override
                public boolean renderGuiIcon(
                        MobEffectInstance instance,
                        Gui gui,
                        GuiGraphics guiGraphics,
                        int x, int y, float z, float alpha
                ) {
                    var sprite = Minecraft.getInstance()
                            .getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
                            .apply(ICON_SPRITE);
                    guiGraphics.setColor(1.0F, 1.0F, 1.0F, alpha);
                    guiGraphics.blit(x + 4, y + 4, 0, 16, 16, sprite);
                    guiGraphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
                    return true;
                }
            }, ModEffects.MAGIC_BURNING.get());
        }

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                ItemProperties.register(
                        ModItems.MAGIC_CHARM_POUCH.get(),
                        ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "sealed"),
                        (stack, level, entity, seed) -> {
                            var data = stack.get(ModDataComponents.CHARM_POUCH_DATA.get());
                            return (data != null && data.sealed()) ? 1.0F : 0.0F;
                        }
                );

                // 愚劣の杭：投擲チャージ中（throwing）モデルの切り替え登録
                ItemProperties.register(
                        ModItems.CONCEITER.get(),
                        ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "throwing"),
                        (stack, level, entity, seed) ->
                                (entity != null && entity.isUsingItem() && entity.getUseItem() == stack) ? 1.0F : 0.0F
                );
            });
        }

        @SubscribeEvent
        public static void onRegisterAdditionalModels(net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional event) {
            event.register(AbyssaliteIngotRenderer.BASE_MODEL_LOC);
        }

        @SubscribeEvent
        public static void onRegisterItemDecorations(RegisterItemDecorationsEvent event) {
            event.register(ModItems.RAINBOW_PARCHMENT.get(), (guiGraphics, font, stack, xOffset, yOffset) -> {
                String rarityKey = RainbowParchmentItem.getRarityKey(stack);
                String inkId = switch (rarityKey) {
                    case "uncommon" -> "uncommon_ink";
                    case "rare" -> "rare_ink";
                    case "epic" -> "epic_ink";
                    case "legendary" -> "legendary_ink";
                    default -> "common_ink";
                };
                Item inkItem = BuiltInRegistries.ITEM.get(
                        ResourceLocation.fromNamespaceAndPath("irons_spellbooks", inkId)
                );
                if (inkItem == Items.AIR) {
                    return false;
                }

                ItemStack inkStack = new ItemStack(inkItem);
                var pose = guiGraphics.pose();
                pose.pushPose();
                // 16x16 スロットの右下（+8, +8）へ移動し、0.5 倍に縮小して重ね描画
                pose.translate(xOffset + 8.0F, yOffset + 8.0F, 150.0F);
                pose.scale(0.5F, 0.5F, 1.0F);
                guiGraphics.renderFakeItem(inkStack, 0, 0);
                pose.popPose();
                return true;
            });
        }
    }
}