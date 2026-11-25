package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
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
import net.minecraft.world.level.ChunkPos;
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

    // 三角関数（sin/cos）の事前テーブル化
    private static final int SEGMENTS_HIGH = 12;
    private static final int SEGMENTS_LOW = 6;
    private static final float[] COS_12 = new float[SEGMENTS_HIGH + 1];
    private static final float[] SIN_12 = new float[SEGMENTS_HIGH + 1];
    private static final float[] COS_6 = new float[SEGMENTS_LOW + 1];
    private static final float[] SIN_6 = new float[SEGMENTS_LOW + 1];

    static {
        for (int i = 0; i <= SEGMENTS_HIGH; i++) {
            double angle = (i * 2.0 * Math.PI) / SEGMENTS_HIGH;
            COS_12[i] = (float) Math.cos(angle);
            SIN_12[i] = (float) Math.sin(angle);
        }
        for (int i = 0; i <= SEGMENTS_LOW; i++) {
            double angle = (i * 2.0 * Math.PI) / SEGMENTS_LOW;
            COS_6[i] = (float) Math.cos(angle);
            SIN_6[i] = (float) Math.sin(angle);
        }
    }

    // データ構造
    private record CachedBlockLight(BlockPos pos, float power, Vector3f color) {}

    private static final class ClusteredLightCone {
        final long cellKey;
        final Vec3 centerPos;
        final float power;
        final int lightCount;
        final Vector3f color;
        final float scaleBoost;
        final float alphaBoost;
        final float effectiveMaxRadius;
        final float effectiveFadeStart;
        final double distSqToCam;
        float targetOcclusion;
        float currentOcclusion;

        ClusteredLightCone(long cellKey, Vec3 centerPos, float power, int lightCount,
                           Vector3f color, float scaleBoost, float alphaBoost,
                           float effectiveMaxRadius, double distSqToCam) {
            this.cellKey = cellKey;
            this.centerPos = centerPos;
            this.power = power;
            this.lightCount = lightCount;
            this.color = color;
            this.scaleBoost = scaleBoost;
            this.alphaBoost = alphaBoost;
            this.effectiveMaxRadius = effectiveMaxRadius;
            this.effectiveFadeStart = effectiveMaxRadius * (OUTER_FADE_START / (float) MAX_SCAN_RADIUS);
            this.distSqToCam = distSqToCam;
            this.targetOcclusion = 1.0F;
            this.currentOcclusion = 1.0F;
        }
    }

    // 分散走査＆安定補間用キャッシュ（距離拡張に合わせて1tickあたり5チャンクに微増）
    private static final int CHUNKS_PER_TICK = 5;

    private static final Long2ObjectOpenHashMap<List<CachedBlockLight>> CHUNK_LIGHT_CACHE = new Long2ObjectOpenHashMap<>();
    private static final Long2FloatOpenHashMap OCCLUSION_STATE_CACHE = new Long2FloatOpenHashMap();
    private static final List<Long> PENDING_CHUNK_QUEUE = new ArrayList<>();
    private static int queueCursor = 0;
    private static int lastCenterChunkX = Integer.MIN_VALUE;
    private static int lastCenterChunkZ = Integer.MIN_VALUE;

    private static List<ClusteredLightCone> activeCones = List.of();
    private static long lastClusterTick = -100L;
    private static long lastRenderNanoTime = 0L;
    private static ClientLevel lastLevel = null;

    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (isCameraInBlackWater(event.getCamera())) {
            event.setRed(BASE_FOG_COLOR.x);
            event.setGreen(BASE_FOG_COLOR.y);
            event.setBlue(BASE_FOG_COLOR.z);
        }
    }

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

        if (level != lastLevel) {
            CHUNK_LIGHT_CACHE.clear();
            OCCLUSION_STATE_CACHE.clear();
            PENDING_CHUNK_QUEUE.clear();
            activeCones = List.of();
            lastCenterChunkX = Integer.MIN_VALUE;
            lastLevel = level;
        }

        long nowNano = System.nanoTime();
        float deltaSec = lastRenderNanoTime == 0L
                ? 0.016F
                : Mth.clamp((nowNano - lastRenderNanoTime) * 1.0e-9F, 0.001F, 0.1F);
        lastRenderNanoTime = nowNano;

        float lerpFactor = 1.0F - (float) Math.exp(-7.0 * deltaSec);

        Vec3 camPos = camera.getPosition();
        Vector3f lookVecJoml = camera.getLookVector();
        Vec3 camLookDir = new Vec3(lookVecJoml.x, lookVecJoml.y, lookVecJoml.z);
        long gameTime = level.getGameTime();

        stepDistributedChunkScan(level, camPos);

        if (gameTime - lastClusterTick >= SCAN_INTERVAL_TICKS) {
            activeCones = rebuildAndRaycastClusters(level, camPos, camLookDir);
            lastClusterTick = gameTime;
        }

        if (activeCones.isEmpty()) {
            return;
        }

        float activeFogEnd = resolveActiveFogEnd(player);
        float fadeCompleteDist = activeFogEnd * FOG_OVERLAP_MIN_RATIO;
        float fadeStartDist = activeFogEnd + FOG_OVERLAP_OUTER_MARGIN;

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = bufferSource.getBuffer(VOLUMETRIC_LIGHT_CONE);

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = poseStack.last().pose();

        for (int i = activeCones.size() - 1; i >= 0; i--) {
            ClusteredLightCone cone = activeCones.get(i);

            cone.currentOcclusion = Mth.lerp(lerpFactor, cone.currentOcclusion, cone.targetOcclusion);
            OCCLUSION_STATE_CACHE.put(cone.cellKey, cone.currentOcclusion);

            if (cone.currentOcclusion <= 0.015F) {
                continue;
            }

            Vec3 apexBase = getClosestBlockCorner(cone.centerPos, camPos);
            Vec3 toCam = camPos.subtract(apexBase);
            double dist = toCam.length();

            if (dist <= fadeCompleteDist || dist >= cone.effectiveMaxRadius) {
                continue;
            }

            Vec3 axisDir = toCam.scale(1.0 / dist);

            double viewDot = camLookDir.dot(axisDir.scale(-1.0));
            if (viewDot < 0.15) {
                continue;
            }

            float fogBoundaryFade = Mth.clamp(((float) dist - fadeCompleteDist) / Math.max(0.5F, fadeStartDist - fadeCompleteDist), 0.0F, 1.0F);
            fogBoundaryFade = fogBoundaryFade * fogBoundaryFade * (3.0F - 2.0F * fogBoundaryFade);

            float outerBoundaryFade = 1.0F;
            if (dist > cone.effectiveFadeStart) {
                float span = Math.max(2.0F, cone.effectiveMaxRadius - cone.effectiveFadeStart);
                float t = (cone.effectiveMaxRadius - (float) dist) / span;
                outerBoundaryFade = Mth.clamp(t * t * (3.0F - 2.0F * t), 0.0F, 1.0F);
            }

            float normRange = Math.max(4.0F, cone.effectiveFadeStart - fadeCompleteDist);
            float distRatio = Mth.clamp(((float) dist - fadeCompleteDist) / normRange, 0.0F, 1.0F);
            float distanceGradient = Mth.lerp(distRatio, 1.0F, 0.28F);

            float sizeStabilityGain = cone.lightCount == 1 ? 0.88F : 1.0F;

            float alpha = fogBoundaryFade * outerBoundaryFade * distanceGradient
                    * cone.alphaBoost * cone.currentOcclusion * sizeStabilityGain * (0.34F + cone.power * 0.28F);
            if (alpha <= 0.005F) {
                continue;
            }

            Vec3 apexPos = apexBase.add(axisDir.scale(VERTEX_MICRO_OFFSET));
            float availableDist = Math.max(0.4F, (float) dist - VERTEX_MICRO_OFFSET);
            float rawLength = CONE_LENGTH_BASE * cone.scaleBoost * (0.65F + cone.power * 0.5F) * (1.0F + distRatio * 0.75F);
            float coneLength = Math.min(availableDist * 0.65F, rawLength);
            float coneRadius = CONE_RADIUS_BASE * cone.scaleBoost * (0.65F + cone.power * 0.5F) * (1.0F + distRatio * 1.05F);

            float wallSoftness = Mth.clamp(coneLength / Math.max(1.5F, rawLength * 0.6F), 0.25F, 1.0F);
            alpha *= wallSoftness;

            boolean isHighLod = dist < 58.0;
            renderLightConeLOD(mat, consumer, apexPos, axisDir, coneLength, coneRadius, cone.color, alpha, isHighLod);
        }

        poseStack.popPose();
        bufferSource.endBatch(VOLUMETRIC_LIGHT_CONE);
    }

    private static void stepDistributedChunkScan(ClientLevel level, Vec3 camPos) {
        BlockPos center = BlockPos.containing(camPos);
        int centerChunkX = center.getX() >> 4;
        int centerChunkZ = center.getZ() >> 4;
        int chunkRadius = (MAX_SCAN_RADIUS >> 4) + 1;

        if (centerChunkX != lastCenterChunkX || centerChunkZ != lastCenterChunkZ || PENDING_CHUNK_QUEUE.isEmpty()) {
            lastCenterChunkX = centerChunkX;
            lastCenterChunkZ = centerChunkZ;
            PENDING_CHUNK_QUEUE.clear();
            queueCursor = 0;

            List<ChunkPos> chunks = new ArrayList<>();
            for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
                for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                    chunks.add(new ChunkPos(centerChunkX + dx, centerChunkZ + dz));
                }
            }
            chunks.sort(Comparator.comparingInt(cp ->
                    (cp.x - centerChunkX) * (cp.x - centerChunkX) + (cp.z - centerChunkZ) * (cp.z - centerChunkZ)));

            for (ChunkPos cp : chunks) {
                PENDING_CHUNK_QUEUE.add(cp.toLong());
            }

            LongIterator it = CHUNK_LIGHT_CACHE.keySet().iterator();
            while (it.hasNext()) {
                long key = it.nextLong();
                int cx = ChunkPos.getX(key);
                int cz = ChunkPos.getZ(key);
                if (Math.abs(cx - centerChunkX) > chunkRadius + 1 || Math.abs(cz - centerChunkZ) > chunkRadius + 1) {
                    it.remove();
                }
            }
        }

        int minY = Math.max(level.getMinBuildHeight(), center.getY() - MAX_SCAN_RADIUS);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, center.getY() + MAX_SCAN_RADIUS);

        int processed = 0;
        while (processed < CHUNKS_PER_TICK && !PENDING_CHUNK_QUEUE.isEmpty()) {
            if (queueCursor >= PENDING_CHUNK_QUEUE.size()) {
                queueCursor = 0;
            }
            long chunkKey = PENDING_CHUNK_QUEUE.get(queueCursor++);
            int cx = ChunkPos.getX(chunkKey);
            int cz = ChunkPos.getZ(chunkKey);

            if (level.hasChunk(cx, cz)) {
                LevelChunk chunk = level.getChunk(cx, cz);
                CHUNK_LIGHT_CACHE.put(chunkKey, scanSingleChunkSections(level, chunk, minY, maxY));
            } else {
                CHUNK_LIGHT_CACHE.remove(chunkKey);
            }
            processed++;
        }
    }

    private static List<CachedBlockLight> scanSingleChunkSections(ClientLevel level, LevelChunk chunk, int minY, int maxY) {
        List<CachedBlockLight> found = new ArrayList<>();
        LevelChunkSection[] sections = chunk.getSections();
        int minSectionIndex = Math.max(0, level.getSectionIndex(minY));
        int maxSectionIndex = Math.min(sections.length - 1, level.getSectionIndex(maxY));

        int baseBlockX = chunk.getPos().getMinBlockX();
        int baseBlockZ = chunk.getPos().getMinBlockZ();
        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();

        for (int secIdx = minSectionIndex; secIdx <= maxSectionIndex; secIdx++) {
            LevelChunkSection section = sections[secIdx];
            if (section == null || section.hasOnlyAir()
                    || !section.maybeHas(state -> state.getLightEmission() >= MIN_LIGHT_EMISSION)) {
                continue;
            }

            int sectionMinY = level.getSectionYFromSectionIndex(secIdx) << 4;
            int startY = Math.max(minY, sectionMinY);
            int endY = Math.min(maxY, sectionMinY + 15);

            for (int y = startY; y <= endY; y++) {
                int localY = y & 15;
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, localY, z);
                        if (state.getLightEmission() < MIN_LIGHT_EMISSION) {
                            continue;
                        }
                        mutablePos.set(baseBlockX + x, y, baseBlockZ + z);
                        int exactEmission = state.getLightEmission(level, mutablePos);
                        if (exactEmission >= MIN_LIGHT_EMISSION) {
                            Vector3f color = resolveLightColor(state.getBlock());
                            float normalizedPower = (exactEmission - (MIN_LIGHT_EMISSION - 1)) / (float) (16 - MIN_LIGHT_EMISSION);
                            found.add(new CachedBlockLight(mutablePos.immutable(), normalizedPower, color));
                        }
                    }
                }
            }
        }
        return found;
    }

    private static List<ClusteredLightCone> rebuildAndRaycastClusters(ClientLevel level, Vec3 camPos, Vec3 camLookDir) {
        double maxDistSq = (double) MAX_SCAN_RADIUS * MAX_SCAN_RADIUS;
        Long2ObjectOpenHashMap<ClusterAccumulator> cellBuckets = new Long2ObjectOpenHashMap<>();

        for (List<CachedBlockLight> chunkLights : CHUNK_LIGHT_CACHE.values()) {
            if (chunkLights.isEmpty()) continue;
            for (CachedBlockLight light : chunkLights) {
                double dx = (light.pos.getX() + 0.5) - camPos.x;
                double dy = (light.pos.getY() + 0.5) - camPos.y;
                double dz = (light.pos.getZ() + 0.5) - camPos.z;
                double distSq = dx * dx + dy * dy + dz * dz;
                if (distSq > maxDistSq) continue;

                long cellKey = BlockPos.asLong(light.pos.getX() >> 2, light.pos.getY() >> 2, light.pos.getZ() >> 2);
                ClusterAccumulator acc = cellBuckets.get(cellKey);
                if (acc == null) {
                    acc = new ClusterAccumulator(cellKey);
                    cellBuckets.put(cellKey, acc);
                }
                acc.add(light);
            }
        }

        LongIterator cacheIt = OCCLUSION_STATE_CACHE.keySet().iterator();
        while (cacheIt.hasNext()) {
            long k = cacheIt.nextLong();
            if (!cellBuckets.containsKey(k)) {
                cacheIt.remove();
            }
        }

        List<ClusteredLightCone> newCones = new ArrayList<>(cellBuckets.size());
        for (ClusterAccumulator acc : cellBuckets.values()) {
            ClusteredLightCone cone = acc.build(camPos);

            if (cone.distSqToCam >= (double) cone.effectiveMaxRadius * cone.effectiveMaxRadius) {
                continue;
            }

            if (OCCLUSION_STATE_CACHE.containsKey(cone.cellKey)) {
                cone.currentOcclusion = OCCLUSION_STATE_CACHE.get(cone.cellKey);
            } else {
                cone.currentOcclusion = 0.0F;
            }

            Vec3 toLightDir = cone.centerPos.subtract(camPos).normalize();
            if (camLookDir.dot(toLightDir) >= 0.15) {
                Vec3 apexBase = getClosestBlockCorner(cone.centerPos, camPos);
                Vec3 axisDir = camPos.subtract(apexBase).normalize();
                double sampleSpread = cone.lightCount == 1 ? 0.12 : Math.min(0.36, 0.16 + (cone.lightCount - 1) * 0.04);
                float rawVisibility = computeOcclusionVisibility(level, camPos, apexBase, axisDir, sampleSpread);

                float prevVis = OCCLUSION_STATE_CACHE.getOrDefault(cone.cellKey, rawVisibility);
                cone.targetOcclusion = Mth.lerp(0.65F, prevVis, rawVisibility);
            } else {
                cone.targetOcclusion = 0.0F;
            }

            newCones.add(cone);
        }

        newCones.sort(Comparator.comparingDouble(c -> c.distSqToCam));
        return newCones;
    }

    private static final class ClusterAccumulator {
        final long cellKey;
        double sumX, sumY, sumZ;
        float maxPower;
        float sumPower;
        float sumR, sumG, sumB;
        int count;

        ClusterAccumulator(long cellKey) {
            this.cellKey = cellKey;
        }

        void add(CachedBlockLight light) {
            sumX += light.pos.getX() + 0.5;
            sumY += light.pos.getY() + 0.5;
            sumZ += light.pos.getZ() + 0.5;
            maxPower = Math.max(maxPower, light.power);
            sumPower += light.power;
            sumR += light.color.x;
            sumG += light.color.y;
            sumB += light.color.z;
            count++;
        }

        ClusteredLightCone build(Vec3 camPos) {
            Vec3 center = new Vec3(sumX / count, sumY / count, sumZ / count);
            Vector3f avgColor = new Vector3f(sumR / count, sumG / count, sumB / count);

            float scaleBoost = 1.0F + Math.min(0.85F, (count - 1) * 0.14F);
            float alphaBoost = Math.min(1.35F, 1.0F + (count - 1) * 0.06F);

            // 動的減衰半径も約30%底上げ（36.0F -> 48.0F 〜 MAX_SCAN_RADIUS 124.0F）
            float clusterEnergy = Math.min(1.0F, maxPower * 0.72F + (sumPower - maxPower) * 0.12F);
            float effectiveMaxRadius = Mth.lerp(clusterEnergy, 48.0F, (float) MAX_SCAN_RADIUS);

            return new ClusteredLightCone(
                    cellKey, center, maxPower, count, avgColor,
                    scaleBoost, alphaBoost, effectiveMaxRadius, center.distanceToSqr(camPos)
            );
        }
    }

    private static Vec3 getClosestBlockCorner(Vec3 blockCenter, Vec3 camPos) {
        double bx = Math.floor(blockCenter.x);
        double by = Math.floor(blockCenter.y);
        double bz = Math.floor(blockCenter.z);
        double vx = (camPos.x < bx + 0.5) ? bx : (bx + 1.0);
        double vy = (camPos.y < by + 0.5) ? by : (by + 1.0);
        double vz = (camPos.z < bz + 0.5) ? bz : (bz + 1.0);
        return new Vec3(vx, vy, vz);
    }

    private static float computeOcclusionVisibility(ClientLevel level, Vec3 camPos, Vec3 apexBase, Vec3 axisDir, double spread) {
        Vec3 baseSample = apexBase.add(axisDir.scale(0.18));
        Vec3 worldUp = Math.abs(axisDir.y) > 0.95 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 right = axisDir.cross(worldUp).normalize();
        Vec3 up = right.cross(axisDir).normalize();

        Vec3[] samplePoints = new Vec3[] {
                baseSample,
                baseSample.add(right.scale(spread)),
                baseSample.subtract(right.scale(spread)),
                baseSample.add(up.scale(spread)),
                baseSample.subtract(up.scale(spread))
        };

        int clearRays = 0;
        for (Vec3 start : samplePoints) {
            BlockHitResult hit = level.clip(new ClipContext(
                    start,
                    camPos,
                    ClipContext.Block.VISUAL,
                    ClipContext.Fluid.NONE,
                    Minecraft.getInstance().player
            ));
            if (hit.getType() == HitResult.Type.MISS) {
                clearRays++;
            }
        }
        return clearRays / (float) samplePoints.length;
    }

    private static void renderLightConeLOD(Matrix4f mat, VertexConsumer consumer,
                                           Vec3 apex, Vec3 axisDir, float length, float radius,
                                           Vector3f color, float alpha, boolean isHighLod) {
        Vec3 worldUp = Math.abs(axisDir.y) > 0.95 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 right = axisDir.cross(worldUp).normalize();
        Vec3 up = right.cross(axisDir).normalize();
        Vec3 baseCenter = apex.add(axisDir.scale(length));

        if (isHighLod) {
            renderSingleConeShellCached(mat, consumer, apex, baseCenter, right, up, radius * 0.45F, color, alpha, SEGMENTS_HIGH, COS_12, SIN_12);
            renderSingleConeShellCached(mat, consumer, apex, baseCenter, right, up, radius, color, alpha * 0.42F, SEGMENTS_HIGH, COS_12, SIN_12);
        } else {
            renderSingleConeShellCached(mat, consumer, apex, baseCenter, right, up, radius * 0.85F, color, alpha * 0.75F, SEGMENTS_LOW, COS_6, SIN_6);
        }
    }

    private static void renderSingleConeShellCached(Matrix4f mat, VertexConsumer consumer,
                                                    Vec3 apex, Vec3 baseCenter, Vec3 right, Vec3 up,
                                                    float radius, Vector3f color, float apexAlpha,
                                                    int segments, float[] cosTable, float[] sinTable) {
        float r = color.x;
        float g = color.y;
        float b = color.z;

        float ax = (float) apex.x;
        float ay = (float) apex.y;
        float az = (float) apex.z;

        float bx = (float) baseCenter.x;
        float by = (float) baseCenter.y;
        float bz = (float) baseCenter.z;

        float rx = (float) right.x * radius;
        float ry = (float) right.y * radius;
        float rz = (float) right.z * radius;

        float ux = (float) up.x * radius;
        float uy = (float) up.y * radius;
        float uz = (float) up.z * radius;

        for (int i = 0; i < segments; i++) {
            float c1 = cosTable[i];
            float s1 = sinTable[i];
            float c2 = cosTable[i + 1];
            float s2 = sinTable[i + 1];

            float p1x = bx + rx * c1 + ux * s1;
            float p1y = by + ry * c1 + uy * s1;
            float p1z = bz + rz * c1 + uz * s1;

            float p2x = bx + rx * c2 + ux * s2;
            float p2y = by + ry * c2 + uy * s2;
            float p2z = bz + rz * c2 + uz * s2;

            consumer.addVertex(mat, ax, ay, az).setColor(r, g, b, apexAlpha);
            consumer.addVertex(mat, p1x, p1y, p1z).setColor(r, g, b, 0.0F);
            consumer.addVertex(mat, p2x, p2y, p2z).setColor(r, g, b, 0.0F);
        }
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

    // =========================================================================
    // 水中らしい視覚効果（暗さを少し軽減した調整版）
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
        // 画面全体の暗さベース値を 46 -> 32 に軽減
        int pulseAlpha = (int) (32 + Mth.sin(time) * 6);
        int dynamicWaterTint = (pulseAlpha << 24) | (UNDERWATER_SCREEN_TINT & 0x00FFFFFF);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        guiGraphics.fill(0, 0, width, height, dynamicWaterTint);

        int vignetteDepthY = height / 5;
        int vignetteDepthX = width / 6;
        int edgeColor = UNDERWATER_VIGNETTE_EDGE;
        int transparentColor = (UNDERWATER_VIGNETTE_EDGE & 0x00FFFFFF);

        guiGraphics.fillGradient(0, 0, width, vignetteDepthY, edgeColor, transparentColor);
        guiGraphics.fillGradient(0, height - vignetteDepthY, width, height, transparentColor, edgeColor);

        // 左右シェードの濃さも 0x48 -> 0x30 に軽減
        int sideShade = 0x30041026;
        guiGraphics.fill(0, 0, vignetteDepthX / 2, height, sideShade);
        guiGraphics.fill(width - vignetteDepthX / 2, 0, width, height, sideShade);

        RenderSystem.disableBlend();
    }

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