package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.client.model.InnocentAbyssModel;
import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class InnocentAbyssRenderer extends GeoEntityRenderer<InnocentAbyssEntity> {

    private static final ResourceLocation BASE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "textures/entity/innocent_abyss.png");
    private static final ResourceLocation WHITE_TEX =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    // HP 50%〜45% の白→赤グラデーション段階数
    private static final int WHITE_STEPS = 20;
    private static final Map<Integer, ResourceLocation> WHITE_TEXTURE_CACHE = new HashMap<>();

    // ゲーミングモード用の色相シフト段階数
    private static final int HUE_STEPS = 36;
    private static final Map<Integer, ResourceLocation> HUE_TEXTURE_CACHE = new HashMap<>();

    // 奥行き（深度書き込み）付きの半透明 RenderType キャッシュ
    private static final Map<ResourceLocation, RenderType> DEPTH_TRANSLUCENT_CACHE = new HashMap<>();

    // ステンシルマスク用の Cutout RenderType キャッシュ
    private static final Map<ResourceLocation, RenderType> MASK_CUTOUT_CACHE = new HashMap<>();

    @Nullable
    private static NativeImage cachedBaseImage = null;

    public InnocentAbyssRenderer(EntityRendererProvider.Context context) {
        super(context, new InnocentAbyssModel());
        this.withScale(15.0F);
        this.shadowRadius = 0.0F;
        this.addRenderLayer(new InnocentAbyssJaggedCrimsonOutlineLayer(this));
    }

    @Override
    public void render(InnocentAbyssEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        int effectiveLight = packedLight;
        if (!entity.isGamingMode()) {
            float whiteFactor = computeWhiteFactor(entity.getHpRatio());
            if (whiteFactor >= 1.0F) {
                effectiveLight = LightTexture.FULL_BRIGHT;
            } else if (whiteFactor > 0.0F) {
                // HP 50%〜45% の間はフルブライト発光から通常ライティングへ滑らかに減衰
                int blockLight = LightTexture.block(packedLight);
                int skyLight = LightTexture.sky(packedLight);
                int lerpedBlock = Math.round(Mth.lerp(whiteFactor, (float) blockLight, 15.0F));
                int lerpedSky = Math.round(Mth.lerp(whiteFactor, (float) skyLight, 15.0F));
                effectiveLight = LightTexture.pack(lerpedBlock, lerpedSky);
            }
        }
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, effectiveLight);
    }

    @Override
    public ResourceLocation getTextureLocation(InnocentAbyssEntity animatable) {
        if (animatable.isGamingMode()) {
            float partialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
            float hueShift = animatable.getHueShift(partialTick);

            int step = Math.floorMod(Math.round(hueShift * HUE_STEPS), HUE_STEPS);
            if (step == 0) {
                return BASE_TEXTURE;
            }
            return HUE_TEXTURE_CACHE.computeIfAbsent(step, s -> createHueShiftedTexture(s, (float) s / HUE_STEPS));
        }

        float whiteFactor = computeWhiteFactor(animatable.getHpRatio());
        int whiteStep = Mth.clamp(Math.round(whiteFactor * WHITE_STEPS), 0, WHITE_STEPS);
        if (whiteStep == 0) {
            return BASE_TEXTURE;
        }

        return WHITE_TEXTURE_CACHE.computeIfAbsent(
                whiteStep,
                s -> createWhitenedTexture(s, (float) s / WHITE_STEPS)
        );
    }

    @Override
    public RenderType getRenderType(InnocentAbyssEntity animatable, ResourceLocation texture,
                                    @Nullable MultiBufferSource bufferSource, float partialTick) {
        // HP 50%以上の白い時は透過を完全に無効化したマット不透過描画にする
        if (!animatable.isGamingMode() && computeWhiteFactor(animatable.getHpRatio()) >= 0.999F) {
            return RenderType.entityCutoutNoCull(texture);
        }
        // HP 50%以下の透過時は深度書き込みを有効にし、手前のパーツが奥の重複面を遮蔽する奥行きのある透過にする
        return DEPTH_TRANSLUCENT_CACHE.computeIfAbsent(texture, DepthTranslucentRenderType::new);
    }

    private static float computeWhiteFactor(float hpRatio) {
        if (hpRatio >= 0.50F) {
            return 1.0F;
        }
        if (hpRatio <= 0.45F) {
            return 0.0F;
        }
        return (hpRatio - 0.45F) / 0.05F;
    }

    @Nullable
    private static NativeImage getOrLoadBaseImage(Minecraft mc) {
        if (cachedBaseImage != null) {
            return cachedBaseImage;
        }
        Optional<Resource> resourceOpt = mc.getResourceManager().getResource(BASE_TEXTURE);
        if (resourceOpt.isEmpty()) {
            return null;
        }
        try (InputStream is = resourceOpt.get().open()) {
            cachedBaseImage = NativeImage.read(is);
            return cachedBaseImage;
        } catch (Exception e) {
            BenthosBathos.LOGGER.error("Failed to load base texture for innocent_abyss", e);
            return null;
        }
    }

    private static ResourceLocation createWhitenedTexture(int step, float whiteFactor) {
        Minecraft mc = Minecraft.getInstance();
        NativeImage baseImage = getOrLoadBaseImage(mc);
        if (baseImage == null) {
            return BASE_TEXTURE;
        }

        try {
            int width = baseImage.getWidth();
            int height = baseImage.getHeight();
            NativeImage whitenedImage = new NativeImage(width, height, false);

            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int abgr = baseImage.getPixelRGBA(x, y);
                    int a = (abgr >> 24) & 0xFF;
                    if (a == 0) {
                        whitenedImage.setPixelRGBA(x, y, 0);
                        continue;
                    }

                    int b = (abgr >> 16) & 0xFF;
                    int g = (abgr >> 8) & 0xFF;
                    int r = abgr & 0xFF;

                    int shiftedRgb = shiftToWhite(r, g, b, whiteFactor);
                    int newR = (shiftedRgb >> 16) & 0xFF;
                    int newG = (shiftedRgb >> 8) & 0xFF;
                    int newB = shiftedRgb & 0xFF;

                    // HP 50%以上では元の半透明ピクセルも完全不透過(255)にし、50%〜45%で元の透明度へ戻す
                    int newA = Mth.clamp(Math.round(Mth.lerp(whiteFactor, (float) a, 255.0F)), 0, 255);

                    int newAbgr = (newA << 24) | (newB << 16) | (newG << 8) | newR;
                    whitenedImage.setPixelRGBA(x, y, newAbgr);
                }
            }

            DynamicTexture dynamicTexture = new DynamicTexture(whitenedImage);
            return mc.getTextureManager().register("innocent_abyss_white_" + step, dynamicTexture);
        } catch (Exception e) {
            BenthosBathos.LOGGER.error("Failed to generate whitened texture for innocent_abyss", e);
            return BASE_TEXTURE;
        }
    }

    private static ResourceLocation createHueShiftedTexture(int step, float hueOffset) {
        Minecraft mc = Minecraft.getInstance();
        NativeImage baseImage = getOrLoadBaseImage(mc);
        if (baseImage == null) {
            return BASE_TEXTURE;
        }

        try {
            int width = baseImage.getWidth();
            int height = baseImage.getHeight();
            NativeImage shiftedImage = new NativeImage(width, height, false);

            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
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

    private static int shiftToWhite(int r, int g, int b, float whiteFactor) {
        float rf = r / 255.0F;
        float gf = g / 255.0F;
        float bf = b / 255.0F;

        float max = Math.max(rf, Math.max(gf, bf));
        float min = Math.min(rf, Math.min(gf, bf));
        float delta = max - min;

        float v = max;
        float s = (max == 0.0F) ? 0.0F : (delta / max);

        float h;
        if (delta == 0.0F) {
            h = 0.0F;
        } else if (max == rf) {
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

        float bodyWeight = Mth.clamp((v - 0.08F) / 0.22F, 0.0F, 1.0F);
        float effectiveWhite = whiteFactor * bodyWeight;

        float newS = s * (1.0F - effectiveWhite);
        float targetV = 0.72F + 0.28F * v;
        float newV = Mth.lerp(effectiveWhite, v, targetV);

        return Mth.hsvToRgb(h, newS, newV);
    }

    private static int shiftHueKeepSV(int r, int g, int b, float hueOffset) {
        float rf = r / 255.0F;
        float gf = g / 255.0F;
        float bf = b / 255.0F;

        float max = Math.max(rf, Math.max(gf, bf));
        float min = Math.min(rf, Math.min(gf, bf));
        float delta = max - min;

        float v = max;
        float s = (max == 0.0F) ? 0.0F : (delta / max);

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

    /**
     * 深度バッファへの書き込みを有効化した半透明 RenderType。
     * 手前のポリゴンが奥の重複ポリゴンを遮蔽することで、奥行きのある立体的な透過表現を実現する。
     */
    private static final class DepthTranslucentRenderType extends RenderType {
        private DepthTranslucentRenderType(ResourceLocation texture) {
            super(
                    "innocent_abyss_depth_translucent",
                    DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS,
                    1536,
                    true,
                    true,
                    () -> {
                        RenderType.entityTranslucentCull(texture).setupRenderState();
                        RenderSystem.depthMask(true);
                    },
                    () -> {
                        RenderSystem.depthMask(false);
                        RenderType.entityTranslucentCull(texture).clearRenderState();
                    }
            );
        }
    }

    /**
     * GeckoLibのボーン計算・行列変換結果を1フレームにつき1回だけ記録し、
     * 以降の全オフセット描画・くり抜き描画でGCゼロのまま高速再利用する頂点キャッシュバッファ。
     */
    private static final class CapturedVertexBuffer implements VertexConsumer {
        private static final int FLOATS_PER_VERTEX = 5; // x, y, z, u, v
        private float[] data = new float[16384 * FLOATS_PER_VERTEX];
        private int vertexCount = 0;
        private int currentVertexIndex = -1;
        private final Vector3f tempVec = new Vector3f();

        public void reset() {
            this.vertexCount = 0;
            this.currentVertexIndex = -1;
        }

        public boolean isEmpty() {
            return this.vertexCount == 0;
        }

        private void ensureCapacity(int requiredVertices) {
            int requiredFloats = requiredVertices * FLOATS_PER_VERTEX;
            if (requiredFloats > this.data.length) {
                int newLength = Math.max(this.data.length * 2, requiredFloats);
                this.data = Arrays.copyOf(this.data, newLength);
            }
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            int idx = this.vertexCount;
            ensureCapacity(idx + 1);
            int base = idx * FLOATS_PER_VERTEX;
            this.data[base] = x;
            this.data[base + 1] = y;
            this.data[base + 2] = z;
            this.data[base + 3] = 0.0F;
            this.data[base + 4] = 0.0F;
            this.currentVertexIndex = idx;
            this.vertexCount = idx + 1;
            return this;
        }

        @Override
        public VertexConsumer addVertex(Matrix4f pose, float x, float y, float z) {
            pose.transformPosition(x, y, z, this.tempVec);
            return addVertex(this.tempVec.x, this.tempVec.y, this.tempVec.z);
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            if (this.currentVertexIndex >= 0) {
                int base = this.currentVertexIndex * FLOATS_PER_VERTEX;
                this.data[base + 3] = u;
                this.data[base + 4] = v;
            }
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }

        /**
         * キャプチャ済みの全頂点に平行移動(shiftX, shiftY, shiftZ)を加算し、出力先バッファへ高速書き込みする。
         */
        public void emitShifted(VertexConsumer target, float shiftX, float shiftY, float shiftZ) {
            final float[] d = this.data;
            final int count = this.vertexCount;
            for (int i = 0; i < count; i++) {
                int base = i * FLOATS_PER_VERTEX;
                target.addVertex(d[base] + shiftX, d[base + 1] + shiftY, d[base + 2] + shiftZ)
                        .setColor(255, 255, 255, 255)
                        .setUv(d[base + 3], d[base + 4])
                        .setOverlay(OverlayTexture.NO_OVERLAY)
                        .setLight(LightTexture.FULL_BRIGHT)
                        .setNormal(0.0F, 1.0F, 0.0F);
            }
        }
    }

    /**
     * 1秒（20ティック）ごとにパルス状に輪郭が膨張・収縮する真紅（クリムゾン）のギザギザアウトラインレイヤー。
     * reRenderを毎フレーム1回だけに集約して頂点キャッシュを再利用し、見た目と機能を一切損なわずに高速化。
     */
    private static class InnocentAbyssJaggedCrimsonOutlineLayer extends GeoRenderLayer<InnocentAbyssEntity> {
        private static final float PULSE_PERIOD_TICKS = 20.0F;         // 1秒（20ティック）周期
        private static final float PULSE_ATTACK_RATIO = 0.18F;         // 最初の0.18秒で急速に膨張し、残りで余韻収縮
        private static final float BASE_MIN_WORLD_WIDTH = 0.72F;       // 通常時の枠線太さ
        private static final float BASE_MAX_WORLD_WIDTH = 1.65F;       // パルス膨張ピーク時の枠線太さ
        private static final float MAX_SPIKE_MULTIPLIER = 3.10F;       // ギザギザのトゲの最大突出倍率
        private static final float SPIKE_COUNT = 20.0F;                // 全周のギザギザの歯数
        private static final float OUTLINE_ALPHA = 0.75F;              // 不透明度 75% 固定
        private static final int BASE_DIRECTIONS = 10;                 // 内側ベース枠線の10方向
        private static final int JAGGED_DIRECTIONS = 40;               // 鋭いギザギザを刻む全周40方向
        private static final float MODEL_CENTER_Y = 1.45F;

        private static final float[] BASE_COS = new float[BASE_DIRECTIONS];
        private static final float[] BASE_SIN = new float[BASE_DIRECTIONS];
        private static final float[] JAGGED_COS = new float[JAGGED_DIRECTIONS];
        private static final float[] JAGGED_SIN = new float[JAGGED_DIRECTIONS];
        private static final float[] JAGGED_SPIKE = new float[JAGGED_DIRECTIONS];

        static {
            for (int d = 0; d < BASE_DIRECTIONS; d++) {
                float angle = (float) (d * (2.0D * Math.PI / BASE_DIRECTIONS));
                BASE_COS[d] = Mth.cos(angle);
                BASE_SIN[d] = Mth.sin(angle);
            }
            for (int d = 0; d < JAGGED_DIRECTIONS; d++) {
                float angle = (float) (d * (2.0D * Math.PI / JAGGED_DIRECTIONS));
                JAGGED_COS[d] = Mth.cos(angle);
                JAGGED_SIN[d] = Mth.sin(angle);
                JAGGED_SPIKE[d] = computeJaggedSpikeFactor(angle);
            }
        }

        private final CapturedVertexBuffer capturedVertices = new CapturedVertexBuffer();

        public InnocentAbyssJaggedCrimsonOutlineLayer(InnocentAbyssRenderer renderer) {
            super(renderer);
        }

        @Override
        public void render(PoseStack poseStack, InnocentAbyssEntity animatable, BakedGeoModel bakedModel,
                           @Nullable RenderType renderType, MultiBufferSource bufferSource,
                           @Nullable VertexConsumer buffer, float partialTick, int packedLight, int packedOverlay) {
            if (!animatable.isAlive() || !(bufferSource instanceof MultiBufferSource.BufferSource bs)) {
                return;
            }

            Minecraft mc = Minecraft.getInstance();
            Camera camera = mc.gameRenderer.getMainCamera();
            double distSqr = camera.getPosition().distanceToSqr(animatable.position());

            // 150m以上離れている場合はアウトライン描画をスキップ
            if (distSqr > 150.0D * 150.0D) {
                return;
            }

            // 先にボス本体の描画をフラッシュして画面と深度バッファへ確定させる
            bs.endBatch();

            RenderTarget mainTarget = mc.getMainRenderTarget();
            if (!mainTarget.isStencilEnabled()) {
                mainTarget.enableStencil();
            }

            // 1秒（20ティック）おきのパルス波形（急速膨張 -> 余韻収縮）を算出
            float rawTicks = animatable.tickCount + partialTick;
            float pulse = computeOneSecondPulse(rawTicks);
            float baseWorldRadius = Mth.lerp(pulse, BASE_MIN_WORLD_WIDTH, BASE_MAX_WORLD_WIDTH);

            int rCol;
            int gCol;
            int bCol;
            if (animatable.isGamingMode()) {
                int rgb = Mth.hsvToRgb(animatable.getHueShift(partialTick), 0.85F, 1.0F);
                rCol = (rgb >> 16) & 0xFF;
                gCol = (rgb >> 8) & 0xFF;
                bCol = rgb & 0xFF;
            } else {
                float whiteFactor = computeWhiteFactor(animatable.getHpRatio());
                // HP 50%以上(whiteFactor=1.0)は白(255,255,255)、50%〜45%で真紅(220,12,32)へ滑らかに変化
                rCol = Math.round(Mth.lerp(whiteFactor, 220.0F, 255.0F));
                gCol = Math.round(Mth.lerp(whiteFactor, 12.0F, 255.0F));
                bCol = Math.round(Mth.lerp(whiteFactor, 32.0F, 255.0F));
            }
            int aCol = Mth.clamp(Math.round(OUTLINE_ALPHA * 255.0F), 0, 255);

            Matrix4f originalProj = new Matrix4f(RenderSystem.getProjectionMatrix());
            VertexSorting originalSorting = RenderSystem.getVertexSorting();

            Vector4f centerClip = new Vector4f(0.0F, MODEL_CENTER_Y, 0.0F, 1.0F)
                    .mul(poseStack.last().pose())
                    .mul(RenderSystem.getModelViewMatrix())
                    .mul(originalProj);
            if (centerClip.w <= 0.001F) {
                return;
            }
            float ndcCenterZ = Mth.clamp(centerClip.z / centerClip.w, -0.999F, 0.999F);

            // 1. GeckoLibのreRenderを毎フレーム1回だけ実行して全ボーン適用済み頂点をキャッシュ
            ResourceLocation maskTex = getTextureResource(animatable);
            RenderType maskRenderType = MASK_CUTOUT_CACHE.computeIfAbsent(maskTex, RenderType::entityCutoutNoCull);

            this.capturedVertices.reset();
            getRenderer().reRender(
                    bakedModel, poseStack, bs, animatable, maskRenderType,
                    this.capturedVertices, partialTick, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF
            );
            if (this.capturedVertices.isEmpty()) {
                return;
            }

            // カメラの右ベクトル・上ベクトルを取得
            Vector3f leftVec = camera.getLeftVector();
            Vector3f upVec = camera.getUpVector();
            float rightX = -leftVec.x();
            float rightY = -leftVec.y();
            float rightZ = -leftVec.z();
            float upX = upVec.x();
            float upY = upVec.y();
            float upZ = upVec.z();

            // 距離に応じたLOD段階（0: 近距離フル / 1: 中距離45m〜 / 2: 遠距離95m〜）
            int lodLevel = (distSqr > 95.0D * 95.0D) ? 2 : ((distSqr > 45.0D * 45.0D) ? 1 : 0);

            Matrix4f identityMatrix = new Matrix4f();
            RenderType outlineFillRenderType = RenderType.entityTranslucent(WHITE_TEX);

            GL11.glEnable(GL11.GL_STENCIL_TEST);

            try {
                // ステンシルバッファを0クリア
                RenderSystem.stencilMask(0xFF);
                RenderSystem.clearStencil(0);
                RenderSystem.clear(GL11.GL_STENCIL_BUFFER_BIT, Minecraft.ON_OSX);

                RenderSystem.colorMask(false, false, false, false);
                RenderSystem.depthMask(false);
                RenderSystem.stencilFunc(GL11.GL_ALWAYS, 1, 0xFF);
                RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);

                VertexConsumer maskBuffer = bs.getBuffer(maskRenderType);

                // 2a. 内側ベース枠線を書き込み（LODに応じて間引き）
                int baseStride = (lodLevel == 2) ? 2 : 1;
                for (int d = 0; d < BASE_DIRECTIONS; d += baseStride) {
                    float viewX = BASE_COS[d] * baseWorldRadius;
                    float viewY = BASE_SIN[d] * baseWorldRadius;
                    this.capturedVertices.emitShifted(
                            maskBuffer,
                            rightX * viewX + upX * viewY,
                            rightY * viewX + upY * viewY,
                            rightZ * viewX + upZ * viewY
                    );
                }

                // 2b. 大小20歯の三角波スパイクでオフセットし、ギザギザのトゲ輪郭を「1」として一括書き込み
                int dirStride = (lodLevel == 2) ? 4 : ((lodLevel == 1) ? 2 : 1);
                float stepStride = (lodLevel == 0) ? (baseWorldRadius * 0.95F) : (baseWorldRadius * 1.45F);

                for (int d = 0; d < JAGGED_DIRECTIONS; d += dirStride) {
                    float spike = JAGGED_SPIKE[d];
                    if (spike <= 0.08F) {
                        continue;
                    }

                    float targetRadius = baseWorldRadius * Mth.lerp(spike, 1.0F, MAX_SPIKE_MULTIPLIER);
                    float extraDistance = targetRadius - baseWorldRadius;
                    int steps = Math.max(1, Mth.ceil(extraDistance / stepStride));

                    float cosA = JAGGED_COS[d];
                    float sinA = JAGGED_SIN[d];
                    for (int s = 1; s <= steps; s++) {
                        float dist = baseWorldRadius + extraDistance * ((float) s / steps);
                        float viewX = cosA * dist;
                        float viewY = sinA * dist;
                        this.capturedVertices.emitShifted(
                                maskBuffer,
                                rightX * viewX + upX * viewY,
                                rightY * viewX + upY * viewY,
                                rightZ * viewX + upZ * viewY
                        );
                    }
                }
                bs.endBatch(maskRenderType);

                // 2c. キャプチャ済み等倍頂点で内側を「0」にくり抜き、ギザギザの枠線部分だけを残す
                RenderSystem.stencilFunc(GL11.GL_ALWAYS, 0, 0xFF);
                RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);

                VertexConsumer cutoutBuffer = bs.getBuffer(maskRenderType);
                this.capturedVertices.emitShifted(cutoutBuffer, 0.0F, 0.0F, 0.0F);
                bs.endBatch(maskRenderType);

                // 3. カラー描画を戻し、ステンシル値「1（ギザギザ枠線部分）」を真紅（不透明度75%）で塗りつぶす
                RenderSystem.colorMask(true, true, true, true);
                RenderSystem.stencilMask(0x00);
                RenderSystem.stencilFunc(GL11.GL_EQUAL, 1, 0xFF);
                RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);

                RenderSystem.setProjectionMatrix(identityMatrix, originalSorting);
                Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
                modelViewStack.pushMatrix();
                modelViewStack.identity();
                RenderSystem.applyModelViewMatrix();

                try {
                    VertexConsumer fillBuffer = bs.getBuffer(outlineFillRenderType);
                    fillBuffer.addVertex(identityMatrix, -1.0F, -1.0F, ndcCenterZ)
                            .setColor(rCol, gCol, bCol, aCol).setUv(0.0F, 1.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                            .setNormal(0.0F, 0.0F, 1.0F);
                    fillBuffer.addVertex(identityMatrix, 1.0F, -1.0F, ndcCenterZ)
                            .setColor(rCol, gCol, bCol, aCol).setUv(1.0F, 1.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                            .setNormal(0.0F, 0.0F, 1.0F);
                    fillBuffer.addVertex(identityMatrix, 1.0F, 1.0F, ndcCenterZ)
                            .setColor(rCol, gCol, bCol, aCol).setUv(1.0F, 0.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                            .setNormal(0.0F, 0.0F, 1.0F);
                    fillBuffer.addVertex(identityMatrix, -1.0F, 1.0F, ndcCenterZ)
                            .setColor(rCol, gCol, bCol, aCol).setUv(0.0F, 0.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                            .setNormal(0.0F, 0.0F, 1.0F);
                    bs.endBatch(outlineFillRenderType);
                } finally {
                    modelViewStack.popMatrix();
                    RenderSystem.applyModelViewMatrix();
                }
            } finally {
                // 射影行列・ModelView行列・OpenGLステートを確実に復元
                RenderSystem.setProjectionMatrix(originalProj, originalSorting);
                RenderSystem.applyModelViewMatrix();
                RenderSystem.colorMask(true, true, true, true);
                RenderSystem.depthMask(true);
                RenderSystem.stencilMask(0xFF);
                RenderSystem.stencilFunc(GL11.GL_ALWAYS, 0, 0xFF);
                RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
                GL11.glDisable(GL11.GL_STENCIL_TEST);
            }
        }

        /**
         * 1秒（20ティック）ごとに「ドクン」と膨張して余韻を残しながら戻るパルス値（0.0〜1.0）を算出する。
         */
        private static float computeOneSecondPulse(float rawTicks) {
            float cycle = (rawTicks % PULSE_PERIOD_TICKS) / PULSE_PERIOD_TICKS;
            if (cycle < 0.0F) {
                cycle += 1.0F;
            }
            if (cycle < PULSE_ATTACK_RATIO) {
                float t = cycle / PULSE_ATTACK_RATIO;
                float inv = 1.0F - t;
                return 1.0F - inv * inv * inv;
            } else {
                float t = (cycle - PULSE_ATTACK_RATIO) / (1.0F - PULSE_ATTACK_RATIO);
                return (float) Math.pow(1.0F - t, 2.2D);
            }
        }

        private static float computeJaggedSpikeFactor(float angle) {
            float normalized = (angle / (float) (2.0D * Math.PI)) * SPIKE_COUNT;
            float frac = normalized - Mth.floor(normalized);
            float triangle = 1.0F - Math.abs(frac * 2.0F - 1.0F);
            // 大小のトゲが交互に並ぶように1歯おきに高さを変調
            int toothIndex = Mth.floor(normalized);
            float toothScale = (toothIndex % 2 == 0) ? 1.0F : 0.62F;
            return Mth.clamp(triangle * triangle * toothScale, 0.0F, 1.0F);
        }
    }
}