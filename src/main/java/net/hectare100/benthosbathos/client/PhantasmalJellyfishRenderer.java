package net.hectare100.benthosbathos.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.hectare100.benthosbathos.entity.PhantasmalJellyfishEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.util.Color;

public class PhantasmalJellyfishRenderer extends GeoEntityRenderer<PhantasmalJellyfishEntity> {

    public PhantasmalJellyfishRenderer(EntityRendererProvider.Context context) {
        super(context, new PhantasmalJellyfishModel());
        // 海月の描画サイズを3倍に設定
        this.scaleWidth = 3.0f;
        this.scaleHeight = 3.0f;
        this.shadowRadius = 0.9f;
    }

    // 水面や背後のエンティティを消さず、テクスチャ自体を自然な半透明として描画する
    @Override
    public RenderType getRenderType(PhantasmalJellyfishEntity animatable, ResourceLocation texture, @Nullable MultiBufferSource bufferSource, float partialTick) {
        return RenderType.entityTranslucent(texture);
    }

    // テクスチャ全体の半透明度合い（0xD8 = 約85%不透明 / 好みで 0x80〜0xFF に変更可能）
    @Override
    public Color getRenderColor(PhantasmalJellyfishEntity animatable, float partialTick, int packedLight) {
        return Color.ofARGB(216, 255, 255, 255);
    }

    // ターゲット方向を凝視する際の上下傾きを自然な範囲（±25度）で反映
    @Override
    protected void applyRotations(PhantasmalJellyfishEntity entity, PoseStack poseStack, float ageInTicks, float rotationYaw, float partialTick, float nativeScale) {
        super.applyRotations(entity, poseStack, ageInTicks, rotationYaw, partialTick, nativeScale);
        float pitch = Mth.clamp(Mth.lerp(partialTick, entity.xRotO, entity.getXRot()), -25.0f, 25.0f);
        poseStack.mulPose(Axis.XP.rotationDegrees(pitch * 0.65f));
    }

    // ビーム照射中は海月本体が視界外に出てもビームが途中で消えないようにする
    @Override
    public boolean shouldRender(PhantasmalJellyfishEntity entity, net.minecraft.client.renderer.culling.Frustum frustum, double camX, double camY, double camZ) {
        if (entity.isFiring()) {
            return true;
        }
        return super.shouldRender(entity, frustum, camX, camY, camZ);
    }

    @Override
    public void render(PhantasmalJellyfishEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        // フルブライト指定で海月自体の幻想的な明るさを保ちつつ、半透明テクスチャを描画
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, LightTexture.FULL_BRIGHT);

        if (entity.isFiring()) {
            renderWhiteBeam(entity, partialTick, poseStack, bufferSource);
        }
    }

    private void renderWhiteBeam(PhantasmalJellyfishEntity entity, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource) {
        double entityX = Mth.lerp(partialTick, entity.xo, entity.getX());
        double entityY = Mth.lerp(partialTick, entity.yo, entity.getY());
        double entityZ = Mth.lerp(partialTick, entity.zo, entity.getZ());

        Vec3 originWorld = entity.getInterpolatedBeamStartPos(partialTick);
        Vec3 endWorld = entity.getInterpolatedBeamEndPos(partialTick);

        // PoseStack の原点（エンティティ足元）からの相対座標に変換
        Vec3 start = originWorld.subtract(entityX, entityY, entityZ);
        Vec3 end = endWorld.subtract(entityX, entityY, entityZ);

        Vec3 dir = end.subtract(start);
        if (dir.lengthSqr() < 1.0E-5) {
            return;
        }
        Vec3 dirNorm = dir.normalize();

        // ビーム軸に直交する基準ベクトルを作成し、多方向リボンで立体的な極太透過光柱を作る
        Vec3 ref = Math.abs(dirNorm.y) < 0.99 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 perp1 = dirNorm.cross(ref).normalize();
        Vec3 perp2 = dirNorm.cross(perp1).normalize();
        Vec3 diag1 = perp1.add(perp2).normalize();
        Vec3 diag2 = perp1.subtract(perp2).normalize();

        poseStack.pushPose();
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.lightning());

        // ビーム径 約7倍 ＋ アルファ値を抑えた透き通る極太白ビーム表現
        // 1. 最外周の極薄ハロー（半径 1.33m）
        float haloRadius = 1.33f;
        drawBeamPlane(consumer, pose, start, end, perp1.scale(haloRadius), 195, 235, 255, 12);
        drawBeamPlane(consumer, pose, start, end, perp2.scale(haloRadius), 195, 235, 255, 12);

        // 2. 外側の透過オーラ（元の 0.13m の7倍 = 半径 0.91m）
        float outerRadius = 0.91f;
        drawBeamPlane(consumer, pose, start, end, perp1.scale(outerRadius), 215, 245, 255, 22);
        drawBeamPlane(consumer, pose, start, end, perp2.scale(outerRadius), 215, 245, 255, 22);
        drawBeamPlane(consumer, pose, start, end, diag1.scale(outerRadius), 215, 245, 255, 18);
        drawBeamPlane(consumer, pose, start, end, diag2.scale(outerRadius), 215, 245, 255, 18);

        // 3. 中心の純白透過コア（元の 0.055m の7倍 = 半径 0.385m）
        float coreRadius = 0.385f;
        drawBeamPlane(consumer, pose, start, end, perp1.scale(coreRadius), 255, 255, 255, 62);
        drawBeamPlane(consumer, pose, start, end, perp2.scale(coreRadius), 255, 255, 255, 62);
        drawBeamPlane(consumer, pose, start, end, diag1.scale(coreRadius), 255, 255, 255, 52);
        drawBeamPlane(consumer, pose, start, end, diag2.scale(coreRadius), 255, 255, 255, 52);

        poseStack.popPose();
    }

    private static void drawBeamPlane(VertexConsumer consumer, PoseStack.Pose pose, Vec3 start, Vec3 end, Vec3 offset, int r, int g, int b, int a) {
        Vec3 s1 = start.subtract(offset);
        Vec3 s2 = start.add(offset);
        Vec3 e1 = end.subtract(offset);
        Vec3 e2 = end.add(offset);

        consumer.addVertex(pose, (float) s1.x, (float) s1.y, (float) s1.z).setColor(r, g, b, a);
        consumer.addVertex(pose, (float) s2.x, (float) s2.y, (float) s2.z).setColor(r, g, b, a);
        consumer.addVertex(pose, (float) e2.x, (float) e2.y, (float) e2.z).setColor(r, g, b, a);
        consumer.addVertex(pose, (float) e1.x, (float) e1.y, (float) e1.z).setColor(r, g, b, a);
    }
}