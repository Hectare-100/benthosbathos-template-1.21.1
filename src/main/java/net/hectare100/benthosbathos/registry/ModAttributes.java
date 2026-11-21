package net.hectare100.benthosbathos.registry;

import io.redspace.ironsspellbooks.api.attribute.MagicRangedAttribute;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid = "benthosbathos")
public class ModAttributes {
    public static final DeferredRegister<Attribute> ATTRIBUTES =
            DeferredRegister.create(Registries.ATTRIBUTE, "benthosbathos");

    // ベントスバトス魔法威力（アップグレードオーブが参照する属性）
    public static final DeferredHolder<Attribute, Attribute> BENTHOS_SPELL_POWER = ATTRIBUTES.register(
            "benthos_spell_power",
            () -> new MagicRangedAttribute("attribute.benthosbathos.benthos_spell_power", 1.0D, -100, 100).setSyncable(true)
    );

    // ベントスバトス魔法耐性
    public static final DeferredHolder<Attribute, Attribute> BENTHOS_MAGIC_RESIST = ATTRIBUTES.register(
            "benthos_magic_resist",
            () -> new MagicRangedAttribute("attribute.benthosbathos.benthos_magic_resist", 1.0D, -100, 100).setSyncable(true)
    );

    public static void register(IEventBus eventBus) {
        ATTRIBUTES.register(eventBus);
    }

    // プレイヤーにこれらの属性を付与する
    @SubscribeEvent
    public static void modifyEntityAttributes(EntityAttributeModificationEvent event) {
        event.add(EntityType.PLAYER, BENTHOS_SPELL_POWER);
        event.add(EntityType.PLAYER, BENTHOS_MAGIC_RESIST);
    }
}