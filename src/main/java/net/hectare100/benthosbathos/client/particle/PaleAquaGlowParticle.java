package net.hectare100.benthosbathos.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;

public class PaleAquaGlowParticle extends TextureSheetParticle {

    private final SpriteSet sprites;
    private final float initialQuadSize;

    protected PaleAquaGlowParticle(ClientLevel level, double x, double y, double z,
                                   double xd, double yd, double zd, SpriteSet sprites) {
        super(level, x, y, z, xd, yd, zd);
        this.sprites = sprites;
        this.xd = xd;
        this.yd = yd;
        this.zd = zd;
        this.friction = 0.86f;
        this.gravity = 0.0f;
        this.lifetime = 14 + this.random.nextInt(8);
        this.initialQuadSize = 0.16f + this.random.nextFloat() * 0.12f;
        this.quadSize = this.initialQuadSize;

        // 淡い水色 (Pale Aqua)
        this.rCol = 0.54f + this.random.nextFloat() * 0.08f;
        this.gCol = 0.93f + this.random.nextFloat() * 0.06f;
        this.bCol = 1.00f;
        this.alpha = 0.95f;

        this.setSpriteFromAge(sprites);
    }

    @Override
    public void tick() {
        super.tick();
        this.setSpriteFromAge(this.sprites);
        float progress = (float) this.age / (float) Math.max(1, this.lifetime);
        this.alpha = Mth.clamp(1.0f - (float) Math.pow(progress, 1.4), 0.0f, 1.0f);
        this.quadSize = this.initialQuadSize * (1.0f - progress * 0.45f);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    @Override
    protected int getLightColor(float partialTick) {
        // 暗闇でも最大輝度で発光する
        return LightTexture.FULL_BRIGHT;
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level,
                                       double x, double y, double z,
                                       double xd, double yd, double zd) {
            return new PaleAquaGlowParticle(level, x, y, z, xd, yd, zd, this.sprites);
        }
    }
}