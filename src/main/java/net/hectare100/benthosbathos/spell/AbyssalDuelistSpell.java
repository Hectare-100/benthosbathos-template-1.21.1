package net.hectare100.benthosbathos.spell;

import io.redspace.ironsspellbooks.api.config.DefaultConfig;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.spells.*;
import io.redspace.ironsspellbooks.api.util.Utils;
import io.redspace.ironsspellbooks.capabilities.magic.MagicManager;
import io.redspace.ironsspellbooks.capabilities.magic.TargetEntityCastData;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.entity.SwordfishDuelistEntity;
import net.hectare100.benthosbathos.registry.ModSchools;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import io.redspace.ironsspellbooks.api.magic.MagicHelper;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class AbyssalDuelistSpell extends AbstractSpell {
    private final ResourceLocation spellId = ResourceLocation.fromNamespaceAndPath(BenthosBathos.MODID, "abyssal_duelist");

    // 1秒（20tick）おきの順次召喚を管理するキュー
    private static final Map<UUID, PendingDuelistBatch> PENDING_SUMMONS = new ConcurrentHashMap<>();

    private final DefaultConfig defaultConfig = new DefaultConfig()
            .setMinRarity(SpellRarity.RARE)
            .setSchoolResource(ModSchools.BENTHOS_BATHOS.getId())
            .setMaxLevel(7)
            .setCooldownSeconds(16)
            .build();

    public AbyssalDuelistSpell() {
        this.baseManaCost = 45;
        this.manaCostPerLevel = 15;
        this.baseSpellPower = 1;
        this.spellPowerPerLevel = 1;
        this.castTime = 20; // 1.0秒（20tick）のロックオンチャージ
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
        return Optional.of(SoundEvents.TRIDENT_THUNDER.value());
    }

    @Override
    public Optional<SoundEvent> getCastFinishSound() {
        return Optional.empty();
    }

    // 詠唱開始前：視線先の対象をロックオン（対象がいなければ詠唱を開始しない）
    @Override
    public boolean checkPreCastConditions(Level level, int spellLevel, LivingEntity entity, MagicData playerMagicData) {
        return Utils.preCastTargetHelper(level, entity, playerMagicData, this, 32, 0.35f);
    }

    // チャージ中：毎tickロックオン対象が生きているか監視し、途中でいなくなったら安全にキャンセル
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
                // サーバー側から安全に詠唱をキャンセル
                Utils.serverSideCancelCast(serverPlayer);
            }
        }
    }

    // チャージ完了時：1体目を即召喚し、残り（spellLevel - 1体）を1秒おき順次召喚キューへ登録
    @Override
    public void onCast(Level level, int spellLevel, LivingEntity entity, CastSource castSource, MagicData playerMagicData) {
        if (level instanceof ServerLevel serverLevel
                && playerMagicData.getAdditionalCastData() instanceof TargetEntityCastData targetData) {

            LivingEntity target = targetData.getTarget(serverLevel);
            if (target != null && target.isAlive() && !target.isRemoved()) {
                int totalCount = getSummonCount(spellLevel);
                int maxTackles = getTackleCount(spellLevel);
                float damage = getTackleDamage(spellLevel, entity);

                // 1体目を即座に出撃させる
                spawnSingleDuelist(serverLevel, entity, target, damage, maxTackles, 0);

                // 2体目以降がある場合は20tick（1秒）間隔の順次召喚キューに登録
                if (totalCount > 1) {
                    PENDING_SUMMONS.put(entity.getUUID(), new PendingDuelistBatch(
                            serverLevel.dimension(),
                            target.getUUID(),
                            totalCount - 1,
                            20,
                            damage,
                            maxTackles,
                            1
                    ));
                }
            }
        }

        super.onCast(level, spellLevel, entity, castSource, playerMagicData);
    }

    // サーバーティック処理：チャージ完了後の「1秒おき順次召喚」と対象消失時の自動キャンセル
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING_SUMMONS.isEmpty()) {
            return;
        }

        MinecraftServer server = event.getServer();
        var iterator = PENDING_SUMMONS.entrySet().iterator();

        while (iterator.hasNext()) {
            Map.Entry<UUID, PendingDuelistBatch> entry = iterator.next();
            UUID casterUUID = entry.getKey();
            PendingDuelistBatch batch = entry.getValue();

            ServerLevel level = server.getLevel(batch.dimension);
            if (level == null) {
                iterator.remove();
                continue;
            }

            // 術者とターゲットの生存・同一ディメンションを厳密チェック（いなければnullを出さず即キャンセル）
            Entity casterEntity = level.getEntity(casterUUID);
            Entity targetEntity = level.getEntity(batch.targetUUID);

            if (!(casterEntity instanceof LivingEntity caster) || !caster.isAlive() || caster.isRemoved()
                    || !(targetEntity instanceof LivingEntity target) || !target.isAlive() || target.isRemoved()) {
                iterator.remove();
                continue;
            }

            batch.ticksUntilNext--;
            if (batch.ticksUntilNext <= 0) {
                spawnSingleDuelist(level, caster, target, batch.damage, batch.maxTackles, batch.spawnedIndex);
                batch.spawnedIndex++;
                batch.remainingCount--;

                if (batch.remainingCount <= 0) {
                    iterator.remove();
                } else {
                    batch.ticksUntilNext = 20; // 次の1体まで1秒（20tick）待機
                }
            }
        }
    }

    // メカジキ1体を術者の周囲から出撃させる
    private static void spawnSingleDuelist(ServerLevel level, LivingEntity caster, LivingEntity target, float damage, int maxTackles, int index) {
        RandomSource random = caster.getRandom();
        Vec3 look = caster.getLookAngle();
        Vec3 flatLook = new Vec3(look.x, 0.0, look.z);
        if (flatLook.lengthSqr() < 1.0E-4) {
            flatLook = Vec3.directionFromRotation(0.0f, caster.getYRot());
        } else {
            flatLook = flatLook.normalize();
        }
        Vec3 right = new Vec3(-flatLook.z, 0.0, flatLook.x);

        // 出撃番号ごとに左右交互・やや上空の扇状位置から出現させる
        double sideSign = (index % 2 == 0) ? 1.0 : -1.0;
        double sideOffset = sideSign * (1.4 + random.nextDouble() * 1.4);
        double heightOffset = 1.0 + random.nextDouble() * 1.5;
        double backOffset = -0.8 - random.nextDouble() * 0.8;

        Vec3 spawnPos = new Vec3(caster.getX(), caster.getY() + heightOffset, caster.getZ())
                .add(right.scale(sideOffset))
                .add(flatLook.scale(backOffset));

        SwordfishDuelistEntity duelist = new SwordfishDuelistEntity(level, caster, target, damage, maxTackles);
        duelist.setPos(spawnPos.x, spawnPos.y, spawnPos.z);

        // 初速をターゲット方向へ軽く向けて滑らかに発進させる
        Vec3 initialDir = target.getBoundingBox().getCenter().subtract(spawnPos).normalize();
        duelist.setDeltaMovement(initialDir.scale(0.55));

        level.addFreshEntity(duelist);
        level.playSound(null, spawnPos.x, spawnPos.y, spawnPos.z,
                SoundEvents.DOLPHIN_SPLASH, SoundSource.PLAYERS, 0.7f, 1.15f + random.nextFloat() * 0.2f);
    }

    // --- 数値計算ヘルパー ---

    // 召喚体数（Lv1: 1体 ～ Lv7: 7体）
    private int getSummonCount(int spellLevel) {
        return spellLevel;
    }

    // タックル回数（floor(0.5 + レベル * 0.5) -> Lv1-2:1回, Lv3-4:2回, Lv5-6:3回, Lv7:4回）
    private int getTackleCount(int spellLevel) {
        return (int) Math.floor(0.5 + spellLevel * 0.5);
    }

    // 単発タックルダメージ（無補正 Lv1: 8.0 ～ Lv7: 14.0 に魔法威力倍率を乗算）
    private float getTackleDamage(int spellLevel, LivingEntity entity) {
        float baseDamage = 7.0f + spellLevel * 1.0f;
        float powerMultiplier = getSpellPower(spellLevel, entity) / (float) spellLevel;
        return baseDamage * Math.max(0.1f, powerMultiplier);
    }

    @Override
    public List<MutableComponent> getUniqueInfo(int spellLevel, LivingEntity caster) {
        return List.of(
                Component.translatable("ui.irons_spellbooks.damage", Utils.stringTruncation(getTackleDamage(spellLevel, caster), 1)),
                Component.literal("召喚数: " + getSummonCount(spellLevel) + " 体（1秒間隔）"),
                Component.literal("突撃回数: 各 " + getTackleCount(spellLevel) + " 回")
        );
    }

    private static class PendingDuelistBatch {
        final ResourceKey<Level> dimension;
        final UUID targetUUID;
        int remainingCount;
        int ticksUntilNext;
        final float damage;
        final int maxTackles;
        int spawnedIndex;

        PendingDuelistBatch(ResourceKey<Level> dimension, UUID targetUUID, int remainingCount, int ticksUntilNext, float damage, int maxTackles, int spawnedIndex) {
            this.dimension = dimension;
            this.targetUUID = targetUUID;
            this.remainingCount = remainingCount;
            this.ticksUntilNext = ticksUntilNext;
            this.damage = damage;
            this.maxTackles = maxTackles;
            this.spawnedIndex = spawnedIndex;
        }
    }
}