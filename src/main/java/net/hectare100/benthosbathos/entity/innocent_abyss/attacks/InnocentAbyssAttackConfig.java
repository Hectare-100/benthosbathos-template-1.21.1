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
            double repeatMultiplier,    // 直前と同じ技が連続で選ばれる際の重み倍率（0.0 = 連続禁止 / 0.25 = 25% / 1.0 = 補正なし）
            double maxRange
    ) {
        /**
         * 【基本指定】連続倍率を省略（デフォルト 1.0 = 補正なし）
         */
        public static AttackSpec ofSeconds(
                double telegraphSec,
                double stunSec,
                double cooldownSec,
                int weight,
                double maxRange
        ) {
            return ofSeconds(telegraphSec, stunSec, cooldownSec, weight, DEFAULT_REPEAT_MULTIPLIER, maxRange);
        }

        /**
         * 【基本指定＋連続確率指定】第1形態の秒数と、連続で選ばれる倍率（repeatMultiplier）を指定
         */
        public static AttackSpec ofSeconds(
                double telegraphSec,
                double stunSec,
                double cooldownSec,
                int weight,
                double repeatMultiplier,
                double maxRange
        ) {
            return ofSecondsWithRatio(
                    telegraphSec, stunSec, cooldownSec,
                    DEFAULT_GAMING_RATIO, weight, repeatMultiplier, maxRange
            );
        }

        /**
         * 【第2形態倍率＋連続確率指定】第2形態の時間倍率と連続倍率の両方を指定
         */
        public static AttackSpec ofSecondsWithRatio(
                double telegraphSec,
                double stunSec,
                double cooldownSec,
                double gamingRatio,
                int weight,
                double repeatMultiplier,
                double maxRange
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
                    maxRange
            );
        }

        /**
         * 【個別上書き用】特定の第2形態パラメータだけ秒数で上書きする
         */
        public AttackSpec withGamingTelegraphSec(double sec) {
            return new AttackSpec(
                    this.telegraphTicks, secToTicks(sec),
                    this.stunTicks, this.gamingStunTicks,
                    this.cooldownTicks, this.gamingCooldownTicks,
                    this.weight, this.repeatMultiplier, this.maxRange
            );
        }

        public AttackSpec withGamingStunSec(double sec) {
            return new AttackSpec(
                    this.telegraphTicks, this.gamingTelegraphTicks,
                    this.stunTicks, secToTicks(sec),
                    this.cooldownTicks, this.gamingCooldownTicks,
                    this.weight, this.repeatMultiplier, this.maxRange
            );
        }

        public AttackSpec withGamingCooldownSec(double sec) {
            return new AttackSpec(
                    this.telegraphTicks, this.gamingTelegraphTicks,
                    this.stunTicks, this.gamingStunTicks,
                    this.cooldownTicks, secToTicks(sec),
                    this.weight, this.repeatMultiplier, this.maxRange
            );
        }

        public AttackSpec withRepeatMultiplier(double multiplier) {
            return new AttackSpec(
                    this.telegraphTicks, this.gamingTelegraphTicks,
                    this.stunTicks, this.gamingStunTicks,
                    this.cooldownTicks, this.gamingCooldownTicks,
                    this.weight, Math.max(0.0D, multiplier), this.maxRange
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

        public boolean isWithinRange(double distanceSqr) {
            return distanceSqr <= maxRange * maxRange;
        }
    }

    // 1. 深淵の三日月斬（テスト用近接突進）
    // 予告: 3.0秒 / スタン: 2.0秒 / クールダウン: 12.0秒 / 連続倍率: 0.40（連続しにくい）
    public static final AttackSpec ABYSSAL_CRESCENT_SLASH = AttackSpec.ofSeconds(
            3.0, 2.0, 12.0,
            30, 0.40D, 20.0D
    );

    // 2. 毒泡ブレス（大量の巨大毒泡ばらまき）
    // 予告: 2.0秒 / スタン: 3.0秒 / クールダウン: 16.0秒 / 連続倍率: 0.15（連続ほぼなし）
    public static final AttackSpec TOXIC_BUBBLE_BARRAGE = AttackSpec.ofSeconds(
            2.0, 5.0, 8.0,
            45, 0.15D, 100.0D
    );

    // 3. スターライト（上空流星6連＋フィナーレ巨大星＆3重衝撃波）
    // 予告: 3.0秒 / スタン: 4.5秒 / クールダウン: 8.0秒 / 連続倍率: 0.0（他に技があれば連続しない）
    public static final AttackSpec STARLIGHT = AttackSpec.ofSeconds(
            3.0, 4.5, 8.0,
            45, 0.0D, 144.0D
    );

    // 4. 深淵の爆縮崩壊（純白バブル5連続膨張・収縮引き寄せ＋大爆発超広範囲吹き飛ばし）
    // 予告: 2.5秒 / スタン: 4.0秒 / クールダウン: 20.0秒 / 重み: 45 / 連続倍率: 0.0 / 射程: 144.0m
    public static final AttackSpec ABYSSAL_IMPLOSION_COLLAPSE = AttackSpec.ofSeconds(
            2.5, 4.0, 20.0,
            45, 0.0D, 144.0D
    );

    // 5. 解体の光条（13連分散魔法陣・無追尾1秒ロック・超低速追尾3秒照射・無敵無視＆割合ダメージ）
    // 予告: 2.0秒 / スタン: 3.5秒 / クールダウン: 18.0秒 / 重み: 45 / 連続倍率: 0.0 / 射程: 144.0m
    public static final AttackSpec DISMANTLING_RAY = AttackSpec.ofSeconds(
            2.0, 3.5, 18.0,
            45, 0.0D, 144.0D
    );

}