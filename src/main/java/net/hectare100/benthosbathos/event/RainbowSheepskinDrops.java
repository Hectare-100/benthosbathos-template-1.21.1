package net.hectare100.benthosbathos.event;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModItems;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class RainbowSheepskinDrops {

    @SubscribeEvent
    public static void onLivingDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Sheep sheep)) {
            return;
        }
        // 名札で "jeb_" と名付けられた羊のみ対象
        if (!sheep.hasCustomName() || !"jeb_".equals(sheep.getName().getString())) {
            return;
        }
        // 2〜5個のランダムな個数を決定
        int count = 2 + sheep.getRandom().nextInt(4);
        ItemStack stack = new ItemStack(ModItems.RAINBOW_SHEEPSKIN.get(), count);

        ItemEntity drop = new ItemEntity(
                sheep.level(),
                sheep.getX(),
                sheep.getY(),
                sheep.getZ(),
                stack
        );
        drop.setDefaultPickUpDelay();
        event.getDrops().add(drop);
    }
}