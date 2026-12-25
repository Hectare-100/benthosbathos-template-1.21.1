package net.hectare100.benthosbathos.mixin;

import io.redspace.ironsspellbooks.api.spells.ISpellContainer;
import io.redspace.ironsspellbooks.api.spells.SpellData;
import io.redspace.ironsspellbooks.api.spells.SpellRarity;
import io.redspace.ironsspellbooks.gui.arcane_anvil.ArcaneAnvilMenu;
import io.redspace.ironsspellbooks.item.Scroll;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.item.RainbowParchmentItem;
import net.hectare100.benthosbathos.registry.ModItems;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ArcaneAnvilMenu.class)
public abstract class ArcaneAnvilMenuMixin extends ItemCombinerMenu {

    public ArcaneAnvilMenuMixin(@Nullable MenuType<?> type, int containerId, Inventory playerInventory, ContainerLevelAccess access) {
        super(type, containerId, playerInventory, access);
    }

    @Inject(method = "createResult", at = @At("HEAD"), cancellable = true)
    private void bb$duplicateScrollWithRainbowParchment(CallbackInfo ci) {
        ItemStack left = this.inputSlots.getItem(0);
        ItemStack right = this.inputSlots.getItem(1);

        if (!(left.getItem() instanceof Scroll) || !right.is(ModItems.RAINBOW_PARCHMENT.get())) {
            return;
        }

        ISpellContainer container = ISpellContainer.get(left);
        if (container == null || container.isEmpty()) {
            return;
        }

        SpellData spellData = container.getSpellAtIndex(0);
        if (spellData == SpellData.EMPTY) {
            return;
        }

        int currentLevel = spellData.getLevel();
        int nextLevel = currentLevel + 1;
        if (nextLevel > spellData.getSpell().getMaxLevel()) {
            BenthosBathos.LOGGER.debug("RainbowParchment: scroll is already max level ({})", currentLevel);
            return;
        }

        SpellRarity requiredRarity = spellData.getSpell().getRarity(nextLevel);
        SpellRarity parchmentRarity = RainbowParchmentItem.getSpellRarity(right);

        BenthosBathos.LOGGER.info("RainbowParchment check -> spell={}, level={}->{}, required={}, parchment={}",
                spellData.getSpell().getSpellId(), currentLevel, nextLevel, requiredRarity, parchmentRarity);

        if (requiredRarity == parchmentRarity) {
            ItemStack result = left.copyWithCount(2);
            this.resultSlots.setItem(0, result);
            this.broadcastChanges();
            ci.cancel();
        }
    }

    @Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
    private void bb$allowPickupRainbowParchmentResult(Player player, boolean hasStack, CallbackInfoReturnable<Boolean> cir) {
        ItemStack left = this.inputSlots.getItem(0);
        ItemStack right = this.inputSlots.getItem(1);
        if (hasStack && left.getItem() instanceof Scroll && right.is(ModItems.RAINBOW_PARCHMENT.get())) {
            cir.setReturnValue(true);
        }
    }
}