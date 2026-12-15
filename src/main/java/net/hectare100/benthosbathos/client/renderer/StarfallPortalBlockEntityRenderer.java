package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.hectare100.benthosbathos.block.entity.StarfallPortalBlockEntity;
import net.hectare100.benthosbathos.client.AbyssalFallClientHandler;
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
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.GL11;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

public class StarfallPortalBlockEntityRenderer implements BlockEntityRenderer<StarfallPortalBlockEntity> {

    public static final float MOUTH_Y = 0.90F;
    private static final int SHAFT_VISIBLE_DEPTH = 64;
    private static final int SHAFT_CEILING_HEIGHT = 36;

    // 暗がり・最深部のベース色（非常に暗い深淵の濃紫）
    private static final float AMBIENT_DARK_R = 0.022F;
    private static final float AMBIENT_DARK_G = 0.004F;
    private static final float AMBIENT_DARK_B = 0.056F;

    private static final Map<Long, PortalCluster> CLUSTER_MAP = new HashMap<>();
    private static final Map<Long, Long> CELL_TO_ANCHOR = new HashMap<>();
    private static final Set<Long> RENDERED_ANCHORS_THIS_FRAME = new HashSet<>();
    private static long lastRenderedFrameId = Long.MIN_VALUE;

    private record BoundaryEdge(
            float x0, float z0, float x1, float z1,
            int bx, int bz,
            float faceShade
    ) {}

    private static final class PortalCluster {
        final BlockPos anchor;
        final List<BlockPos> cells;
        final List<BoundaryEdge> edges;
        final int minRelX;
        final int minRelZ;
        final int maxRelX;
        final int maxRelZ;
        long lastValidatedTick = -1L;

        PortalCluster(BlockPos anchor, List<BlockPos> cells, List<BoundaryEdge> edges,
                      int minRelX, int minRelZ, int maxRelX, int maxRelZ) {
            this.anchor = anchor;
            this.cells = cells;
            this.edges = edges;
            this.minRelX = minRelX;
            this.minRelZ = minRelZ;
            this.maxRelX = maxRelX;
            this.maxRelZ = maxRelZ;
        }
    }

    public StarfallPortalBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    public static boolean ensureStencilReady() {
        RenderTarget mainTarget = Minecraft.getInstance().getMainRenderTarget();
        if (!mainTarget.isStencilEnabled()) {
            mainTarget.enableStencil();
        }
        return mainTarget.isStencilEnabled();
    }

    @Override
    public boolean shouldRenderOffScreen(StarfallPortalBlockEntity blockEntity) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }

    @Override
    public AABB getRenderBoundingBox(StarfallPortalBlockEntity blockEntity) {
        BlockPos pos = blockEntity.getBlockPos();
        return new AABB(
                pos.getX() - 16.0, pos.getY() - SHAFT_VISIBLE_DEPTH - 2.0, pos.getZ() - 16.0,
                pos.getX() + 17.0, pos.getY() + 2.0, pos.getZ() + 17.0
        );
    }

    @Override
    public void render(StarfallPortalBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        Level level = blockEntity.getLevel();
        if (level == null) return;

        if (bufferSource instanceof MultiBufferSource.BufferSource batchSource) {
            batchSource.endBatch();
        }

        renderPortalAtBlock(level, blockEntity.getBlockPos(), partialTick, poseStack);
    }

    public static void renderPortalAtBlock(Level level, BlockPos anyPortalCell, float partialTick, PoseStack poseStack) {
        if (level == null) return;

        Minecraft mc = Minecraft.getInstance();
        RenderTarget mainTarget = mc.getMainRenderTarget();
        if (!mainTarget.isStencilEnabled()) {
            mainTarget.enableStencil();
            return;
        }

        long frameId = mc.levelRenderer != null ? mc.levelRenderer.getTicks() * 1000L + Float.floatToIntBits(partialTick) : System.nanoTime();
        if (frameId != lastRenderedFrameId) {
            lastRenderedFrameId = frameId;
            RENDERED_ANCHORS_THIS_FRAME.clear();
        }

        PortalCluster cluster = getOrBuildCluster(level, anyPortalCell);
        if (cluster == null || cluster.cells.isEmpty()) return;

        long anchorKey = cluster.anchor.asLong();
        if (!RENDERED_ANCHORS_THIS_FRAME.add(anchorKey)) {
            return;
        }

        Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
        boolean isFallingInThisPortal = AbyssalFallClientHandler.isFallingInPortal(cluster.anchor);

        double relCamX = camPos.x - cluster.anchor.getX();
        double relCamZ = camPos.z - cluster.anchor.getZ();
        boolean cameraBelowMouthInsidePortal = !isFallingInThisPortal
                && relCamX >= cluster.minRelX - 0.15 && relCamX <= cluster.maxRelX + 1.15
                && relCamZ >= cluster.minRelZ - 0.15 && relCamZ <= cluster.maxRelZ + 1.15
                && camPos.y >= cluster.anchor.getY() - 1.2
                && camPos.y <= cluster.anchor.getY() + MOUTH_Y + 0.08;

        boolean insideShaftView = isFallingInThisPortal || cameraBelowMouthInsidePortal;

        poseStack.pushPose();
        poseStack.translate(
                cluster.anchor.getX() - anyPortalCell.getX(),
                cluster.anchor.getY() - anyPortalCell.getY(),
                cluster.anchor.getZ() - anyPortalCell.getZ()
        );
        Matrix4f pose = poseStack.last().pose();

        float time = (level.getGameTime() + partialTick) * 0.085F;
        float wallRiseOffset = isFallingInThisPortal ? AbyssalFallClientHandler.getCurrentWallRiseOffset(partialTick) : 0.0F;
        float camRelY = (float) (camPos.y - cluster.anchor.getY());

        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest();

        if (!insideShaftView) {
            GL11.glEnable(GL11.GL_STENCIL_TEST);
            GL11.glStencilMask(0xFF);
            GL11.glClearStencil(0);
            GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
            GL11.glStencilFunc(GL11.GL_ALWAYS, 1, 0xFF);
            GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);

            RenderSystem.colorMask(false, false, false, false);
            RenderSystem.depthMask(false);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            drawMouthMaskQuads(pose, cluster);

            GL11.glStencilFunc(GL11.GL_EQUAL, 1, 0xFF);
            GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
            writeNdcDepthQuad(0.9998F);

            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            drawShaftWallsAndAbyssFloor(pose, cluster, time, 0.0F, MOUTH_Y, false);

            RenderSystem.colorMask(false, false, false, false);
            RenderSystem.depthMask(true);
            RenderSystem.depthFunc(GL11.GL_ALWAYS);
            drawMouthMaskQuads(pose, cluster);

            RenderSystem.colorMask(true, true, true, true);
            GL11.glStencilMask(0x00);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
        } else {
            writeNdcDepthQuad(0.9998F);

            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            float referenceY = Math.min(MOUTH_Y, camRelY + 1.2F);
            drawShaftWallsAndAbyssFloor(pose, cluster, time, wallRiseOffset, referenceY, true);
        }

        RenderSystem.enableCull();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.colorMask(true, true, true, true);
        poseStack.popPose();
    }

    private static void drawMouthMaskQuads(Matrix4f pose, PortalCluster cluster) {
        RenderSystem.setShader(GameRenderer::getPositionShader);
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);

        int ax = cluster.anchor.getX();
        int az = cluster.anchor.getZ();
        for (BlockPos cell : cluster.cells) {
            float x0 = cell.getX() - ax;
            float z0 = cell.getZ() - az;
            float x1 = x0 + 1.0F;
            float z1 = z0 + 1.0F;

            builder.addVertex(pose, x0, MOUTH_Y, z0);
            builder.addVertex(pose, x0, MOUTH_Y, z1);
            builder.addVertex(pose, x1, MOUTH_Y, z1);
            builder.addVertex(pose, x1, MOUTH_Y, z0);
        }

        MeshData mesh = builder.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }

    private static void writeNdcDepthQuad(float ndcDepth) {
        RenderSystem.colorMask(false, false, false, false);
        RenderSystem.depthMask(true);
        RenderSystem.depthFunc(GL11.GL_ALWAYS);
        RenderSystem.setShader(GameRenderer::getPositionShader);

        RenderSystem.backupProjectionMatrix();
        Matrix4f identity = new Matrix4f();
        RenderSystem.setProjectionMatrix(identity, VertexSorting.ORTHOGRAPHIC_Z);

        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.identity();
        RenderSystem.applyModelViewMatrix();

        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        builder.addVertex(identity, -1.0F, -1.0F, ndcDepth);
        builder.addVertex(identity,  1.0F, -1.0F, ndcDepth);
        builder.addVertex(identity,  1.0F,  1.0F, ndcDepth);
        builder.addVertex(identity, -1.0F,  1.0F, ndcDepth);

        MeshData mesh = builder.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }

        modelView.popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
        RenderSystem.colorMask(true, true, true, true);
    }

    private static void drawShaftWallsAndAbyssFloor(
            Matrix4f pose, PortalCluster cluster,
            float time, float wallRiseOffset, float referenceY, boolean includeUpperWalls
    ) {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        int wholeShift = Mth.floor(wallRiseOffset);
        float fracShift = wallRiseOffset - wholeShift;

        int startIdx = includeUpperWalls ? -SHAFT_CEILING_HEIGHT : 0;
        int endIdx = SHAFT_VISIBLE_DEPTH;

        for (int depthIdx = startIdx; depthIdx < endIdx; depthIdx++) {
            float yTop = MOUTH_Y - depthIdx + fracShift;
            float yBot = yTop - 1.0F;
            int virtualBlockY = cluster.anchor.getY() - depthIdx - wholeShift;

            float midY = (yTop + yBot) * 0.5F;
            float belowPlayer = Math.max(0.0F, referenceY - midY);
            float abovePlayer = Math.max(0.0F, midY - referenceY);
            float rowVisibility = computeRelativeVisibility(belowPlayer, abovePlayer);

            for (BoundaryEdge edge : cluster.edges) {
                float[] rgb = sampleBlockUndulatingColor(
                        edge.bx, virtualBlockY, edge.bz,
                        rowVisibility * edge.faceShade, time
                );

                builder.addVertex(pose, edge.x0, yTop, edge.z0).setColor(rgb[0], rgb[1], rgb[2], 1.0F);
                builder.addVertex(pose, edge.x0, yBot, edge.z0).setColor(rgb[0], rgb[1], rgb[2], 1.0F);
                builder.addVertex(pose, edge.x1, yBot, edge.z1).setColor(rgb[0], rgb[1], rgb[2], 1.0F);
                builder.addVertex(pose, edge.x1, yTop, edge.z1).setColor(rgb[0], rgb[1], rgb[2], 1.0F);
            }
        }

        float abyssBottomY = MOUTH_Y - SHAFT_VISIBLE_DEPTH;
        int ax = cluster.anchor.getX();
        int az = cluster.anchor.getZ();
        for (BlockPos cell : cluster.cells) {
            float x0 = cell.getX() - ax;
            float z0 = cell.getZ() - az;
            float x1 = x0 + 1.0F;
            float z1 = z0 + 1.0F;

            builder.addVertex(pose, x0, abyssBottomY, z0).setColor(AMBIENT_DARK_R, AMBIENT_DARK_G, AMBIENT_DARK_B, 1.0F);
            builder.addVertex(pose, x0, abyssBottomY, z1).setColor(AMBIENT_DARK_R, AMBIENT_DARK_G, AMBIENT_DARK_B, 1.0F);
            builder.addVertex(pose, x1, abyssBottomY, z1).setColor(AMBIENT_DARK_R, AMBIENT_DARK_G, AMBIENT_DARK_B, 1.0F);
            builder.addVertex(pose, x1, abyssBottomY, z0).setColor(AMBIENT_DARK_R, AMBIENT_DARK_G, AMBIENT_DARK_B, 1.0F);
        }

        MeshData mesh = builder.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }

    private static float computeRelativeVisibility(float distBelow, float distAbove) {
        if (distAbove > 0.0F) {
            float upT = Mth.clamp(distAbove / 32.0F, 0.0F, 1.0F);
            return (float) Math.pow(1.0F - upT, 1.65);
        }
        float downT = Mth.clamp(distBelow / 52.0F, 0.0F, 1.0F);
        return (float) Math.pow(1.0F - downT, 2.15);
    }

    /**
     * 暗い濃紫をベースに、うねりの頂点が重なった箇所にたまに白っぽい輝きが現れる配色
     */
    private static float[] sampleBlockUndulatingColor(int bx, int by, int bz, float visibility, float time) {
        if (visibility <= 0.006F) {
            return new float[]{AMBIENT_DARK_R, AMBIENT_DARK_G, AMBIENT_DARK_B};
        }

        long blockHash = (bx * 341873128712L) ^ (by * 132897987541L) ^ (bz * 42317861L);
        float blockJitter = (((blockHash >>> 16) & 0xFFL) / 255.0F - 0.5F) * 0.12F;

        float x = bx + 0.5F;
        float y = by + 0.5F;
        float z = bz + 0.5F;

        // 有機的なうねり（ドメインワーピング）
        float warpH = Mth.sin(y * 0.28F - time * 1.18F + (x + z) * 0.24F) * 1.60F;
        float warpV = Mth.cos((x - z) * 0.34F + time * 0.94F + y * 0.18F) * 1.40F;

        float u = (x + z) * 0.48F + warpH;
        float v = y * 0.36F + warpV;

        float w1 = Mth.sin(u + v - time * 1.35F);
        float w2 = Mth.cos(u * 1.58F - v * 1.24F + time * 1.00F);
        float w3 = Mth.sin((u - v) * 0.86F + Mth.sin(v * 0.96F - time * 0.82F) * 1.35F);

        float rawWave = Mth.clamp(0.5F + 0.26F * w1 + 0.16F * w2 + 0.12F * w3 + blockJitter, 0.0F, 1.0F);
        // 暗い領域を広く保ち、波の山だけ立ち上がるよう非線形カーブを適用
        float shapedWave = (float) Math.pow(rawWave, 2.35F);

        // うねりの一部にだけ「たまに白っぽい閃き・光脈」を生むスパイクマスク
        float wispA = Mth.sin(u * 0.72F - v * 0.85F + time * 1.15F);
        float wispB = Mth.cos((x - z) * 0.42F + y * 0.31F - time * 0.88F);
        float whiteWisp = smoothstep(0.56F, 0.94F, wispA * wispB);

        float highlight = Mth.clamp(shapedWave * 0.68F + whiteWisp * 0.88F, 0.0F, 1.0F);

        float baseR, baseG, baseB;
        if (highlight < 0.60F) {
            // 全体の大部分：非常に暗い深淵紫 -> 暗い濃紫の間で静かにうねる
            float k = highlight / 0.60F;
            baseR = Mth.lerp(k, 0.036F, 0.165F);
            baseG = Mth.lerp(k, 0.006F, 0.028F);
            baseB = Mth.lerp(k, 0.092F, 0.345F);
        } else if (highlight < 0.85F) {
            // 時々現れる紫のうねり筋
            float k = (highlight - 0.60F) / 0.25F;
            baseR = Mth.lerp(k, 0.165F, 0.44F);
            baseG = Mth.lerp(k, 0.028F, 0.16F);
            baseB = Mth.lerp(k, 0.345F, 0.76F);
        } else {
            // たまに浮かび上がる白っぽいラベンダーホワイトの輝き
            float k = (highlight - 0.85F) / 0.15F;
            baseR = Mth.lerp(k, 0.44F, 0.90F);
            baseG = Mth.lerp(k, 0.16F, 0.86F);
            baseB = Mth.lerp(k, 0.76F, 1.00F);
        }

        // 部分的に青紫〜深い藍紫の陰影揺らぎを加える
        float p1 = Mth.sin((x - z) * 0.34F + y * 0.20F + time * 0.74F);
        float p2 = Mth.cos((x + z) * 0.24F - y * 0.28F - time * 0.60F);
        float violetShift = smoothstep(0.28F, 0.86F, 0.5F + 0.34F * p1 + 0.24F * p2);

        float accentR = Mth.lerp(highlight, 0.048F, 0.78F);
        float accentG = Mth.lerp(highlight, 0.008F, 0.82F);
        float accentB = Mth.lerp(highlight, 0.135F, 1.00F);

        baseR = Mth.lerp(violetShift * 0.45F, baseR, accentR);
        baseG = Mth.lerp(violetShift * 0.45F, baseG, accentG);
        baseB = Mth.lerp(violetShift * 0.45F, baseB, accentB);

        float r = Mth.clamp(Mth.lerp(visibility, AMBIENT_DARK_R, baseR), 0.0F, 1.0F);
        float g = Mth.clamp(Mth.lerp(visibility, AMBIENT_DARK_G, baseG), 0.0F, 1.0F);
        float b = Mth.clamp(Mth.lerp(visibility, AMBIENT_DARK_B, baseB), 0.0F, 1.0F);
        return new float[]{r, g, b};
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        if (Math.abs(edge1 - edge0) < 1.0E-6F) return x >= edge1 ? 1.0F : 0.0F;
        float t = Mth.clamp((x - edge0) / (edge1 - edge0), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static PortalCluster getOrBuildCluster(Level level, BlockPos startPos) {
        if (!level.getBlockState(startPos).is(ModBlocks.STARFALL_PORTAL.get())) {
            return null;
        }

        long now = level.getGameTime();
        Long cachedAnchorKey = CELL_TO_ANCHOR.get(startPos.asLong());
        if (cachedAnchorKey != null) {
            PortalCluster existing = CLUSTER_MAP.get(cachedAnchorKey);
            if (existing != null && now - existing.lastValidatedTick < 20L) {
                return existing;
            }
        }

        List<BlockPos> cells = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();
        queue.add(startPos.immutable());
        visited.add(startPos.asLong());

        BlockPos anchor = startPos.immutable();

        while (!queue.isEmpty()) {
            BlockPos curr = queue.poll();
            cells.add(curr);
            if (curr.getX() < anchor.getX() || (curr.getX() == anchor.getX() && curr.getZ() < anchor.getZ())) {
                anchor = curr;
            }

            for (BlockPos next : new BlockPos[]{curr.north(), curr.south(), curr.west(), curr.east()}) {
                if (Math.abs(next.getX() - startPos.getX()) > 16 || Math.abs(next.getZ() - startPos.getZ()) > 16) {
                    continue;
                }
                if (!visited.contains(next.asLong()) && level.getBlockState(next).is(ModBlocks.STARFALL_PORTAL.get())) {
                    visited.add(next.asLong());
                    queue.add(next);
                }
            }
        }

        int ax = anchor.getX();
        int az = anchor.getZ();
        int minRelX = Integer.MAX_VALUE;
        int minRelZ = Integer.MAX_VALUE;
        int maxRelX = Integer.MIN_VALUE;
        int maxRelZ = Integer.MIN_VALUE;

        List<BoundaryEdge> edges = new ArrayList<>();
        for (BlockPos cell : cells) {
            int rx = cell.getX() - ax;
            int rz = cell.getZ() - az;
            if (rx < minRelX) minRelX = rx;
            if (rz < minRelZ) minRelZ = rz;
            if (rx > maxRelX) maxRelX = rx;
            if (rz > maxRelZ) maxRelZ = rz;

            if (!visited.contains(cell.north().asLong())) {
                edges.add(new BoundaryEdge(rx, rz + 0.002F, rx + 1.0F, rz + 0.002F, cell.getX(), cell.getZ(), 1.00F));
            }
            if (!visited.contains(cell.south().asLong())) {
                edges.add(new BoundaryEdge(rx + 1.0F, rz + 0.998F, rx, rz + 0.998F, cell.getX(), cell.getZ() + 1, 1.00F));
            }
            if (!visited.contains(cell.west().asLong())) {
                edges.add(new BoundaryEdge(rx + 0.002F, rz + 1.0F, rx + 0.002F, rz, cell.getX() - 1, cell.getZ(), 0.86F));
            }
            if (!visited.contains(cell.east().asLong())) {
                edges.add(new BoundaryEdge(rx + 0.998F, rz, rx + 0.998F, rz + 1.0F, cell.getX() + 1, cell.getZ(), 0.86F));
            }
        }

        PortalCluster cluster = new PortalCluster(anchor, cells, edges, minRelX, minRelZ, maxRelX, maxRelZ);
        cluster.lastValidatedTick = now;

        long newAnchorKey = anchor.asLong();
        CLUSTER_MAP.put(newAnchorKey, cluster);
        for (BlockPos cell : cells) {
            CELL_TO_ANCHOR.put(cell.asLong(), newAnchorKey);
        }
        return cluster;
    }
}