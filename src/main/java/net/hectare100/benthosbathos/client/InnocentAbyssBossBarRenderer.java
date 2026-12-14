package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class InnocentAbyssBossBarRenderer {

    private static final ResourceLocation TEX_PRIMARY =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "textures/gui/innocent_abyss_bossbar.png");
    private static final ResourceLocation TEX_SECONDARY =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "textures/gui/innocent_abyss_bossbar_2.png");

    // 画像全体の解像度
    private static final int TEX_W = 256;
    private static final int TEX_H = 128;

    // 1. メイン体力ゲージ背景
    private static final int MAIN_BG_U = 3, MAIN_BG_V = 12, MAIN_BG_W = 250, MAIN_BG_H = 7;
    // 2. 体力ゲージ変動部分
    private static final int MAIN_FILL_U = 4, MAIN_FILL_V = 23, MAIN_FILL_W = 248, MAIN_FILL_H = 5;
    // 3. メインポインター（平常時）
    private static final int MAIN_PTR_NORMAL_U = 124, MAIN_PTR_NORMAL_V = 32, MAIN_PTR_W = 8, MAIN_PTR_H = 9;
    // 4. メインポインター（アンチモード）
    private static final int MAIN_PTR_ANTI_U = 124, MAIN_PTR_ANTI_V = 45;
    // 5. メインポインター（ヒールモード）
    private static final int MAIN_PTR_HEAL_U = 124, MAIN_PTR_HEAL_V = 58;

    // 6. サブゲージ
    private static final int SUB_BG_U = 62, SUB_BG_V = 71, SUB_BG_W = 132, SUB_BG_H = 7;
    // 7. サブポインター（通常：上下三角ペア）
    private static final int SUB_PTR_NORMAL_U = 125, SUB_PTR_NORMAL_V = 82, SUB_PTR_NORMAL_W = 6, SUB_PTR_NORMAL_H = 11;
    // 8. サブポインター（ロックモード）
    private static final int SUB_PTR_LOCK_U = 125, SUB_PTR_LOCK_V = 97, SUB_PTR_LOCK_W = 6, SUB_PTR_LOCK_H = 7;
    // 9. サブポインター（チャンスモード）
    private static final int SUB_PTR_CHANCE_U = 124, SUB_PTR_CHANCE_V = 108, SUB_PTR_CHANCE_W = 8, SUB_PTR_CHANCE_H = 7;

    // サブゲージポインターの表示倍率（115%）
    private static final float SUB_PTR_SCALE = 1.15F;
    // サブゲージの不透明度（80%）
    private static final float SUB_BAR_ALPHA = 0.80F;

    // 毎フレームの384m範囲走査を防ぐUUIDキャッシュ
    private static final Map<UUID, WeakReference<InnocentAbyssEntity>> BOSS_CACHE = new HashMap<>();
    private static long lastScanTick = -100L;

    // =========================================================================
    // 1. 画面上部のボスバー（メイン体力ゲージのみ描画）
    // =========================================================================
    @SubscribeEvent
    public static void onRenderBossBar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        LerpingBossEvent bossEvent = event.getBossEvent();
        UUID barId = bossEvent.getId();

        InnocentAbyssEntity boss = findMatchingBoss(mc, barId);
        boolean isInnocentAbyss = (boss != null)
                || bossEvent.getName().getString().equals(Component.translatable("entity.benthosbathos.innocent_abyss").getString());

        if (!isInnocentAbyss) {
            return;
        }

        event.setCanceled(true);
        event.setIncrement(24);

        ResourceLocation tex = resolveTexture(mc);
        if (tex == null) {
            return;
        }

        GuiGraphics g = event.getGuiGraphics();
        Font font = mc.font;
        int centerX = g.guiWidth() / 2;
        int y = event.getY();

        float hpProgress = Mth.clamp(bossEvent.getProgress(), 0.0F, 1.0F);

        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        // ボス名
        Component title = bossEvent.getName();
        g.drawString(font, title, centerX - font.width(title) / 2, y + 1, 0xFFF0F4, true);

        // メイン体力ゲージ
        int mainBgX = centerX - MAIN_BG_W / 2;
        int mainBgY = y + 12;

        g.blit(tex, mainBgX, mainBgY, MAIN_BG_U, MAIN_BG_V, MAIN_BG_W, MAIN_BG_H, TEX_W, TEX_H);

        int mainFillX = mainBgX + 1;
        int mainFillY = mainBgY + 1;
        int fillWidth = Math.round(MAIN_FILL_W * hpProgress);
        if (fillWidth > 0) {
            g.blit(tex, mainFillX, mainFillY, MAIN_FILL_U, MAIN_FILL_V, fillWidth, MAIN_FILL_H, TEX_W, TEX_H);
        }

        int mainPtrU = MAIN_PTR_NORMAL_U;
        int mainPtrV = MAIN_PTR_NORMAL_V;
        if (boss != null) {
            int activeMain = boss.getActiveMainMode();
            if (activeMain == InnocentAbyssEntity.MAIN_MODE_ANTI) {
                mainPtrU = MAIN_PTR_ANTI_U;
                mainPtrV = MAIN_PTR_ANTI_V;
            } else if (activeMain == InnocentAbyssEntity.MAIN_MODE_HEAL) {
                mainPtrU = MAIN_PTR_HEAL_U;
                mainPtrV = MAIN_PTR_HEAL_V;
            }
        }

        int mainPtrX = mainFillX + fillWidth - (MAIN_PTR_W / 2);
        int mainPtrY = mainBgY - 1;
        g.blit(tex, mainPtrX, mainPtrY, mainPtrU, mainPtrV, MAIN_PTR_W, MAIN_PTR_H, TEX_W, TEX_H);

        RenderSystem.disableBlend();
    }

    // =========================================================================
    // 2. クロスヘア下のサブゲージ（素手時は非表示・視線方向にボスがいる場合のみ1つだけ表示）
    // =========================================================================
    @SubscribeEvent
    public static void onRenderCrosshairSubBar(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui) return;

        // メインハンドが素手ならサブゲージを表示しない
        if (mc.player.getMainHandItem().isEmpty()) {
            return;
        }

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);

        InnocentAbyssEntity lookedBoss = findBossInLineOfSight(mc, partialTick);
        if (lookedBoss == null) {
            return;
        }

        ResourceLocation tex = resolveTexture(mc);
        if (tex == null) {
            return;
        }

        GuiGraphics g = event.getGuiGraphics();
        int centerX = g.guiWidth() / 2;
        int centerY = g.guiHeight() / 2;

        int subBgX = centerX - SUB_BG_W / 2;
        int subBgY = centerY + 14;

        int subMode = lookedBoss.getSubSliderMode();
        float subPos = lookedBoss.getSubSliderPos();

        if (subMode == InnocentAbyssEntity.SUB_MODE_NORMAL || subMode == InnocentAbyssEntity.SUB_MODE_COOLDOWN) {
            float interp = subPos + lookedBoss.getSubSliderDir() * lookedBoss.getEffectiveSubSliderStepPerTick() * partialTick;
            if (interp > 1.0F) interp = 2.0F - interp;
            if (interp < 0.0F) interp = -interp;
            subPos = Mth.clamp(interp, 0.0F, 1.0F);
        } else if (subMode == InnocentAbyssEntity.SUB_MODE_LOCKED && subPos > 0.0F && subPos < 1.0F) {
            float interp = subPos + lookedBoss.getSubSliderDir() * InnocentAbyssEntity.SUB_SLIDER_LOCK_STEP_PER_TICK * partialTick;
            subPos = Mth.clamp(interp, 0.0F, 1.0F);
        }

        int ptrU = SUB_PTR_NORMAL_U;
        int ptrV = SUB_PTR_NORMAL_V;
        int ptrW = SUB_PTR_NORMAL_W;
        int ptrH = SUB_PTR_NORMAL_H;

        if (subMode == InnocentAbyssEntity.SUB_MODE_CHANCE) {
            ptrU = SUB_PTR_CHANCE_U;
            ptrV = SUB_PTR_CHANCE_V;
            ptrW = SUB_PTR_CHANCE_W;
            ptrH = SUB_PTR_CHANCE_H;
        } else if (subMode == InnocentAbyssEntity.SUB_MODE_COOLDOWN || subMode == InnocentAbyssEntity.SUB_MODE_LOCKED) {
            ptrU = SUB_PTR_LOCK_U;
            ptrV = SUB_PTR_LOCK_V;
            ptrW = SUB_PTR_LOCK_W;
            ptrH = SUB_PTR_LOCK_H;
        }

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, SUB_BAR_ALPHA);

        // サブゲージ本体
        g.blit(tex, subBgX, subBgY, SUB_BG_U, SUB_BG_V, SUB_BG_W, SUB_BG_H, TEX_W, TEX_H);

        // サブゲージポインター
        float scaledW = ptrW * SUB_PTR_SCALE;
        float travelRange = SUB_BG_W - scaledW;
        float ptrCenterX = subBgX + (scaledW * 0.5F) + (travelRange * subPos);
        float ptrCenterY = subBgY + (SUB_BG_H * 0.5F);

        g.pose().pushPose();
        g.pose().translate(ptrCenterX, ptrCenterY, 0.0F);
        g.pose().scale(SUB_PTR_SCALE, SUB_PTR_SCALE, 1.0F);
        g.blit(tex, Math.round(-ptrW * 0.5F), Math.round(-ptrH * 0.5F), ptrU, ptrV, ptrW, ptrH, TEX_W, TEX_H);
        g.pose().popPose();

        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    @Nullable
    private static InnocentAbyssEntity findBossInLineOfSight(Minecraft mc, float partialTick) {
        if (mc.level == null || mc.player == null) return null;

        double maxRange = 160.0D;
        Vec3 eyePos = mc.player.getEyePosition(partialTick);
        Vec3 lookVec = mc.player.getViewVector(partialTick).normalize();
        Vec3 endPos = eyePos.add(lookVec.scale(maxRange));

        AABB searchBox = mc.player.getBoundingBox().expandTowards(lookVec.scale(maxRange)).inflate(16.0D);
        List<InnocentAbyssEntity> candidates = mc.level.getEntitiesOfClass(InnocentAbyssEntity.class, searchBox);

        InnocentAbyssEntity bestMatch = null;
        double closestDistSqr = maxRange * maxRange;

        for (InnocentAbyssEntity boss : candidates) {
            if (!boss.isAlive()) continue;

            AABB targetBox = boss.getBoundingBox().inflate(2.0D);
            boolean intersects = targetBox.clip(eyePos, endPos).isPresent() || targetBox.contains(eyePos);

            Vec3 toCenter = boss.getBoundingBox().getCenter().subtract(eyePos);
            double distSqr = toCenter.lengthSqr();
            boolean withinCone = distSqr <= closestDistSqr && lookVec.dot(toCenter.normalize()) >= 0.925D;

            if ((intersects || withinCone) && distSqr < closestDistSqr) {
                closestDistSqr = distSqr;
                bestMatch = boss;
            }
        }
        return bestMatch;
    }

    @Nullable
    private static ResourceLocation resolveTexture(Minecraft mc) {
        if (mc.getResourceManager().getResource(TEX_SECONDARY).isPresent()) {
            return TEX_SECONDARY;
        }
        if (mc.getResourceManager().getResource(TEX_PRIMARY).isPresent()) {
            return TEX_PRIMARY;
        }
        return null;
    }

    @Nullable
    private static InnocentAbyssEntity findMatchingBoss(Minecraft mc, UUID barId) {
        if (mc.level == null || mc.player == null) return null;

        WeakReference<InnocentAbyssEntity> cachedRef = BOSS_CACHE.get(barId);
        if (cachedRef != null) {
            InnocentAbyssEntity cached = cachedRef.get();
            if (cached != null && cached.isAlive() && !cached.isRemoved() && cached.level() == mc.level) {
                return cached;
            }
            BOSS_CACHE.remove(barId);
        }

        long now = mc.level.getGameTime();
        if (now - lastScanTick < 10L) {
            return null;
        }
        lastScanTick = now;

        AABB searchBox = mc.player.getBoundingBox().inflate(192.0D);
        List<InnocentAbyssEntity> list = mc.level.getEntitiesOfClass(InnocentAbyssEntity.class, searchBox);
        InnocentAbyssEntity matched = null;
        for (InnocentAbyssEntity entity : list) {
            entity.getBossBarId().ifPresent(id -> BOSS_CACHE.put(id, new WeakReference<>(entity)));
            if (entity.getBossBarId().map(id -> id.equals(barId)).orElse(false)) {
                matched = entity;
            }
        }
        return matched;
    }
}