package net.hectare100.benthosbathos.entity.innocent_abyss.attacks;

import net.hectare100.benthosbathos.entity.InnocentAbyssEntity;
import net.minecraft.util.Mth;

/**
 * 無垢なる深淵の全攻撃パラメータを一元管理する設定クラス（すべて秒数で指定可能）
 */
public final class InnocentAbyssAttackConfig {

    // 第2形態の値をスキップした際に自動適用される倍率（0.75 = 第1形態の75%の時間になる）
    public static final double DEFAULT_GAMING_RATIO = 0.75D;

    // 連続抽選倍率をスキップした際のデフォルト値（1.0 = 補正なし）
    public static final double DEFAULT_REPEAT_MULTIPLIER = 1.0D;

    public enum PhaseRequirement {
        ALL,          // 全フェーズ共通
        PHASE_1_ONLY, // 前半戦（!boss.isGamingMode()）のみ
        PHASE_2_ONLY  // 後半戦（boss.isGamingMode()）のみ
    }

    private InnocentAbyssAttackConfig() {
    }

    public record AttackSpec(
            int telegraphTicks,
            int gamingTelegraphTicks,
            int stunTicks,
            int gamingStunTicks,
            int cooldownTicks,
            int gamingCooldownTicks,
            int weight,
            double repeatMultiplier,
            double maxRange,
            PhaseRequirement phaseRequirement
    ) {
        public static AttackSpec ofSeconds(
                double telegraphSec,
                double stunSec,
                double cooldownSec,
                int weight,
                double maxRange
        ) {
            return ofSeconds(telegraphSec, stunSec, cooldownSec, weight, DEFAULT_REPEAT_MULTIPLIER, maxRange, PhaseRequirement.ALL);
        }

        public static AttackSpec ofSeconds(
                double telegraphSec,
                double stunSec,
                double cooldownSec,
                int weight,
                double repeatMultiplier,
                double maxRange
        ) {
            return ofSeconds(telegraphSec, stunSec, cooldownSec, weight, repeatMultiplier, maxRange, PhaseRequirement.ALL);
        }

        public static AttackSpec ofSeconds(
                double telegraphSec,
                double stunSec,
                double cooldownSec,
                int weight,
                double repeatMultiplier,
                double maxRange,
                PhaseRequirement phaseRequirement
        ) {
            return ofSecondsWithRatio(
                    telegraphSec, stunSec, cooldownSec,
                    DEFAULT_GAMING_RATIO, weight, repeatMultiplier, maxRange, phaseRequirement
            );
        }

        public static AttackSpec ofSecondsWithRatio(
                double telegraphSec,
                double stunSec,
                double cooldownSec,
                double gamingRatio,
                int weight,
                double repeatMultiplier,
                double maxRange,
                PhaseRequirement phaseRequirement
        ) {
            int t1 = secToTicks(telegraphSec);
            int s1 = secToTicks(stunSec);
            int c1 = secToTicks(cooldownSec);
            return new AttackSpec(
                    t1, scaleTicks(t1, gamingRatio),
                    s1, scaleTicks(s1, gamingRatio),
                    c1, scaleTicks(c1, gamingRatio),
                    weight,
                    Math.max(0.0D, repeatMultiplier),
                    maxRange,
                    phaseRequirement
            );
        }

        public AttackSpec withGamingTelegraphSec(double sec) {
            return new AttackSpec(
                    this.telegraphTicks, secToTicks(sec),
                    this.stunTicks, this.gamingStunTicks,
                    this.cooldownTicks, this.gamingCooldownTicks,
                    this.weight, this.repeatMultiplier, this.maxRange, this.phaseRequirement
            );
        }

        public AttackSpec withGamingStunSec(double sec) {
            return new AttackSpec(
                    this.telegraphTicks, this.gamingTelegraphTicks,
                    this.stunTicks, secToTicks(sec),
                    this.cooldownTicks, this.gamingCooldownTicks,
                    this.weight, this.repeatMultiplier, this.maxRange, this.phaseRequirement
            );
        }

        public AttackSpec withGamingCooldownSec(double sec) {
            return new AttackSpec(
                    this.telegraphTicks, this.gamingTelegraphTicks,
                    this.stunTicks, this.gamingStunTicks,
                    this.cooldownTicks, secToTicks(sec),
                    this.weight, this.repeatMultiplier, this.maxRange, this.phaseRequirement
            );
        }

        public AttackSpec withRepeatMultiplier(double multiplier) {
            return new AttackSpec(
                    this.telegraphTicks, this.gamingTelegraphTicks,
                    this.stunTicks, this.gamingStunTicks,
                    this.cooldownTicks, this.gamingCooldownTicks,
                    this.weight, Math.max(0.0D, multiplier), this.maxRange, this.phaseRequirement
            );
        }

        public AttackSpec withPhaseRequirement(PhaseRequirement phaseRequirement) {
            return new AttackSpec(
                    this.telegraphTicks, this.gamingTelegraphTicks,
                    this.stunTicks, this.gamingStunTicks,
                    this.cooldownTicks, this.gamingCooldownTicks,
                    this.weight, this.repeatMultiplier, this.maxRange, phaseRequirement
            );
        }

        private static int secToTicks(double seconds) {
            if (seconds <= 0.0D) {
                return 0;
            }
            return Math.max(1, Mth.ceil(seconds * 20.0D));
        }

        private static int scaleTicks(int baseTicks, double ratio) {
            if (baseTicks <= 0) {
                return 0;
            }
            return Math.max(1, Mth.ceil(baseTicks * ratio));
        }

        public int resolveTelegraph(InnocentAbyssEntity boss) {
            return boss.isGamingMode() ? gamingTelegraphTicks : telegraphTicks;
        }

        public int resolveStun(InnocentAbyssEntity boss) {
            return boss.isGamingMode() ? gamingStunTicks : stunTicks;
        }

        public int resolveCooldown(InnocentAbyssEntity boss) {
            return boss.isGamingMode() ? gamingCooldownTicks : cooldownTicks;
        }

        public boolean isAllowedInCurrentPhase(InnocentAbyssEntity boss) {
            boolean isPhase2 = boss.isGamingMode();
            return switch (phaseRequirement) {
                case ALL -> true;
                case PHASE_1_ONLY -> !isPhase2;
                case PHASE_2_ONLY -> isPhase2;
            };
        }

        public boolean isWithinRange(double distanceSqr) {
            return distanceSqr <= maxRange * maxRange;
        }
    }

    // 1. 深淵の三日月斬（全フェーズ共通・近〜中距離突進）
    public static final AttackSpec ABYSSAL_CRESCENT_SLASH = AttackSpec.ofSeconds(
            3.0, 2.0, 8.0,
            35, 0.40D, 48.0D,
            PhaseRequirement.ALL
    );

    // 2. 毒泡ブレス（前半戦限定）
    public static final AttackSpec TOXIC_BUBBLE_BARRAGE = AttackSpec.ofSeconds(
            2.0, 3.0, 10.0,
            45, 0.15D, 144.0D,
            PhaseRequirement.PHASE_1_ONLY
    );

    // 3. スターライト（後半戦限定）
    public static final AttackSpec STARLIGHT = AttackSpec.ofSeconds(
            3.0, 4.5, 18.0,
            45, 0.0D, 144.0D,
            PhaseRequirement.PHASE_2_ONLY
    );

    // 4. 深淵の爆縮崩壊（前半戦限定）
    public static final AttackSpec ABYSSAL_IMPLOSION_COLLAPSE = AttackSpec.ofSeconds(
            2.5, 4.0, 20.0,
            45, 0.0D, 144.0D,
            PhaseRequirement.PHASE_1_ONLY
    );

    // 5. 解体の光条（後半戦限定）
    public static final AttackSpec DISMANTLING_RAY = AttackSpec.ofSeconds(
            2.0, 3.5, 18.0,
            45, 0.0D, 144.0D,
            PhaseRequirement.PHASE_2_ONLY
    );

    // 6. 連鎖崩壊（ヘイト上位最大3体へ5マス離れたランダム起点から直進するファング状泡列×5発）
    // 予告: 1.0秒 / スタン: 1.2秒 / クールダウン: 5.0秒 / 重み: 85 / 連続倍率: 0.45 / 射程: 144.0m / 全フェーズ共通
    public static final AttackSpec CHAIN_COLLAPSE = AttackSpec.ofSeconds(
            1.0, 1.2, 5.0,
            85, 0.45D, 144.0D,
            PhaseRequirement.ALL
    );

    // 7. 地からの発破（対象中心16x32範囲に右から左へ時間差で8個の起爆点を配置し大爆発）
    // 予告: 1.0秒 / スタン: 1.5秒 / クールダウン: 6.0秒 / 重み: 80 / 連続倍率: 0.40 / 射程: 144.0m / 全フェーズ共通
    public static final AttackSpec SUBTERRANEAN_BLAST = AttackSpec.ofSeconds(
            1.0, 1.5, 6.0,
            80, 0.40D, 144.0D,
            PhaseRequirement.ALL
    );
}