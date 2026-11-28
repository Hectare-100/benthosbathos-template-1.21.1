package net.hectare100.benthosbathos.registry;

import io.redspace.ironsspellbooks.item.UpgradeOrbItem;
import io.redspace.ironsspellbooks.item.armor.UpgradeOrbType;
import io.redspace.ironsspellbooks.registries.ComponentRegistry;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.item.NullCasterItem;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;

import java.util.function.Supplier;

public class    ModItems {
    public static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(BenthosBathos.MODID);


    private static final ResourceKey<Registry<UpgradeOrbType>> UPGRADE_ORB_REGISTRY =
            ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "upgrade_orb_type"));

    // =========================================================================
    // 1. 基本アイテム（触媒・ルーン・強化オーブ）
    // =========================================================================

    // 触媒（フォーカス）：アビスフィッシュ
    public static final DeferredItem<Item> ABYSS_FISH = registerSimpleItem(
            "abyss_fish",
            () -> new Item.Properties().rarity(Rarity.UNCOMMON)
    );

    // 属性ルーン：ベントスルーン
    public static final DeferredItem<Item> BENTHOS_RUNE = registerSimpleItem(
            "benthos_rune",
            Item.Properties::new
    );

    // 強化オーブ：ベントスアップグレードオーブ（benthosbathos:benthos_spell_power を参照）
    public static final DeferredItem<UpgradeOrbItem> BENTHOS_UPGRADE_ORB = registerUpgradeOrb(
            "benthos_upgrade_orb",
            "benthos_spell_power",
            Rarity.UNCOMMON
    );

    // アビスウィードフルーツ（アビスシーウィードのドロップ・醸造素材）
    public static final DeferredItem<Item> ABYSS_WEED_FRUIT = ITEMS.register("abyss_weed_fruit",
            () -> new Item(new Item.Properties().food(
                    new net.minecraft.world.food.FoodProperties.Builder()
                            .nutrition(2)
                            .saturationModifier(0.2F)
                            .alwaysEdible()
                            .build()
            )));

    // ベントス結晶（汎用素材）
    public static final DeferredItem<Item> BENTHOS_CRYSTAL = ITEMS.register("benthos_crystal",
            () -> new Item(new Item.Properties()));

    // 励起したベントス結晶（レア素材）
    public static final DeferredItem<Item> EXCITED_BENTHOS_CRYSTAL = ITEMS.register("excited_benthos_crystal",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE)));

    public static final DeferredHolder<Item, Item> NULL_CASTER = ITEMS.register("null_caster",
            () -> new NullCasterItem(new Item.Properties()
                    .stacksTo(1)
                    .rarity(Rarity.EPIC)
                    .component(ModDataComponents.NULL_CASTER_DATA.get(), ModDataComponents.NullCasterData.DEFAULT)
            ));

    public static final DeferredItem<Item> INNOCENT_ABYSS_SPAWN_EGG = ITEMS.register(
            "innocent_abyss_spawn_egg",
            () -> new DeferredSpawnEggItem(
                    ModEntities.INNOCENT_ABYSS,
                    0x0B1320,
                    0xCBE8F8,
                    new Item.Properties()
            )
    );


    // =========================================================================
    // 2. 登録用ヘルパーメソッド
    // =========================================================================

    private static DeferredItem<Item> registerSimpleItem(String name, Supplier<Item.Properties> properties) {
        return ITEMS.register(name, () -> new Item(properties.get()));
    }

    /**
     * ISSのアップグレードオーブを登録するヘルパー
     * 参照先JSON: data/benthosbathos/irons_spellbooks/upgrade_orb_type/<orbTypeId>.json
     */
    private static DeferredItem<UpgradeOrbItem> registerUpgradeOrb(String name, String orbTypeId, Rarity rarity) {
        ResourceKey<UpgradeOrbType> orbKey = ResourceKey.create(
                UPGRADE_ORB_REGISTRY,
                ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, orbTypeId)
        );
        return ITEMS.register(name, () -> new UpgradeOrbItem(
                new Item.Properties()
                        .rarity(rarity)
                        .component(ComponentRegistry.UPGRADE_ORB_TYPE, orbKey)
        ));
    }

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}