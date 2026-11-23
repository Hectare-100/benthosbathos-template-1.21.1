package net.hectare100.benthosbathos.event;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.item.NullCasterItem;
import net.hectare100.benthosbathos.registry.ModDataComponents.NullCasterData;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class NullCasterEvents {

    /**
     * 大剣モード中の近接攻撃に、消費マナ＆魔力ポテンシャルに応じた火力を適用
     */
    @SubscribeEvent
    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.getSource().getEntity() instanceof Player player) {
            ItemStack mainHand = player.getMainHandItem();
            if (mainHand.getItem() instanceof NullCasterItem) {
                NullCasterData data = NullCasterItem.getData(mainHand);
                if (data.mode() == NullCasterItem.MODE_GREATSWORD) {
                    if (event.getSource().isDirect()) {
                        float scaledDamage = (float) NullCasterItem.calculateGreatswordAttackDamage(player, data);
                        event.setAmount(scaledDamage);
                    }
                }
            }
        }
    }

    /**
     * アイテムを地面に投げ捨てた瞬間にタイマーを即停止＆プレイヤー側のバフ属性を安全解除
     */
    @SubscribeEvent
    public static void onItemToss(ItemTossEvent event) {
        ItemStack stack = event.getEntity().getItem();
        if (stack.getItem() instanceof NullCasterItem) {
            NullCasterData data = NullCasterItem.getData(stack);
            if (data.mode() == NullCasterItem.MODE_BUFF && !data.paused()) {
                NullCasterItem.setData(stack, new NullCasterData(
                        data.mode(), data.consumedMana(), data.hitPoints(), data.maxHitPoints(),
                        data.buffTicksRemaining(), data.buffMaxTicks(), true,
                        data.animStartGameTime(), data.animReverse()
                ));
            }
            NullCasterItem.clearBuffModifiers(event.getPlayer());
        }
    }

    /**
     * プレイヤー死亡時（死体MOD等へアイテムが移る直前）にバフ状態を「停止中」へ安全固定
     */
    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof Player player) {
            NullCasterItem.clearBuffModifiers(player);
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                ItemStack stack = player.getInventory().getItem(i);
                if (stack.getItem() instanceof NullCasterItem) {
                    NullCasterData data = NullCasterItem.getData(stack);
                    if (data.mode() == NullCasterItem.MODE_BUFF && !data.paused()) {
                        NullCasterItem.setData(stack, new NullCasterData(
                                data.mode(), data.consumedMana(), data.hitPoints(), data.maxHitPoints(),
                                data.buffTicksRemaining(), data.buffMaxTicks(), true,
                                data.animStartGameTime(), data.animReverse()
                        ));
                    }
                }
            }
        }
    }

    /**
     * ログアウト時にもプレイヤー属性をクリーンアップ
     */
    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        NullCasterItem.clearBuffModifiers(event.getEntity());
    }
}