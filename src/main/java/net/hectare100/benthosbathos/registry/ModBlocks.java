package net.hectare100.benthosbathos.registry;

import net.hectare100.benthosbathos.block.ExtinctMagmaBlock;
import net.hectare100.benthosbathos.block.SeethingObsidianBlock;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks("benthosbathos");

    // 1. 海淵石（Abyssal Stone）
    public static final DeferredBlock<Block> ABYSSAL_STONE = registerBlock(
            "abyssal_stone",
            () -> new Block(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(3.5F, 8.0F)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.DEEPSLATE))
    );

    // 2. 絶えたマグマブロック（Extinct Magma Block）
    public static final DeferredBlock<Block> EXTINCT_MAGMA_BLOCK = registerBlock(
            "extinct_magma_block",
            () -> new ExtinctMagmaBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.NETHER)
                    .strength(1.5F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.STONE))
    );

    // 3. 煮える黒曜石（Seething Obsidian）
    public static final DeferredBlock<Block> SEETHING_OBSIDIAN = registerBlock(
            "seething_obsidian",
            () -> new SeethingObsidianBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(50.0F, 1200.0F)
                    .requiresCorrectToolForDrops()
                    .lightLevel(state -> 10)
                    .randomTicks()
                    .sound(SoundType.STONE))
    );

    // ブロックとBlockItemを同時に登録するヘルパー
    private static <T extends Block> DeferredBlock<T> registerBlock(String name, Supplier<T> block) {
        DeferredBlock<T> toReturn = BLOCKS.register(name, block);
        ModItems.ITEMS.register(name, () -> new BlockItem(toReturn.get(), new Item.Properties()));
        return toReturn;
    }

    public static void register(IEventBus eventBus) {
        BLOCKS.register(eventBus);
    }
}