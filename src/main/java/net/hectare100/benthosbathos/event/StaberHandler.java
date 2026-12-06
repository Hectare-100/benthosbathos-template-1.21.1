package net.hectare100.benthosbathos.event;

import io.redspace.ironsspellbooks.api.registry.AttributeRegistry;
import io.redspace.ironsspellbooks.damage.DamageSources;
import io.redspace.ironsspellbooks.damage.ISSDamageTypes;
import io.redspace.ironsspellbooks.registries.SoundRegistry;
import io.redspace.ironsspellbooks.util.ParticleHelper;
import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.item.StaberItem;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.joml.Vector3f;

import java.util.*;

@EventBusSubscriber(modid = BenthosBathos.MODID)
public class StaberHandler {

    // PersistentData キー
    private static final String KEY_THRUST_TICKS = "bb_staber_thrust_ticks";
    private static final String KEY_THRUST_NO_FALL = "bb_staber_no_fall";
    private static final String KEY_PACT_SOURCE_UUID = "bb_blood_pact_source";
    private static final String KEY_PACT_EXPIRE_TIME = "bb_blood_pact_expire";
    private static final String KEY_PACT_TRIGGERED = "bb_blood_pact_triggered";

    // サクリファイス風の濃血霧パーティクル
    private static final DustParticleOptions SACRIFICE_BLOOD_MIST = new DustParticleOptions(new Vector3f(0.55F, 0.02F, 0.02F), 1.6F);

    // 1回の突進で同じ敵に多段ヒットしないための記録
    private static final Map<UUID, Set<Integer>> THRUST_HIT_ENTITIES = new HashMap<>();

    public static final int BLOOD_PACT_DURATION = 20 * 30;        // 30秒 (600 tick)
    public static final int BLOOD_TIDE_DURATION = 20 * 30;        // 30秒 (600 tick)
    public static final double HOSTILE_DETECT_RADIUS = 24.0D;     // 敵対モブ検知 24ブロック

    /**
     * 突進刺突の開始登録
     */
    public static void startThrustDash(ServerPlayer player) {
        player.getPersistentData().putInt(KEY_THRUST_TICKS, 8); // 0.4秒間突進判定を有効化
        player.getPersistentData().putInt(KEY_THRUST_NO_FALL, 40);
        THRUST_HIT_ENTITIES.put(player.getUUID(), new HashSet<>());
    }

    /**
     * プレイヤー毎ティック処理：突進当たり判定・『満ちる血潮』中の持ち物ロック・敵検知音
     */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        ServerLevel level = serverPlayer.serverLevel();

        // 1. 突進中の刺突判定
        int thrustTicks = serverPlayer.getPersistentData().getInt(KEY_THRUST_TICKS);
        if (thrustTicks > 0) {
            serverPlayer.getPersistentData().putInt(KEY_THRUST_TICKS, thrustTicks - 1);
            performThrustHitCheck(serverPlayer, level);
            if (thrustTicks - 1 <= 0) {
                THRUST_HIT_ENTITIES.remove(serverPlayer.getUUID());
            }
        }

        int noFallTicks = serverPlayer.getPersistentData().getInt(KEY_THRUST_NO_FALL);
        if (noFallTicks > 0) {
            serverPlayer.getPersistentData().putInt(KEY_THRUST_NO_FALL, noFallTicks - 1);
            serverPlayer.fallDistance = 0.0F;
        }

        // 2. 『満ちる血潮』効果中の特殊制御
        if (serverPlayer.hasEffect(ModEffects.SWELLING_BLOOD_TIDE)) {
            if (serverPlayer.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.SURVIVAL) {
                enforceStaberOnlyLock(serverPlayer);
            }
            tickHostileRadarSound(serverPlayer, level);
        }
    }

    /**
     * 突進中の接触判定とダメージ・血の契約付与
     */
    private static void performThrustHitCheck(ServerPlayer player, ServerLevel level) {
        ItemStack mainHand = player.getMainHandItem();
        if (!(mainHand.getItem() instanceof StaberItem)) return;

        Set<Integer> hitSet = THRUST_HIT_ENTITIES.computeIfAbsent(player.getUUID(), k -> new HashSet<>());

        // ダメージ計算：武器攻撃力 × 1.25 × 血魔法強化倍率
        double baseAttack = player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        double bloodPower = player.getAttributeValue(AttributeRegistry.BLOOD_SPELL_POWER);
        float thrustDamage = (float) (baseAttack * 1.25D * bloodPower);

        Vec3 look = player.getLookAngle().normalize();
        AABB hitBox = player.getBoundingBox().inflate(1.1D).move(look.scale(0.85D));

        List<LivingEntity> targets = level.getEntitiesOfClass(
                LivingEntity.class,
                hitBox,
                e -> e.isAlive() && e != player && !e.isAlliedTo(player) && !hitSet.contains(e.getId())
        );

        for (LivingEntity target : targets) {
            hitSet.add(target.getId());

            boolean hurt = target.hurt(player.damageSources().playerAttack(player), thrustDamage);
            if (hurt) {
                // 刺突ノックバック＆血飛沫
                target.push(look.x * 0.45D, 0.22D, look.z * 0.45D);
                level.sendParticles(
                        ParticleHelper.BLOOD,
                        target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(),
                        18, 0.35, 0.4, 0.35, 0.1
                );
                level.playSound(null, target.getX(), target.getY(), target.getZ(),
                        SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1.0F, 0.85F);

                // 使用者に『渇望の契約者』が付与されている場合、対象へソースを紐づけた『血の契約』を付与
                if (player.hasEffect(ModEffects.THIRSTY_CONTRACTOR)) {
                    applyBloodPact(target, player, level);
                }
            }
        }
    }

    /**
     * 対象に攻撃者UUIDを紐づけた『血の契約』を30秒間付与
     */
    private static void applyBloodPact(LivingEntity target, Player source, ServerLevel level) {
        target.addEffect(new MobEffectInstance(
                ModEffects.BLOOD_PACT,
                BLOOD_PACT_DURATION,
                0,
                false,
                true,
                true
        ));
        var data = target.getPersistentData();
        data.putUUID(KEY_PACT_SOURCE_UUID, source.getUUID());
        data.putLong(KEY_PACT_EXPIRE_TIME, level.getGameTime() + BLOOD_PACT_DURATION);
        data.putBoolean(KEY_PACT_TRIGGERED, false);

        level.sendParticles(
                SACRIFICE_BLOOD_MIST,
                target.getX(), target.getY() + 0.15, target.getZ(),
                10, 0.3, 0.08, 0.3, 0.02
        );
    }

    /**
     * 『血の契約』を持つエンティティの経過監視：30秒経過時にサクリファイス効果を発動
     */
    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        if (!(target.level() instanceof ServerLevel level)) return;
        if (!target.isAlive()) return;

        var data = target.getPersistentData();
        if (!data.hasUUID(KEY_PACT_SOURCE_UUID) || data.getBoolean(KEY_PACT_TRIGGERED)) {
            return;
        }

        long expireTime = data.getLong(KEY_PACT_EXPIRE_TIME);
        if (level.getGameTime() >= expireTime) {
            data.putBoolean(KEY_PACT_TRIGGERED, true);
            triggerBloodPactExpiration(target, level, data.getUUID(KEY_PACT_SOURCE_UUID));
            data.remove(KEY_PACT_SOURCE_UUID);
            data.remove(KEY_PACT_EXPIRE_TIME);
            data.remove(KEY_PACT_TRIGGERED);
        }
    }

    /**
     * 30秒経過時のサクリファイス爆発：ISSサクリファイス同等のパーティクル＋最大HP10%の魔法ダメージ
     */
    private static void triggerBloodPactExpiration(LivingEntity target, ServerLevel level, UUID sourceUuid) {
        Player sourcePlayer = level.getServer().getPlayerList().getPlayer(sourceUuid);

        // ISSサクリファイス同等の血霧＆血飛沫パーティクル・爆発音
        level.sendParticles(
                SACRIFICE_BLOOD_MIST,
                target.getX(), target.getY() + 0.25, target.getZ(),
                28, 0.65, 0.25, 0.65, 0.04
        );
        level.sendParticles(
                ParticleHelper.BLOOD,
                target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(),
                36, 0.5, 0.5, 0.5, 0.15
        );
        level.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundRegistry.BLOOD_EXPLOSION.get(), SoundSource.PLAYERS, 1.0F, 1.0F);

        float damage = target.getMaxHealth() * 0.10F;
        Holder<DamageType> bloodType = DamageSources.get(level, ISSDamageTypes.BLOOD_MAGIC).typeHolder();
        DamageSource magicSource = (sourcePlayer != null)
                ? new DamageSource(bloodType, sourcePlayer)
                : new DamageSource(bloodType);

        target.hurt(magicSource, damage);
    }

    /**
     * モブ死亡時の処理：
     * 1) 『渇望の契約者』中に自分の『血の契約』付き敵を倒す → 『満ちる血潮』付与・重複（+30秒・最大3段階）
     * 2) ステイバーで敵を倒す → 自分以外の周囲モブに影響するサクリファイス効果を誘発
     */
    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel level)) return;

        // 1. 『血の契約』のソース確認
        var data = victim.getPersistentData();
        Player pactOwner = null;
        if (data.hasUUID(KEY_PACT_SOURCE_UUID)) {
            UUID sourceUuid = data.getUUID(KEY_PACT_SOURCE_UUID);
            pactOwner = level.getServer().getPlayerList().getPlayer(sourceUuid);
        }

        // キラー確認
        Player killerPlayer = null;
        if (event.getSource().getEntity() instanceof Player p) {
            killerPlayer = p;
        }

        // 契約主が『渇望の契約者』を持っている状態で、契約対象の敵が死亡した場合
        if (pactOwner != null && pactOwner.isAlive() && pactOwner.hasEffect(ModEffects.THIRSTY_CONTRACTOR)) {
            if (killerPlayer == null || killerPlayer.getUUID().equals(pactOwner.getUUID())) {
                grantOrStackSwellingBloodTide(pactOwner);
            }
        }

        // 2. ステイバーを手に持ってモブを倒したときのサクリファイス連鎖効果（自分以外の周囲モブに影響）
        if (killerPlayer != null && killerPlayer.getMainHandItem().getItem() instanceof StaberItem) {
            triggerKillSacrificeAura(victim, killerPlayer, level);
        }
    }

    /**
     * 『満ちる血潮』を付与（初回30秒 Lv.1 / 重複で +30秒延長＆最大3段階までレベル上昇）
     */
    private static void grantOrStackSwellingBloodTide(Player player) {
        MobEffectInstance current = player.getEffect(ModEffects.SWELLING_BLOOD_TIDE);
        int newDuration;
        int newAmplifier;

        if (current != null) {
            newDuration = current.getDuration() + BLOOD_TIDE_DURATION;
            newAmplifier = Math.min(2, current.getAmplifier() + 1); // 0=Lv1, 1=Lv2, 2=Lv3
        } else {
            newDuration = BLOOD_TIDE_DURATION;
            newAmplifier = 0;
        }

        player.addEffect(new MobEffectInstance(
                ModEffects.SWELLING_BLOOD_TIDE,
                newDuration,
                newAmplifier,
                false,
                true,
                true
        ));
    }

    /**
     * 撃破時サクリファイス効果：自分以外の周囲モブ（半径5m）に血の爆発ダメージとパーティクルを発生
     */
    private static void triggerKillSacrificeAura(LivingEntity center, Player caster, ServerLevel level) {
        double radius = 5.0D;

        level.sendParticles(
                SACRIFICE_BLOOD_MIST,
                center.getX(), center.getY() + 0.25, center.getZ(),
                32, 1.2, 0.3, 1.2, 0.05
        );
        level.sendParticles(
                ParticleHelper.BLOOD,
                center.getX(), center.getY() + center.getBbHeight() * 0.5, center.getZ(),
                40, 0.9, 0.6, 0.9, 0.18
        );
        level.playSound(null, center.getX(), center.getY(), center.getZ(),
                SoundRegistry.BLOOD_EXPLOSION.get(), SoundSource.PLAYERS, 1.0F, 0.95F);

        double bloodPower = caster.getAttributeValue(AttributeRegistry.BLOOD_SPELL_POWER);
        float aoeDamage = (float) (8.0D * bloodPower);
        Holder<DamageType> bloodType = DamageSources.get(level, ISSDamageTypes.BLOOD_MAGIC).typeHolder();
        DamageSource bloodSource = new DamageSource(bloodType, caster);

        List<LivingEntity> nearby = level.getEntitiesOfClass(
                LivingEntity.class,
                center.getBoundingBox().inflate(radius),
                e -> e.isAlive() && e != caster && e != center && !e.isAlliedTo(caster)
        );

        for (LivingEntity target : nearby) {
            target.hurt(bloodSource, aoeDamage);
            target.push(
                    (target.getX() - center.getX()) * 0.25D,
                    0.2D,
                    (target.getZ() - center.getZ()) * 0.25D
            );
        }
    }

    /**
     * 『満ちる血潮』中の強制武器ロック（サバイバル専用）：
     * オフハンド使用を禁止し、インベントリ・オフハンド内のステイバーを必ずメインハンドに保持させる
     */
    private static void enforceStaberOnlyLock(ServerPlayer player) {
        Inventory inv = player.getInventory();
        boolean changed = false;

        // 1. オフハンドにステイバーが入っている場合は、現在の選択スロットと安全に入れ替える
        ItemStack offhand = inv.offhand.get(0);
        if (offhand.getItem() instanceof StaberItem) {
            ItemStack currentMain = inv.getItem(inv.selected);
            inv.setItem(inv.selected, offhand);
            inv.offhand.set(0, currentMain);
            changed = true;
        }

        // 2. オフハンドに他のアイテムがある場合はメインインベントリへ退避（満杯なら足元へドロップし消失を防ぐ）
        offhand = inv.offhand.get(0);
        if (!offhand.isEmpty()) {
            ItemStack toMove = offhand.copy();
            inv.offhand.set(0, ItemStack.EMPTY);
            if (!inv.add(toMove) && !toMove.isEmpty()) {
                player.drop(toMove, false);
            }
            changed = true;
        }

        // 3. すでにメインハンドにステイバーを持っていれば同期して終了
        if (player.getMainHandItem().getItem() instanceof StaberItem) {
            if (changed) {
                player.inventoryMenu.broadcastFullState();
            }
            return;
        }

        // 4. ホットバー（0〜8）にステイバーがあれば選択スロットを強制移動
        for (int i = 0; i < 9; i++) {
            if (inv.getItem(i).getItem() instanceof StaberItem) {
                inv.selected = i;
                player.inventoryMenu.broadcastFullState();
                return;
            }
        }

        // 5. バックパック（9〜35）にある場合は現在のホットバーと入れ替えて手に持たせる
        for (int i = 9; i < 36; i++) {
            ItemStack staberStack = inv.getItem(i);
            if (staberStack.getItem() instanceof StaberItem) {
                int currentSlot = inv.selected;
                ItemStack displaced = inv.getItem(currentSlot);
                inv.setItem(currentSlot, staberStack);
                inv.setItem(i, displaced);
                player.inventoryMenu.broadcastFullState();
                return;
            }
        }

        if (changed) {
            player.inventoryMenu.broadcastFullState();
        }
    }

    /**
     * 『満ちる血潮』中の周囲24m敵対モブ検知音（本人にのみ再生）
     */
    private static void tickHostileRadarSound(ServerPlayer player, ServerLevel level) {
        if (player.tickCount % 25 != 0) return;

        LivingEntity nearest = level.getEntitiesOfClass(
                        LivingEntity.class,
                        player.getBoundingBox().inflate(HOSTILE_DETECT_RADIUS),
                        e -> e.isAlive()
                                && e != player
                                && !e.isAlliedTo(player)
                                && (e instanceof Enemy
                                || e.getType().getCategory() == net.minecraft.world.entity.MobCategory.MONSTER
                                || (e instanceof net.minecraft.world.entity.Mob mob && mob.getTarget() == player))
                ).stream()
                .min(Comparator.comparingDouble(player::distanceToSqr))
                .orElse(null);

        if (nearest != null) {
            // 検知した敵対モブの座標から、本人にだけ聞こえる定位サウンドを再生
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(
                    net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.WARDEN_HEARTBEAT),
                    SoundSource.HOSTILE,
                    nearest.getX(),
                    nearest.getY() + nearest.getBbHeight() * 0.5D,
                    nearest.getZ(),
                    1.2F,
                    1.25F,
                    level.getRandom().nextLong()
            ));
        }
    }

    // =========================================================================
    // 『満ちる血潮』中のドロップ・突進落下ダメージ防止
    // =========================================================================
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onItemToss(ItemTossEvent event) {
        Player player = event.getPlayer();
        if (player instanceof ServerPlayer serverPlayer
                && serverPlayer.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                && serverPlayer.hasEffect(ModEffects.SWELLING_BLOOD_TIDE)) {
            if (event.getEntity().getItem().getItem() instanceof StaberItem) {
                event.setCanceled(true);
                serverPlayer.getInventory().add(event.getEntity().getItem());
                serverPlayer.inventoryMenu.broadcastFullState();
            }
        }
    }

    @SubscribeEvent
    public static void onLivingFall(LivingFallEvent event) {
        if (event.getEntity() instanceof Player player) {
            if (player.getPersistentData().getInt(KEY_THRUST_NO_FALL) > 0) {
                event.setCanceled(true);
            }
        }
    }
}