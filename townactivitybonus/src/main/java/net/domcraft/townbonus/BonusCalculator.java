package net.domcraft.townbonus;

/**
 * ボーナスの計算そのもの。
 *
 * <p>ここには Bukkit も Towny も DB も出てこない。数値を渡せば数値が返るだけにしてあるので、
 * サーバーを起動しなくても {@link SelfCheck} から検証できる。</p>
 *
 * <pre>
 * ボーナス = min(activityMax, floor(住民の最高Lvの合計 / levelDivisor))
 *          + min(ageMax,      floor(建国からの日数 / daysPerStep) * blocksPerStep)
 * </pre>
 */
public final class BonusCalculator {

    private final boolean activityEnabled;
    private final int levelDivisor;
    private final int activityMax;

    private final boolean ageEnabled;
    private final int daysPerStep;
    private final int blocksPerStep;
    private final int ageMax;

    public BonusCalculator(boolean activityEnabled, int levelDivisor, int activityMax,
                           boolean ageEnabled, int daysPerStep, int blocksPerStep, int ageMax) {
        this.activityEnabled = activityEnabled;
        // 0 除算を設定ミスで踏まないように、1 未満は 1 に丸める
        this.levelDivisor = Math.max(1, levelDivisor);
        this.activityMax = Math.max(0, activityMax);
        this.ageEnabled = ageEnabled;
        this.daysPerStep = Math.max(1, daysPerStep);
        this.blocksPerStep = Math.max(0, blocksPerStep);
        this.ageMax = Math.max(0, ageMax);
    }

    /**
     * @param levelSum 住民ひとりずつの「4スキルの最高Lv」を全員分足したもの
     * @param days     建国からの経過日数
     */
    public Breakdown calculate(long levelSum, long days) {
        long safeLevels = Math.max(0L, levelSum);
        long safeDays = Math.max(0L, days);

        int activity = 0;
        if (activityEnabled) {
            long raw = safeLevels / levelDivisor;
            activity = (int) Math.min((long) activityMax, raw);
        }

        int age = 0;
        if (ageEnabled) {
            long raw = (safeDays / daysPerStep) * blocksPerStep;
            age = (int) Math.min((long) ageMax, raw);
        }

        return new Breakdown(safeLevels, safeDays, activity, age);
    }

    /** 内訳。運用で「なぜこの値なのか」を答えられるように、素の入力も一緒に持たせている。 */
    public static final class Breakdown {
        private final long levelSum;
        private final long days;
        private final int activityBonus;
        private final int ageBonus;

        public Breakdown(long levelSum, long days, int activityBonus, int ageBonus) {
            this.levelSum = levelSum;
            this.days = days;
            this.activityBonus = activityBonus;
            this.ageBonus = ageBonus;
        }

        public static Breakdown zero() {
            return new Breakdown(0L, 0L, 0, 0);
        }

        public long levelSum() {
            return levelSum;
        }

        public long days() {
            return days;
        }

        public int activityBonus() {
            return activityBonus;
        }

        public int ageBonus() {
            return ageBonus;
        }

        public int total() {
            return activityBonus + ageBonus;
        }

        @Override
        public String toString() {
            return "合計Lv=" + levelSum + " 日数=" + days
                    + " 活動=" + activityBonus + " 年数=" + ageBonus + " 計=" + total();
        }
    }
}
