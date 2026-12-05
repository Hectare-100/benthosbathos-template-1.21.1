package net.hectare100.benthosbathos.registry;

import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import net.hectare100.benthosbathos.spell.*;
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
    public static final DeferredHolder<AbstractSpell, AbstractSpell> TORRENT_OF_LIFE =
            SPELLS.register("torrent_of_life", TorrentOfLifeSpell::new);
    public static final DeferredHolder<AbstractSpell, AbstractSpell> ABYSSAL_DUELIST =
            SPELLS.register("abyssal_duelist", AbyssalDuelistSpell::new);
    public static final DeferredHolder<AbstractSpell, AbstractSpell> PHANTASMAL_LIGHT_AXIS =
            SPELLS.register("phantasmal_light_axis", PhantasmalLightAxisSpell::new);
    public static final DeferredHolder<AbstractSpell, AbstractSpell> IMPLOSION_COLLAPSE =
            SPELLS.register("implosion_collapse", ImplosionCollapseSpell::new);
    public static final DeferredHolder<AbstractSpell, AbstractSpell> ABYSSAL_BLESSING =
            SPELLS.register("abyssal_blessing", AbyssalBlessingSpell::new);
    public static final DeferredHolder<AbstractSpell, AbstractSpell> TRUE_TURTLE_MASTER =
            SPELLS.register("true_turtle_master", TrueTurtleMasterSpell::new);
    public static final DeferredHolder<AbstractSpell, AbstractSpell> ENDLESS_DETONATION = SPELLS.register(
            "endless_detonation", EndlessDetonationSpell::new
    );
    public static final DeferredHolder<AbstractSpell, AbstractSpell> WITHERING_LIGHTNING =
            SPELLS.register("withering_lightning", net.hectare100.benthosbathos.spell.WitheringLightningSpell::new);
    public static final DeferredHolder<AbstractSpell, AbstractSpell> ANCIENT_BLOOD_PACT = SPELLS.register(
            "ancient_blood_pact",
            net.hectare100.benthosbathos.spell.AncientBloodPactSpell::new
    );

    public static void register(IEventBus eventBus) {
        SPELLS.register(eventBus);
    }
}