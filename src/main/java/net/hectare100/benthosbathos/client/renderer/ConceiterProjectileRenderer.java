package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.ConceiterProjectileEntity;
import net.hectare100.benthosbathos.registry.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class ConceiterProjectileRenderer extends EntityRenderer<ConceiterProjectileEntity> {

    private final ItemRenderer itemRenderer;
    private final ItemStack renderStack;
    private final RandomSource reusableRandom = RandomSource.create();

    // 3.25倍スケール時に「切っ先」がエンティティ原点（当たり判定）と一致する後方オフセット量
    private static final double TIP_BACKWARD_OFFSET = -1.35D;

    // 動的生成する十字閃光テクスチャ（初回のみ生成・以降はGPUキャッシュを再利用）
    private static ResourceLocation crossFlareTextureLoc = null;

    public ConceiterProjectileRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.itemRenderer = context.getItemRenderer();
        this.renderStack = new ItemStack(ModItems.CONCEITER.get());
    }

    /**
     * 外周の蒼白〜深紫ハローと中心の漆黒コアを1枚に焼き込んだ十字閃光テクスチャを生成・取得する
     */
    private static ResourceLocation getOrCreateCrossFlareTexture() {
        if (crossFlareTextureLoc != null) {
            return crossFlareTextureLoc;
        }

        final int size = 64;
        final float half = (size - 1) * 0.5F;
        NativeImage image = new NativeImage(size, size, false);

        for (int y = 0; y < size; y++) {
            float ny = (y - half) / half; // -1.0 ~ 1.0
            float ay = Math.abs(ny);
            for (int x = 0; x < size; x++) {
                float nx = (x - half) / half; // -1.0 ~ 1.0
                float ax = Math.abs(nx);

                // 横ブレードと縦ブレードの鋭い十字プロファイル
                float hBlade = Math.max(0.0F, 1.0F - ax) * Math.max(0.0F, 1.0F - ay / (0.14F * (1.0F - ax) + 0.015F));
                float vBlade = Math.max(0.0F, 1.0F - ay) * Math.max(0.0F, 1.0F - ax / (0.14F * (1.0F - ay) + 0.015F));
                float intensity = Mth.clamp(Math.max(hBlade, vBlade), 0.0F, 1.0F);

                if (intensity <= 0.01F) {
                    image.setPixelRGBA(x, y, 0x00000000);
                    continue;
                }

                // 中心(intensity高)は漆黒、外縁(intensity低)は鋭く輝く蒼白〜深紫
                // 中心(intensity高)は漆黒、外縁(intensity低)は鋭く輝く蒼白〜深紫
                float t = Mth.clamp((intensity - 0.35F) / (0.72F - 0.35F), 0.0F, 1.0F);
                float coreMask = t * t * (3.0F - 2.0F * t);
                float r = Mth.lerp(coreMask, 0.78F, 0.01F);
                float g = Mth.lerp(coreMask, 0.55F, 0.005F);
                float b = Mth.lerp(coreMask, 1.00F, 0.03F);
                float a = Mth.clamp(intensity * 1.4F, 0.0F, 1.0F);

                // NativeImage は ABGR 順の32bit整数
                int ir = (int) (r * 255.0F) & 0xFF;
                int ig = (int) (g * 255.0F) & 0xFF;
                int ib = (int) (b * 255.0F) & 0xFF;
                int ia = (int) (a * 255.0F) & 0xFF;
                int abgr = (ia << 24) | (ib << 16) | (ig << 8) | ir;

                image.setPixelRGBA(x, y, abgr);
            }
        }

        DynamicTexture dynamicTexture = new DynamicTexture(image);
        ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "dynamic/conceiter_cross_flare");
        Minecraft.getInstance().getTextureManager().register(loc, dynamicTexture);
        crossFlareTextureLoc = loc;
        return loc;
    }

    @Override
    public void render(ConceiterProjectileEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        Vec3 currentWorldPos = new Vec3(
                Mth.lerp(partialTick, entity.xo, entity.getX()),
                Mth.lerp(partialTick, entity.yo, entity.getY()),
                Mth.lerp(partialTick, entity.zo, entity.getZ())
        );
        Vec3 camPos = this.entityRenderDispatcher.camera.getPosition();

        // 1. 軽量化されたカメラ正対リボン型電撃トレイル
        renderLightningTrail(entity, currentWorldPos, camPos, poseStack, buffer);

        // 2. 愚劣の杭本体
        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(Mth.lerp(partialTick, entity.yRotO, entity.getYRot()) - 90.0F));
        poseStack.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(partialTick, entity.xRotO, entity.getXRot())));

        poseStack.translate(TIP_BACKWARD_OFFSET, 0.0D, 0.0D);
        poseStack.mulPose(Axis.ZP.rotationDegrees(-45.0F));
        poseStack.scale(3.25F, 3.25F, 3.25F);

        this.itemRenderer.renderStatic(
                this.renderStack,
                ItemDisplayContext.NONE,
                packedLight,
                OverlayTexture.NO_OVERLAY,
                poseStack,
                buffer,
                entity.level(),
                entity.getId()
        );
        poseStack.popPose();

        // 3. 飛翔中のみ、プレイヤー位置を正面に向き続ける1枚クアッドの十字漆黒閃光を描画
        if (!entity.isStuckInGround()) {
            renderPitchBlackCrossFlare(entity, partialTick, currentWorldPos, camPos, poseStack, buffer);
        }

        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    /**
     * プレイヤー位置へ法線を向け続ける1枚のビルボードクアッドで十字閃光を描画（超軽量・深度テスト有効）
     */
    private void renderPitchBlackCrossFlare(ConceiterProjectileEntity entity, float partialTick,
                                            Vec3 currentWorldPos, Vec3 camPos,
                                            PoseStack poseStack, MultiBufferSource buffer) {
        Vec3 toPlayerVec = camPos.subtract(currentWorldPos);
        float distance = (float) toPlayerVec.length();
        if (distance < 1.0E-4F) {
            return;
        }

        Vector3f toPlayerDir = new Vector3f(
                (float) toPlayerVec.x,
                (float) toPlayerVec.y,
                (float) toPlayerVec.z
        ).normalize();

        Vector3f worldUp = Math.abs(toPlayerDir.y) > 0.999F
                ? new Vector3f(0.0F, 0.0F, 1.0F)
                : new Vector3f(0.0F, 1.0F, 0.0F);
        Vector3f planeRight = new Vector3f(worldUp).cross(toPlayerDir).normalize();
        Vector3f planeUp = new Vector3f(toPlayerDir).cross(planeRight).normalize();

        float pulse = 0.93F + 0.07F * Mth.sin((entity.tickCount + partialTick) * 1.4F);
        // 遠いほど大きく広がるが、オーバードローを抑えるため上限を 7.5F に最適化
        float radius = Mth.clamp(0.55F + distance * 0.14F, 0.55F, 7.5F) * pulse;

        ResourceLocation tex = getOrCreateCrossFlareTexture();
        VertexConsumer consumer = buffer.getBuffer(RenderType.entityTranslucentEmissive(tex));

        poseStack.pushPose();
        PoseStack.Pose lastPose = poseStack.last();
        Matrix4f matrix = lastPose.pose();

        float rx = planeRight.x * radius;
        float ry = planeRight.y * radius;
        float rz = planeRight.z * radius;

        float ux = planeUp.x * radius;
        float uy = planeUp.y * radius;
        float uz = planeUp.z * radius;

        // たった1枚のクアッド（4頂点）で3層グラデーション十字閃光を描画
        emitFlareVertex(consumer, matrix, lastPose, -rx - ux, -ry - uy, -rz - uz, 0.0F, 1.0F);
        emitFlareVertex(consumer, matrix, lastPose, -rx + ux, -ry + uy, -rz + uz, 0.0F, 0.0F);
        emitFlareVertex(consumer, matrix, lastPose,  rx + ux,  ry + uy,  rz + uz, 1.0F, 0.0F);
        emitFlareVertex(consumer, matrix, lastPose,  rx - ux,  ry - uy,  rz - uz, 1.0F, 1.0F);

        poseStack.popPose();
    }

    private static void emitFlareVertex(VertexConsumer consumer, Matrix4f matrix, PoseStack.Pose pose,
                                        float x, float y, float z, float u, float v) {
        consumer.addVertex(matrix, x, y, z)
                .setColor(255, 255, 255, 255)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0.0F, 1.0F, 0.0F);
    }

    /**
     * カメラ向きの1枚リボン帯として電撃トレイルを描画（クアッド数を従来の1/3に削減）
     */
    private void renderLightningTrail(ConceiterProjectileEntity entity, Vec3 currentWorldPos, Vec3 camPos,
                                      PoseStack poseStack, MultiBufferSource buffer) {
        Collection<Vec3> history = entity.getTrailPositions();
        if (history.isEmpty()) {
            return;
        }

        List<Vec3> rawPoints = new ArrayList<>(history.size() + 1);
        for (Vec3 worldPos : history) {
            rawPoints.add(worldPos.subtract(currentWorldPos));
        }
        rawPoints.add(Vec3.ZERO);

        if (rawPoints.size() < 2) {
            return;
        }

        this.reusableRandom.setSeed(entity.getId() * 31L + (entity.tickCount / 2L));
        List<Vec3> jaggedPoints = new ArrayList<>(rawPoints.size());
        jaggedPoints.add(rawPoints.getFirst());

        for (int i = 1; i < rawPoints.size() - 1; i++) {
            double t = (double) i / (rawPoints.size() - 1);
            double jitter = 0.22 * Math.sin(t * Math.PI);
            jaggedPoints.add(rawPoints.get(i).add(
                    (this.reusableRandom.nextDouble() - 0.5) * 2.0 * jitter,
                    (this.reusableRandom.nextDouble() - 0.5) * 2.0 * jitter,
                    (this.reusableRandom.nextDouble() - 0.5) * 2.0 * jitter
            ));
        }
        jaggedPoints.add(Vec3.ZERO);

        Vec3 toCam = camPos.subtract(currentWorldPos).normalize();
        poseStack.pushPose();
        Matrix4f matrix = poseStack.last().pose();
        VertexConsumer consumer = buffer.getBuffer(RenderType.debugQuads());

        for (int i = 0; i < jaggedPoints.size() - 1; i++) {
            float progress = (float) (i + 1) / (jaggedPoints.size() - 1);
            Vec3 p1 = jaggedPoints.get(i);
            Vec3 p2 = jaggedPoints.get(i + 1);

            Vec3 dir = p2.subtract(p1);
            if (dir.lengthSqr() < 1.0E-6) continue;
            Vec3 side = dir.cross(toCam).normalize();

            // 外周の深紫リボン（1枚）
            drawRibbonQuad(matrix, consumer, p1, p2, side.scale(0.14F * progress), 0.35F, 0.08F, 0.55F, 0.55F * progress);
            // 中心の漆黒コアリボン（1枚）
            drawRibbonQuad(matrix, consumer, p1, p2, side.scale(0.06F * progress), 0.02F, 0.01F, 0.04F, 0.95F * progress);
        }

        poseStack.popPose();
    }

    private static void drawRibbonQuad(Matrix4f matrix, VertexConsumer consumer, Vec3 p1, Vec3 p2, Vec3 w,
                                       float r, float g, float b, float a) {
        consumer.addVertex(matrix, (float) (p1.x - w.x), (float) (p1.y - w.y), (float) (p1.z - w.z)).setColor(r, g, b, a);
        consumer.addVertex(matrix, (float) (p1.x + w.x), (float) (p1.y + w.y), (float) (p1.z + w.z)).setColor(r, g, b, a);
        consumer.addVertex(matrix, (float) (p2.x + w.x), (float) (p2.y + w.y), (float) (p2.z + w.z)).setColor(r, g, b, a);
        consumer.addVertex(matrix, (float) (p2.x - w.x), (float) (p2.y - w.y), (float) (p2.z - w.z)).setColor(r, g, b, a);
    }

    @Override
    public ResourceLocation getTextureLocation(ConceiterProjectileEntity entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}