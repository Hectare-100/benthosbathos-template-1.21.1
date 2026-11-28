package net.hectare100.benthosbathos.client.model;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class InnocentAbyssModel extends GeoModel<InnocentAbyssEntity> {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "geo/innocent_abyss.geo.json");
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "textures/entity/innocent_abyss.png");
    private static final ResourceLocation ANIMATION =
            ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "animations/innocent_abyss.animation.json");

    @Override
    public ResourceLocation getModelResource(InnocentAbyssEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(InnocentAbyssEntity animatable) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(InnocentAbyssEntity animatable) {
        return ANIMATION;
    }
}