package net.hectare100.benthosbathos.registry;

import io.redspace.ironsspellbooks.item.UpgradeOrbItem;
import io.redspace.ironsspellbooks.item.armor.UpgradeOrbType;
import io.redspace.ironsspellbooks.registries.ComponentRegistry;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("benthosbathos");

    // 1. アビスフィッシュ（フォーカス）
    public static final DeferredItem<Item> ABYSS_FISH = ITEMS.register("abyss_fish",
            () -> new Item(new Item.Properties()));

    // 2. ベントスルーン
    public static final DeferredItem<Item> BENTHOS_RUNE = ITEMS.register("benthos_rune",
            () -> new Item(new Item.Properties()));

    // 3. ベントスアップグレードオーブ
    private static final ResourceKey<Registry<UpgradeOrbType>> UPGRADE_ORB_REGISTRY =
            ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "upgrade_orb_type"));

    public static final DeferredItem<Item> BENTHOS_UPGRADE_ORB = ITEMS.register("benthos_upgrade_orb",
            () -> new UpgradeOrbItem(new Item.Properties()
                    .rarity(Rarity.UNCOMMON)
                    .component(
                            ComponentRegistry.UPGRADE_ORB_TYPE,
                            ResourceKey.create(
                                    UPGRADE_ORB_REGISTRY,
                                    ResourceLocation.fromNamespaceAndPath("benthosbathos", "benthos_spell_power")
                            )
                    )
            ));

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}