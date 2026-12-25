package net.hectare100.benthosbathos.registry;

import io.redspace.ironsspellbooks.item.UpgradeOrbItem;
import io.redspace.ironsspellbooks.item.armor.UpgradeOrbType;
import io.redspace.ironsspellbooks.registries.ComponentRegistry;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.item.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.function.Supplier;

public class ModItems {
    public static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(BenthosBathos.MODID);

    private static final ResourceKey<Registry<UpgradeOrbType>> UPGRADE_ORB_REGISTRY =
            ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "upgrade_orb_type"));

    // =========================================================================
    // 1. 魔法関連（触媒・ルーン・強化オーブ・羊皮紙・ポーチ）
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

    // 虹色の羊皮紙（スクロール複製用・レアリティは DataComponent で管理）
    public static final DeferredItem<Item> RAINBOW_PARCHMENT = ITEMS.register(
            "rainbow_parchment",
            () -> new RainbowParchmentItem(new Item.Properties())
    );

    // 魔除けのポーチ
    public static final DeferredItem<Item> MAGIC_CHARM_POUCH = ITEMS.register(
            "magic_charm_pouch",
            () -> new MagicCharmPouchItem(new Item.Properties())
    );

    // =========================================================================
    // 2. 素材・ドロップ品
    // =========================================================================

    // ベントス結晶（汎用素材）
    public static final DeferredItem<Item> BENTHOS_CRYSTAL = ITEMS.register(
            "benthos_crystal",
            () -> new Item(new Item.Properties())
    );

    // 励起したベントス結晶（レア素材）
    public static final DeferredItem<Item> EXCITED_BENTHOS_CRYSTAL = ITEMS.register(
            "excited_benthos_crystal",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE))
    );

    // アビスライトの破片
    public static final DeferredItem<Item> ABYSSALITE_SHARD = ITEMS.register(
            "abyssalite_shard",
            () -> new Item(new Item.Properties())
    );

    // アビスライトインゴット
    public static final DeferredItem<Item> ABYSSALITE_INGOT = ITEMS.register(
            "abyssalite_ingot",
            () -> new Item(new Item.Properties()
                    .component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true))
    );

    // 呪い鋼
    public static final DeferredItem<Item> CURSED_STEEL = ITEMS.register(
            "cursed_steel",
            () -> new Item(new Item.Properties().rarity(Rarity.UNCOMMON))
    );

    // 虹色の羊皮
    public static final DeferredItem<Item> RAINBOW_SHEEPSKIN = ITEMS.register(
            "rainbow_sheepskin",
            () -> new RainbowSheepskinItem(new Item.Properties())
    );

    // 静寂のエッセンス
    public static final DeferredItem<Item> SILENCE_ESSENCE = ITEMS.register(
            "silence_essence",
            () -> new Item(new Item.Properties())
    );

    // アビサルエンバー
    public static final DeferredItem<Item> ABYSSAL_EMBER = registerTooltipItem(
            "abyssal_ember",
            new Item.Properties(),
            "item.benthosbathos.abyssal_ember.desc",
            ChatFormatting.DARK_GRAY
    );

    // 煮えたぎる憤怒
    public static final DeferredItem<Item> SEETHING_WRATH = registerTooltipItem(
            "seething_wrath",
            new Item.Properties(),
            "item.benthosbathos.seething_wrath.desc",
            ChatFormatting.DARK_GRAY
    );

    // シュリンプ器官（無垢なる深淵ドロップ・クラフト素材）
    public static final DeferredItem<Item> SHRIMP_ORGAN = registerTooltipItem(
            "shrimp_organ",
            new Item.Properties().rarity(Rarity.RARE),
            "tooltip.benthosbathos.shrimp_organ.desc",
            ChatFormatting.GRAY
    );

    // 奈落の触腕（無垢なる深淵ドロップ・クラフト素材）
    public static final DeferredItem<Item> ABYSSAL_TENTACLE = registerTooltipItem(
            "abyssal_tentacle",
            new Item.Properties().rarity(Rarity.RARE),
            "tooltip.benthosbathos.abyssal_tentacle.desc",
            ChatFormatting.GRAY
    );

    // 分解者の筋膜（無垢なる深淵ドロップ・クラフト素材）
    public static final DeferredItem<Item> DECOMPOSER_FASCIA = registerTooltipItem(
            "decomposer_fascia",
            new Item.Properties().rarity(Rarity.RARE),
            "tooltip.benthosbathos.decomposer_fascia.desc",
            ChatFormatting.GRAY
    );

    // =========================================================================
    // 3. 食料・消耗品
    // =========================================================================

    // アビスウィードフルーツ（アビスシーウィードのドロップ・醸造素材）
    public static final DeferredItem<Item> ABYSS_WEED_FRUIT = ITEMS.register(
            "abyss_weed_fruit",
            () -> new Item(new Item.Properties().food(
                    new FoodProperties.Builder()
                            .nutrition(2)
                            .saturationModifier(0.2F)
                            .alwaysEdible()
                            .build()
            ))
    );

    // =========================================================================
    // 4. 武器・遺物・特殊アイテム
    // =========================================================================

    // ヌルキャスター
    public static final DeferredHolder<Item, Item> NULL_CASTER = ITEMS.register(
            "null_caster",
            () -> new NullCasterItem(new Item.Properties()
                    .stacksTo(1)
                    .rarity(Rarity.EPIC)
                    .component(ModDataComponents.NULL_CASTER_DATA.get(), ModDataComponents.NullCasterData.DEFAULT))
    );

    // メテオレイン
    public static final DeferredHolder<Item, Item> METEOR_RAIN = ITEMS.register(
            "meteor_rain",
            MeteorRainItem::new
    );

    // 人工遺物：愚劣の杭（コンシーター）
    public static final DeferredItem<Item> CONCEITER = ITEMS.register(
            "conceiter",
            ConceiterItem::new
    );

    // ステイバー
    public static final DeferredItem<Item> STABER = ITEMS.register(
            "staber",
            StaberItem::new
    );

    // 異元を指すコンパス
    public static final DeferredItem<Item> DIMENSIONAL_COMPASS = ITEMS.register(
            "dimensional_compass",
            DimensionalCompassItem::new
    );

    // 赤き大洋の聖杯（無垢なる深淵 召喚アイテム）
    public static final DeferredItem<Item> CRIMSON_OCEAN_CHALICE = ITEMS.register(
            "crimson_ocean_chalice",
            () -> new CrimsonOceanChaliceItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC))
    );

    // 奈落の外縁のコア（地面に使用でゲート召喚儀式を開始）
    public static final DeferredItem<Item> ABYSSAL_RIM_CORE = ITEMS.register(
            "abyssal_rim_core",
            AbyssalRimCoreItem::new
    );

    // =========================================================================
    // 5. スポーンエッグ・デバッグ
    // =========================================================================

    public static final DeferredItem<Item> INNOCENT_ABYSS_SPAWN_EGG = ITEMS.register(
            "innocent_abyss_spawn_egg",
            () -> new DeferredSpawnEggItem(
                    ModEntities.INNOCENT_ABYSS,
                    0x0B1320,
                    0xCBE8F8,
                    new Item.Properties()
            )
    );

    // デバッグ用：深淵技検証の杖
    public static final DeferredItem<AbyssAttackDebuggerItem> ABYSS_ATTACK_DEBUGGER = ITEMS.register(
            "abyss_attack_debugger",
            () -> new AbyssAttackDebuggerItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC))
    );

    // =========================================================================
    // 6. 登録用ヘルパーメソッド
    // =========================================================================

    private static DeferredItem<Item> registerSimpleItem(String name, Supplier<Item.Properties> properties) {
        return ITEMS.register(name, () -> new Item(properties.get()));
    }

    private static DeferredItem<Item> registerTooltipItem(String name, Item.Properties properties, String translationKey, ChatFormatting color) {
        return ITEMS.register(name, () -> new Item(properties) {
            @Override
            public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
                tooltip.add(Component.translatable(translationKey).withStyle(color, ChatFormatting.ITALIC));
                super.appendHoverText(stack, context, tooltip, flag);
            }
        });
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