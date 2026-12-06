package net.hectare100.benthosbathos.registry;

import net.hectare100.benthosbathos.worldgen.WaterPocketCleanupFeature;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModFluids {
    public static final DeferredRegister<Fluid> FLUIDS =
            DeferredRegister.create(Registries.FLUID, "benthosbathos");

    public static final DeferredHolder<Fluid, FlowingFluid> SOURCE_BLACK_WATER = FLUIDS.register(
            "black_water", () -> new BaseFlowingFluid.Source(ModFluids.BLACK_WATER_PROPERTIES));

    public static final DeferredHolder<Fluid, FlowingFluid> FLOWING_BLACK_WATER = FLUIDS.register(
            "flowing_black_water", () -> new BaseFlowingFluid.Flowing(ModFluids.BLACK_WATER_PROPERTIES));

    public static final DeferredBlock<LiquidBlock> BLACK_WATER_BLOCK = ModBlocks.BLOCKS.register(
            "black_water_block",
            () -> new LiquidBlock(SOURCE_BLACK_WATER.get(), BlockBehaviour.Properties.ofFullCopy(Blocks.WATER).noLootTable()));

    public static final DeferredItem<Item> BLACK_WATER_BUCKET = ModItems.ITEMS.register(
            "black_water_bucket",
            () -> new BucketItem(SOURCE_BLACK_WATER.get(), new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));


    public static final BaseFlowingFluid.Properties BLACK_WATER_PROPERTIES = new BaseFlowingFluid.Properties(
            ModFluidTypes.BLACK_WATER_FLUID_TYPE,
            SOURCE_BLACK_WATER,
            FLOWING_BLACK_WATER)
            .slopeFindDistance(4)
            .levelDecreasePerBlock(1)
            .block(BLACK_WATER_BLOCK)
            .bucket(BLACK_WATER_BUCKET);



    public static void register(IEventBus eventBus) {
        FLUIDS.register(eventBus);
    }
}