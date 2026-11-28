package net.hectare100.benthosbathos.entity.innocent_abyss;

import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class InnocentAbyssHateManager {
    private static final double BASIN_RANGE = 144.0D;

    private final InnocentAbyssEntity boss;
    private final Map<UUID, Float> threatMap = new HashMap<>();

    @Nullable
    private UUID lastFocusedPlayerId = null;
    private int consecutiveFocusCount = 0;
    private int nextReevaluateTicks = 60;

    public InnocentAbyssHateManager(InnocentAbyssEntity boss) {
        this.boss = boss;
    }

    /**
     * 被弾時に攻撃者へヘイトを加算する
     */
    public void addThreat(@Nullable LivingEntity attacker, float amount) {
        if (attacker instanceof Player player && isValidTarget(player)) {
            UUID id = player.getUUID();
            float current = this.threatMap.getOrDefault(id, 0.0F);
            float added = Mth.clamp(amount, 2.0F, 60.0F);
            this.threatMap.put(id, Math.min(250.0F, current + added));
        }
    }


    /**
     * 盆地内の有効プレイヤーを蓄積ヘイトが高い順（同率時は現在のターゲット優先）に並べて返す
     */
    public List<Player> getPlayersSortedByThreat() {
        List<Player> players = findValidPlayersInBasin();
        LivingEntity currentTarget = this.boss.getTarget();

        players.sort((a, b) -> {
            float threatA = this.threatMap.getOrDefault(a.getUUID(), 0.0F) + (a == currentTarget ? 5.0F : 0.0F);
            float threatB = this.threatMap.getOrDefault(b.getUUID(), 0.0F) + (b == currentTarget ? 5.0F : 0.0F);
            return Float.compare(threatB, threatA);
        });
        return players;
    }


    /**
     * 毎tickのヘイト減衰と変則リターゲット判定
     */
    public void tick(boolean isAttacking) {
        if (!(this.boss.level() instanceof ServerLevel)) {
            return;
        }

        // 20tick（1秒）ごとに蓄積ヘイトを減衰させ、0.5以下になったエントリを削除
        if (this.boss.tickCount % 20 == 0 && !this.threatMap.isEmpty()) {
            this.threatMap.replaceAll((uuid, val) -> val * 0.88F - 1.5F);
            this.threatMap.entrySet().removeIf(entry -> entry.getValue() <= 0.5F);
        }

        if (isAttacking) {
            return;
        }

        this.nextReevaluateTicks--;
        if (this.nextReevaluateTicks <= 0) {
            reevaluateTarget();
            scheduleNextEvaluation();
        }
    }

    /**
     * 攻撃アクション完了直後に呼び出し、確率で次の標的へ視線を移す
     */
    public void onAttackFinished() {
        if (this.boss.getRandom().nextFloat() < 0.50F) {
            reevaluateTarget();
            scheduleNextEvaluation();
        }
    }

    private void scheduleNextEvaluation() {
        this.nextReevaluateTicks = 50 + this.boss.getRandom().nextInt(81);
    }

    /**
     * 盆地内の全有効プレイヤーから動的重み付き抽選でターゲットを決定する
     */
    public void reevaluateTarget() {
        List<Player> candidates = findValidPlayersInBasin();
        if (candidates.isEmpty()) {
            this.boss.setTarget(null);
            this.lastFocusedPlayerId = null;
            this.consecutiveFocusCount = 0;
            return;
        }

        if (candidates.size() == 1) {
            Player sole = candidates.get(0);
            this.boss.setTarget(sole);
            updateFocusHistory(sole.getUUID());
            return;
        }

        RandomSource rand = this.boss.getRandom();
        Vec3 home = this.boss.getHomePosition();

        // 約30%の確率で「気まぐれ視線変更」：直前まで狙っていた相手以外からランダム選出
        if (this.lastFocusedPlayerId != null && rand.nextFloat() < 0.30F) {
            List<Player> others = new ArrayList<>();
            for (Player p : candidates) {
                if (!p.getUUID().equals(this.lastFocusedPlayerId)) {
                    others.add(p);
                }
            }
            if (!others.isEmpty()) {
                Player whimsicalPick = others.get(rand.nextInt(others.size()));
                this.boss.setTarget(whimsicalPick);
                updateFocusHistory(whimsicalPick.getUUID());
                return;
            }
        }

        double totalWeight = 0.0D;
        double[] weights = new double[candidates.size()];

        for (int i = 0; i < candidates.size(); i++) {
            Player player = candidates.get(i);
            UUID id = player.getUUID();

            float accumulatedThreat = this.threatMap.getOrDefault(id, 0.0F);
            double dist = Math.sqrt(player.distanceToSqr(home));
            double proximityBonus = Mth.clamp((BASIN_RANGE - dist) / BASIN_RANGE, 0.0D, 1.0D) * 20.0D;
            double jitter = 5.0D + rand.nextDouble() * 20.0D;

            double weight = 25.0D + accumulatedThreat + proximityBonus + jitter;

            if (id.equals(this.lastFocusedPlayerId)) {
                double fatigue = Math.pow(0.55D, Math.min(4, this.consecutiveFocusCount));
                weight *= fatigue;
            }

            weights[i] = Math.max(1.0D, weight);
            totalWeight += weights[i];
        }

        double roll = rand.nextDouble() * totalWeight;
        double cumulative = 0.0D;
        Player chosen = candidates.get(0);
        for (int i = 0; i < candidates.size(); i++) {
            cumulative += weights[i];
            if (roll < cumulative) {
                chosen = candidates.get(i);
                break;
            }
        }

        this.boss.setTarget(chosen);
        updateFocusHistory(chosen.getUUID());
    }

    private void updateFocusHistory(UUID chosenId) {
        if (chosenId.equals(this.lastFocusedPlayerId)) {
            this.consecutiveFocusCount++;
        } else {
            this.lastFocusedPlayerId = chosenId;
            this.consecutiveFocusCount = 1;
        }
    }

    private List<Player> findValidPlayersInBasin() {
        Vec3 home = this.boss.getHomePosition();
        AABB basinBox = new AABB(home, home).inflate(BASIN_RANGE);
        return this.boss.level().getEntitiesOfClass(
                Player.class, basinBox,
                p -> isValidTarget(p) && p.distanceToSqr(home) <= BASIN_RANGE * BASIN_RANGE
        );
    }

    private boolean isValidTarget(Player player) {
        return player.isAlive() && !player.isSpectator() && !player.isCreative();
    }
}