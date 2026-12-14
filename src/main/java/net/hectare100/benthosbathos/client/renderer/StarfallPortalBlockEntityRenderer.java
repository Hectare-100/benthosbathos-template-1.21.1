package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.hectare100.benthosbathos.block.entity.StarfallPortalBlockEntity;
import net.hectare100.benthosbathos.registry.ModBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

public class StarfallPortalBlockEntityRenderer implements BlockEntityRenderer<StarfallPortalBlockEntity> {

    public static final float MOUTH_Y = 0.90F;
    private static final float VISIBLE_SHAFT_DEPTH = 52.0F;
    private static final double DETAIL_DISTANCE_SQ = 64.0 * 64.0;
    private static final double MAX_RENDER_DISTANCE_SQ = 128.0 * 128.0;

    // フレームごとの重複描画防止
    private static int cachedLevelHash = 0;
    private static long lastRenderGameTime = Long.MIN_VALUE;
    private static float lastRenderPartialTick = -1.0F;
    private static final Set<Long> renderedClustersThisFrame = new HashSet<>();

    // ポータル中心を基準としたGPU常駐VBOキャッシュ
    private static final Map<Long, PortalCluster> CLUSTER_MAP = new HashMap<>();
    private static final Map<Long, PortalCluster> CELL_LOOKUP = new HashMap<>();

    private static final FrustumIntersection FRUSTUM = new FrustumIntersection();
    private static final Matrix4f WORLD_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f CLIP_MATRIX = new Matrix4f();

    /**
     * 隣接する同一直線上の縁を結合した連続壁面データ（アンカー相対座標）
     */
    private record MergedWallSegment(float x0, float z0, float x1, float z1, float length) {}

    private static final class PortalCluster {
        final long clusterId;
        final BlockPos portalAnchor; // ポータル中心を基準とする固定アンカー座標
        final long builtGameTime;
        final float minRelX;
        final float minRelZ;
        final float maxRelX;
        final float maxRelZ;
        final VertexBuffer mouthVbo;
        final VertexBuffer shaftBaseVbo;
        final VertexBuffer shaftAuraVbo;

        PortalCluster(long clusterId, BlockPos portalAnchor, long builtGameTime,
                      float minRelX, float minRelZ, float maxRelX, float maxRelZ,
                      VertexBuffer mouthVbo, VertexBuffer shaftBaseVbo, VertexBuffer shaftAuraVbo) {
            this.clusterId = clusterId;
            this.portalAnchor = portalAnchor;
            this.builtGameTime = builtGameTime;
            this.minRelX = minRelX;
            this.minRelZ = minRelZ;
            this.maxRelX = maxRelX;
            this.maxRelZ = maxRelZ;
            this.mouthVbo = mouthVbo;
            this.shaftBaseVbo = shaftBaseVbo;
            this.shaftAuraVbo = shaftAuraVbo;
        }

        void close() {
            if (mouthVbo != null) mouthVbo.close();
            if (shaftBaseVbo != null) shaftBaseVbo.close();
            if (shaftAuraVbo != null) shaftAuraVbo.close();
        }
    }

    public StarfallPortalBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public boolean shouldRenderOffScreen(StarfallPortalBlockEntity blockEntity) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 128;
    }

    @Override
    public AABB getRenderBoundingBox(StarfallPortalBlockEntity blockEntity) {
        BlockPos pos = blockEntity.getBlockPos();
        return new AABB(
                pos.getX() - 8.0, pos.getY() - 2.0, pos.getZ() - 8.0,
                pos.getX() + 9.0, pos.getY() + 1.0, pos.getZ() + 9.0
        );
    }

    @Override
    public void render(StarfallPortalBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        Level level = blockEntity.getLevel();
        if (level == null) return;

        int levelHash = System.identityHashCode(level);
        if (levelHash != cachedLevelHash) {
            clearAllClusters();
            cachedLevelHash = levelHash;
        }

        long gameTime = level.getGameTime();
        if (gameTime != lastRenderGameTime || Math.abs(partialTick - lastRenderPartialTick) > 1.0E-4F) {
            lastRenderGameTime = gameTime;
            lastRenderPartialTick = partialTick;
            renderedClustersThisFrame.clear();
        }

        BlockPos currentPos = blockEntity.getBlockPos();
        long posKey = currentPos.asLong();

        // 1. ポータル本体を基準にしたクラスタ取得（同一フレーム内の重複描画を防止）
        PortalCluster cluster = CELL_LOOKUP.get(posKey);
        if (cluster != null && renderedClustersThisFrame.contains(cluster.clusterId)) {
            return;
        }
        if (cluster == null || (gameTime - cluster.builtGameTime) >= 100L) {
            cluster = buildOrUpdateCluster(level, blockEntity, currentPos, gameTime);
        }
        if (cluster == null || !renderedClustersThisFrame.add(cluster.clusterId)) {
            return;
        }

        // 2. ポータル基準座標（portalAnchor）からプレイヤーまでの距離を判定
        Minecraft mc = Minecraft.getInstance();
        Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
        double anchorCenterX = cluster.portalAnchor.getX() + 0.5;
        double anchorSurfaceY = cluster.portalAnchor.getY() + MOUTH_Y;
        double anchorCenterZ = cluster.portalAnchor.getZ() + 0.5;

        double dxCam = anchorCenterX - camPos.x;
        double dyCam = anchorSurfaceY - camPos.y;
        double dzCam = anchorCenterZ - camPos.z;
        double distSq = dxCam * dxCam + dyCam * dyCam + dzCam * dzCam;
        if (distSq > MAX_RENDER_DISTANCE_SQ) {
            return;
        }

        // 3. 描画行列を「ポータル基準アンカー」へ正確に合わせる（RenderSystemのカメラ回転行列も合成）
        poseStack.pushPose();
        poseStack.translate(
                cluster.portalAnchor.getX() - currentPos.getX(),
                cluster.portalAnchor.getY() - currentPos.getY(),
                cluster.portalAnchor.getZ() - currentPos.getZ()
        );
        WORLD_MODEL_VIEW.set(RenderSystem.getModelViewMatrix()).mul(poseStack.last().pose());
        Matrix4f projection = RenderSystem.getProjectionMatrix();

        // 視錐台（Frustum）カリング：ポータル開口部が画面の視界に入っていなければ描画しない
        CLIP_MATRIX.set(projection).mul(WORLD_MODEL_VIEW);
        FRUSTUM.set(CLIP_MATRIX);
        if (!FRUSTUM.testAab(
                cluster.minRelX - 0.25F, MOUTH_Y - 0.25F, cluster.minRelZ - 0.25F,
                cluster.maxRelX + 0.25F, MOUTH_Y + 0.25F, cluster.maxRelZ + 0.25F
        )) {
            poseStack.popPose();
            return;
        }

        if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
            bs.endBatch();
        }

        // 4. プレイヤーから64マス以上離れている場合、またはポータル面より下にいる場合は完全に簡略化描画
        RenderTarget mainTarget = mc.getMainRenderTarget();
        boolean farSimplified = (distSq >= DETAIL_DISTANCE_SQ)
                || (camPos.y <= anchorSurfaceY - 0.05)
                || !mainTarget.isStencilEnabled();

        if (farSimplified) {
            renderSimplifiedFlatPortal(cluster, WORLD_MODEL_VIEW, projection);
            poseStack.popPose();
            return;
        }

        // 5. 64マス以内：ステンシル型抜き＋自動結合された連続側面による深淵グラデーション描画
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        GL11.glStencilMask(0xFF);
        GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
        GL11.glStencilFunc(GL11.GL_ALWAYS, 1, 0xFF);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);

        RenderSystem.colorMask(false, false, false, false);
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.disableCull();
        GL11.glDepthRange(0.0, 1.0);

        cluster.mouthVbo.bind();
        cluster.mouthVbo.drawWithShader(WORLD_MODEL_VIEW, projection, GameRenderer.getPositionShader());

        // ステンシル内側の深度を 1.0 にリセットして下のブロックを非表示化
        GL11.glStencilFunc(GL11.GL_EQUAL, 1, 0xFF);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        RenderSystem.depthMask(true);
        RenderSystem.depthFunc(GL11.GL_ALWAYS);
        GL11.glDepthRange(1.0, 1.0);

        cluster.mouthVbo.drawWithShader(WORLD_MODEL_VIEW, projection, GameRenderer.getPositionShader());
        VertexBuffer.unbind();

        // ベース深淵グラデーション層（結合済みの連続側面 VBO）
        GL11.glDepthRange(0.0, 1.0);
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthMask(true);
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();

        cluster.shaftBaseVbo.bind();
        cluster.shaftBaseVbo.drawWithShader(WORLD_MODEL_VIEW, projection, GameRenderer.getPositionColorShader());
        VertexBuffer.unbind();

        // 開口縁からの発光オーラ・グラデーション効果層（結合済みの連続側面 VBO）
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ZERO
        );
        RenderSystem.depthMask(false);

        cluster.shaftAuraVbo.bind();
        cluster.shaftAuraVbo.drawWithShader(WORLD_MODEL_VIEW, projection, GameRenderer.getPositionColorShader());
        VertexBuffer.unbind();

        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();

        // ステンシル後片付け
        GL11.glStencilMask(0xFF);
        GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
        GL11.glStencilMask(0x00);
        GL11.glDisable(GL11.GL_STENCIL_TEST);

        poseStack.popPose();
    }

    /**
     * 64マス以上離れた遠距離用：ステンシルや奥行き側面を描画せず、暗い深紫の蓋だけを1パス描画する
     */
    private static void renderSimplifiedFlatPortal(PortalCluster cluster, Matrix4f modelView, Matrix4f projection) {
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(0.08F, 0.015F, 0.16F, 1.0F);

        cluster.mouthVbo.bind();
        cluster.mouthVbo.drawWithShader(modelView, projection, GameRenderer.getPositionShader());
        VertexBuffer.unbind();

        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static PortalCluster buildOrUpdateCluster(
            Level level, StarfallPortalBlockEntity seedEntity, BlockPos seedPos, long gameTime
    ) {
        List<BlockPos> cells = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();

        int y = seedPos.getY();
        queue.add(seedPos);
        visited.add(seedPos.asLong());

        int minX = seedPos.getX();
        int minZ = seedPos.getZ();
        int maxX = seedPos.getX();
        int maxZ = seedPos.getZ();

        while (!queue.isEmpty()) {
            BlockPos curr = queue.poll();
            cells.add(curr);

            int cx = curr.getX();
            int cz = curr.getZ();
            if (cx < minX) minX = cx;
            if (cz < minZ) minZ = cz;
            if (cx > maxX) maxX = cx;
            if (cz > maxZ) maxZ = cz;

            BlockPos[] neighbors = {curr.north(), curr.south(), curr.west(), curr.east()};
            for (BlockPos next : neighbors) {
                if (Math.abs(next.getX() - seedPos.getX()) > 16 || Math.abs(next.getZ() - seedPos.getZ()) > 16) {
                    continue;
                }
                long key = next.asLong();
                if (!visited.contains(key) && level.getBlockState(next).is(ModBlocks.STARFALL_PORTAL.get())) {
                    visited.add(key);
                    queue.add(next);
                }
            }
        }

        if (cells.isEmpty()) {
            return null;
        }

        // ポータル中心を基準座標として確定（同一高さ y に揃える）
        BlockPos rawCenter = seedEntity.getPortalCenter();
        BlockPos portalAnchor = new BlockPos(rawCenter.getX(), y, rawCenter.getZ());
        long clusterId = new BlockPos(minX, y, minZ).asLong();

        PortalCluster old = CLUSTER_MAP.get(clusterId);
        if (old != null) {
            old.close();
        }

        // つながったポータルの外周縁を自動認識し、一直線につながる辺同士を1枚の連続面に結合する
        List<MergedWallSegment> mergedWalls = buildMergedOuterWalls(cells, visited, portalAnchor);

        float minRelX = minX - portalAnchor.getX();
        float minRelZ = minZ - portalAnchor.getZ();
        float maxRelX = (maxX - portalAnchor.getX()) + 1.0F;
        float maxRelZ = (maxZ - portalAnchor.getZ()) + 1.0F;

        VertexBuffer mouthVbo = bakeMouthVbo(portalAnchor, cells);
        VertexBuffer shaftBaseVbo = bakeMergedShaftBaseVbo(mergedWalls, minRelX, minRelZ, maxRelX, maxRelZ);
        VertexBuffer shaftAuraVbo = bakeMergedShaftAuraVbo(mergedWalls);

        PortalCluster built = new PortalCluster(
                clusterId, portalAnchor, gameTime,
                minRelX, minRelZ, maxRelX, maxRelZ,
                mouthVbo, shaftBaseVbo, shaftAuraVbo
        );

        CLUSTER_MAP.put(clusterId, built);
        for (BlockPos cell : cells) {
            CELL_LOOKUP.put(cell.asLong(), built);
        }
        return built;
    }

    /**
     * 隣接するポータルセルのつながりから外周境界を抽出し、
     * 同じ軸・同じライン上に連続する辺を自動的に1枚の連続面へ結合する
     */
    private static List<MergedWallSegment> buildMergedOuterWalls(
            List<BlockPos> cells, Set<Long> cellSet, BlockPos portalAnchor
    ) {
        Map<Integer, List<Integer>> northRows = new HashMap<>(); // key: z, values: x
        Map<Integer, List<Integer>> southRows = new HashMap<>(); // key: z, values: x
        Map<Integer, List<Integer>> westCols  = new HashMap<>(); // key: x, values: z
        Map<Integer, List<Integer>> eastCols  = new HashMap<>(); // key: x, values: z

        for (BlockPos cell : cells) {
            int x = cell.getX();
            int z = cell.getZ();
            if (!cellSet.contains(cell.north().asLong())) {
                northRows.computeIfAbsent(z, k -> new ArrayList<>()).add(x);
            }
            if (!cellSet.contains(cell.south().asLong())) {
                southRows.computeIfAbsent(z, k -> new ArrayList<>()).add(x);
            }
            if (!cellSet.contains(cell.west().asLong())) {
                westCols.computeIfAbsent(x, k -> new ArrayList<>()).add(z);
            }
            if (!cellSet.contains(cell.east().asLong())) {
                eastCols.computeIfAbsent(x, k -> new ArrayList<>()).add(z);
            }
        }

        List<MergedWallSegment> segments = new ArrayList<>();
        int ax = portalAnchor.getX();
        int az = portalAnchor.getZ();

        // 北側の縁（Z = z + 0.002、穴の内側 +Z 向き）
        for (Map.Entry<Integer, List<Integer>> entry : northRows.entrySet()) {
            float relZ = (entry.getKey() - az) + 0.002F;
            List<Integer> xs = entry.getValue();
            Collections.sort(xs);
            int i = 0;
            while (i < xs.size()) {
                int startX = xs.get(i);
                int endX = startX;
                while (i + 1 < xs.size() && xs.get(i + 1) == endX + 1) {
                    i++;
                    endX = xs.get(i);
                }
                float x0 = startX - ax;
                float x1 = (endX + 1) - ax;
                segments.add(new MergedWallSegment(x0, relZ, x1, relZ, x1 - x0));
                i++;
            }
        }

        // 南側の縁（Z = z + 0.998、穴の内側 -Z 向き）
        for (Map.Entry<Integer, List<Integer>> entry : southRows.entrySet()) {
            float relZ = (entry.getKey() - az) + 0.998F;
            List<Integer> xs = entry.getValue();
            Collections.sort(xs);
            int i = 0;
            while (i < xs.size()) {
                int startX = xs.get(i);
                int endX = startX;
                while (i + 1 < xs.size() && xs.get(i + 1) == endX + 1) {
                    i++;
                    endX = xs.get(i);
                }
                float xLeft = (endX + 1) - ax;
                float xRight = startX - ax;
                segments.add(new MergedWallSegment(xLeft, relZ, xRight, relZ, xLeft - xRight));
                i++;
            }
        }

        // 西側の縁（X = x + 0.002、穴の内側 +X 向き）
        for (Map.Entry<Integer, List<Integer>> entry : westCols.entrySet()) {
            float relX = (entry.getKey() - ax) + 0.002F;
            List<Integer> zs = entry.getValue();
            Collections.sort(zs);
            int i = 0;
            while (i < zs.size()) {
                int startZ = zs.get(i);
                int endZ = startZ;
                while (i + 1 < zs.size() && zs.get(i + 1) == endZ + 1) {
                    i++;
                    endZ = zs.get(i);
                }
                float zLeft = (endZ + 1) - az;
                float zRight = startZ - az;
                segments.add(new MergedWallSegment(relX, zLeft, relX, zRight, zLeft - zRight));
                i++;
            }
        }

        // 東側の縁（X = x + 0.998、穴の内側 -X 向き）
        for (Map.Entry<Integer, List<Integer>> entry : eastCols.entrySet()) {
            float relX = (entry.getKey() - ax) + 0.998F;
            List<Integer> zs = entry.getValue();
            Collections.sort(zs);
            int i = 0;
            while (i < zs.size()) {
                int startZ = zs.get(i);
                int endZ = startZ;
                while (i + 1 < zs.size() && zs.get(i + 1) == endZ + 1) {
                    i++;
                    endZ = zs.get(i);
                }
                float z0 = startZ - az;
                float z1 = (endZ + 1) - az;
                segments.add(new MergedWallSegment(relX, z0, relX, z1, z1 - z0));
                i++;
            }
        }

        return segments;
    }

    private static VertexBuffer bakeMouthVbo(BlockPos portalAnchor, List<BlockPos> cells) {
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        for (BlockPos cell : cells) {
            float ox = cell.getX() - portalAnchor.getX();
            float oz = cell.getZ() - portalAnchor.getZ();
            builder.addVertex(ox, MOUTH_Y, oz);
            builder.addVertex(ox, MOUTH_Y, oz + 1.0F);
            builder.addVertex(ox + 1.0F, MOUTH_Y, oz + 1.0F);
            builder.addVertex(ox + 1.0F, MOUTH_Y, oz);
        }
        VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
        MeshData mesh = builder.build();
        if (mesh != null) {
            vbo.bind();
            vbo.upload(mesh);
            VertexBuffer.unbind();
        }
        return vbo;
    }

    /**
     * 結合された連続側面ごとに、深紫から漆黒へ溶ける多段グラデーションを構築する
     */
    private static VertexBuffer bakeMergedShaftBaseVbo(
            List<MergedWallSegment> walls, float minX, float minZ, float maxX, float maxZ
    ) {
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        float yTop = MOUTH_Y;
        float yUpperMid = MOUTH_Y - 12.0F;
        float yLowerMid = MOUTH_Y - 30.0F;
        float yBottom = MOUTH_Y - VISIBLE_SHAFT_DEPTH;

        for (MergedWallSegment wall : walls) {
            emitWallBand(builder, wall, yTop, 0.36F, 0.06F, 0.68F, yUpperMid, 0.16F, 0.03F, 0.34F);
            emitWallBand(builder, wall, yUpperMid, 0.16F, 0.03F, 0.34F, yLowerMid, 0.04F, 0.01F, 0.10F);
            emitWallBand(builder, wall, yLowerMid, 0.04F, 0.01F, 0.10F, yBottom, 0.005F, 0.002F, 0.010F);
        }

        // 最深部の漆黒底（1枚）
        builder.addVertex(minX, yBottom, minZ).setColor(0.005F, 0.002F, 0.010F, 1.0F);
        builder.addVertex(minX, yBottom, maxZ).setColor(0.005F, 0.002F, 0.010F, 1.0F);
        builder.addVertex(maxX, yBottom, maxZ).setColor(0.005F, 0.002F, 0.010F, 1.0F);
        builder.addVertex(maxX, yBottom, minZ).setColor(0.005F, 0.002F, 0.010F, 1.0F);

        VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
        MeshData mesh = builder.build();
        if (mesh != null) {
            vbo.bind();
            vbo.upload(mesh);
            VertexBuffer.unbind();
        }
        return vbo;
    }

    /**
     * 結合された連続側面ごとに、開口縁から深部へ透明減衰する発光オーラ・グラデーションを構築する
     */
    private static VertexBuffer bakeMergedShaftAuraVbo(List<MergedWallSegment> walls) {
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        float yTop = MOUTH_Y;
        float yBot = MOUTH_Y - 22.0F;

        for (MergedWallSegment wall : walls) {
            builder.addVertex(wall.x0, yTop, wall.z0).setColor(0.46F, 0.09F, 0.86F, 0.34F);
            builder.addVertex(wall.x0, yBot, wall.z0).setColor(0.05F, 0.01F, 0.12F, 0.0F);
            builder.addVertex(wall.x1, yBot, wall.z1).setColor(0.05F, 0.01F, 0.12F, 0.0F);
            builder.addVertex(wall.x1, yTop, wall.z1).setColor(0.46F, 0.09F, 0.86F, 0.34F);
        }

        VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
        MeshData mesh = builder.build();
        if (mesh != null) {
            vbo.bind();
            vbo.upload(mesh);
            VertexBuffer.unbind();
        }
        return vbo;
    }

    private static void emitWallBand(
            BufferBuilder builder, MergedWallSegment wall,
            float yTop, float rTop, float gTop, float bTop,
            float yBot, float rBot, float gBot, float bBot
    ) {
        builder.addVertex(wall.x0, yTop, wall.z0).setColor(rTop, gTop, bTop, 1.0F);
        builder.addVertex(wall.x0, yBot, wall.z0).setColor(rBot, gBot, bBot, 1.0F);
        builder.addVertex(wall.x1, yBot, wall.z1).setColor(rBot, gBot, bBot, 1.0F);
        builder.addVertex(wall.x1, yTop, wall.z1).setColor(rTop, gTop, bTop, 1.0F);
    }

    private static void clearAllClusters() {
        for (PortalCluster cluster : CLUSTER_MAP.values()) {
            cluster.close();
        }
        CLUSTER_MAP.clear();
        CELL_LOOKUP.clear();
        renderedClustersThisFrame.clear();
    }
}