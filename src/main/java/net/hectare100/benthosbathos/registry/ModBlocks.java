package net.hectare100.benthosbathos.registry;

import net.hectare100.benthosbathos.block.*;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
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

    // 1. 有機堆積物
    public static final DeferredBlock<Block> ORGANIC_SEDIMENT = registerBlock("organic_sediment",
            () -> new Block(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLUE)
                    .strength(0.6f)
                    .sound(SoundType.MOSS)));

    // 2. 静的魔結晶の残渣
    public static final DeferredBlock<Block> STATIC_MAGIC_CRYSTAL_RESIDUE = registerBlock("static_magic_crystal_residue",
            () -> new Block(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_LIGHT_BLUE)
                    .strength(1.0f, 1.5f)
                    .sound(SoundType.AMETHYST)
                    .lightLevel(state -> 2)));

    // 3. 静的魔結晶石
    public static final DeferredBlock<Block> STATIC_MAGIC_CRYSTAL_STONE = registerBlock("static_magic_crystal_stone",
            () -> new Block(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_CYAN)
                    .strength(2.5f, 6.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.DEEPSLATE)));

    // 4. 静的魔結晶（アメジスト状）
    public static final DeferredBlock<Block> STATIC_MAGIC_CRYSTAL = registerBlock("static_magic_crystal",
            () -> new AmethystClusterBlock(7.0f, 3.0f, BlockBehaviour.Properties.of()
                    .mapColor(MapColor.DIAMOND)
                    .forceSolidOn()
                    .noOcclusion()
                    .strength(1.5f)
                    .sound(SoundType.AMETHYST_CLUSTER)
                    .lightLevel(state -> 6)
                    .pushReaction(PushReaction.DESTROY)));

    // 5. 高純度の静的魔結晶（ギミック付き・低確率生成）
    public static final DeferredBlock<Block> HIGH_PURITY_STATIC_MAGIC_CRYSTAL = registerBlock("high_purity_static_magic_crystal",
            () -> new
                    HighPurityStaticMagicCrystalBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.DIAMOND)
                    .strength(4.0f, 12.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.LARGE_AMETHYST_BUD)
                    .lightLevel(state -> 12)));

    // 静的魔性堆積物（雪の層状・水色に輝く有害な堆積物）
    public static final DeferredBlock<Block> STATIC_MAGIC_SEDIMENT = registerBlock("static_magic_sediment",
            () -> new StaticMagicSedimentBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_LIGHT_BLUE)
                    .replaceable()
                    .forceSolidOff()
                    .strength(0.2f)
                    .sound(SoundType.POWDER_SNOW)
                    .lightLevel(state -> Math.min(12, 4 + state.getValue(SnowLayerBlock.LAYERS)))
                    .isViewBlocking((state, level, pos) -> state.getValue(SnowLayerBlock.LAYERS) >= 8)
                    .pushReaction(PushReaction.DESTROY)));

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

    // 動的魔結晶（ブロック）
    public static final DeferredBlock<Block> DYNAMIC_MAGIC_CRYSTAL = registerBlock("dynamic_magic_crystal",
            () -> new Block(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_MAGENTA)
                    .strength(2.5f, 6.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.AMETHYST)
                    .lightLevel(state -> 4)));

    // 燃え殻の残渣（雪状）
    public static final DeferredBlock<Block> EMBER_RESIDUE = registerBlock("ember_residue",
            () -> new EmberResidueBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .replaceable()
                    .forceSolidOff()
                    .strength(0.2f)
                    .sound(SoundType.POWDER_SNOW)
                    .lightLevel(state -> 2)
                    .isViewBlocking((state, level, pos) -> state.getValue(SnowLayerBlock.LAYERS) >= 8)
                    .pushReaction(PushReaction.DESTROY)));

    // 動的魔性炎（バニラ炎テクスチャをピンクに染色して流用）
    public static final DeferredBlock<Block> DYNAMIC_MAGIC_FIRE = registerBlock("dynamic_magic_fire",
            () -> new DynamicMagicFireBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_PINK)
                    .replaceable()
                    .noCollission()
                    .instabreak()
                    .lightLevel(state -> 15)
                    .sound(SoundType.WOOL)
                    .pushReaction(PushReaction.DESTROY)));

    // 高純度な動的魔結晶（ブロック）
    public static final DeferredBlock<Block> HIGH_PURITY_DYNAMIC_MAGIC_CRYSTAL = registerBlock("high_purity_dynamic_magic_crystal",
            () -> new HighPurityDynamicMagicCrystalBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_PINK)
                    .strength(4.0f, 12.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.LARGE_AMETHYST_BUD)
                    .lightLevel(state -> 12)));
}