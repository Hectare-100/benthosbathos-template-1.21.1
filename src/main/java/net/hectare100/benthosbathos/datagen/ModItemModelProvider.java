package net.hectare100.benthosbathos.datagen;

import net.hectare100.benthosbathos.registry.ModItems;
import net.minecraft.core.Holder;
import net.minecraft.data.PackOutput;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.client.model.generators.ItemModelProvider;
import net.neoforged.neoforge.common.data.ExistingFileHelper;

public class ModItemModelProvider extends ItemModelProvider {

    public ModItemModelProvider(PackOutput output, ExistingFileHelper existingFileHelper) {
        super(output, "benthosbathos", existingFileHelper);
    }

    @Override
    protected void registerModels() {
        for (Holder<Item> itemHolder : ModItems.ITEMS.getEntries()) {
            Item item = itemHolder.value();

            // BlockItem は ModBlockStateProvider 側でモデル生成するためスキップ
            if (item instanceof BlockItem) {
                continue;
            }

            ResourceLocation itemId = itemHolder.unwrapKey().orElseThrow().location();


            // 1. 手動のモデルJSON（models/item/xxx.json）が既に存在する場合はスキップ
            ResourceLocation manualModelPath = ResourceLocation.fromNamespaceAndPath(
                    itemId.getNamespace(),
                    "models/item/" + itemId.getPath() + ".json"
            );
            if (existingFileHelper.exists(manualModelPath, PackType.CLIENT_RESOURCES)) {
                continue;
            }

            // 2. テクスチャ画像（textures/item/xxx.png）がまだ存在しない場合もエラーにせずスキップ
            ResourceLocation texturePath = ResourceLocation.fromNamespaceAndPath(
                    itemId.getNamespace(),
                    "textures/item/" + itemId.getPath() + ".png"
            );
            if (!existingFileHelper.exists(texturePath, PackType.CLIENT_RESOURCES)) {
                System.out.println("[BenthosBathos Datagen] アイテムテクスチャ未配置のためスキップしました: " + itemId);
                continue;
            }

            // 手動モデルがなく、画像が配置されているアイテムだけデフォルトモデルを自動生成
            basicItem(item);
        }
    }
}