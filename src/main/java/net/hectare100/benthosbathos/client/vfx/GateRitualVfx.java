package net.hectare100.benthosbathos.client.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import team.lodestar.lodestone.handlers.ScreenshakeHandler;
import team.lodestar.lodestone.systems.easing.Easing;
import team.lodestar.lodestone.systems.screenshake.ScreenshakeInstance;

import java.util.Optional;

public class GateRitualVfx {

    // オリジナルの黒と紫の火の粉・エネルギー粒子パレット
    private static final DustParticleOptions VIVID_PURPLE_SPARK =
            new DustParticleOptions(new Vector3f(0.64F, 0.14F, 0.98F), 1.05F);
    private static final DustParticleOptions DEEP_VIOLET_MIST =
            new DustParticleOptions(new Vector3f(0.28F, 0.04F, 0.54F), 1.55F);
    private static final DustParticleOptions PITCH_BLACK_SPARK =
            new DustParticleOptions(new Vector3f(0.02F, 0.01F, 0.04F), 1.15F);
    private static final DustParticleOptions ABYSS_BLACK_VEIL =
            new DustParticleOptions(new Vector3f(0.04F, 0.02F, 0.07F), 1.90F);
    private static final DustParticleOptions DISTORTION_LENS_SPARK =
            new DustParticleOptions(new Vector3f(0.76F, 0.38F, 1.00F), 1.35F);

    /**
     * 第1段階：黒と紫の火の粉が渦を巻きながらコアへ集まる
     */
    public static void spawnGatheringVfx(Level level, Vec3 coreCenter, float progress) {
        RandomSource random = level.random;

        int spiralArms = 4;
        int embersPerArm = 5 + (int) (progress * 4);
        double baseSpin = (level.getGameTime() * 0.25) + (progress * 5.0);

        for (int arm = 0; arm < spiralArms; arm++) {
            double armBaseAngle = baseSpin + (Math.PI * 2.0 * arm / spiralArms);

            for (int i = 0; i < embersPerArm; i++) {
                double t = random.nextDouble();
                double radius = 1.5 + t * (10.5 - progress * 2.5);
                double spiralTwist = (1.0 - t) * 2.6 + (random.nextDouble() - 0.5) * 0.45;
                double angle = armBaseAngle + spiralTwist;

                double offsetX = Math.cos(angle) * radius;
                double offsetZ = Math.sin(angle) * radius;
                double offsetY = (random.nextDouble() - 0.42) * (1.0 + t * 3.8);

                double px = coreCenter.x + offsetX;
                double py = coreCenter.y + offsetY;
                double pz = coreCenter.z + offsetZ;

                double horizLen = Math.max(0.001, Math.sqrt(offsetX * offsetX + offsetZ * offsetZ));
                double radialInX = -offsetX / horizLen;
                double radialInZ = -offsetZ / horizLen;
                double tangentX = -radialInZ;
                double tangentZ = radialInX;

                double swirlSpeed = 0.28 + (1.0 - t) * 0.34 + progress * 0.16;
                double pullSpeed = 0.20 + (1.0 - t) * 0.24 + progress * 0.14;

                double vx = radialInX * pullSpeed + tangentX * swirlSpeed + (random.nextDouble() - 0.5) * 0.05;
                double vy = (random.nextDouble() - 0.35) * 0.06 - (offsetY * 0.09);
                double vz = radialInZ * pullSpeed + tangentZ * swirlSpeed + (random.nextDouble() - 0.5) * 0.05;

                int roll = (arm + i + random.nextInt(3)) % 3;
                if (roll == 0) {
                    level.addParticle(VIVID_PURPLE_SPARK, true, px, py, pz, vx, vy, vz);
                } else if (roll == 1) {
                    level.addParticle(PITCH_BLACK_SPARK, true, px, py, pz, vx, vy, vz);
                } else {
                    level.addParticle(DEEP_VIOLET_MIST, true, px, py, pz, vx, vy, vz);
                }
            }
        }
    }

    /**
     * 第2段階：ビーコンビーム上昇＆拡散中の演出
     */
    public static void triggerBeamRiseScreenshake(BlockPos origin) {
        float falloff = getDistanceFalloff(origin, 48.0);
        if (falloff <= 0.0F) return;

        ScreenshakeHandler.addScreenshake(
                new ScreenshakeInstance(
                        50,
                        0.30F * falloff,
                        0.65F * falloff,
                        0.15F * falloff,
                        Easing.SINE_IN,
                        Easing.QUAD_OUT,
                        48.0F,
                        Optional.empty()
                )
        );
    }

    public static void spawnBeamAscendVfx(Level level, BlockPos origin, float beamProgress) {
        RandomSource random = level.random;
        double ox = origin.getX() + 0.5;
        double oy = origin.getY() + 0.3;
        double oz = origin.getZ() + 0.5;

        double spread = beamProgress < 0.55F ? 0.8 : 0.8 + ((beamProgress - 0.55F) / 0.45F) * 5.0;

        for (int i = 0; i < 16; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double r = random.nextDouble() * spread;
            double px = ox + Math.cos(angle) * r;
            double py = oy + random.nextDouble() * 18.0;
            double pz = oz + Math.sin(angle) * r;

            double outVx = beamProgress >= 0.55F ? Math.cos(angle) * 0.16 : -Math.sin(angle) * 0.08;
            double outVz = beamProgress >= 0.55F ? Math.sin(angle) * 0.16 : Math.cos(angle) * 0.08;
            double upVy = 0.45 + random.nextDouble() * 0.55;

            level.addParticle((i % 2 == 0) ? VIVID_PURPLE_SPARK : PITCH_BLACK_SPARK, true, px, py, pz, outVx, upVy, outVz);
        }
    }

    /**
     * 第3段階：空間をゆがめる衝撃波の画面揺れ＆屈折波紋粒子
     */
    public static void triggerSpatialShockwaveScreenshake(BlockPos origin) {
        float falloff = getDistanceFalloff(origin, 58.0);
        if (falloff <= 0.0F) return;

        ScreenshakeHandler.addScreenshake(
                new ScreenshakeInstance(
                        24,
                        1.65F * falloff,
                        0.90F * falloff,
                        0.0F,
                        Easing.EXPO_OUT,
                        Easing.QUAD_IN,
                        58.0F,
                        Optional.empty()
                )
        );
    }

    public static void spawnSpatialShockwaveVfx(Level level, BlockPos origin, double waveRadius, float shockProgress) {
        RandomSource random = level.random;
        double ox = origin.getX() + 0.5;
        double oy = origin.getY() + 0.45;
        double oz = origin.getZ() + 0.5;

        int ringCount = Math.max(24, (int) (waveRadius * 2.2));
        for (int i = 0; i < ringCount; i++) {
            double angle = (Mth.TWO_PI * i / ringCount) + random.nextDouble() * 0.12;
            // 衝撃波の厚みに合わせて前後・上下にわずかにゆらぎを持たせる
            double rJitter = waveRadius + (random.nextDouble() - 0.5) * 1.4;
            double px = ox + Math.cos(angle) * rJitter;
            double pz = oz + Math.sin(angle) * rJitter;
            double py = oy + Math.sin(angle * 4.0 + shockProgress * 12.0) * 0.55 + random.nextDouble() * 0.8;

            double outSpeed = 0.35 * (1.0 - shockProgress * 0.5);
            double vx = Math.cos(angle) * outSpeed;
            double vz = Math.sin(angle) * outSpeed;

            DustParticleOptions p = switch (i % 3) {
                case 0 -> DISTORTION_LENS_SPARK;
                case 1 -> PITCH_BLACK_SPARK;
                default -> DEEP_VIOLET_MIST;
            };
            level.addParticle(p, true, px, py, pz, vx, 0.03, vz);
        }
    }

    /**
     * 第4段階：拡散する放射状の亀裂から真上（約2マス）へ立ち昇るオリジナルの黒紫エネルギー粒子
     */
    public static void spawnFissureLightWallVfx(Level level, BlockPos origin, double crackRadius, float fissureProgress) {
        RandomSource random = level.random;
        double ox = origin.getX() + 0.5;
        double oy = origin.getY() + 0.10;
        double oz = origin.getZ() + 0.5;

        int rayCount = 18;
        for (int i = 0; i < rayCount; i++) {
            boolean isLong = (i % 2 == 0);
            double rayAngle = (Mth.TWO_PI * i) / rayCount;
            double rayReach = isLong ? crackRadius : crackRadius * 0.55;
            if (rayReach <= 2.0) continue;

            for (int p = 0; p < 3; p++) {
                double distAlong = 2.0 + random.nextDouble() * (rayReach - 2.0);
                double jitterSide = (random.nextDouble() - 0.5) * 0.40;
                double dirX = Math.cos(rayAngle);
                double dirZ = Math.sin(rayAngle);

                double px = ox + dirX * distAlong - dirZ * jitterSide;
                double pz = oz + dirZ * distAlong + dirX * jitterSide;
                double py = oy + random.nextDouble() * 1.8;

                double upSpeed = 0.14 + random.nextDouble() * 0.18;
                int kind = (i + p + random.nextInt(4)) % 4;
                DustParticleOptions particle = switch (kind) {
                    case 0 -> VIVID_PURPLE_SPARK;
                    case 1 -> PITCH_BLACK_SPARK;
                    case 2 -> DEEP_VIOLET_MIST;
                    default -> ABYSS_BLACK_VEIL;
                };

                level.addParticle(particle, true, px, py, pz, 0.0, upSpeed, 0.0);
            }
        }

        if (fissureProgress <= 0.90F) {
            int tipSparks = Math.max(16, (int) (crackRadius * 1.2));
            for (int i = 0; i < tipSparks; i++) {
                double angle = (Mth.TWO_PI * i / tipSparks) + random.nextDouble() * 0.16;
                double px = ox + Math.cos(angle) * crackRadius;
                double pz = oz + Math.sin(angle) * crackRadius;

                level.addParticle(
                        (i % 2 == 0) ? VIVID_PURPLE_SPARK : PITCH_BLACK_SPARK,
                        true,
                        px, oy + 0.1, pz,
                        Math.cos(angle) * 0.10, 0.12 + random.nextDouble() * 0.14, Math.sin(angle) * 0.10
                );
            }
        }
    }

    private static float getDistanceFalloff(BlockPos origin, double maxDist) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return 0.0F;
        double dist = mc.player.position().distanceTo(Vec3.atCenterOf(origin));
        if (dist > maxDist) return 0.0F;
        return (float) Math.max(0.0, 1.0 - (dist / maxDist));
    }
}