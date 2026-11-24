package net.hectare100.benthosbathos.datagen;

import net.hectare100.benthosbathos.registry.ModBlocks;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.data.PackOutput;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.client.model.generators.BlockModelBuilder;
import net.neoforged.neoforge.client.model.generators.BlockStateProvider;
import net.neoforged.neoforge.common.data.ExistingFileHelper;

public class ModBlockStateProvider extends BlockStateProvider {

    private final ExistingFileHelper existingFileHelper;

    public ModBlockStateProvider(PackOutput output, ExistingFileHelper existingFileHelper) {
        super(output, "benthosbathos", existingFileHelper);
        this.existingFileHelper = existingFileHelper;
    }

    @Override
    protected void registerStatesAndModels() {
        for (Holder<Block> blockHolder : ModBlocks.BLOCKS.getEntries()) {
            Block block = blockHolder.value();
            ResourceLocation blockId = blockHolder.unwrapKey().orElseThrow().location();


            if (block instanceof net.minecraft.world.level.block.LiquidBlock) {
                continue;
            }


            // 1. 手動のブロックステートJSON（blockstates/xxx.json）が存在する場合はスキップ
            ResourceLocation manualStatePath = ResourceLocation.fromNamespaceAndPath(
                    blockId.getNamespace(),
                    "blockstates/" + blockId.getPath() + ".json"
            );
            if (existingFileHelper.exists(manualStatePath, PackType.CLIENT_RESOURCES)) {
                continue;
            }

            // 2. テクスチャ画像（textures/block/xxx.png）が存在しない場合もスキップ
            ResourceLocation texturePath = ResourceLocation.fromNamespaceAndPath(
                    blockId.getNamespace(),
                    "textures/block/" + blockId.getPath() + ".png"
            );
            if (!existingFileHelper.exists(texturePath, PackType.CLIENT_RESOURCES)) {
                System.out.println("[BenthosBathos Datagen] ブロックテクスチャ未配置のためスキップしました: " + blockId);
                continue;
            }

            // 3. 煮える黒曜石だけは発光レイヤー付きの2層モデルを生成（アイテムは専用テクスチャの立体キューブ）
            if (block == ModBlocks.SEETHING_OBSIDIAN.get()) {
                ResourceLocation glowTexturePath = ResourceLocation.fromNamespaceAndPath(
                        blockId.getNamespace(),
                        "textures/block/seething_obsidian_glow.png"
                );
                if (existingFileHelper.exists(glowTexturePath, PackType.CLIENT_RESOURCES)) {
                    BlockModelBuilder glowingModel = models().withExistingParent("seething_obsidian", mcLoc("block/block"))
                            .texture("particle", modLoc("block/seething_obsidian"))
                            .texture("base", modLoc("block/seething_obsidian"))
                            .texture("glow", modLoc("block/seething_obsidian_glow"))
                            .renderType("translucent");

                    // 要素1: 通常の陰影を持つベース層
                    glowingModel.element()
                            .from(0, 0, 0).to(16, 16, 16)
                            .allFaces((dir, face) -> face.texture("#base").cullface(dir))
                            .end();

                    // 要素2: 暗闇でも最大輝度で光る発光レイヤー
                    glowingModel.element()
                            .from(0, 0, 0).to(16, 16, 16)
                            .shade(false)
                            .allFaces((dir, face) -> face.texture("#glow").cullface(dir).emissivity(15, 15))
                            .end();

                    // ブロック本体は2層発光モデルを適用
                    simpleBlock(block, glowingModel);

                    // アイテム表示用は textures/item/seething_obsidian.png を6面に貼った立体ブロックモデルを生成
                    ResourceLocation itemTexPath = ResourceLocation.fromNamespaceAndPath(
                            blockId.getNamespace(),
                            "textures/item/seething_obsidian.png"
                    );
                    if (existingFileHelper.exists(itemTexPath, PackType.CLIENT_RESOURCES)) {
                        itemModels().cubeAll("seething_obsidian", modLoc("item/seething_obsidian"));
                    }
                    continue;
                }
            }

            // 通常の6面同一テクスチャ（cube_all）モデルを一括生成
            simpleBlockWithItem(block, cubeAll(block));
        }
    }
}