package net.hectare100.benthosbathos;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import io.redspace.ironsspellbooks.api.registry.SchoolRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import net.hectare100.benthosbathos.registry.*;
import net.hectare100.benthosbathos.worldgen.BlackSeaBiomeSource;
import net.hectare100.benthosbathos.worldgen.BlackSeaRegion;
import net.hectare100.benthosbathos.worldgen.BlackSeaSurfaceRules;
import net.hectare100.benthosbathos.worldgen.ModFeatures;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.LiquidBlock;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;
import terrablender.api.Regions;
import terrablender.api.SurfaceRuleManager;

@Mod(BenthosBathos.MODID)
public class BenthosBathos {
    public static final String MODID = "benthosbathos";
    public static final Logger LOGGER = LogUtils.getLogger();

    // BiomeSource Codec レジスタ（level.dat の WorldGenSettings 保存に必須）
    public static final DeferredRegister<MapCodec<? extends BiomeSource>> BIOME_SOURCES =
            DeferredRegister.create(Registries.BIOME_SOURCE, MODID);

    public static final DeferredHolder<MapCodec<? extends BiomeSource>, MapCodec<BlackSeaBiomeSource>> BLACK_SEA_BIOME_SOURCE =
            BIOME_SOURCES.register("black_sea", () -> BlackSeaBiomeSource.CODEC);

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
                        // 1. 通常アイテム（BlockItem以外）を先頭に表示
                        ModItems.ITEMS.getEntries().forEach(item -> {
                            if (!(item.get() instanceof BlockItem)) {
                                output.accept(item.get());
                            }
                        });
                        // 2. BlockItem を持つブロックだけを表示（LiquidBlock 等の空アイコンを除外）
                        ModBlocks.BLOCKS.getEntries().forEach(block -> {
                            if (!(block.get() instanceof LiquidBlock) && block.get().asItem() != Items.AIR) {
                                output.accept(block.get());
                            }
                        });
                    })
                    .build()
            );

    public BenthosBathos(IEventBus modEventBus, ModContainer modContainer) {
        // --- 1. 基本要素（アイテム・ブロック・流体・コンポーネント・地形Feature） ---
        ModItems.register(modEventBus);
        ModBlocks.register(modEventBus);
        ModFluidTypes.register(modEventBus);
        ModFluids.register(modEventBus);
        ModDataComponents.register(modEventBus);

        // --- 2. エンティティ本体（EntityType）・パーティクルの登録 ---
        ModEntities.register(modEventBus);
        ModParticles.register(modEventBus);

        // --- 3. 魔法システム（属性・エフェクト・魔法学校・スペル）の登録 ---
        ModAttributes.register(modEventBus);
        ModEffects.register(modEventBus);
        ModSchools.register(modEventBus);
        ModSpells.register(modEventBus);

        // --- 4. クリエイティブタブの登録 ---
        CREATIVE_MODE_TABS.register(modEventBus);

        // --- 5. ワールド生成・構造物の登録 ---
        BIOME_SOURCES.register(modEventBus);
        ModFeatures.register(modEventBus);
        ModStructures.register(modEventBus);

        // ※ ModNetworking は @EventBusSubscriber により自動で MOD イベントバスへ登録されます
        modEventBus.addListener(this::commonSetup);
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            Regions.register(new BlackSeaRegion(
                    ResourceLocation.fromNamespaceAndPath(MODID, "overworld_black_sea"),
                    2 // 低確率の発生源から周囲の海バイオーム群を巻き込んで広大な黒い海を形成
            ));
            SurfaceRuleManager.addSurfaceRules(
                    SurfaceRuleManager.RuleCategory.OVERWORLD,
                    MODID,
                    BlackSeaSurfaceRules.makeRules()
            );

            AbstractSpell spell = ModSpells.ABYSSAL_PRESSURE.get();
            LOGGER.info("Benthos Bathos setup check -> School registered: {}, Spell school: {}, AllowCrafting: {}",
                    SchoolRegistry.REGISTRY.containsKey(ModSchools.BENTHOS_BATHOS.getId()),
                    spell.getSchoolType().getId(),
                    spell.allowCrafting());
            LOGGER.info("[BenthosBathos-Debug] Mixin URL={}, ActiveConfigs={}",
                    BenthosBathos.class.getClassLoader().getResource("benthosbathos.mixins.json"),
                    org.spongepowered.asm.mixin.Mixins.getConfigs());
        });
    }
}