package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.magic.SpellSelectionManager;
import io.redspace.ironsspellbooks.api.spells.*;
import io.redspace.ironsspellbooks.api.util.Utils;
import io.redspace.ironsspellbooks.capabilities.magic.PlayerCooldowns;
import io.redspace.ironsspellbooks.capabilities.magic.TargetEntityCastData;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.PhantasmalJellyfishEntity;
import net.hectare100.benthosbathos.registry.ModSchools;
import net.hectare100.benthosbathos.registry.ModSpells;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.List;
import java.util.Optional;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class PhantasmalLightAxisSpell extends AbstractSpell {
    private final ResourceLocation spellId = ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "phantasmal_light_axis");

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.EPIC)
            .setSchoolResource(ModSchools.BENTHOS_BATHOS.getId())
            .setMaxLevel(5)
            .setCooldownSeconds(22)
            .build();

    public PhantasmalLightAxisSpell() {
        this.baseManaCost = 60;
        this.manaCostPerLevel = 20;
        this.baseSpellPower = 1;
        this.spellPowerPerLevel = 1;
        this.castTime = 25; // 1.25秒（25tick）のロックオンチャージ詠唱
    }

    @Override
    public boolean allowCrafting() {
        return true;
    }

    @Override
    public SchoolType getSchoolType() {
        return ModSchools.BENTHOS_BATHOS.get();
    }

    @Override
    public ResourceLocation getSpellResource() {
        return spellId;
    }

    @Override
    public DefaultConfig getDefaultConfig() {
        return defaultConfig;
    }

    @Override
    public CastType getCastType() {
        return CastType.LONG;
    }

    @Override
    public Optional<SoundEvent> getCastStartSound() {
        return Optional.of(SoundEvents.AMETHYST_BLOCK_CHIME);
    }

    @Override
    public Optional<SoundEvent> getCastFinishSound() {
        return Optional.of(SoundEvents.BEACON_POWER_SELECT);
    }

    // ロックオン必須：視線先に対象がいなければ詠唱を開始しない
    @Override
    public boolean checkPreCastConditions(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData) {
        return Utils.preCastTargetHelper(level, entity, playerMagicData, this, 32, 0.35f);
    }

    // チャージ中：毎tickロックオン対象が生きているか監視し、途中でいなくなったら安全にキャンセル[cite: 1]
    @Override
    public void onServerCastTick(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData) {
        super.onServerCastTick(level, spellLevel, entity, playerMagicData);
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }

        LivingEntity target = null;
        if (playerMagicData.getAdditionalCastData() instanceof TargetEntityCastData targetData) {
            target = targetData.getTarget(serverLevel);
        }

        if (target == null || !target.isAlive() || target.isRemoved()) {
            if (entity instanceof ServerPlayer serverPlayer) {
                serverPlayer.displayClientMessage(
                        Component.translatable("ui.irons_spellbooks.cast_error_target").withStyle(ChatFormatting.RED),
                        true
                );
                Utils.serverSideCancelCast(serverPlayer);
            }
        }
    }

    // クールダウン経過後の通常使用時：残存している自分の海月すべてにもターゲットを再設定したうえで新規召喚を行う
    @Override
    public void onCast(Level level, int spellLevel, LivingEntity entity, CastSource castSource, MagicData playerMagicData) {
        if (level instanceof ServerLevel serverLevel
                && playerMagicData.getAdditionalCastData() instanceof TargetEntityCastData targetData) {

            LivingEntity target = targetData.getTarget(serverLevel);
            if (target != null && target.isAlive() && !target.isRemoved()) {
                // 既にフィールドに残存している自分の海月すべてに新しいターゲットを再設定
                List<PhantasmalJellyfishEntity> existingJellyfish = serverLevel.getEntitiesOfClass(
                        PhantasmalJellyfishEntity.class,
                        entity.getBoundingBox().inflate(96.0),
                        jelly -> jelly.isAlive() && entity.getUUID().equals(jelly.getOwnerUUID())
                );
                for (PhantasmalJellyfishEntity existing : existingJellyfish) {
                    existing.assignNewTarget(target);
                }

                int count = getSummonCount(spellLevel);
                int durationTicks = getDurationTicks(spellLevel);
                float maxHp = getJellyfishMaxHp(spellLevel);
                float beamDamage = getBeamDamagePerHit(spellLevel, entity);

                // プレイヤーの足元（entity.getY()）を底面基準とした一定範囲に一斉召喚
                double spawnWidth = 4.5;
                double spawnHeight = 2.4;
                RandomSource random = entity.getRandom();

                for (int i = 0; i < count; i++) {
                    double offsetX = (random.nextDouble() - 0.5) * spawnWidth;
                    double offsetY = random.nextDouble() * spawnHeight;
                    double offsetZ = (random.nextDouble() - 0.5) * spawnWidth;

                    // 3倍サイズの海月が術者に重なりすぎないよう最低1.5mは外側へ寄せる
                    double horizDist = Math.sqrt(offsetX * offsetX + offsetZ * offsetZ);
                    if (horizDist < 1.5) {
                        double angle = (2.0 * Math.PI * i) / count + random.nextDouble() * 0.5;
                        offsetX = Math.cos(angle) * 1.8;
                        offsetZ = Math.sin(angle) * 1.8;
                    }

                    double spawnX = entity.getX() + offsetX;
                    double spawnY = entity.getY() + offsetY;
                    double spawnZ = entity.getZ() + offsetZ;

                    Vec3 outwardDir = new Vec3(offsetX, 0.0, offsetZ);

                    PhantasmalJellyfishEntity jellyfish = new PhantasmalJellyfishEntity(
                            level,
                            entity,
                            target,
                            maxHp,
                            beamDamage,
                            durationTicks,
                            i,
                            outwardDir
                    );
                    jellyfish.setPos(spawnX, spawnY, spawnZ);
                    level.addFreshEntity(jellyfish);

                    serverLevel.sendParticles(ParticleTypes.END_ROD,
                            spawnX, spawnY + 1.2, spawnZ,
                            14, 0.6, 0.6, 0.6, 0.05);
                }

                level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                        SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.PLAYERS, 1.0f, 1.3f);
            }
        }

        super.onCast(level, spellLevel, entity, castSource, playerMagicData);
    }

    // クールダウン中に魔法を使おうと試みた場合：召喚せずにターゲットの再設定として起動する
    @SubscribeEvent
    public static void onRightClickDuringCooldown(PlayerInteractEvent.RightClickItem event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof ServerPlayer serverPlayer)) {
            return;
        }

        AbstractSpell lightAxisSpell = ModSpells.PHANTASMAL_LIGHT_AXIS.get();
        MagicData magicData = MagicData.getPlayerMagicData(serverPlayer);
        PlayerCooldowns cooldowns = magicData.getPlayerCooldowns();

        if (!cooldowns.isOnCooldown(lightAxisSpell)) {
            return;
        }

        var selection = new SpellSelectionManager(serverPlayer).getSelection();
        if (selection == null || selection.spellData.getSpell() != lightAxisSpell) {
            return;
        }

        ServerLevel serverLevel = serverPlayer.serverLevel();
        List<PhantasmalJellyfishEntity> activeJellyfish = serverLevel.getEntitiesOfClass(
                PhantasmalJellyfishEntity.class,
                serverPlayer.getBoundingBox().inflate(96.0),
                jelly -> jelly.isAlive() && serverPlayer.getUUID().equals(jelly.getOwnerUUID())
        );

        if (activeJellyfish.isEmpty()) {
            return;
        }

        HitResult hit = Utils.raycastForEntity(serverLevel, serverPlayer, 32.0f, true, 0.6f);
        if (hit instanceof EntityHitResult entityHit) {
            Entity rawTarget = entityHit.getEntity();
            if (rawTarget instanceof LivingEntity newTarget
                    && newTarget != serverPlayer
                    && newTarget.isAlive()
                    && newTarget.isAttackable()
                    && !(newTarget instanceof PhantasmalJellyfishEntity jelly && serverPlayer.getUUID().equals(jelly.getOwnerUUID()))) {

                for (PhantasmalJellyfishEntity jelly : activeJellyfish) {
                    jelly.assignNewTarget(newTarget);
                }

                serverLevel.playSound(null, serverPlayer.getX(), serverPlayer.getY(), serverPlayer.getZ(),
                        SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.9f, 1.5f);
                serverPlayer.displayClientMessage(
                        Component.literal("光軸の照準を再設定: ").withStyle(ChatFormatting.AQUA)
                                .append(newTarget.getDisplayName().copy().withStyle(ChatFormatting.WHITE)),
                        true
                );
                event.setCanceled(true);
            }
        }
    }

    // --- 数値計算ヘルパー ---

    // 召喚体数（Lv1: 1体 ～ Lv5: 5体）
    private int getSummonCount(int spellLevel) {
        return spellLevel;
    }

    // 持続時間（Lv1: 15秒=300t ～ Lv5: 30秒=600t）
    private int getDurationTicks(int spellLevel) {
        return 300 + (spellLevel - 1) * 75;
    }

    // 海月の最大体力（Lv1: 16.0 ～ Lv5: 32.0）
    private float getJellyfishMaxHp(int spellLevel) {
        return 16.0f + (spellLevel - 1) * 4.0f;
    }

    // ビーム多段ダメージ（0.25秒ごとの単発威力 × ベントス魔法威力倍率）
    private float getBeamDamagePerHit(int spellLevel, LivingEntity entity) {
        float baseDamage = 1.5f + (spellLevel - 1) * 0.4f;
        float powerMultiplier = getSpellPower(spellLevel, entity) / (float) spellLevel;
        return baseDamage * Math.max(0.1f, powerMultiplier);
    }

    @Override
    public List<MutableComponent> getUniqueInfo(int spellLevel, LivingEntity caster) {
        return List.of(
                Component.translatable("ui.irons_spellbooks.damage", Utils.stringTruncation(getBeamDamagePerHit(spellLevel, caster), 1)),
                Component.literal("召喚数: " + getSummonCount(spellLevel) + " 体"),
                Component.literal("海月HP: " + Utils.stringTruncation(getJellyfishMaxHp(spellLevel), 0)),
                Component.translatable("ui.irons_spellbooks.effect_length", Utils.timeFromTicks(getDurationTicks(spellLevel), 1))
        );
    }
}