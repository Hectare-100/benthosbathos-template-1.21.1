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

import java.util.Set;

public class ModItemModelProvider extends ItemModelProvider {

    // 自動生成から完全に除外するアイテムID（手動モデルを用意するもの）
    private static final Set<String> EXCLUDED_ITEMS = Set.of(
            "abyss_seaweed"
    );

    public ModItemModelProvider(PackOutput output, ExistingFileHelper existingFileHelper) {
        super(output, "benthosbathos", existingFileHelper);
    }

    @Override
    protected void registerModels() {
        for (Holder<Item> itemHolder : ModItems.ITEMS.getEntries()) {
            Item item = itemHolder.value();

            if (item instanceof BlockItem) {
                continue;
            }

            ResourceLocation itemId = itemHolder.unwrapKey().orElseThrow().location();

            // 除外リストに含まれるアイテムは問答無用でスキップ
            if (EXCLUDED_ITEMS.contains(itemId.getPath())) {
                continue;
            }

            ResourceLocation manualModelPath = ResourceLocation.fromNamespaceAndPath(
                    itemId.getNamespace(),
                    "models/item/" + itemId.getPath() + ".json"
            );
            if (existingFileHelper.exists(manualModelPath, PackType.CLIENT_RESOURCES)) {
                continue;
            }

            ResourceLocation texturePath = ResourceLocation.fromNamespaceAndPath(
                    itemId.getNamespace(),
                    "textures/item/" + itemId.getPath() + ".png"
            );
            if (!existingFileHelper.exists(texturePath, PackType.CLIENT_RESOURCES)) {
                continue;
            }

            basicItem(item);
        }
    }
}