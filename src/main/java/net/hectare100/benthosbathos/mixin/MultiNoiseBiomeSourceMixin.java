package net.hectare100.benthosbathos.mixin;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.worldgen.BlackSeaExpansionHelper;
import net.hectare100.benthosbathos.worldgen.ModBiomes;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

@Mixin(MultiNoiseBiomeSource.class)
public abstract class MultiNoiseBiomeSourceMixin {

    @Unique
    private volatile boolean benthosbathos$initialized = false;

    @Unique
    private volatile Holder<Biome> benthosbathos$blackSeaHolder = null;

    @Unique
    private static final AtomicLong benthosbathos$totalCalls = new AtomicLong();

    @Unique
    private static final AtomicLong benthosbathos$replacedCalls = new AtomicLong();

    @Unique
    private static final AtomicLong benthosbathos$windowStartNs = new AtomicLong(System.nanoTime());

    @Inject(
            method = "getNoiseBiome(IIILnet/minecraft/world/level/biome/Climate$Sampler;)Lnet/minecraft/core/Holder;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void benthosbathos$expandBlackSea(
            int quartX, int quartY, int quartZ,
            Climate.Sampler sampler,
            CallbackInfoReturnable<Holder<Biome>> cir
    ) {
        if (!this.benthosbathos$initialized) {
            synchronized (this) {
                if (!this.benthosbathos$initialized) {
                    MultiNoiseBiomeSource self = (MultiNoiseBiomeSource) (Object) this;
                    Set<Holder<Biome>> possible = self.possibleBiomes();
                    Holder<Biome> found = null;
                    for (Holder<Biome> holder : possible) {
                        if (holder.is(ModBiomes.BLACK_SEA)) {
                            found = holder;
                            break;
                        }
                    }
                    this.benthosbathos$blackSeaHolder = found;
                    this.benthosbathos$initialized = true;

                    if (found != null) {
                        BenthosBathos.LOGGER.info(
                                "[BenthosBathos-Debug] MultiNoiseBiomeSource hooked SUCCESS. BLACK_SEA holder ready (possibleBiomes={}).",
                                possible.size()
                        );
                    } else {
                        BenthosBathos.LOGGER.warn(
                                "[BenthosBathos-Debug] MultiNoiseBiomeSource hooked, but BLACK_SEA NOT FOUND in possibleBiomes (size={}). Skipped.",
                                possible.size()
                        );
                    }
                }
            }
        }

        Holder<Biome> blackSea = this.benthosbathos$blackSeaHolder;
        if (blackSea == null) {
            return;
        }

        Holder<Biome> original = cir.getReturnValue();
        if (original == null) {
            return;
        }

        long calls = benthosbathos$totalCalls.incrementAndGet();
        Holder<Biome> expanded = BlackSeaExpansionHelper.resolveExpandedBiome(
                quartX, quartY, quartZ, blackSea, original
        );

        if (expanded != original) {
            benthosbathos$replacedCalls.incrementAndGet();
            cir.setReturnValue(expanded);
        }

        if (calls % 50000 == 0) {
            long now = System.nanoTime();
            long prev = benthosbathos$windowStartNs.getAndSet(now);
            long elapsedMs = (now - prev) / 1_000_000L;
            BenthosBathos.LOGGER.info(
                    "[BenthosBathos-Debug] getNoiseBiome stats -> totalCalls={}, replaced={}, last50k_elapsed={}ms, samplePos=({},{},{})",
                    calls, benthosbathos$replacedCalls.get(), elapsedMs, quartX * 4, quartY * 4, quartZ * 4
            );
        }
    }
}