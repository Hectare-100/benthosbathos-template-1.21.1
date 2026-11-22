package net.hectare100.benthosbathos.client;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.PhantasmalJellyfishEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class PhantasmalJellyfishModel extends GeoModel<PhantasmalJellyfishEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "geo/phantasmal_jellyfish.geo.json");
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "textures/entity/phantasmal_jellyfish.png");
    private static final ResourceLocation ANIMATION =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "animations/phantasmal_jellyfish.animation.json");

    @Override
    public ResourceLocation getModelResource(PhantasmalJellyfishEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(PhantasmalJellyfishEntity animatable) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(PhantasmalJellyfishEntity animatable) {
        return ANIMATION;
    }
}