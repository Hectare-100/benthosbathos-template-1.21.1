package net.hectare100.benthosbathos.registry;

import io.redspace.ironsspellbooks.api.registry.SchoolRegistry;
import io.redspace.ironsspellbooks.api.spells.SchoolType;
import io.redspace.ironsspellbooks.registries.SoundRegistry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModSchools {
    public static final DeferredRegister<SchoolType> SCHOOLS =
            DeferredRegister.create(SchoolRegistry.SCHOOL_REGISTRY_KEY, "benthosbathos");

    public static final TagKey<Item> BENTHOS_FOCUS = ItemTags.create(
            ResourceLocation.fromNamespaceAndPath("benthosbathos", "benthos_focus")
    );

    public static final DeferredHolder<SchoolType, SchoolType> BENTHOS_BATHOS = SCHOOLS.register(
            "benthos_bathos",
            () -> new SchoolType(
                    ResourceLocation.fromNamespaceAndPath("benthosbathos", "benthos_bathos"),
                    BENTHOS_FOCUS,
                    Component.translatable("school.benthosbathos.benthos_bathos")
                            .withStyle(Style.EMPTY.withColor(0x1E6B7B)), // 深海ブルーグリーン
                    ModAttributes.BENTHOS_SPELL_POWER,
                    ModAttributes.BENTHOS_MAGIC_RESIST,
                    SoundRegistry.EVOCATION_CAST,
                    ModDamageTypes.BENTHOS_MAGIC
            )
    );

    // 触媒なしの遺物専用属性「アビスフォース」
    public static final TagKey<Item> ABYSS_FORCE_FOCUS = ItemTags.create(
            ResourceLocation.fromNamespaceAndPath("benthosbathos", "abyss_force_focus")
    );

    public static final DeferredHolder<SchoolType, SchoolType> ABYSS_FORCE = SCHOOLS.register(
            "abyss_force",
            () -> new SchoolType(
                    ResourceLocation.fromNamespaceAndPath("benthosbathos", "abyss_force"),
                    ABYSS_FORCE_FOCUS,
                    Component.translatable("school.benthosbathos.abyss_force")
                            .withStyle(Style.EMPTY.withColor(0xD94E1F)), // 遺物・熾烈な紅蓮オレンジ系
                    ModAttributes.ABYSS_FORCE_SPELL_POWER,
                    ModAttributes.ABYSS_FORCE_MAGIC_RESIST,
                    SoundRegistry.FIRE_CAST,
                    ModDamageTypes.ABYSS_FORCE_MAGIC
            )
    );

    public static void register(IEventBus eventBus) {
        SCHOOLS.register(eventBus);
    }
}