package net.domcraft.townbonus;

/**
 * 累計経験値からレベルを導く。
 *
 * <p>農業プラグイン（Agriculture）は {@code agriculture_levels} にレベルを持っておらず
 * {@code total_exp} しか保存していない。こちら側で同じ曲線を再現して導出する。
 * 式・既定値は Agriculture の {@code com.syatiku.agriculture.level.LevelCurve} と同じ
 * （{@code 次のLvまで = a*Lv^3 + b*Lv^2 + c}）。</p>
 *
 * <p><b>係数は必ず Agriculture 側の config と揃えること。</b>ずれると導出レベルがずれる。
 * 揃えられないなら {@code skills.agriculture} を false にして農業を数えない。</p>
 */
public final class LevelCurve {

    private final double a;
    private final double b;
    private final double c;
    private final int maxLevel;

    public LevelCurve(double a, double b, double c, int maxLevel) {
        this.a = a;
        this.b = b;
        this.c = c;
        this.maxLevel = Math.max(1, maxLevel);
    }

    /** {@code level} から次のレベルへ上がるのに必要な経験値。上限なら 0。 */
    public long requiredFor(int level) {
        if (level >= maxLevel) {
            return 0L;
        }
        double v = a * level * level * level + b * level * level + c;
        return Math.max(1L, Math.round(v));
    }

    /** 累計経験値からレベルを求める。Lv1 始まり。 */
    public int levelFor(long totalExp) {
        int level = 1;
        long remain = Math.max(0L, totalExp);
        while (level < maxLevel) {
            long need = requiredFor(level);
            if (remain < need) {
                break;
            }
            remain -= need;
            level++;
        }
        return level;
    }

    public int maxLevel() {
        return maxLevel;
    }
}
