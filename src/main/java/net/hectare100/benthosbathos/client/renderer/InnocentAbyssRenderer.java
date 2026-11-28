package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.client.model.InnocentAbyssModel;
import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class InnocentAbyssRenderer extends GeoEntityRenderer<InnocentAbyssEntity> {

    private static final ResourceLocation BASE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "textures/entity/innocent_abyss.png");

    // 色相を72段階（5度刻み）でキャッシュして負荷を防ぐ
    private static final int HUE_STEPS = 72;
    private static final Map<Integer, ResourceLocation> HUE_TEXTURE_CACHE = new HashMap<>();

    public InnocentAbyssRenderer(EntityRendererProvider.Context context) {
        super(context, new InnocentAbyssModel());
        // 3.0F の5倍（15倍スケール）
        this.withScale(15.0F);
        this.shadowRadius = 12.0F;
    }

    @Override
    public ResourceLocation getTextureLocation(InnocentAbyssEntity animatable) {
        float partialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        float hueShift = animatable.getHueShift(partialTick);

        int step = Math.floorMod(Math.round(hueShift * HUE_STEPS), HUE_STEPS);
        if (step == 0) {
            return BASE_TEXTURE;
        }

        return HUE_TEXTURE_CACHE.computeIfAbsent(step, s -> createHueShiftedTexture(s, (float) s / HUE_STEPS));
    }

    @Override
    public RenderType getRenderType(InnocentAbyssEntity animatable, ResourceLocation texture,
                                    @Nullable MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityTranslucent(texture);
    }

    private static ResourceLocation createHueShiftedTexture(int step, float hueOffset) {
        Minecraft mc = Minecraft.getInstance();
        Optional<Resource> resourceOpt = mc.getResourceManager().getResource(BASE_TEXTURE);
        if (resourceOpt.isEmpty()) {
            return BASE_TEXTURE;
        }

        try (InputStream is = resourceOpt.get().open();
             NativeImage baseImage = NativeImage.read(is)) {

            int width = baseImage.getWidth();
            int height = baseImage.getHeight();
            NativeImage shiftedImage = new NativeImage(width, height, false);

            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    // NativeImage は ABGR 形式
                    int abgr = baseImage.getPixelRGBA(x, y);
                    int a = (abgr >> 24) & 0xFF;
                    if (a == 0) {
                        shiftedImage.setPixelRGBA(x, y, 0);
                        continue;
                    }

                    int b = (abgr >> 16) & 0xFF;
                    int g = (abgr >> 8) & 0xFF;
                    int r = abgr & 0xFF;

                    int shiftedRgb = shiftHueKeepSV(r, g, b, hueOffset);
                    int newR = (shiftedRgb >> 16) & 0xFF;
                    int newG = (shiftedRgb >> 8) & 0xFF;
                    int newB = shiftedRgb & 0xFF;

                    int newAbgr = (a << 24) | (newB << 16) | (newG << 8) | newR;
                    shiftedImage.setPixelRGBA(x, y, newAbgr);
                }
            }

            DynamicTexture dynamicTexture = new DynamicTexture(shiftedImage);
            return mc.getTextureManager().register("innocent_abyss_hue_" + step, dynamicTexture);
        } catch (Exception e) {
            BenthosBathos.LOGGER.error("Failed to generate hue-shifted texture for innocent_abyss", e);
            return BASE_TEXTURE;
        }
    }

    /**
     * RGB を HSV に変換し、彩度(S)・明度(V)をそのまま維持して色相(H)だけ回転させる
     */
    private static int shiftHueKeepSV(int r, int g, int b, float hueOffset) {
        float rf = r / 255.0F;
        float gf = g / 255.0F;
        float bf = b / 255.0F;

        float max = Math.max(rf, Math.max(gf, bf));
        float min = Math.min(rf, Math.min(gf, bf));
        float delta = max - min;

        float v = max;
        float s = (max == 0.0F) ? 0.0F : (delta / max);

        // 無彩色（白・黒・グレー）は色相を持たないためそのまま返す
        if (delta == 0.0F) {
            return (r << 16) | (g << 8) | b;
        }

        float h;
        if (max == rf) {
            h = ((gf - bf) / delta) % 6.0F;
        } else if (max == gf) {
            h = ((bf - rf) / delta) + 2.0F;
        } else {
            h = ((rf - gf) / delta) + 4.0F;
        }
        h /= 6.0F;
        if (h < 0.0F) {
            h += 1.0F;
        }

        float newH = (h + hueOffset) % 1.0F;
        if (newH < 0.0F) {
            newH += 1.0F;
        }

        return Mth.hsvToRgb(newH, s, v);
    }
}