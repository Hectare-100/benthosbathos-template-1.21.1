package net.hectare100.benthosbathos.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.util.List;

public class AbyssaliteIngotRenderer extends BlockEntityWithoutLevelRenderer {

    public static final ModelResourceLocation BASE_MODEL_LOC = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "item/abyssalite_ingot_base")
    );

    public AbyssaliteIngotRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext displayContext, PoseStack poseStack,
                             MultiBufferSource buffer, int packedLight, int packedOverlay) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel baseModel = mc.getModelManager().getModel(BASE_MODEL_LOC);

        // 1. 通常のインゴット本体を描画し、深度バッファを即座に確定させる
        RenderType baseRenderType = ItemBlockRenderTypes.getRenderType(stack, true);
        VertexConsumer baseConsumer = ItemRenderer.getFoilBufferDirect(buffer, baseRenderType, true, false);
        mc.getItemRenderer().renderModelLists(baseModel, stack, packedLight, packedOverlay, poseStack, baseConsumer);

        if (buffer instanceof MultiBufferSource.BufferSource bufferSource) {
            bufferSource.endBatch(baseRenderType);
        }

        // 2. 定周期で明るいピンク寄りに脈動するオーラカラーを計算
        float pinkPulse = calculatePinkPulse();

        // 通常時：シアン（R=0.35, G=1.80, B=2.00）
        // ピーク時：明るいピンク発光（R=2.70, G=0.65, B=1.65）
        float r = Mth.lerp(pinkPulse, 0.35F, 2.70F);
        float g = Mth.lerp(pinkPulse, 1.80F, 0.65F);
        float b = Mth.lerp(pinkPulse, 2.00F, 1.65F);

        RenderSystem.setShaderColor(r, g, b, 1.0F);

        VertexConsumer glintConsumer = buffer.getBuffer(CustomGlintRenderTypes.CUSTOM_GLINT);
        renderGlintQuads(poseStack, glintConsumer, baseModel);

        if (buffer instanceof MultiBufferSource.BufferSource bufferSource) {
            bufferSource.endBatch(CustomGlintRenderTypes.CUSTOM_GLINT);
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static float calculatePinkPulse() {
        long cycleMs = 4000L; // 4秒周期
        float phase = (Util.getMillis() % cycleMs) / (float) cycleMs;

        if (phase > 0.70F && phase < 0.95F) {
            float t = (phase - 0.70F) / 0.25F;
            return Mth.sin(t * Mth.PI);
        }
        return 0.0F;
    }

    private static void renderGlintQuads(PoseStack poseStack, VertexConsumer consumer, BakedModel model) {
        PoseStack.Pose pose = poseStack.last();
        RandomSource random = RandomSource.create();

        for (Direction direction : Direction.values()) {
            random.setSeed(42L);
            putPositionTexQuads(pose, consumer, model.getQuads(null, direction, random));
        }
        random.setSeed(42L);
        putPositionTexQuads(pose, consumer, model.getQuads(null, null, random));
    }

    private static void putPositionTexQuads(PoseStack.Pose pose, VertexConsumer consumer, List<BakedQuad> quads) {
        for (BakedQuad quad : quads) {
            int[] vertices = quad.getVertices();
            int vertexCount = vertices.length / 8;
            for (int i = 0; i < vertexCount; i++) {
                int offset = i * 8;
                float x = Float.intBitsToFloat(vertices[offset]);
                float y = Float.intBitsToFloat(vertices[offset + 1]);
                float z = Float.intBitsToFloat(vertices[offset + 2]);
                float u = Float.intBitsToFloat(vertices[offset + 4]);
                float v = Float.intBitsToFloat(vertices[offset + 5]);
                consumer.addVertex(pose, x, y, z).setUv(u, v);
            }
        }
    }
}