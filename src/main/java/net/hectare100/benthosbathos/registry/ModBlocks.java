package net.hectare100.benthosbathos.registry;

import net.hectare100.benthosbathos.block.ExtinctMagmaBlock;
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

    // 3. 煮える黒曜石（Seething Obsidian）- 静的発光ブロック
    public static final DeferredBlock<Block> SEETHING_OBSIDIAN = registerBlock(
            "seething_obsidian",
            () -> new Block(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(50.0F, 1200.0F)
                    .requiresCorrectToolForDrops()
                    .lightLevel(state -> 10)
                    .sound(SoundType.STONE))
    );

    // 4. アビスランプ（Abyss Lamp）
    public static final DeferredBlock<Block> ABYSS_LAMP = registerBlock(
            "abyss_lamp",
            () -> new Block(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_LIGHT_GREEN)
                    .strength(1.2F, 3.0F)
                    .lightLevel(state -> 13)
                    .sound(SoundType.SHROOMLIGHT))
    );

    // 5. アビスシーウィード（Abyss Seaweed）
    public static final DeferredBlock<Block> ABYSS_SEAWEED = registerBlock(
            "abyss_seaweed",
            () -> new net.hectare100.benthosbathos.block.AbyssSeaweedBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_CYAN)
                    .noCollission()
                    .strength(0.3F)
                    .lightLevel(state -> 6)
                    .sound(SoundType.SCULK_VEIN))
    );

    // 6. ベントス結晶鉱石（Benthos Crystal Ore）- テトラポッズの正四面体コア用鉱石
    public static final DeferredBlock<Block> BENTHOS_CRYSTAL_ORE = registerBlock(
            "benthos_crystal_ore",
            () -> new net.minecraft.world.level.block.DropExperienceBlock(
                    net.minecraft.util.valueproviders.UniformInt.of(3, 7),
                    BlockBehaviour.Properties.of()
                            .mapColor(MapColor.DEEPSLATE)
                            .strength(4.5F, 6.0F)
                            .requiresCorrectToolForDrops()
                            .lightLevel(state -> 10)
                            .sound(SoundType.DEEPSLATE)
            )
    );

    // ブロックとBlockItemを同時に登録するヘルパー
    private static <T extends Block> DeferredBlock<T> registerBlock(String name, Supplier<T> block) {
        DeferredBlock<T> toReturn = BLOCKS.register(name, block);
        ModItems.ITEMS.register(name, () -> new BlockItem(toReturn.get(), new Item.Properties()));
        return toReturn;
    }

    // 仮の透明結界ブロック（ボス戦中のシンクホール落下防止用）
    public static final DeferredBlock<Block> ABYSSAL_BARRIER = BLOCKS.register(
            "abyssal_barrier",
            () -> new net.hectare100.benthosbathos.block.AbyssalBarrierBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.NONE)
                    .strength(-1.0F, 3600000.0F)
                    .noLootTable()
                    .noOcclusion()
                    .isValidSpawn((state, level, pos, entityType) -> false))
    );

    public static void register(IEventBus eventBus) {
        BLOCKS.register(eventBus);
    }

    // ひび割れた海淵石（ゲート周囲の地面亀裂用）
    public static final DeferredBlock<Block> CRACKED_ABYSSAL_STONE = registerBlock(
            "cracked_abyssal_stone",
            () -> new Block(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .lightLevel(state -> 4)
                    .sound(SoundType.DEEPSLATE))
    );


    // 星卸しのポータル面（水平の空間裂隙）
    public static final DeferredBlock<Block> STARFALL_PORTAL = BLOCKS.register(
            "starfall_portal",
            net.hectare100.benthosbathos.block.StarfallPortalBlock::new
    );
}