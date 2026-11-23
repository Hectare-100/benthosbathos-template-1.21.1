package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.hectare100.benthosbathos.registry.ModFluidTypes;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static net.hectare100.benthosbathos.client.BlackWaterVisualConfig.*;

@EventBusSubscriber(modid = "benthosbathos", value = Dist.CLIENT)
public class BlackWaterDarknessRenderer {

    private static final RenderType VOLUMETRIC_LIGHT_CONE = RenderType.create(
            "benthos_volumetric_light_cone",
            DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.TRIANGLES,
            4096,
            false,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getPositionColorShader))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false)
    );

    private record LightSourceInfo(
            int blockX, int blockY, int blockZ,
            float power,
            Vector3f color,
            double distSqToCam,
            float combinedFactor // crowdFactor * occlusionVisibility を事前計算してキャッシュ
    ) {}

    private static List<LightSourceInfo> stableLights = List.of();
    private static long lastScanTick = -100L;

    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (isCameraInBlackWater(event.getCamera())) {
            event.setRed(BASE_FOG_COLOR.x);
            event.setGreen(BASE_FOG_COLOR.y);
            event.setBlue(BASE_FOG_COLOR.z);
        }
    }

    // =========================================================================
    // 1. 光源ブロックの「最もプレイヤーに近い頂点」から伸びるボリュメトリック光円錐
    // =========================================================================
    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        Player player = mc.player;
        Camera camera = event.getCamera();

        if (level == null || player == null || !isCameraInBlackWater(camera)) {
            return;
        }

        Vec3 camPos = camera.getPosition();
        long gameTime = level.getGameTime();

        if (gameTime - lastScanTick >= SCAN_INTERVAL_TICKS) {
            stableLights = scanAndSortStrongLights(level, player, camPos);
            lastScanTick = gameTime;
        }

        if (stableLights.isEmpty()) {
            return;
        }

        float activeFogEnd = resolveActiveFogEnd(player);
        float fadeCompleteDist = activeFogEnd * FOG_OVERLAP_MIN_RATIO;
        float fadeStartDist = activeFogEnd + FOG_OVERLAP_OUTER_MARGIN;

        // カメラ視線ベクトル（背後にある光源のスキップ用）
        Vec3 lookVec = new Vec3(camera.getLookVector());

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = bufferSource.getBuffer(VOLUMETRIC_LIGHT_CONE);

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = poseStack.last().pose();

        for (int i = stableLights.size() - 1; i >= 0; i--) {
            LightSourceInfo light = stableLights.get(i);

            // 光源ブロック [blockX, blockX+1] のうち、最もプレイヤー（カメラ）に近い頂点を取得
            double vx = (camPos.x < light.blockX + 0.5) ? light.blockX : (light.blockX + 1.0);
            double vy = (camPos.y < light.blockY + 0.5) ? light.blockY : (light.blockY + 1.0);
            double vz = (camPos.z < light.blockZ + 0.5) ? light.blockZ : (light.blockZ + 1.0);

            double dx = camPos.x - vx;
            double dy = camPos.y - vy;
            double dz = camPos.z - vz;
            double distSq = dx * dx + dy * dy + dz * dz;

            if (distSq <= fadeCompleteDist * fadeCompleteDist || distSq >= MAX_SCAN_RADIUS * MAX_SCAN_RADIUS) {
                continue;
            }

            // カメラの真後ろにある光源はスキップしてGPU負荷を削減（視界外カリング）
            if ((-dx * lookVec.x - dy * lookVec.y - dz * lookVec.z) < -12.0) {
                continue;
            }

            double dist = Math.sqrt(distSq);
            double invDist = 1.0 / dist;
            Vec3 axisDir = new Vec3(dx * invDist, dy * invDist, dz * invDist);

            // 1. 霧の視界境界とかぶせる滑らかなフェードアウト
            float fogBoundaryFade = Mth.clamp(((float) dist - fadeCompleteDist) / (fadeStartDist - fadeCompleteDist), 0.0F, 1.0F);
            fogBoundaryFade = fogBoundaryFade * fogBoundaryFade * (3.0F - 2.0F * fogBoundaryFade);

            // 2. スキャン上限境界での遠端フェードイン
            float outerBoundaryFade = 1.0F;
            if (dist > OUTER_FADE_START) {
                float t = (MAX_SCAN_RADIUS - (float) dist) / (MAX_SCAN_RADIUS - OUTER_FADE_START);
                outerBoundaryFade = Mth.clamp(t * t * (3.0F - 2.0F * t), 0.0F, 1.0F);
            }

            // 3. 中距離〜遠距離の基本グラデーション減衰
            float distRatio = Mth.clamp(((float) dist - fadeCompleteDist) / (OUTER_FADE_START - fadeCompleteDist), 0.0F, 1.0F);
            float distanceGradient = Mth.lerp(distRatio, 1.0F, 0.30F);

            float alpha = fogBoundaryFade * outerBoundaryFade * distanceGradient
                    * light.combinedFactor * (0.34F + light.power * 0.28F);
            if (alpha <= 0.004F) {
                continue;
            }

            // 最も近い頂点からわずかにカメラ側へ浮かせた位置を光円錐の起点にする
            Vec3 apexPos = new Vec3(
                    vx + axisDir.x * VERTEX_MICRO_OFFSET,
                    vy + axisDir.y * VERTEX_MICRO_OFFSET,
                    vz + axisDir.z * VERTEX_MICRO_OFFSET
            );

            float availableDist = Math.max(0.5F, (float) dist - VERTEX_MICRO_OFFSET);
            float coneLength = Math.min(availableDist * 0.65F, CONE_LENGTH_BASE * (0.7F + light.power * 0.5F) * (1.0F + distRatio * 0.85F));
            float coneRadius = CONE_RADIUS_BASE * (0.7F + light.power * 0.5F) * (1.0F + distRatio * 1.15F);

            renderLightCone(mat, consumer, apexPos, axisDir, coneLength, coneRadius, light.color, alpha);
        }

        poseStack.popPose();
        bufferSource.endBatch(VOLUMETRIC_LIGHT_CONE);
    }

    private static float resolveActiveFogEnd(Player player) {
        if (player.hasEffect(ModEffects.ABYSSAL_BLESSING)) {
            return FOG_END_ABYSSAL_BLESSING;
        }
        if (player.hasEffect(MobEffects.NIGHT_VISION)) {
            return FOG_END_NIGHT_VISION;
        }
        return FOG_END_NORMAL;
    }

    private static void renderLightCone(Matrix4f mat, VertexConsumer consumer,
                                        Vec3 apex, Vec3 axisDir, float length, float radius,
                                        Vector3f color, float alpha) {
        Vec3 worldUp = Math.abs(axisDir.y) > 0.95 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 right = axisDir.cross(worldUp).normalize();
        Vec3 up = right.cross(axisDir).normalize();

        Vec3 baseCenter = apex.add(axisDir.scale(length));

        // 軽量化のため円周分割数を 12 に最適化（2重シェルで十分な滑らかさを維持）
        int segments = 12;
        renderSingleConeShell(mat, consumer, apex, baseCenter, right, up, radius * 0.45F, color, alpha, segments);
        renderSingleConeShell(mat, consumer, apex, baseCenter, right, up, radius, color, alpha * 0.42F, segments);
    }

    private static void renderSingleConeShell(Matrix4f mat, VertexConsumer consumer,
                                              Vec3 apex, Vec3 baseCenter, Vec3 right, Vec3 up,
                                              float radius, Vector3f color, float apexAlpha, int segments) {
        float r = color.x;
        float g = color.y;
        float b = color.z;

        double stepAngle = (2.0 * Math.PI) / segments;
        for (int i = 0; i < segments; i++) {
            double a1 = i * stepAngle;
            double a2 = (i + 1) * stepAngle;

            double cos1 = Math.cos(a1) * radius;
            double sin1 = Math.sin(a1) * radius;
            double cos2 = Math.cos(a2) * radius;
            double sin2 = Math.sin(a2) * radius;

            float p1x = (float) (baseCenter.x + right.x * cos1 + up.x * sin1);
            float p1y = (float) (baseCenter.y + right.y * cos1 + up.y * sin1);
            float p1z = (float) (baseCenter.z + right.z * cos1 + up.z * sin1);

            float p2x = (float) (baseCenter.x + right.x * cos2 + up.x * sin2);
            float p2y = (float) (baseCenter.y + right.y * cos2 + up.y * sin2);
            float p2z = (float) (baseCenter.z + right.z * cos2 + up.z * sin2);

            consumer.addVertex(mat, (float) apex.x, (float) apex.y, (float) apex.z)
                    .setColor(r, g, b, apexAlpha);
            consumer.addVertex(mat, p1x, p1y, p1z)
                    .setColor(r, g, b, 0.0F);
            consumer.addVertex(mat, p2x, p2y, p2z)
                    .setColor(r, g, b, 0.0F);
        }
    }

    // =========================================================================
    // 2. 陰・霧とは独立した「水中らしい視覚効果」（暗視ポーション時も常に維持）
    // =========================================================================
    @SubscribeEvent
    public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        Player player = mc.player;
        Camera camera = mc.gameRenderer.getMainCamera();

        if (level == null || player == null || !isCameraInBlackWater(camera)) {
            return;
        }

        GuiGraphics guiGraphics = event.getGuiGraphics();
        int width = guiGraphics.guiWidth();
        int height = guiGraphics.guiHeight();

        float time = (level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(true)) * 0.05F;
        int pulseAlpha = (int) (46 + Mth.sin(time) * 8);
        int dynamicWaterTint = (pulseAlpha << 24) | (UNDERWATER_SCREEN_TINT & 0x00FFFFFF);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        guiGraphics.fill(0, 0, width, height, dynamicWaterTint);

        int vignetteDepthY = height / 4;
        int vignetteDepthX = width / 5;
        int edgeColor = UNDERWATER_VIGNETTE_EDGE;
        int transparentColor = (UNDERWATER_VIGNETTE_EDGE & 0x00FFFFFF);

        guiGraphics.fillGradient(0, 0, width, vignetteDepthY, edgeColor, transparentColor);
        guiGraphics.fillGradient(0, height - vignetteDepthY, width, height, transparentColor, edgeColor);

        int sideShade = 0x48020816;
        guiGraphics.fill(0, 0, vignetteDepthX / 2, height, sideShade);
        guiGraphics.fill(width - vignetteDepthX / 2, 0, width, height, sideShade);

        RenderSystem.disableBlend();
    }

    /**
     * 【軽量化スキャン】
     * 1. LevelChunkSection.hasOnlyAir() で空セクションをスキップ
     * 2. 4ブロック単位の空間ハッシュマップで O(N) 高速密集度計算
     * 3. 遮蔽レイキャスト（3点）をスキャン時に実行してキャッシュ
     */
    private static List<LightSourceInfo> scanAndSortStrongLights(ClientLevel level, Player player, Vec3 camPos) {
        List<RawLight> rawLights = new ArrayList<>();
        Long2IntOpenHashMap cellCounts = new Long2IntOpenHashMap();

        BlockPos center = BlockPos.containing(camPos);
        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();

        int minChunkX = (center.getX() - MAX_SCAN_RADIUS) >> 4;
        int maxChunkX = (center.getX() + MAX_SCAN_RADIUS) >> 4;
        int minChunkZ = (center.getZ() - MAX_SCAN_RADIUS) >> 4;
        int maxChunkZ = (center.getZ() + MAX_SCAN_RADIUS) >> 4;

        int minY = Math.max(level.getMinBuildHeight(), center.getY() - MAX_SCAN_RADIUS);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, center.getY() + MAX_SCAN_RADIUS);
        double maxDistSq = (double) MAX_SCAN_RADIUS * MAX_SCAN_RADIUS;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                LevelChunk chunk = level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();

                int startX = Math.max(cx << 4, center.getX() - MAX_SCAN_RADIUS);
                int endX = Math.min((cx << 4) + 15, center.getX() + MAX_SCAN_RADIUS);
                int startZ = Math.max(cz << 4, center.getZ() - MAX_SCAN_RADIUS);
                int endZ = Math.min((cz << 4) + 15, center.getZ() + MAX_SCAN_RADIUS);

                int minSecIdx = Math.max(0, level.getSectionIndex(minY));
                int maxSecIdx = Math.min(sections.length - 1, level.getSectionIndex(maxY));

                for (int secIdx = minSecIdx; secIdx <= maxSecIdx; secIdx++) {
                    LevelChunkSection section = sections[secIdx];
                    if (section == null || section.hasOnlyAir()) continue;

                    int secMinY = Math.max(minY, level.getSectionYFromSectionIndex(secIdx) << 4);
                    int secMaxY = Math.min(maxY, (level.getSectionYFromSectionIndex(secIdx) << 4) + 15);

                    for (int y = secMinY; y <= secMaxY; y++) {
                        for (int z = startZ; z <= endZ; z++) {
                            for (int x = startX; x <= endX; x++) {
                                mutablePos.set(x, y, z);
                                BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
                                int emission = state.getLightEmission(level, mutablePos);
                                if (emission >= MIN_LIGHT_EMISSION) {
                                    double dx = (x + 0.5) - camPos.x;
                                    double dy = (y + 0.5) - camPos.y;
                                    double dz = (z + 0.5) - camPos.z;
                                    double distSq = dx * dx + dy * dy + dz * dz;
                                    if (distSq <= maxDistSq) {
                                        Vector3f color = resolveLightColor(state.getBlock());
                                        rawLights.add(new RawLight(x, y, z, (emission - 7) / 8.0F, color, distSq));

                                        // 4ブロック単位の空間セルにカウント登録（O(N)高速密集度計算用）
                                        long cellKey = BlockPos.asLong(x >> 2, y >> 2, z >> 2);
                                        cellCounts.addTo(cellKey, 1);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        List<LightSourceInfo> result = new ArrayList<>(rawLights.size());
        for (RawLight raw : rawLights) {
            // 1. 最もプレイヤーに近い頂点座標を算出
            double vx = (camPos.x < raw.x + 0.5) ? raw.x : (raw.x + 1.0);
            double vy = (camPos.y < raw.y + 0.5) ? raw.y : (raw.y + 1.0);
            double vz = (camPos.z < raw.z + 0.5) ? raw.z : (raw.z + 1.0);

            Vec3 nearestVertex = new Vec3(vx, vy, vz);
            Vec3 toCam = camPos.subtract(nearestVertex);
            double len = toCam.length();
            Vec3 axisDir = (len > 0.001) ? toCam.scale(1.0 / len) : new Vec3(0, 1, 0);

            // 2. 3点レイキャスト遮蔽判定（スキャン時に実行してキャッシュ）
            float occlusionVisibility = computeOcclusionVisibilityFast(level, player, camPos, nearestVertex, axisDir);
            if (occlusionVisibility <= 0.01F) {
                continue;
            }

            // 3. 空間セルによる O(1) 密集抑制計算
            long cellKey = BlockPos.asLong(raw.x >> 2, raw.y >> 2, raw.z >> 2);
            int nearbyCount = Math.max(0, cellCounts.get(cellKey) - 1);
            float crowdFactor = 1.0F / (1.0F + nearbyCount * 0.35F);

            result.add(new LightSourceInfo(
                    raw.x, raw.y, raw.z,
                    raw.power, raw.color, raw.distSqToCam,
                    crowdFactor * occlusionVisibility
            ));
        }

        result.sort(Comparator.comparingDouble(LightSourceInfo::distSqToCam));
        return result;
    }

    /**
     * 最近頂点の少し手前・左・右の3点からカメラへレイを飛ばし、遮蔽率を軽量判定する
     */
    private static float computeOcclusionVisibilityFast(ClientLevel level, Player player, Vec3 camPos, Vec3 nearestVertex, Vec3 axisDir) {
        Vec3 baseSample = nearestVertex.add(axisDir.scale(0.18));

        Vec3 worldUp = Math.abs(axisDir.y) > 0.95 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 right = axisDir.cross(worldUp).normalize();

        double spread = 0.42;
        int clearRays = 0;

        if (isRayClear(level, player, baseSample, camPos)) clearRays++;
        if (isRayClear(level, player, baseSample.add(right.scale(spread)), camPos)) clearRays++;
        if (isRayClear(level, player, baseSample.subtract(right.scale(spread)), camPos)) clearRays++;

        return clearRays / 3.0F;
    }

    private static boolean isRayClear(ClientLevel level, Player player, Vec3 start, Vec3 end) {
        BlockHitResult hit = level.clip(new ClipContext(
                start,
                end,
                ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE,
                player
        ));
        return hit.getType() == HitResult.Type.MISS;
    }

    private record RawLight(int x, int y, int z, float power, Vector3f color, double distSqToCam) {}

    private static Vector3f resolveLightColor(Block block) {
        String id = block.getDescriptionId();
        if (id.contains("obsidian") || id.contains("magma") || id.contains("lava") || id.contains("redstone")) {
            return new Vector3f(1.0F, 0.38F, 0.12F);
        }
        if (id.contains("soul") || id.contains("prismarine") || id.contains("lantern")) {
            return new Vector3f(0.45F, 0.88F, 1.0F);
        }
        return new Vector3f(0.95F, 0.85F, 0.65F);
    }

    public static boolean isCameraInBlackWater(Camera camera) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return false;
        FluidState fluidState = level.getFluidState(BlockPos.containing(camera.getPosition()));
        return !fluidState.isEmpty()
                && fluidState.getType().getFluidType() == ModFluidTypes.BLACK_WATER_FLUID_TYPE.get();
    }
}