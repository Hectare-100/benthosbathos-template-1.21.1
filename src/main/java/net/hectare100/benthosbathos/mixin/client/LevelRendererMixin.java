package net.hectare100.benthosbathos.mixin.client;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.hectare100.benthosbathos.world.starfall.StarfallDimensions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {

    /**
     * Y軸方向の描画制限半径（セクション単位: 1セクション = 16ブロック）
     * 10セクション = 上下160ブロック（合計320ブロック分を描画）
     */
    @Unique
    private static final int STARFALL_VERTICAL_RENDER_RADIUS_SECTIONS = 4;

    @Shadow
    @Nullable
    private ClientLevel level;

    @Shadow
    @Final
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;

    @Inject(method = "applyFrustum", at = @At("TAIL"))
    private void benthosbathos$cullVerticalSections(Frustum frustum, CallbackInfo ci) {
        if (this.level == null || !StarfallDimensions.isStarfall(this.level)) {
            return;
        }

        Entity cameraEntity = Minecraft.getInstance().getCameraEntity();
        if (cameraEntity == null) {
            return;
        }

        int cameraSectionY = SectionPos.blockToSectionCoord(cameraEntity.getBlockY());

        this.visibleSections.removeIf(section -> {
            int sectionY = SectionPos.blockToSectionCoord(section.getOrigin().getY());
            return Math.abs(sectionY - cameraSectionY) > STARFALL_VERTICAL_RENDER_RADIUS_SECTIONS;
        });
    }
}