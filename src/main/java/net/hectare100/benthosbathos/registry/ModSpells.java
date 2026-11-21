package net.hectare100.benthosbathos.registry;

import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import net.hectare100.benthosbathos.spell.AbyssalPressureSpell;
import net.hectare100.benthosbathos.spell.TrenchTorrentSpell;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModSpells {
    public static final DeferredRegister<AbstractSpell> SPELLS =
            DeferredRegister.create(SpellRegistry.SPELL_REGISTRY_KEY, "benthosbathos");

    public static final DeferredHolder<AbstractSpell, AbstractSpell> ABYSSAL_PRESSURE =
            SPELLS.register("abyssal_pressure", AbyssalPressureSpell::new);
    public static final DeferredHolder<AbstractSpell, AbstractSpell> TRENCH_TORRENT =
            SPELLS.register("trench_torrent", TrenchTorrentSpell::new);

    public static void register(IEventBus eventBus) {
        SPELLS.register(eventBus);
    }
}