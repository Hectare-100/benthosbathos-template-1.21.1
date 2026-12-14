package net.hectare100.benthosbathos.registry;

import io.redspace.ironsspellbooks.item.UpgradeOrbItem;
import io.redspace.ironsspellbooks.item.armor.UpgradeOrbType;
import io.redspace.ironsspellbooks.registries.ComponentRegistry;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.item.AbyssAttackDebuggerItem;
import net.hectare100.benthosbathos.item.MeteorRainItem;
import net.hectare100.benthosbathos.item.NullCasterItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;

import java.util.List;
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

    public static final DeferredHolder<Item, Item> METEOR_RAIN = ITEMS.register(
            "meteor_rain",
            MeteorRainItem::new
    );

    public static final DeferredItem<Item> ABYSSALITE_SHARD = ITEMS.register("abyssalite_shard",
            () -> new Item(new Item.Properties()));

    public static final DeferredItem<Item> ABYSSAL_EMBER = ITEMS.register("abyssal_ember",
            () -> new Item(new Item.Properties()) {
                @Override
                public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
                    tooltipComponents.add(Component.translatable("item.benthosbathos.abyssal_ember.desc")
                            .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
                    super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
                }
            });

    public static final DeferredItem<Item> SEETHING_WRATH = ITEMS.register("seething_wrath",
            () -> new Item(new Item.Properties()) {
                @Override
                public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
                    tooltipComponents.add(Component.translatable("item.benthosbathos.seething_wrath.desc")
                            .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
                    super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
                }
            });

    public static final DeferredItem<Item> MAGIC_CHARM_POUCH = ITEMS.register("magic_charm_pouch",
            () -> new net.hectare100.benthosbathos.item.MagicCharmPouchItem(new Item.Properties()));

    public static final DeferredItem<Item> ABYSSALITE_INGOT = ITEMS.register("abyssalite_ingot",
            () -> new Item(new Item.Properties()
                    .component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
            ));

    // 呪い鋼
    public static final DeferredItem<Item> CURSED_STEEL = ITEMS.register("cursed_steel",
            () -> new Item(new Item.Properties().rarity(Rarity.UNCOMMON)));

    // 人工遺物：愚劣の杭（コンシーター）
    public static final DeferredItem<Item> CONCEITER = ITEMS.register("conceiter",
            net.hectare100.benthosbathos.item.ConceiterItem::new);

    //ステイバー
    public static final DeferredItem<Item> STABER = ITEMS.register("staber",
            net.hectare100.benthosbathos.item.StaberItem::new);

    // 異元を指すコンパス
    public static final DeferredItem<Item> DIMENSIONAL_COMPASS = ITEMS.register("dimensional_compass",
            net.hectare100.benthosbathos.item.DimensionalCompassItem::new);

    // 赤き大洋の聖杯（無垢なる深淵 召喚アイテム）
    public static final DeferredItem<Item> CRIMSON_OCEAN_CHALICE = ITEMS.register(
            "crimson_ocean_chalice",
            () -> new net.hectare100.benthosbathos.item.CrimsonOceanChaliceItem(
                    new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)
            )
    );

    // デバッグ用：深淵技検証の杖
    public static final DeferredItem<AbyssAttackDebuggerItem> ABYSS_ATTACK_DEBUGGER = ITEMS.register(
            "abyss_attack_debugger",
            () -> new AbyssAttackDebuggerItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC))
    );

    // 1. シュリンプ器官（無垢なる深淵ドロップ・クラフト素材）
    public static final DeferredItem<Item> SHRIMP_ORGAN = ITEMS.register("shrimp_organ",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE)) {
                @Override
                public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
                    tooltip.add(Component.translatable("tooltip.benthosbathos.shrimp_organ.desc")
                            .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
                    super.appendHoverText(stack, context, tooltip, flag);
                }
            });

    // 2. 奈落の触腕（無垢なる深淵ドロップ・クラフト素材）
    public static final DeferredItem<Item> ABYSSAL_TENTACLE = ITEMS.register("abyssal_tentacle",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE)) {
                @Override
                public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
                    tooltip.add(Component.translatable("tooltip.benthosbathos.abyssal_tentacle.desc")
                            .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
                    super.appendHoverText(stack, context, tooltip, flag);
                }
            });

    // 3. 分解者の筋膜（無垢なる深淵ドロップ・クラフト素材）
    public static final DeferredItem<Item> DECOMPOSER_FASCIA = ITEMS.register("decomposer_fascia",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE)) {
                @Override
                public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
                    tooltip.add(Component.translatable("tooltip.benthosbathos.decomposer_fascia.desc")
                            .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
                    super.appendHoverText(stack, context, tooltip, flag);
                }
            });

    // 4. 奈落の外縁のコア（地面に使用でゲート召喚儀式を開始）
    public static final DeferredItem<Item> ABYSSAL_RIM_CORE = ITEMS.register("abyssal_rim_core",
            net.hectare100.benthosbathos.item.AbyssalRimCoreItem::new);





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