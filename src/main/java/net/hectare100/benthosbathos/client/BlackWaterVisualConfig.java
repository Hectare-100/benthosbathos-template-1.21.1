package net.hectare100.benthosbathos.client;

import org.joml.Vector3f;

public final class BlackWaterVisualConfig {
    private BlackWaterVisualConfig() {}

    // --- 外観設定 ---
    /** 外から見たときの水面色（完全不透明マットな深い紺色 ARGB） */
    public static final int SURFACE_TINT_COLOR = 0xFF07132E;
    /** 液体の中から水面を見上げたときの色（極薄の半透明・外の光がしっかり抜ける ARGB） */
    public static final int UNDERWATER_SURFACE_TINT_COLOR = 0x1E1A3B6E;
    /** 水中の霧の色（暗さを少し軽減した深い濃紺ブルー） */
    public static final Vector3f BASE_FOG_COLOR = new Vector3f(0.012F, 0.024F, 0.052F);

    // --- バニラ霧による基本視界距離（ブロック数：約30%底上げ） ---
    public static final float FOG_START_NORMAL = -0.5F;
    public static final float FOG_END_NORMAL = 12.0F;

    public static final float FOG_START_NIGHT_VISION = 0.5F;
    public static final float FOG_END_NIGHT_VISION = 24.0F;

    public static final float FOG_START_ABYSSAL_BLESSING = 3.0F;
    public static final float FOG_END_ABYSSAL_BLESSING = 48.0F;

    // --- ボリュメトリック光円錐・遠方光源スキャン設定（約30%底上げ） ---
    /** 反応する最小発光レベル（8以上で湧きつぶし可能光源のみ反応） */
    public static final int MIN_LIGHT_EMISSION = 8;
    /** 1ブロック単位で完全スキャンする最大半径（96 -> 124） */
    public static final int MAX_SCAN_RADIUS = 124;
    /** 遠端フェード開始距離（76.0F -> 98.0F） */
    public static final float OUTER_FADE_START = 98.0F;
    /** 光源＆遮蔽再スキャン間隔（tick） */
    public static final int SCAN_INTERVAL_TICKS = 5;

    /** 霧の境界とかぶせるフェードアウト開始倍率（activeFogEnd の何倍の位置まで残すか） */
    public static final float FOG_OVERLAP_MIN_RATIO = 0.55F;
    /** 霧の外側へ広がるフェードアウト余白（ブロック） */
    public static final float FOG_OVERLAP_OUTER_MARGIN = 5.5F;

    /** ブロックの最近頂点からさらにカメラ側へ浮かせる微小オフセット（Zファイティング防止） */
    public static final float VERTEX_MICRO_OFFSET = 0.06F;
    /** 光源からカメラ側へ伸びる光円錐の長さ（ブロック） */
    public static final float CONE_LENGTH_BASE = 8.0F;
    /** 光円錐の広がり半径（ブロック） */
    public static final float CONE_RADIUS_BASE = 3.8F;

    // --- 独立した「水中らしい」スクリーン効果（暗さを少し軽減） ---
    public static final int UNDERWATER_SCREEN_TINT = 0x260A244D;
    public static final int UNDERWATER_VIGNETTE_EDGE = 0x68041026;
}