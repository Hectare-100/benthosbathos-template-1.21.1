package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.client.renderer.StarfallPortalBlockEntityRenderer;
import net.hectare100.benthosbathos.entity.AbyssalFallAnchorEntity;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class AbyssalFallClientHandler {

    private static AbyssalFallAnchorEntity cachedActiveAnchor = null;

    private static BlockPos earlyPortalMin = null;
    private static BlockPos earlyPortalMax = null;
    private static int earlyClientTicks = 0;

    private static FractureNetwork cachedFractureNetwork = null;
    private static int cachedScreenW = -1;
    private static int cachedScreenH = -1;

    // 視覚効果に連動するサウンド管理（加速轟音・魔法エネルギー音・深淵とどろき）
    private static DynamicFallLoopSound windRushLoop = null;
    private static DynamicFallLoopSound magicEnergyPrimaryLoop = null;
    private static DynamicFallLoopSound magicEnergyResonanceLoop = null;
    private static DynamicFallLoopSound abyssalRumbleLoop = null;
    private static int nextShatterSoundTick = -1;
    private static int shatterSoundCount = 0;

    private static final QuadBatch VOID_HOLE_BATCH = new QuadBatch();
    private static final QuadBatch FALLING_SHARD_BATCH = new QuadBatch();
    private static final QuadBatch CRACK_GLOW_BATCH = new QuadBatch();

    /**
     * 落下加速とともに強く甲高くなり、視界が消えていくのと完全に連動してじっくり遠のく連続ループ音
     */
    private static final class DynamicFallLoopSound extends AbstractTickableSoundInstance {
        private final float startVolume;
        private final float peakVolume;
        private final float startPitch;
        private final float peakPitch;
        private final float curvePower;
        private final float volumeExponent;

        DynamicFallLoopSound(
                SoundEvent soundEvent,
                float startVolume, float peakVolume,
                float startPitch, float peakPitch,
                float curvePower, float volumeExponent
        ) {
            super(soundEvent, SoundSource.AMBIENT, RandomSource.create());
            this.startVolume = startVolume;
            this.peakVolume = peakVolume;
            this.startPitch = startPitch;
            this.peakPitch = peakPitch;
            this.curvePower = curvePower;
            this.volumeExponent = volumeExponent;
            this.looping = true;
            this.delay = 0;
            this.relative = true;
            this.attenuation = Attenuation.NONE;
            this.x = 0.0;
            this.y = 0.0;
            this.z = 0.0;
            this.volume = startVolume;
            this.pitch = startPitch;
        }

        @Override
        public void tick() {
            if (!AbyssalFallClientHandler.isActivelyFalling()) {
                this.stop();
                return;
            }
            float age = AbyssalFallClientHandler.getEffectiveFallAge(0.0F);
            float vision = AbyssalFallAnchorEntity.computeRemainingVision(age);
            if (vision <= 0.002F) {
                this.volume = 0.0F;
                this.stop();
                return;
            }

            float rawAccel = AbyssalFallAnchorEntity.computeSpeedRatio(age);
            float shapedAccel = (float) Math.pow(rawAccel, this.curvePower);

            float dynamicVolume = Mth.lerp(shapedAccel, this.startVolume, this.peakVolume);
            float dynamicPitch = Mth.lerp(shapedAccel, this.startPitch, this.peakPitch);

            float fadeEnvelope = (float) Math.pow(vision, this.volumeExponent);
            float distancePitchDrop = Mth.lerp(vision, 0.86F, 1.00F);

            this.volume = dynamicVolume * fadeEnvelope;
            this.pitch = Mth.clamp(dynamicPitch * distancePitchDrop, 0.5F, 2.0F);
        }
    }

    /**
     * 破片を構成する基本三角形
     */
    private record TriFace(
            float x0, float y0,
            float x1, float y1,
            float x2, float y2
    ) {}

    /**
     * 細い亀裂の折れ線ストランド
     */
    private static final class CrackStrand {
        final float[] px;
        final float[] py;
        final float[] cumDist;
        final float totalLength;
        final float baseHalfWidth;
        final float startDelay;
        final float duration;
        final int profileSeed;

        CrackStrand(float[] px, float[] py, float baseHalfWidth, float startDelay, float duration, int profileSeed) {
            this.px = px;
            this.py = py;
            this.baseHalfWidth = baseHalfWidth;
            this.startDelay = startDelay;
            this.duration = Math.max(0.06F, duration);
            this.profileSeed = profileSeed;

            int n = px.length;
            this.cumDist = new float[n];
            float sum = 0.0F;
            this.cumDist[0] = 0.0F;
            for (int i = 1; i < n; i++) {
                sum += Mth.sqrt((px[i] - px[i - 1]) * (px[i] - px[i - 1]) + (py[i] - py[i - 1]) * (py[i] - py[i - 1]));
                this.cumDist[i] = sum;
            }
            this.totalLength = Math.max(1.0F, sum);
        }
    }

    /**
     * 単体の三角形、または隣接三角形を組み合わせて作られた多角形シャード
     */
    private static final class ShardPolygon {
        final List<TriFace> triangles;
        final float[] outlineX;
        final float[] outlineY;
        final float cx;
        final float cy;
        final float surroundTrigger;
        final float collapseTrigger;
        final float spinDir;
        final float driftX;
        final float dropSpeed;
        final float jitterPhase;

        ShardPolygon(
                List<TriFace> triangles,
                float[] outlineX, float[] outlineY,
                float surroundTrigger, float collapseTrigger,
                float spinDir, float driftX, float dropSpeed, float jitterPhase
        ) {
            this.triangles = triangles;
            this.outlineX = outlineX;
            this.outlineY = outlineY;
            float sx = 0.0F;
            float sy = 0.0F;
            for (int i = 0; i < outlineX.length; i++) {
                sx += outlineX[i];
                sy += outlineY[i];
            }
            this.cx = sx / Math.max(1, outlineX.length);
            this.cy = sy / Math.max(1, outlineY.length);
            this.surroundTrigger = surroundTrigger;
            this.collapseTrigger = collapseTrigger;
            this.spinDir = spinDir;
            this.driftX = driftX;
            this.dropSpeed = dropSpeed;
            this.jitterPhase = jitterPhase;
        }
    }

    private static final class FractureNetwork {
        final List<CrackStrand> strands;
        final List<ShardPolygon> shards;

        FractureNetwork(List<CrackStrand> strands, List<ShardPolygon> shards) {
            this.strands = strands;
            this.shards = shards;
        }
    }

    private static final class QuadBatch {
        private float[] data = new float[24 * 256];
        private int count = 0;

        void clear() {
            count = 0;
        }

        void addQuad(
                float x0, float y0, float r0, float g0, float b0, float a0,
                float x1, float y1, float r1, float g1, float b1, float a1,
                float x2, float y2, float r2, float g2, float b2, float a2,
                float x3, float y3, float r3, float g3, float b3, float a3
        ) {
            int offset = count * 24;
            if (offset + 24 > data.length) {
                data = Arrays.copyOf(data, data.length * 2);
            }
            data[offset]      = x0; data[offset + 1]  = y0; data[offset + 2]  = r0; data[offset + 3]  = g0; data[offset + 4]  = b0; data[offset + 5]  = a0;
            data[offset + 6]  = x1; data[offset + 7]  = y1; data[offset + 8]  = r1; data[offset + 9]  = g1; data[offset + 10] = b1; data[offset + 11] = a1;
            data[offset + 12] = x2; data[offset + 13] = y2; data[offset + 14] = r2; data[offset + 15] = g2; data[offset + 16] = b2; data[offset + 17] = a2;
            data[offset + 18] = x3; data[offset + 19] = y3; data[offset + 20] = r3; data[offset + 21] = g3; data[offset + 22] = b3; data[offset + 23] = a3;
            count++;
        }

        void addTriangle(
                float x0, float y0,
                float x1, float y1,
                float x2, float y2,
                float r, float g, float b, float alpha
        ) {
            addQuad(
                    x0, y0, r, g, b, alpha,
                    x1, y1, r, g, b, alpha,
                    x2, y2, r, g, b, alpha,
                    x2, y2, r, g, b, alpha
            );
        }

        void flush(Matrix4f pose) {
            if (count == 0) return;
            BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (int i = 0; i < count; i++) {
                int o = i * 24;
                builder.addVertex(pose, data[o],      data[o + 1],  0.0F).setColor(data[o + 2],  data[o + 3],  data[o + 4],  data[o + 5]);
                builder.addVertex(pose, data[o + 6],  data[o + 7],  0.0F).setColor(data[o + 8],  data[o + 9],  data[o + 10], data[o + 11]);
                builder.addVertex(pose, data[o + 12], data[o + 13], 0.0F).setColor(data[o + 14], data[o + 15], data[o + 16], data[o + 17]);
                builder.addVertex(pose, data[o + 18], data[o + 19], 0.0F).setColor(data[o + 20], data[o + 21], data[o + 22], data[o + 23]);
            }
            MeshData mesh = builder.build();
            if (mesh != null) {
                BufferUploader.drawWithShader(mesh);
            }
        }
    }

    private static void resetVisualAudioState(Minecraft mc) {
        if (windRushLoop != null) {
            mc.getSoundManager().stop(windRushLoop);
            windRushLoop = null;
        }
        if (magicEnergyPrimaryLoop != null) {
            mc.getSoundManager().stop(magicEnergyPrimaryLoop);
            magicEnergyPrimaryLoop = null;
        }
        if (magicEnergyResonanceLoop != null) {
            mc.getSoundManager().stop(magicEnergyResonanceLoop);
            magicEnergyResonanceLoop = null;
        }
        if (abyssalRumbleLoop != null) {
            mc.getSoundManager().stop(abyssalRumbleLoop);
            abyssalRumbleLoop = null;
        }
        nextShatterSoundTick = -1;
        shatterSoundCount = 0;
    }

    public static AbyssalFallAnchorEntity getActiveAnchor() {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            cachedActiveAnchor = null;
            return null;
        }
        if (cachedActiveAnchor != null
                && cachedActiveAnchor.isAlive()
                && cachedActiveAnchor.level() == mc.level
                && cachedActiveAnchor.getTrackedPlayerId() == player.getId()) {
            return cachedActiveAnchor;
        }
        cachedActiveAnchor = null;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof AbyssalFallAnchorEntity anchor
                    && anchor.isAlive()
                    && anchor.getTrackedPlayerId() == player.getId()) {
                cachedActiveAnchor = anchor;
                return anchor;
            }
        }
        return null;
    }

    public static boolean isActivelyFalling() {
        return getActiveAnchor() != null || earlyPortalMin != null;
    }

    public static boolean isFallingInPortal(BlockPos portalAnchor) {
        AbyssalFallAnchorEntity anchor = getActiveAnchor();
        if (anchor != null) {
            return anchor.getPortalMin().getY() == portalAnchor.getY()
                    && Math.abs(anchor.getPortalMin().getX() - portalAnchor.getX()) <= 16
                    && Math.abs(anchor.getPortalMin().getZ() - portalAnchor.getZ()) <= 16;
        }
        if (earlyPortalMin != null) {
            return earlyPortalMin.getY() == portalAnchor.getY()
                    && Math.abs(earlyPortalMin.getX() - portalAnchor.getX()) <= 16
                    && Math.abs(earlyPortalMin.getZ() - portalAnchor.getZ()) <= 16;
        }
        return false;
    }

    public static float getEffectiveFallAge(float partialTick) {
        AbyssalFallAnchorEntity anchor = getActiveAnchor();
        if (anchor != null) {
            return Math.max(anchor.getFallTicks() + partialTick, earlyClientTicks + partialTick);
        }
        if (earlyPortalMin != null) {
            return earlyClientTicks + partialTick;
        }
        return 0.0F;
    }

    public static float getCurrentWallRiseOffset(float partialTick) {
        if (!isActivelyFalling()) return 0.0F;
        return AbyssalFallAnchorEntity.computeWallRiseOffset(getEffectiveFallAge(partialTick));
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        StarfallPortalBlockEntityRenderer.ensureStencilReady();

        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        Level level = mc.level;
        if (player == null || level == null) {
            earlyPortalMin = null;
            earlyPortalMax = null;
            earlyClientTicks = 0;
            resetVisualAudioState(mc);
            return;
        }

        if (level.dimension().location().getPath().equals("starfall")) {
            earlyPortalMin = null;
            earlyPortalMax = null;
            earlyClientTicks = 0;
            cachedActiveAnchor = null;
            resetVisualAudioState(mc);
            return;
        }

        AbyssalFallAnchorEntity anchor = getActiveAnchor();
        if (anchor != null) {
            earlyPortalMin = anchor.getPortalMin();
            earlyPortalMax = anchor.getPortalMax();
            earlyClientTicks = Math.max(earlyClientTicks + 1, anchor.getFallTicks());
            AbyssalFallAnchorEntity.constrainPlayerInsidePortal(player, anchor.getPortalMin(), anchor.getPortalMax());
            updateFallAudio(mc, getEffectiveFallAge(0.0F));
            return;
        }

        if (earlyPortalMin == null) {
            BlockPos footPos = BlockPos.containing(player.getX(), player.getY() + 0.12, player.getZ());
            if (level.getBlockState(footPos).is(ModBlocks.STARFALL_PORTAL.get())
                    && player.getY() <= footPos.getY() + 0.92) {
                detectEarlyPortalBounds(level, footPos);
                earlyClientTicks = 0;
                resetVisualAudioState(mc);
            }
        }

        if (earlyPortalMin != null && earlyPortalMax != null) {
            earlyClientTicks++;
            AbyssalFallAnchorEntity.constrainPlayerInsidePortal(player, earlyPortalMin, earlyPortalMax);
            updateFallAudio(mc, earlyClientTicks);
            if (earlyClientTicks > AbyssalFallAnchorEntity.TOTAL_FALL_TICKS + 40) {
                earlyPortalMin = null;
                earlyPortalMax = null;
                earlyClientTicks = 0;
                resetVisualAudioState(mc);
            }
        }
    }

    private static void updateFallAudio(Minecraft mc, float age) {
        float vision = AbyssalFallAnchorEntity.computeRemainingVision(age);
        float speedRatio = AbyssalFallAnchorEntity.computeSpeedRatio(age);

        // 1. 落ちていくにつれてどんどん強く甲高くなり、視界消失カーブ（vision）と連動してじっくり遠のくループ音群
        if (vision > 0.004F) {
            if (windRushLoop == null || windRushLoop.isStopped()) {
                windRushLoop = new DynamicFallLoopSound(
                        SoundEvents.ELYTRA_FLYING,
                        0.22F, 1.00F,
                        0.50F, 1.94F,
                        1.15F, 1.12F
                );
                mc.getSoundManager().play(windRushLoop);
            }
            if (magicEnergyPrimaryLoop == null || magicEnergyPrimaryLoop.isStopped()) {
                magicEnergyPrimaryLoop = new DynamicFallLoopSound(
                        SoundEvents.BEACON_AMBIENT,
                        0.20F, 0.98F,
                        0.54F, 2.00F,
                        1.25F, 1.08F
                );
                mc.getSoundManager().play(magicEnergyPrimaryLoop);
            }
            if (magicEnergyResonanceLoop == null || magicEnergyResonanceLoop.isStopped()) {
                magicEnergyResonanceLoop = new DynamicFallLoopSound(
                        SoundEvents.CONDUIT_AMBIENT,
                        0.15F, 0.85F,
                        0.60F, 1.96F,
                        1.30F, 1.15F
                );
                mc.getSoundManager().play(magicEnergyResonanceLoop);
            }
            if (abyssalRumbleLoop == null || abyssalRumbleLoop.isStopped()) {
                abyssalRumbleLoop = new DynamicFallLoopSound(
                        SoundEvents.RESPAWN_ANCHOR_AMBIENT,
                        0.72F, 0.56F,
                        0.50F, 0.74F,
                        1.00F, 1.05F
                );
                mc.getSoundManager().play(abyssalRumbleLoop);
            }
        }

        int currentTick = Mth.floor(age);

        // 2. 落下加速に伴って甲高くスパークしていく魔法エネルギーの脈動音
        if (currentTick > 0 && currentTick % 16 == 0 && vision > 0.025F) {
            float sparkPitch = Mth.lerp(speedRatio, 0.65F, 1.98F) * Mth.lerp(vision, 0.88F, 1.00F);
            float sparkVol = Mth.lerp(speedRatio, 0.16F, 0.64F) * (vision * vision);
            mc.getSoundManager().play(SimpleSoundInstance.forUI(
                    SoundEvents.AMETHYST_BLOCK_CHIME,
                    Mth.clamp(sparkPitch, 0.50F, 2.00F),
                    sparkVol
            ));
            if (currentTick % 32 == 0) {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(
                        SoundEvents.ENCHANTMENT_TABLE_USE,
                        Mth.clamp(sparkPitch * 0.92F, 0.52F, 1.95F),
                        sparkVol * 0.75F
                ));
            }
        }

        // 3. ガラス・水晶・深層空間が鋭く砕け散る多層破砕音（低頻度＆視界消失に連動して遠のく）
        if (age >= AbyssalFallAnchorEntity.ENCROACH_START_TICK + 6.0F
                && age < AbyssalFallAnchorEntity.BLACKOUT_START_TICK - 6.0F) {
            if (nextShatterSoundTick < 0) {
                nextShatterSoundTick = currentTick + 5;
            }
            if (currentTick >= nextShatterSoundTick) {
                shatterSoundCount++;
                // 約 24〜36 tick（1.2〜1.8秒）間隔で繊細かつ重厚に響かせる
                int interval = 24 + (int) (hashFloat(shatterSoundCount * 73 + 19) * 13.0F);
                nextShatterSoundTick = currentTick + interval;

                float rA = hashFloat(shatterSoundCount * 41 + 7);
                float rB = hashFloat(shatterSoundCount * 89 + 13);
                float distPitchScale = Mth.lerp(vision, 0.84F, 1.00F);

                // 重厚な結晶ガラスの破砕音（低めピッチで「パリンッ」と響く）
                float glassPitch = (0.58F + rA * 0.24F) * distPitchScale;
                float glassVol = 0.54F * vision;

                // アメジスト結晶が砕ける艶のある高音破砕レイヤー
                float crystalPitch = (0.72F + rB * 0.32F) * distPitchScale;
                float crystalVol = 0.46F * vision;

                if (glassVol > 0.025F) {
                    mc.getSoundManager().play(SimpleSoundInstance.forUI(
                            SoundEvents.GLASS_BREAK,
                            Mth.clamp(glassPitch, 0.50F, 1.80F),
                            glassVol
                    ));
                    mc.getSoundManager().play(SimpleSoundInstance.forUI(
                            SoundEvents.AMETHYST_CLUSTER_BREAK,
                            Mth.clamp(crystalPitch, 0.50F, 1.90F),
                            crystalVol
                    ));
                    // 2回に1回、空間の岩盤が裂ける低い質感も重ねる
                    if (shatterSoundCount % 2 == 0) {
                        mc.getSoundManager().play(SimpleSoundInstance.forUI(
                                SoundEvents.DEEPSLATE_BREAK,
                                Mth.clamp(0.54F + rA * 0.14F, 0.50F, 1.20F),
                                0.36F * vision
                        ));
                    }
                }
            }
        }
    }

    private static void detectEarlyPortalBounds(Level level, BlockPos entryPos) {
        int y = entryPos.getY();
        int minX = entryPos.getX();
        int minZ = entryPos.getZ();
        int maxX = entryPos.getX();
        int maxZ = entryPos.getZ();

        Set<Long> visited = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();
        queue.add(entryPos);
        visited.add(entryPos.asLong());

        while (!queue.isEmpty()) {
            BlockPos curr = queue.poll();
            if (curr.getX() < minX) minX = curr.getX();
            if (curr.getZ() < minZ) minZ = curr.getZ();
            if (curr.getX() > maxX) maxX = curr.getX();
            if (curr.getZ() > maxZ) maxZ = curr.getZ();

            for (BlockPos next : new BlockPos[]{curr.north(), curr.south(), curr.west(), curr.east()}) {
                if (Math.abs(next.getX() - entryPos.getX()) > 16 || Math.abs(next.getZ() - entryPos.getZ()) > 16) {
                    continue;
                }
                if (!visited.contains(next.asLong()) && level.getBlockState(next).is(ModBlocks.STARFALL_PORTAL.get())) {
                    visited.add(next.asLong());
                    queue.add(next);
                }
            }
        }
        earlyPortalMin = new BlockPos(minX, y, minZ);
        earlyPortalMax = new BlockPos(maxX, y, maxZ);
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            StarfallPortalBlockEntityRenderer.ensureStencilReady();
            return;
        }

        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        if (!isActivelyFalling()) {
            BlockPos footPos = BlockPos.containing(mc.player.getX(), mc.player.getY() + 0.12, mc.player.getZ());
            if (mc.level.getBlockState(footPos).is(ModBlocks.STARFALL_PORTAL.get())
                    && mc.player.getY() <= footPos.getY() + 0.92) {
                detectEarlyPortalBounds(mc.level, footPos);
            }
        }

        BlockPos portalPos = null;
        AbyssalFallAnchorEntity anchor = getActiveAnchor();
        if (anchor != null) {
            portalPos = anchor.getPortalMin();
        } else if (earlyPortalMin != null) {
            portalPos = earlyPortalMin;
        }
        if (portalPos == null || portalPos.equals(BlockPos.ZERO)) return;

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 camPos = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();

        poseStack.pushPose();
        poseStack.translate(portalPos.getX() - camPos.x, portalPos.getY() - camPos.y, portalPos.getZ() - camPos.z);
        StarfallPortalBlockEntityRenderer.renderPortalAtBlock(mc.level, portalPos, partialTick, poseStack);
        poseStack.popPose();
    }

    @SubscribeEvent
    public static void onCalculateCameraDistance(CalculateDetachedCameraDistanceEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.getCameraType() == CameraType.FIRST_PERSON) return;

        Player player = mc.player;
        Level level = mc.level;
        if (player == null || level == null) return;

        Camera camera = event.getCamera();
        Vec3 eyePos = camera.getPosition();
        Vector3f look = camera.getLookVector();
        double rayDirX = -look.x;
        double rayDirY = -look.y;
        double rayDirZ = -look.z;

        double requestedDist = event.getDistance();

        BlockPos minPos = null;
        BlockPos maxPos = null;
        AbyssalFallAnchorEntity anchor = getActiveAnchor();
        if (anchor != null) {
            minPos = anchor.getPortalMin();
            maxPos = anchor.getPortalMax();
        } else if (earlyPortalMin != null) {
            minPos = earlyPortalMin;
            maxPos = earlyPortalMax;
        }

        if (minPos != null && maxPos != null && !minPos.equals(BlockPos.ZERO)) {
            double wallPadding = 0.16;
            double boxMinX = minPos.getX() + wallPadding;
            double boxMaxX = maxPos.getX() + 1.0 - wallPadding;
            double boxMinZ = minPos.getZ() + wallPadding;
            double boxMaxZ = maxPos.getZ() + 1.0 - wallPadding;

            if (boxMinX > boxMaxX) {
                boxMinX = boxMaxX = (minPos.getX() + maxPos.getX() + 1.0) * 0.5;
            }
            if (boxMinZ > boxMaxZ) {
                boxMinZ = boxMaxZ = (minPos.getZ() + maxPos.getZ() + 1.0) * 0.5;
            }

            double maxAllowed = computeMaxDistanceInsideShaft(
                    eyePos.x, eyePos.z, rayDirX, rayDirZ,
                    boxMinX, boxMaxX, boxMinZ, boxMaxZ, requestedDist
            );
            event.setDistance((float) Math.max(0.12, maxAllowed));
            return;
        }

        BlockPos playerBlock = player.blockPosition();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dy = -2; dy <= 1; dy++) {
                    BlockPos check = playerBlock.offset(dx, dy, dz);
                    if (!level.getBlockState(check).is(ModBlocks.STARFALL_PORTAL.get())) continue;

                    double mouthPlaneY = check.getY() + StarfallPortalBlockEntityRenderer.MOUTH_Y + 0.08;
                    if (eyePos.y >= mouthPlaneY && rayDirY < -1.0E-4) {
                        double tHit = (mouthPlaneY - eyePos.y) / rayDirY;
                        if (tHit > 0.0 && tHit < requestedDist) {
                            double hitX = eyePos.x + rayDirX * tHit;
                            double hitZ = eyePos.z + rayDirZ * tHit;
                            if (hitX >= check.getX() - 0.15 && hitX <= check.getX() + 1.15
                                    && hitZ >= check.getZ() - 0.15 && hitZ <= check.getZ() + 1.15) {
                                requestedDist = Math.max(0.15, tHit - 0.05);
                            }
                        }
                    }
                }
            }
        }
        event.setDistance((float) requestedDist);
    }

    private static double computeMaxDistanceInsideShaft(
            double ox, double oz, double dx, double dz,
            double minX, double maxX, double minZ, double maxZ, double maxDist
    ) {
        double tLimit = maxDist;
        if (Math.abs(dx) > 1.0E-5) {
            double tx = (dx > 0.0) ? (maxX - ox) / dx : (minX - ox) / dx;
            if (tx >= 0.0 && tx < tLimit) {
                tLimit = tx;
            }
        }
        if (Math.abs(dz) > 1.0E-5) {
            double tz = (dz > 0.0) ? (maxZ - oz) / dz : (minZ - oz) / dz;
            if (tz >= 0.0 && tz < tLimit) {
                tLimit = tz;
            }
        }
        return tLimit;
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!isActivelyFalling()) return;

        float partialTick = (float) event.getPartialTick();
        float age = getEffectiveFallAge(partialTick);
        float speedRatio = AbyssalFallAnchorEntity.computeSpeedRatio(age);
        float vision = AbyssalFallAnchorEntity.computeRemainingVision(age);

        float shakeBuild = (float) Math.pow(speedRatio, 1.15F) * Mth.lerp(vision, 0.25F, 1.00F);

        float swayAmp = 1.10F + shakeBuild * 4.40F;
        float swayYaw = Mth.sin(age * 0.23F) * swayAmp + Mth.cos(age * 0.49F) * (swayAmp * 0.55F);
        float swayPitch = Mth.sin(age * 0.27F + 0.75F) * (swayAmp * 1.18F) + Mth.cos(age * 0.61F) * (swayAmp * 0.68F);
        float swayRoll = Mth.cos(age * 0.21F) * (swayAmp * 1.38F) + Mth.sin(age * 0.53F) * (swayAmp * 0.52F);

        float vibAmp = shakeBuild * shakeBuild * 3.15F;
        float vibYaw = Mth.cos(age * 2.10F) * (vibAmp * 0.82F);
        float vibPitch = Mth.sin(age * 2.38F) * (vibAmp * 1.15F) + Mth.cos(age * 3.72F) * (vibAmp * 0.68F);
        float vibRoll = Mth.sin(age * 2.68F) * (vibAmp * 1.05F);

        float rawNorm = getRawFractureNormalized(age);
        float microShock = computeAggregateCrackBurst(rawNorm) * vision;
        float shockPitch = Mth.sin(age * 3.15F) * microShock * 2.85F;
        float shockRoll = Mth.cos(age * 3.65F) * microShock * 2.75F;

        event.setYaw(event.getYaw() + swayYaw + vibYaw);
        event.setPitch(event.getPitch() + swayPitch + vibPitch + shockPitch);
        event.setRoll(event.getRoll() + swayRoll + vibRoll + shockRoll);
    }

    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (!isActivelyFalling()) return;

        float partialTick = (float) event.getPartialTick();
        float age = getEffectiveFallAge(partialTick);
        float speedRatio = AbyssalFallAnchorEntity.computeSpeedRatio(age);
        event.setFOV(event.getFOV() + speedRatio * speedRatio * 15.0);
    }

    @SubscribeEvent
    public static void onFogColors(ViewportEvent.ComputeFogColor event) {
        if (!isActivelyFalling()) return;
        event.setRed(0.015F);
        event.setGreen(0.003F);
        event.setBlue(0.042F);
    }

    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (!isActivelyFalling()) return;

        float partialTick = (float) event.getPartialTick();
        float speedRatio = AbyssalFallAnchorEntity.computeSpeedRatio(getEffectiveFallAge(partialTick));

        float nearDist = Mth.lerp(speedRatio, 16.0F, 10.0F);
        float farDist = Mth.lerp(speedRatio, 88.0F, 40.0F);
        event.setNearPlaneDistance(nearDist);
        event.setFarPlaneDistance(farDist);
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }

    private static float getRawFractureNormalized(float age) {
        if (age < AbyssalFallAnchorEntity.ENCROACH_START_TICK) return 0.0F;
        float totalSpan = (float) (AbyssalFallAnchorEntity.BLACKOUT_START_TICK - AbyssalFallAnchorEntity.ENCROACH_START_TICK);
        return Mth.clamp((age - AbyssalFallAnchorEntity.ENCROACH_START_TICK) / Math.max(1.0F, totalSpan), 0.0F, 1.0F);
    }

    private static void evaluateIndividualCrackMotion(
            float globalT, float startDelay, float duration, int seed, float[] outResult
    ) {
        if (globalT <= startDelay) {
            outResult[0] = 0.0F;
            outResult[1] = 0.0F;
            return;
        }
        float u = Mth.clamp((globalT - startDelay) / duration, 0.0F, 1.0F);
        if (u >= 1.0F) {
            outResult[0] = 1.0F;
            outResult[1] = 0.0F;
            return;
        }

        float h1 = hashFloat(seed * 17 + 3);
        float h2 = hashFloat(seed * 29 + 11);
        float h3 = hashFloat(seed * 43 + 23);
        float h4 = hashFloat(seed * 61 + 37);

        float t1 = 0.06F + h1 * 0.10F;
        float t2 = t1 + 0.14F + h2 * 0.18F;
        float t3 = t2 + 0.07F + h3 * 0.11F;
        float t4 = Math.min(0.90F, t3 + 0.14F + h4 * 0.20F);

        float v1 = 0.22F + h2 * 0.20F;
        float v1Hold = Math.min(0.46F, v1 + 0.025F);
        float v2 = 0.58F + h3 * 0.20F;
        float v2Hold = Math.min(0.84F, v2 + 0.025F);

        if (u < t1) {
            float k = u / t1;
            outResult[0] = Mth.lerp(easeOutExpo(k), 0.0F, v1);
            outResult[1] = (1.0F - k * 0.35F);
        } else if (u < t2) {
            float k = (u - t1) / (t2 - t1);
            outResult[0] = Mth.lerp(k, v1, v1Hold);
            outResult[1] = 0.05F;
        } else if (u < t3) {
            float k = (u - t2) / (t3 - t2);
            outResult[0] = Mth.lerp(easeOutExpo(k), v1Hold, v2);
            outResult[1] = (1.0F - k * 0.30F);
        } else if (u < t4) {
            float k = (u - t3) / (t4 - t3);
            outResult[0] = Mth.lerp(k, v2, v2Hold);
            outResult[1] = 0.05F;
        } else {
            float k = (u - t4) / Math.max(0.01F, 1.0F - t4);
            outResult[0] = Mth.lerp(easeOutQuart(k), v2Hold, 1.0F);
            outResult[1] = (1.0F - k * 0.45F);
        }
    }

    private static float computeAggregateCrackBurst(float globalT) {
        if (globalT <= 0.0F || globalT >= 1.0F) return 0.0F;
        float w = Mth.sin(globalT * 27.0F) * 0.5F + 0.5F;
        return (float) Math.pow(w, 4.0F) * smoothstep(0.0F, 0.15F, globalT);
    }

    private static float easeOutExpo(float x) {
        return x >= 1.0F ? 1.0F : 1.0F - (float) Math.pow(2.0, -9.0 * x);
    }

    private static float easeOutQuart(float x) {
        float inv = 1.0F - Mth.clamp(x, 0.0F, 1.0F);
        return 1.0F - inv * inv * inv * inv;
    }

    @SubscribeEvent
    public static void onRenderGuiOverlay(RenderGuiLayerEvent.Post event) {
        if (!event.getName().equals(VanillaGuiLayers.HOTBAR)) return;
        if (!isActivelyFalling()) return;

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        float age = getEffectiveFallAge(partialTick);
        if (age < AbyssalFallAnchorEntity.ENCROACH_START_TICK) return;

        Minecraft mc = Minecraft.getInstance();
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();

        float globalT = getRawFractureNormalized(age);
        float vision = AbyssalFallAnchorEntity.computeRemainingVision(age);
        GuiGraphics graphics = event.getGuiGraphics();

        drawBottomUpTriangularFracture(graphics, width, height, globalT, vision, age);

        float riseDarkProgress = smoothstep(0.05F, 1.0F, globalT);
        float blackoutProgress = 0.0F;
        if (age >= AbyssalFallAnchorEntity.BLACKOUT_START_TICK) {
            float blackSpan = (float) (AbyssalFallAnchorEntity.TOTAL_FALL_TICKS - AbyssalFallAnchorEntity.BLACKOUT_START_TICK - 4);
            float rawBlack = Mth.clamp((age - AbyssalFallAnchorEntity.BLACKOUT_START_TICK) / Math.max(1.0F, blackSpan), 0.0F, 1.0F);
            blackoutProgress = smoothstep(0.0F, 1.0F, rawBlack);
        }

        if (riseDarkProgress > 0.001F || blackoutProgress > 0.001F) {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);

            Matrix4f pose = graphics.pose().last().pose();
            BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

            float bottomAlpha = Mth.clamp(riseDarkProgress * 0.72F + blackoutProgress * 0.28F, 0.0F, 1.0F);
            float topAlpha = Mth.clamp(blackoutProgress, 0.0F, 1.0F);
            float midY = height * Mth.lerp(blackoutProgress, Mth.lerp(riseDarkProgress, 0.95F, 0.28F), 0.0F);
            float midAlpha = Mth.clamp(riseDarkProgress * 0.45F + blackoutProgress * 0.55F, 0.0F, 1.0F);

            builder.addVertex(pose, 0.0F,  0.0F, 0.0F).setColor(0.012F, 0.002F, 0.032F, topAlpha);
            builder.addVertex(pose, 0.0F,  midY, 0.0F).setColor(0.012F, 0.002F, 0.032F, midAlpha);
            builder.addVertex(pose, width, midY, 0.0F).setColor(0.012F, 0.002F, 0.032F, midAlpha);
            builder.addVertex(pose, width, 0.0F, 0.0F).setColor(0.012F, 0.002F, 0.032F, topAlpha);

            builder.addVertex(pose, 0.0F,  midY,   0.0F).setColor(0.012F, 0.002F, 0.032F, midAlpha);
            builder.addVertex(pose, 0.0F,  height, 0.0F).setColor(0.012F, 0.002F, 0.032F, bottomAlpha);
            builder.addVertex(pose, width, height, 0.0F).setColor(0.012F, 0.002F, 0.032F, bottomAlpha);
            builder.addVertex(pose, width, midY,   0.0F).setColor(0.012F, 0.002F, 0.032F, midAlpha);

            MeshData mesh = builder.build();
            if (mesh != null) {
                BufferUploader.drawWithShader(mesh);
            }

            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }

    private static void drawBottomUpTriangularFracture(
            GuiGraphics graphics, int w, int h, float globalT, float vision, float age
    ) {
        if (globalT <= 0.001F) return;

        FractureNetwork network = getOrBuildFractureNetwork(w, h);

        VOID_HOLE_BATCH.clear();
        FALLING_SHARD_BATCH.clear();
        CRACK_GLOW_BATCH.clear();

        Matrix4f pose = graphics.pose().last().pose();
        float centerX = w * 0.5F;
        float glowVisibility = smoothstep(0.02F, 0.34F, vision);

        for (ShardPolygon shard : network.shards) {
            if (globalT < shard.surroundTrigger) {
                continue;
            }

            if (globalT < shard.collapseTrigger) {
                float tension = Mth.clamp(
                        (globalT - shard.surroundTrigger) / Math.max(0.01F, shard.collapseTrigger - shard.surroundTrigger),
                        0.0F, 1.0F
                );
                float shake = 0.75F + 2.65F * tension * tension;
                float jx = Mth.sin(age * 1.80F + shard.jitterPhase) * shake;
                float jy = Mth.cos(age * 2.10F + shard.jitterPhase * 1.3F) * shake;

                float stressAlpha = tension * tension * 0.32F;
                if (stressAlpha > 0.01F) {
                    emitShardTrianglesFill(shard, jx, jy, 1.0F, 0.0F, 0.055F, 0.008F, 0.145F, stressAlpha, VOID_HOLE_BATCH);
                }

                if (tension > 0.32F && glowVisibility > 0.01F) {
                    float edgeGlow = smoothstep(0.32F, 1.0F, tension) * 0.85F * glowVisibility;
                    emitShardOutlineGlow(shard, jx, jy, 1.0F, 0.0F, 1.15F, edgeGlow, 0.68F, 0.26F, 1.00F);
                }
            } else {
                float collapseAge = globalT - shard.collapseTrigger;
                float holeOpen = smoothstep(0.0F, 0.025F, collapseAge);
                float voidAlpha = Mth.clamp(0.96F + 0.04F * holeOpen, 0.0F, 1.0F);

                // 背後に開く深淵の闇穴
                emitShardTrianglesFill(shard, 0.0F, 0.0F, 1.0F, 0.0F, 0.065F, 0.010F, 0.165F, voidAlpha, VOID_HOLE_BATCH);
                emitShardTrianglesFill(shard, 0.0F, 0.0F, 0.92F, 0.0F, 0.012F, 0.002F, 0.032F, voidAlpha, VOID_HOLE_BATCH);

                // 剥離した三角形・多角形破片が回転しながら下方へ落下
                float fallSpan = 0.28F;
                if (collapseAge < fallSpan) {
                    float f = collapseAge / fallSpan;
                    float fallEase = f * f;
                    float scale = Math.max(0.06F, 1.0F - fallEase * 0.84F);
                    float rot = shard.spinDir * fallEase * 0.88F;

                    float pullX = (centerX - shard.cx) * fallEase * 0.14F + shard.driftX * fallEase;
                    float dropY = fallEase * (88.0F + shard.dropSpeed);

                    float shardAlpha = (1.0F - f) * 0.88F;
                    emitShardTrianglesFill(
                            shard,
                            pullX, dropY,
                            scale, rot,
                            0.16F, 0.032F, 0.34F, shardAlpha,
                            FALLING_SHARD_BATCH
                    );
                    if (glowVisibility > 0.01F) {
                        emitShardOutlineGlow(
                                shard,
                                pullX, dropY,
                                scale, rot,
                                1.45F * scale, (1.0F - f) * 0.90F * glowVisibility,
                                0.84F, 0.48F, 1.00F
                        );
                    }
                }
            }
        }

        // 細い亀裂線の描画
        float[] motionOut = new float[2];
        for (CrackStrand strand : network.strands) {
            evaluateIndividualCrackMotion(globalT, strand.startDelay, strand.duration, strand.profileSeed, motionOut);
            float reachRatio = motionOut[0];
            float speedPulse = motionOut[1];
            if (reachRatio <= 0.001F) continue;

            float targetDist = strand.totalLength * reachRatio;
            int segCount = strand.px.length - 1;

            for (int i = 0; i < segCount; i++) {
                float d0 = strand.cumDist[i];
                float d1 = strand.cumDist[i + 1];
                if (targetDist <= d0) break;

                float segFrac = (targetDist >= d1) ? 1.0F : Mth.clamp((targetDist - d0) / Math.max(0.001F, d1 - d0), 0.0F, 1.0F);
                float x0 = strand.px[i];
                float y0 = strand.py[i];
                float x1 = Mth.lerp(segFrac, x0, strand.px[i + 1]);
                float y1 = Mth.lerp(segFrac, y0, strand.py[i + 1]);

                float along0 = d0 / strand.totalLength;
                float along1 = Mth.lerp(segFrac, d0, d1) / strand.totalLength;

                // 細く鋭いヘアライン〜中細亀裂
                float w0 = strand.baseHalfWidth * (1.0F - along0 * 0.62F);
                float w1 = (segFrac < 0.99F) ? 0.15F : strand.baseHalfWidth * (1.0F - along1 * 0.62F);
                emitTaperedCrackDark(x0, y0, x1, y1, w0, w1, 0.97F);

                if (glowVisibility > 0.01F) {
                    boolean isTipSeg = (targetDist < d1 + strand.totalLength * 0.06F) && (reachRatio < 0.995F);
                    float tipBoost = isTipSeg ? 1.0F : speedPulse * 0.65F;

                    // 線の細さを際立たせるタイトな発光グロー
                    float glowW0 = w0 * 1.40F + 0.85F;
                    float glowW1 = isTipSeg ? 2.25F : w1 * 1.35F + 0.70F;
                    float glowA0 = Mth.clamp((0.26F + 0.54F * tipBoost) * glowVisibility, 0.0F, 0.92F);
                    float glowA1 = (isTipSeg ? 0.96F : Mth.clamp(0.24F + 0.54F * tipBoost, 0.0F, 0.90F)) * glowVisibility;

                    float gr = Mth.lerp(tipBoost, 0.46F, 0.94F);
                    float gg = Mth.lerp(tipBoost, 0.12F, 0.76F);
                    float gb = 1.00F;
                    emitGlowLine(x0, y0, x1, y1, glowW0, glowW1, glowA0, glowA1, gr, gg, gb);
                }
            }
        }

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        VOID_HOLE_BATCH.flush(pose);
        FALLING_SHARD_BATCH.flush(pose);

        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        CRACK_GLOW_BATCH.flush(pose);

        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    /**
     * 三角形分割をベースに、隣接三角形をランダム結合した不規則多角形破片と、
     * そのエッジに沿って下から上へ走る細い亀裂ネットワークを構築する
     */
    private static FractureNetwork getOrBuildFractureNetwork(int w, int h) {
        if (cachedFractureNetwork != null && cachedScreenW == w && cachedScreenH == h) {
            return cachedFractureNetwork;
        }

        cachedScreenW = w;
        cachedScreenH = h;

        int numCols = 14;
        int numRows = 9;
        float padX = w * 0.06F;
        float padY = h * 0.06F;
        float spanW = w + padX * 2.0F;
        float spanH = h + padY * 2.0F;
        float cellW = spanW / numCols;
        float cellH = spanH / numRows;

        int stride = numCols + 1;
        int totalVerts = (numCols + 1) * (numRows + 1);
        float[] vx = new float[totalVerts];
        float[] vy = new float[totalVerts];

        // 1. 千鳥オフセット＋強めのランダム変位で、格子感を消した三角形分割用の頂点群を生成
        // row = 0 が画面最下部、row = numRows が画面最上部
        for (int r = 0; r <= numRows; r++) {
            float stagger = (r % 2 == 1) ? cellW * 0.46F : 0.0F;
            float baseY = (h + padY) - r * cellH;

            for (int c = 0; c <= numCols; c++) {
                int idx = r * stride + c;
                float baseX = -padX + c * cellW + stagger;

                if (c == 0) {
                    vx[idx] = -padX;
                } else if (c == numCols) {
                    vx[idx] = w + padX;
                } else {
                    float jx = (hashFloat(c * 131 + r * 47 + 9) - 0.5F) * cellW * 0.78F;
                    vx[idx] = Mth.clamp(baseX + jx, -padX + 4.0F, w + padX - 4.0F);
                }

                if (r == 0) {
                    vy[idx] = h + padY;
                } else if (r == numRows) {
                    vy[idx] = -padY;
                } else {
                    float jy = (hashFloat(c * 71 + r * 83 + 3) - 0.5F) * cellH * 0.72F;
                    vy[idx] = baseY + jy;
                }
            }
        }

        // 2. 各セルを短い方の対角線（またはランダム対角線）で2つの三角形（反時計回り）に分割
        int triCapacity = numCols * numRows * 2;
        int[] triA = new int[triCapacity];
        int[] triB = new int[triCapacity];
        int[] triC = new int[triCapacity];
        int triCount = 0;

        for (int r = 0; r < numRows; r++) {
            for (int c = 0; c < numCols; c++) {
                int v00 = r * stride + c;           // 左下
                int v10 = r * stride + (c + 1);     // 右下
                int v01 = (r + 1) * stride + c;     // 左上
                int v11 = (r + 1) * stride + (c + 1); // 右上

                float diag1Sq = (vx[v11] - vx[v00]) * (vx[v11] - vx[v00]) + (vy[v11] - vy[v00]) * (vy[v11] - vy[v00]);
                float diag2Sq = (vx[v01] - vx[v10]) * (vx[v01] - vx[v10]) + (vy[v01] - vy[v10]) * (vy[v01] - vy[v10]);
                float bias = (hashFloat(c * 97 + r * 53 + 17) - 0.5F) * 0.28F;
                boolean splitMainDiag = diag1Sq * (1.0F + bias) <= diag2Sq;

                if (splitMainDiag) {
                    // (v00, v10, v11) と (v00, v11, v01)
                    triA[triCount] = v00; triB[triCount] = v10; triC[triCount] = v11; triCount++;
                    triA[triCount] = v00; triB[triCount] = v11; triC[triCount] = v01; triCount++;
                } else {
                    // (v00, v10, v01) と (v10, v11, v01)
                    triA[triCount] = v00; triB[triCount] = v10; triC[triCount] = v01; triCount++;
                    triA[triCount] = v10; triB[triCount] = v11; triC[triCount] = v01; triCount++;
                }
            }
        }

        // 3. 共有辺マップを構築し、隣接する三角形同士をランダムに結合して「三角形＋組み合わせ多角形」を生成
        Map<Long, List<Integer>> edgeToTris = new HashMap<>(triCount * 2);
        for (int t = 0; t < triCount; t++) {
            int[] tv = {triA[t], triB[t], triC[t]};
            for (int e = 0; e < 3; e++) {
                long key = makeEdgeKey(tv[e], tv[(e + 1) % 3]);
                edgeToTris.computeIfAbsent(key, k -> new ArrayList<>(2)).add(t);
            }
        }

        boolean[] merged = new boolean[triCount];
        List<int[]> shardPolys = new ArrayList<>(triCount);
        List<List<TriFace>> shardTriLists = new ArrayList<>(triCount);

        for (int t = 0; t < triCount; t++) {
            if (merged[t]) continue;
            merged[t] = true;

            int[] tv = {triA[t], triB[t], triC[t]};
            TriFace baseFace = new TriFace(
                    vx[tv[0]], vy[tv[0]],
                    vx[tv[1]], vy[tv[1]],
                    vx[tv[2]], vy[tv[2]]
            );

            // 約 48% の確率で隣接三角形と結合し、鋭角な4角形（クワッドシャード）を形成
            int bestNeighbor = -1;
            int sharedEdgeIdx = -1;
            if (hashFloat(t * 61 + 23) < 0.48F) {
                for (int e = 0; e < 3; e++) {
                    long key = makeEdgeKey(tv[e], tv[(e + 1) % 3]);
                    List<Integer> adj = edgeToTris.get(key);
                    if (adj != null) {
                        for (int cand : adj) {
                            if (cand != t && !merged[cand]) {
                                bestNeighbor = cand;
                                sharedEdgeIdx = e;
                                break;
                            }
                        }
                    }
                    if (bestNeighbor >= 0) break;
                }
            }

            if (bestNeighbor >= 0) {
                merged[bestNeighbor] = true;
                int e0 = tv[sharedEdgeIdx];
                int e1 = tv[(sharedEdgeIdx + 1) % 3];
                int opp0 = tv[(sharedEdgeIdx + 2) % 3];

                int[] nv = {triA[bestNeighbor], triB[bestNeighbor], triC[bestNeighbor]};
                int opp1 = nv[0];
                for (int v : nv) {
                    if (v != e0 && v != e1) {
                        opp1 = v;
                        break;
                    }
                }

                // 外周4頂点（opp0 -> e0 -> opp1 -> e1）
                shardPolys.add(new int[]{opp0, e0, opp1, e1});
                List<TriFace> faces = new ArrayList<>(2);
                faces.add(baseFace);
                faces.add(new TriFace(
                        vx[nv[0]], vy[nv[0]],
                        vx[nv[1]], vy[nv[1]],
                        vx[nv[2]], vy[nv[2]]
                ));
                shardTriLists.add(faces);
            } else {
                // 単体の鋭角三角形シャード
                shardPolys.add(tv);
                List<TriFace> faces = new ArrayList<>(1);
                faces.add(baseFace);
                shardTriLists.add(faces);
            }
        }

        // 4. 各シャードの外周エッジから、下から上へ走る細い亀裂ストランドを構築
        Set<Long> uniqueBoundaryEdges = new HashSet<>(shardPolys.size() * 3);
        List<int[]> directedEdges = new ArrayList<>(shardPolys.size() * 3);

        for (int[] poly : shardPolys) {
            int n = poly.length;
            for (int i = 0; i < n; i++) {
                int u = poly[i];
                int v = poly[(i + 1) % n];
                long key = makeEdgeKey(u, v);
                if (uniqueBoundaryEdges.add(key)) {
                    // 下側（Y座標が大きい頂点）から上側（Y座標が小さい頂点）へ向かう向きに揃える
                    if (vy[u] >= vy[v]) {
                        directedEdges.add(new int[]{u, v});
                    } else {
                        directedEdges.add(new int[]{v, u});
                    }
                }
            }
        }

        // 同じ頂点から次の上向きエッジへ繋がるものを連結して、連続した折れ線亀裂にする
        Map<Integer, List<Integer>> outgoingMap = new HashMap<>();
        for (int i = 0; i < directedEdges.size(); i++) {
            int startV = directedEdges.get(i)[0];
            outgoingMap.computeIfAbsent(startV, k -> new ArrayList<>(3)).add(i);
        }

        boolean[] edgeUsed = new boolean[directedEdges.size()];
        List<CrackStrand> strands = new ArrayList<>(directedEdges.size());
        float bottomY = h + padY;

        // 下にあるエッジほど先に亀裂が走るようソート
        Integer[] edgeOrder = new Integer[directedEdges.size()];
        for (int i = 0; i < edgeOrder.length; i++) edgeOrder[i] = i;
        Arrays.sort(edgeOrder, (a, b) -> Float.compare(vy[directedEdges.get(b)[0]], vy[directedEdges.get(a)[0]]));

        for (int startEdgeIdx : edgeOrder) {
            if (edgeUsed[startEdgeIdx]) continue;
            edgeUsed[startEdgeIdx] = true;

            List<Integer> chainVerts = new ArrayList<>(6);
            int[] firstEdge = directedEdges.get(startEdgeIdx);
            chainVerts.add(firstEdge[0]);
            chainVerts.add(firstEdge[1]);

            int currV = firstEdge[1];
            int maxChainSteps = 3 + (int) (hashFloat(startEdgeIdx * 31 + 5) * 3.0F);
            for (int step = 1; step < maxChainSteps; step++) {
                List<Integer> nextCandidates = outgoingMap.get(currV);
                if (nextCandidates == null || nextCandidates.isEmpty()) break;

                int chosenEdge = -1;
                for (int cand : nextCandidates) {
                    if (!edgeUsed[cand]) {
                        chosenEdge = cand;
                        break;
                    }
                }
                if (chosenEdge < 0) break;

                edgeUsed[chosenEdge] = true;
                currV = directedEdges.get(chosenEdge)[1];
                chainVerts.add(currV);
            }

            // 各辺の中点にわずかな微細ジグザグ屈曲を入れて、鋭いリアルな亀裂線にする
            int polyLen = (chainVerts.size() - 1) * 2 + 1;
            float[] px = new float[polyLen];
            float[] py = new float[polyLen];
            for (int i = 0; i < chainVerts.size() - 1; i++) {
                int vA = chainVerts.get(i);
                int vB = chainVerts.get(i + 1);
                float x0 = vx[vA];
                float y0 = vy[vA];
                float x1 = vx[vB];
                float y1 = vy[vB];

                px[i * 2] = x0;
                py[i * 2] = y0;

                float dx = x1 - x0;
                float dy = y1 - y0;
                float len = Math.max(1.0F, Mth.sqrt(dx * dx + dy * dy));
                float nx = -dy / len;
                float ny = dx / len;
                float microKink = (hashFloat(vA * 193 + vB * 29 + 11) - 0.5F) * Math.min(4.2F, len * 0.09F);
                px[i * 2 + 1] = (x0 + x1) * 0.5F + nx * microKink;
                py[i * 2 + 1] = (y0 + y1) * 0.5F + ny * microKink;
            }
            int lastV = chainVerts.get(chainVerts.size() - 1);
            px[polyLen - 1] = vx[lastV];
            py[polyLen - 1] = vy[lastV];

            float startHeightRatio = Mth.clamp((bottomY - py[0]) / spanH, 0.0F, 1.0F);
            float startDelay = Mth.clamp(startHeightRatio * 0.66F + (hashFloat(startEdgeIdx * 79 + 3) - 0.5F) * 0.08F, 0.0F, 0.84F);
            float duration = 0.14F + hashFloat(startEdgeIdx * 103 + 19) * 0.14F;

            // 線の太さを大幅に細く設定（半幅 0.55px 〜 1.15px）
            float baseHalfWidth = 0.55F + hashFloat(startEdgeIdx * 149 + 7) * 0.60F;

            strands.add(new CrackStrand(px, py, baseHalfWidth, startDelay, duration, startEdgeIdx * 31 + 5));
        }

        // 5. 各シャードの崩落タイミング（下から上へ順に崩壊）を設定
        List<ShardPolygon> shards = new ArrayList<>(shardPolys.size());
        for (int i = 0; i < shardPolys.size(); i++) {
            int[] poly = shardPolys.get(i);
            int n = poly.length;
            float[] ox = new float[n];
            float[] oy = new float[n];
            float sumY = 0.0F;
            for (int k = 0; k < n; k++) {
                ox[k] = vx[poly[k]];
                oy[k] = vy[poly[k]];
                sumY += oy[k];
            }
            float avgY = sumY / n;
            float heightRatio = Mth.clamp((bottomY - avgY) / spanH, 0.0F, 1.0F);
            float secHash = hashFloat(i * 223 + 53);

            float surroundT = Mth.clamp(heightRatio * 0.68F + (secHash - 0.5F) * 0.08F, 0.015F, 0.85F);
            float collapseT = Mth.clamp(surroundT + 0.045F + secHash * 0.11F, surroundT + 0.02F, 0.975F);

            float spinDir = (i % 2 == 0 ? 1.0F : -1.0F) * (0.70F + secHash * 0.95F);
            float driftX = (secHash - 0.5F) * 48.0F;
            float dropSpeed = 30.0F + secHash * 62.0F;
            float jitterPhase = i * 2.15F;

            shards.add(new ShardPolygon(
                    shardTriLists.get(i),
                    ox, oy,
                    surroundT, collapseT,
                    spinDir, driftX, dropSpeed, jitterPhase
            ));
        }

        cachedFractureNetwork = new FractureNetwork(strands, shards);
        return cachedFractureNetwork;
    }

    private static long makeEdgeKey(int u, int v) {
        int a = Math.min(u, v);
        int b = Math.max(u, v);
        return (((long) a) << 32) | (b & 0xFFFFFFFFL);
    }

    private static void emitShardTrianglesFill(
            ShardPolygon shard,
            float offsetX, float offsetY,
            float scale, float rot,
            float r, float g, float b, float alpha,
            QuadBatch targetBatch
    ) {
        if (alpha <= 0.008F) return;

        float cosR = Mth.cos(rot) * scale;
        float sinR = Mth.sin(rot) * scale;
        float cx = shard.cx;
        float cy = shard.cy;

        for (TriFace tri : shard.triangles) {
            float dx0 = tri.x0 - cx;
            float dy0 = tri.y0 - cy;
            float tx0 = (dx0 * cosR - dy0 * sinR) + cx + offsetX;
            float ty0 = (dx0 * sinR + dy0 * cosR) + cy + offsetY;

            float dx1 = tri.x1 - cx;
            float dy1 = tri.y1 - cy;
            float tx1 = (dx1 * cosR - dy1 * sinR) + cx + offsetX;
            float ty1 = (dx1 * sinR + dy1 * cosR) + cy + offsetY;

            float dx2 = tri.x2 - cx;
            float dy2 = tri.y2 - cy;
            float tx2 = (dx2 * cosR - dy2 * sinR) + cx + offsetX;
            float ty2 = (dx2 * sinR + dy2 * cosR) + cy + offsetY;

            targetBatch.addTriangle(tx0, ty0, tx1, ty1, tx2, ty2, r, g, b, alpha);
        }
    }

    private static void emitShardOutlineGlow(
            ShardPolygon shard,
            float offsetX, float offsetY,
            float scale, float rot,
            float halfW, float alpha,
            float r, float g, float b
    ) {
        if (alpha <= 0.015F) return;

        int n = shard.outlineX.length;
        float cosR = Mth.cos(rot) * scale;
        float sinR = Mth.sin(rot) * scale;
        float cx = shard.cx;
        float cy = shard.cy;

        float[] tx = new float[n];
        float[] ty = new float[n];
        for (int i = 0; i < n; i++) {
            float dx = shard.outlineX[i] - cx;
            float dy = shard.outlineY[i] - cy;
            tx[i] = (dx * cosR - dy * sinR) + cx + offsetX;
            ty[i] = (dx * sinR + dy * cosR) + cy + offsetY;
        }

        for (int i = 0; i < n; i++) {
            int next = (i + 1) % n;
            emitGlowLine(tx[i], ty[i], tx[next], ty[next], halfW, halfW, alpha, alpha, r, g, b);
        }
    }

    private static float hashFloat(int seed) {
        int n = seed * 0x5F356495;
        n = (n ^ (n >>> 16)) * 0x85EBCA77;
        n = (n ^ (n >>> 13)) * 0xC2B2AE3D;
        n = n ^ (n >>> 16);
        return (n & 0x7FFFFFFF) / (float) 0x7FFFFFFF;
    }

    private static void emitTaperedCrackDark(
            float x0, float y0, float x1, float y1,
            float halfW0, float halfW1, float alpha
    ) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = Mth.sqrt(dx * dx + dy * dy);
        if (len < 1.0E-4F) return;

        float nx = -dy / len;
        float ny = dx / len;

        VOID_HOLE_BATCH.addQuad(
                x0 - nx * halfW0, y0 - ny * halfW0, 0.015F, 0.002F, 0.038F, alpha,
                x1 - nx * halfW1, y1 - ny * halfW1, 0.015F, 0.002F, 0.038F, alpha,
                x1 + nx * halfW1, y1 + ny * halfW1, 0.015F, 0.002F, 0.038F, alpha,
                x0 + nx * halfW0, y0 + ny * halfW0, 0.015F, 0.002F, 0.038F, alpha
        );
    }

    private static void emitGlowLine(
            float x0, float y0, float x1, float y1,
            float halfW0, float halfW1,
            float alpha0, float alpha1,
            float r, float g, float b
    ) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = Mth.sqrt(dx * dx + dy * dy);
        if (len < 1.0E-4F) return;

        float nx = -dy / len;
        float ny = dx / len;

        CRACK_GLOW_BATCH.addQuad(
                x0 - nx * halfW0, y0 - ny * halfW0, r, g, b, 0.0F,
                x1 - nx * halfW1, y1 - ny * halfW1, r, g, b, 0.0F,
                x1,               y1,               r, g, b, alpha1,
                x0,               y0,               r, g, b, alpha0
        );
        CRACK_GLOW_BATCH.addQuad(
                x0,               y0,               r, g, b, alpha0,
                x1,               y1,               r, g, b, alpha1,
                x1 + nx * halfW1, y1 + ny * halfW1, r, g, b, 0.0F,
                x0 + nx * halfW0, y0 + ny * halfW0, r, g, b, 0.0F
        );
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        if (Math.abs(edge1 - edge0) < 1.0E-6F) return x >= edge1 ? 1.0F : 0.0F;
        float t = Mth.clamp((x - edge0) / (edge1 - edge0), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }
}