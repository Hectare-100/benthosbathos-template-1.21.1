package net.hectare100.benthosbathos.registry;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.hectare100.benthosbathos.BenthosBathos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

public class ModDataComponents {
    public static final DeferredRegister.DataComponents DATA_COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, BenthosBathos.MODID);

    /**
     * ヌルキャスターの内部状態データ
     * mode: 0 = 杖(STAFF), 1 = 大剣(GREATSWORD), 2 = 解除後バフ中(BUFF)
     */
    public record NullCasterData(
            int mode,
            double consumedMana,
            double hitPoints,
            double maxHitPoints,
            int buffTicksRemaining,
            int buffMaxTicks,
            boolean paused,
            long animStartGameTime,
            boolean animReverse,
            double currentAttackDamage,
            int swordActiveTicks,
            double bonusAttack,
            int hitCount
    ) {
        public static final NullCasterData DEFAULT = new NullCasterData(
                0, 0.0, 0.0, 0.0, 0, 0, false, -1000L, false, 1.3, 0, 0.0, 0
        );

        public static final Codec<NullCasterData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("mode").forGetter(NullCasterData::mode),
                Codec.DOUBLE.fieldOf("consumed_mana").forGetter(NullCasterData::consumedMana),
                Codec.DOUBLE.fieldOf("hit_points").forGetter(NullCasterData::hitPoints),
                Codec.DOUBLE.fieldOf("max_hit_points").forGetter(NullCasterData::maxHitPoints),
                Codec.INT.fieldOf("buff_ticks_remaining").forGetter(NullCasterData::buffTicksRemaining),
                Codec.INT.fieldOf("buff_max_ticks").forGetter(NullCasterData::buffMaxTicks),
                Codec.BOOL.fieldOf("paused").forGetter(NullCasterData::paused),
                Codec.LONG.fieldOf("anim_start_game_time").forGetter(NullCasterData::animStartGameTime),
                Codec.BOOL.fieldOf("anim_reverse").forGetter(NullCasterData::animReverse),
                Codec.DOUBLE.optionalFieldOf("current_attack_damage", 1.3).forGetter(NullCasterData::currentAttackDamage),
                Codec.INT.optionalFieldOf("sword_active_ticks", 0).forGetter(NullCasterData::swordActiveTicks),
                Codec.DOUBLE.optionalFieldOf("bonus_attack", 0.0).forGetter(NullCasterData::bonusAttack),
                Codec.INT.optionalFieldOf("hit_count", 0).forGetter(NullCasterData::hitCount)
        ).apply(instance, NullCasterData::new));

        public static final StreamCodec<ByteBuf, NullCasterData> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public NullCasterData decode(ByteBuf buf) {
                return new NullCasterData(
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.DOUBLE.decode(buf),
                        ByteBufCodecs.DOUBLE.decode(buf),
                        ByteBufCodecs.DOUBLE.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.VAR_LONG.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.DOUBLE.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.DOUBLE.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf)
                );
            }

            @Override
            public void encode(ByteBuf buf, NullCasterData val) {
                ByteBufCodecs.VAR_INT.encode(buf, val.mode());
                ByteBufCodecs.DOUBLE.encode(buf, val.consumedMana());
                ByteBufCodecs.DOUBLE.encode(buf, val.hitPoints());
                ByteBufCodecs.DOUBLE.encode(buf, val.maxHitPoints());
                ByteBufCodecs.VAR_INT.encode(buf, val.buffTicksRemaining());
                ByteBufCodecs.VAR_INT.encode(buf, val.buffMaxTicks());
                ByteBufCodecs.BOOL.encode(buf, val.paused());
                ByteBufCodecs.VAR_LONG.encode(buf, val.animStartGameTime());
                ByteBufCodecs.BOOL.encode(buf, val.animReverse());
                ByteBufCodecs.DOUBLE.encode(buf, val.currentAttackDamage());
                ByteBufCodecs.VAR_INT.encode(buf, val.swordActiveTicks());
                ByteBufCodecs.DOUBLE.encode(buf, val.bonusAttack());
                ByteBufCodecs.VAR_INT.encode(buf, val.hitCount());
            }
        };
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<NullCasterData>> NULL_CASTER_DATA =
            DATA_COMPONENTS.registerComponentType("null_caster_data", builder -> builder
                    .persistent(NullCasterData.CODEC)
                    .networkSynchronized(NullCasterData.STREAM_CODEC)
            );

    // =========================================================================
    // 魔法のお守り袋（Magic Charm Pouch）の内部データ
    // sealed: false = 開封状態（ルーン出し入れ可能）, true = 封印状態（装備可能・効果発揮）
    // =========================================================================
    public record CharmPouchData(boolean sealed, List<ItemStack> runes) {
        public static final CharmPouchData EMPTY = new CharmPouchData(false, List.of());

        public static final Codec<CharmPouchData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.optionalFieldOf("sealed", false).forGetter(CharmPouchData::sealed),
                ItemStack.CODEC.listOf().optionalFieldOf("runes", List.of()).forGetter(CharmPouchData::runes)
        ).apply(instance, CharmPouchData::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, CharmPouchData> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, CharmPouchData::sealed,
                ItemStack.STREAM_CODEC.apply(ByteBufCodecs.list()), CharmPouchData::runes,
                CharmPouchData::new
        );
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<CharmPouchData>> CHARM_POUCH_DATA =
            DATA_COMPONENTS.registerComponentType("charm_pouch_data", builder -> builder
                    .persistent(CharmPouchData.CODEC)
                    .networkSynchronized(CharmPouchData.STREAM_CODEC)
            );

    public static void register(IEventBus eventBus) {
        DATA_COMPONENTS.register(eventBus);
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> PARCHMENT_RARITY =
            DATA_COMPONENTS.register("parchment_rarity", () ->
                    DataComponentType.<String>builder()
                            .persistent(Codec.STRING)
                            .networkSynchronized(ByteBufCodecs.STRING_UTF8)
                            .build()
            );
}