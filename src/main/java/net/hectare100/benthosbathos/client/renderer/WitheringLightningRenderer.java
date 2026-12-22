package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.hectare100.benthosbathos.entity.innocent_abyss.WitheringLightningEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

public class WitheringLightningRenderer extends EntityRenderer<WitheringLightningEntity> {

    public WitheringLightningRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(WitheringLightningEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        Vec3 start = entity.position();
        Vec3 end = entity.getEndPos();
        Vec3 delta = end.subtract(start);
        double length = delta.length();
        if (length < 0.05) return;

        float lifeProgress = (entity.tickCount + partialTick) / WitheringLightningEntity.MAX_LIFE;
        float alpha = Math.max(0.0F, 1.0F - lifeProgress);

        poseStack.pushPose();
        Matrix4f matrix = poseStack.last().pose();
        VertexConsumer consumer = buffer.getBuffer(RenderType.debugQuads());

        RandomSource rand = RandomSource.create(entity.getSeed());
        int segments = Math.max(6, (int) (length * 1.5));

        List<Vec3> mainPoints = new ArrayList<>();
        mainPoints.add(Vec3.ZERO);

        for (int i = 1; i < segments; i++) {
            double t = (double) i / segments;
            Vec3 base = delta.scale(t);
            double jitter = 0.35 * Math.sin(t * Math.PI);
            Vec3 offset = new Vec3(
                    (rand.nextDouble() - 0.5) * 2.0 * jitter,
                    (rand.nextDouble() - 0.5) * 2.0 * jitter,
                    (rand.nextDouble() - 0.5) * 2.0 * jitter
            );
            mainPoints.add(base.add(offset));
        }
        mainPoints.add(delta);

        // 外殻の深紫オーラ（半透明・太め）
        renderBoltStrip(matrix, consumer, mainPoints, 0.24F * alpha, 0.35F, 0.08F, 0.55F, 0.55F * alpha);
        // 中心の漆黒コア（不透明・鋭い黒雷）
        renderBoltStrip(matrix, consumer, mainPoints, 0.11F * alpha, 0.03F, 0.01F, 0.05F, 0.95F * alpha);

        // 分岐する小雷（2本）
        for (int b = 0; b < 2; b++) {
            int branchIdx = 1 + rand.nextInt(Math.max(1, mainPoints.size() - 2));
            Vec3 branchOrigin = mainPoints.get(branchIdx);
            List<Vec3> branchPoints = new ArrayList<>();
            branchPoints.add(branchOrigin);
            Vec3 branchDir = delta.normalize().add(
                    (rand.nextDouble() - 0.5) * 1.2,
                    (rand.nextDouble() - 0.5) * 1.2,
                    (rand.nextDouble() - 0.5) * 1.2
            ).normalize().scale(length * 0.25);

            for (int s = 1; s <= 3; s++) {
                double bt = s / 3.0;
                branchPoints.add(branchOrigin.add(branchDir.scale(bt)).add(
                        (rand.nextDouble() - 0.5) * 0.3,
                        (rand.nextDouble() - 0.5) * 0.3,
                        (rand.nextDouble() - 0.5) * 0.3
                ));
            }
            renderBoltStrip(matrix, consumer, branchPoints, 0.08F * alpha, 0.10F, 0.02F, 0.18F, 0.85F * alpha);
        }

        poseStack.popPose();
    }

    private void renderBoltStrip(Matrix4f matrix, VertexConsumer consumer, List<Vec3> points,
                                 float halfWidth, float r, float g, float b, float a) {
        for (int i = 0; i < points.size() - 1; i++) {
            Vec3 p1 = points.get(i);
            Vec3 p2 = points.get(i + 1);

            drawQuad(matrix, consumer, p1, p2, new Vec3(halfWidth, 0, 0), r, g, b, a);
            drawQuad(matrix, consumer, p1, p2, new Vec3(0, halfWidth, 0), r, g, b, a);
            drawQuad(matrix, consumer, p1, p2, new Vec3(0, 0, halfWidth), r, g, b, a);
        }
    }

    private void drawQuad(Matrix4f matrix, VertexConsumer consumer, Vec3 p1, Vec3 p2, Vec3 w,
                          float r, float g, float b, float a) {
        consumer.addVertex(matrix, (float) (p1.x - w.x), (float) (p1.y - w.y), (float) (p1.z - w.z)).setColor(r, g, b, a);
        consumer.addVertex(matrix, (float) (p1.x + w.x), (float) (p1.y + w.y), (float) (p1.z + w.z)).setColor(r, g, b, a);
        consumer.addVertex(matrix, (float) (p2.x + w.x), (float) (p2.y + w.y), (float) (p2.z + w.z)).setColor(r, g, b, a);
        consumer.addVertex(matrix, (float) (p2.x - w.x), (float) (p2.y - w.y), (float) (p2.z - w.z)).setColor(r, g, b, a);
    }

    @Override
    public ResourceLocation getTextureLocation(WitheringLightningEntity entity) {
        return ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    }
}