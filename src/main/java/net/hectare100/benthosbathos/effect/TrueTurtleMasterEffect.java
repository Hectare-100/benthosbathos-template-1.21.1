package net.hectare100.benthosbathos.effect;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class TrueTurtleMasterEffect extends MobEffect {
    private static final String NBT_STANCE_ACTIVE = "benthos_ttm_stance_active";
    private static final ResourceLocation SPEED_MODIFIER_ID =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "true_turtle_master_speed");
    private static final AttributeModifier SPEED_MODIFIER =
            new AttributeModifier(SPEED_MODIFIER_ID, -0.80, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

    public TrueTurtleMasterEffect() {
        super(MobEffectCategory.BENEFICIAL, 0x2E8B57);
    }

    public static boolean isStanceActive(LivingEntity entity) {
        return entity.hasEffect(ModEffects.TRUE_TURTLE_MASTER)
                && entity.getPersistentData().getBoolean(NBT_STANCE_ACTIVE);
    }

    public static void setStanceActive(LivingEntity entity, boolean active) {
        entity.getPersistentData().putBoolean(NBT_STANCE_ACTIVE, active);
        AttributeInstance speedAttr = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speedAttr != null) {
            if (active && entity.hasEffect(ModEffects.TRUE_TURTLE_MASTER)) {
                if (!speedAttr.hasModifier(SPEED_MODIFIER_ID)) {
                    speedAttr.addTransientModifier(SPEED_MODIFIER);
                }
            } else {
                speedAttr.removeModifier(SPEED_MODIFIER_ID);
            }
        }
    }

    // アクティブ中のみ耐性 III 相当（BYPASSES_RESISTANCE 以外の被ダメージを 60% 軽減）
    @SubscribeEvent
    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity entity = event.getEntity();
        if (isStanceActive(entity) && !event.getSource().is(DamageTypeTags.BYPASSES_RESISTANCE)) {
            event.setAmount(event.getAmount() * 0.40f);
        }
    }
}