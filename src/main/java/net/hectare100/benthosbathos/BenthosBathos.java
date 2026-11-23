package net.hectare100.benthosbathos;

import com.mojang.logging.LogUtils;
import io.redspace.ironsspellbooks.api.registry.SchoolRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import net.hectare100.benthosbathos.registry.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

@Mod(BenthosBathos.MODID)
public class BenthosBathos {
    public static final String MODID = "benthosbathos";
    public static final Logger LOGGER = LogUtils.getLogger();

    // クリエイティブタブのレジスタ
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);

    // ベントスバトス専用クリエイティブタブ（SPAWN_EGGSの後ろ＝2ページ目に配置）
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> BENTHOS_TAB =
            CREATIVE_MODE_TABS.register("benthos_tab", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.benthosbathos"))
                    .withTabsAfter(CreativeModeTabs.SPAWN_EGGS)
                    .icon(() -> ModItems.ABYSS_FISH.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        // 通常アイテム（BlockItem以外）を先頭に表示
                        ModItems.ITEMS.getEntries().forEach(item -> {
                            if (!(item.get() instanceof BlockItem)) {
                                output.accept(item.get());
                            }
                        });
                        ModBlocks.BLOCKS.getEntries().forEach(block -> {
                            if (!(block.get() instanceof net.minecraft.world.level.block.LiquidBlock)) {
                                output.accept(block.get());
                            }
                        });
                        // ModBlocks に登録された全ブロックを後ろに並べて表示
                        ModBlocks.BLOCKS.getEntries().forEach(block -> output.accept(block.get()));
                    })
                    .displayItems((parameters, output) -> {
                        // 1. 通常アイテム（BlockItem以外）を先頭に表示
                        ModItems.ITEMS.getEntries().forEach(item -> {
                            if (!(item.get() instanceof BlockItem)) {
                                output.accept(item.get());
                            }
                        });
                        // 2. BlockItem を持つブロックだけを表示（BLACK_WATER_BLOCK 等の液体ブロックを除外）
                        ModBlocks.BLOCKS.getEntries().forEach(block -> {
                            if (block.get().asItem() != net.minecraft.world.item.Items.AIR) {
                                output.accept(block.get());
                            }
                        });
                    })
                    .build()
            );

    public BenthosBathos(IEventBus modEventBus, ModContainer modContainer) {
        // 各レジスタの登録
        ModItems.register(modEventBus);
        ModBlocks.register(modEventBus);
        ModEntities.register(modEventBus);
        ModAttributes.register(modEventBus);
        ModEffects.register(modEventBus);
        ModSchools.register(modEventBus);
        ModSpells.register(modEventBus);
        ModFluidTypes.register(modEventBus);
        ModFluids.register(modEventBus);
        CREATIVE_MODE_TABS.register(modEventBus);

        modEventBus.addListener(this::commonSetup);

        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            AbstractSpell spell = ModSpells.ABYSSAL_PRESSURE.get();
            LOGGER.info("Benthos Bathos setup check -> School registered: {}, Spell school: {}, AllowCrafting: {}",
                    SchoolRegistry.REGISTRY.containsKey(ModSchools.BENTHOS_BATHOS.getId()),
                    spell.getSchoolType().getId(),
                    spell.allowCrafting());
        });
    }
}