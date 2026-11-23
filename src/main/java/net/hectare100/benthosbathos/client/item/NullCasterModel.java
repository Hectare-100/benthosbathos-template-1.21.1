package net.hectare100.benthosbathos.client.item;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.item.NullCasterItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class NullCasterModel extends GeoModel<NullCasterItem> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "geo/null_caster.geo.json");
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "textures/item/null_caster.png");
    private static final ResourceLocation ANIMATION =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "animations/null_caster.animation.json");

    @Override
    public ResourceLocation getModelResource(NullCasterItem animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(NullCasterItem animatable) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(NullCasterItem animatable) {
        return ANIMATION;
    }
}