package net.hectare100.benthosbathos.client;

import net.hectare100.benthosbathos.registry.ModItems;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

@EventBusSubscriber(modid = "benthosbathos", value = Dist.CLIENT)
public class ModItemColors {

    @SubscribeEvent
    public static void registerItemColors(RegisterColorHandlersEvent.Item event) {
        event.register((stack, tintIndex) -> {
            // layer0（ベース画像）は元の色のまま表示
            if (tintIndex != 1) {
                return 0xFFFFFFFF;
            }

            // layer1（発光部分）の明るさを時間経過（ミリ秒）でゆっくり上下させる
            // 周期：4000.0 = 約4秒で1周（数値を大きくするほど周期が長くなる）
            double time = System.currentTimeMillis() / 4000.0 * Math.PI * 2.0;

            // サイン波（-1.0 ～ 1.0）を 0.0 ～ 1.0 に変換
            float wave = (float) ((Math.sin(time) + 1.0) * 0.5);

            // 最小の明るさ（0.30 = 30%）から 最大の明るさ（1.0 = 100%）の間を滑らかに往復
            float brightness = Mth.lerp(wave, 0.30f, 1.0f);

            int channel = (int) (brightness * 255.0f);
            // ARGB形式（不透明度255, R, G, B すべて同じ値にして明度だけを調整）
            return FastColor.ARGB32.color(255, channel, channel, channel);

        }, ModItems.BENTHOS_UPGRADE_ORB.get());
    }
}