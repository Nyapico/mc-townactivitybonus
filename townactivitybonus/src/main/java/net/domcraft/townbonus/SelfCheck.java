package net.domcraft.townbonus;

import java.util.ArrayList;
import java.util.List;

/**
 * 計算部分の自己検査。Bukkit に依存しないので、ビルド時に {@code java} で直接走らせられる。
 *
 * <pre>
 *   java -cp build/classes net.domcraft.townbonus.SelfCheck
 * </pre>
 *
 * ゲーム内からは {@code /townbonus selftest} でも同じものが走る。
 */
public final class SelfCheck {

    private SelfCheck() {
    }

    /** 1 件の検査結果。 */
    public static final class Result {
        public final int passed;
        public final List<String> failures;

        Result(int passed, List<String> failures) {
            this.passed = passed;
            this.failures = failures;
        }

        public boolean ok() {
            return failures.isEmpty();
        }

        public int total() {
            return passed + failures.size();
        }
    }

    public static Result run() {
        List<String> fail = new ArrayList<>();
        int[] pass = {0};

        // 既定値（min(30, 合計Lv/10) + min(12, floor(日数/30)*2)）
        BonusCalculator c = new BonusCalculator(true, 10, 30, true, 30, 2, 12);

        // --- 活動量 ---
        check(fail, pass, "合計0/0日 → 0", 0, c.calculate(0, 0).total());
        check(fail, pass, "合計9 → 切り捨てで 0", 0, c.calculate(9, 0).activityBonus());
        check(fail, pass, "合計10 → 1", 1, c.calculate(10, 0).activityBonus());
        check(fail, pass, "合計19 → 1（切り捨て）", 1, c.calculate(19, 0).activityBonus());
        check(fail, pass, "合計299 → 29", 29, c.calculate(299, 0).activityBonus());
        check(fail, pass, "合計300 → 30（上限ちょうど）", 30, c.calculate(300, 0).activityBonus());
        check(fail, pass, "合計10000 → 30 で頭打ち", 30, c.calculate(10000, 0).activityBonus());
        check(fail, pass, "負の合計 → 0", 0, c.calculate(-50, 0).activityBonus());

        // --- 建国からの日数 ---
        check(fail, pass, "29日 → 0", 0, c.calculate(0, 29).ageBonus());
        check(fail, pass, "30日 → 2", 2, c.calculate(0, 30).ageBonus());
        check(fail, pass, "59日 → 2", 2, c.calculate(0, 59).ageBonus());
        check(fail, pass, "60日 → 4", 4, c.calculate(0, 60).ageBonus());
        check(fail, pass, "179日 → 10", 10, c.calculate(0, 179).ageBonus());
        check(fail, pass, "180日 → 12（上限ちょうど）", 12, c.calculate(0, 180).ageBonus());
        check(fail, pass, "3650日 → 12 で頭打ち", 12, c.calculate(0, 3650).ageBonus());
        check(fail, pass, "負の日数 → 0", 0, c.calculate(0, -10).ageBonus());

        // --- 合算 ---
        // 137/10=13、floor(95/30)=3 なので 3*2=6。合わせて 19
        check(fail, pass, "合計137/95日 → 13+6=19", 19, c.calculate(137, 95).total());
        check(fail, pass, "合計137/95日の活動量は 13", 13, c.calculate(137, 95).activityBonus());
        check(fail, pass, "合計137/95日の年数は 6", 6, c.calculate(137, 95).ageBonus());
        check(fail, pass, "両方上限 → 42", 42, c.calculate(999999, 99999).total());

        // --- 無効化 ---
        BonusCalculator offActivity = new BonusCalculator(false, 10, 30, true, 30, 2, 12);
        check(fail, pass, "活動量 off → 年数だけ", 2, offActivity.calculate(5000, 45).total());
        BonusCalculator offAge = new BonusCalculator(true, 10, 30, false, 30, 2, 12);
        check(fail, pass, "年数 off → 活動量だけ", 30, offAge.calculate(5000, 45).total());

        // --- 設定ミスへの耐性（0 除算しない） ---
        BonusCalculator zeroDiv = new BonusCalculator(true, 0, 30, true, 0, 2, 12);
        check(fail, pass, "divisor 0 → 1 とみなして落ちない", 30, zeroDiv.calculate(100, 0).activityBonus());

        // --- 農業の曲線（Agriculture の既定係数） ---
        LevelCurve curve = new LevelCurve(0.01D, 0.25D, 2.0D, 100);
        check(fail, pass, "累計0 → Lv1", 1, curve.levelFor(0));
        check(fail, pass, "Lv1→2 に必要なのは 2 exp", 2, (int) curve.requiredFor(1));
        check(fail, pass, "累計1 → まだ Lv1", 1, curve.levelFor(1));
        check(fail, pass, "累計2 → Lv2", 2, curve.levelFor(2));
        check(fail, pass, "上限を超えても maxLevel 止まり", 100, curve.levelFor(Long.MAX_VALUE / 4));
        check(fail, pass, "負の累計 → Lv1", 1, curve.levelFor(-100));

        // 累計経験値に対して単調非減少であること
        int prev = 0;
        boolean monotonic = true;
        for (long exp = 0; exp <= 400_000L; exp += 977L) {
            int lv = curve.levelFor(exp);
            if (lv < prev) {
                monotonic = false;
                break;
            }
            prev = lv;
        }
        checkBool(fail, pass, "曲線は単調非減少", monotonic);

        // --- UUID の表記ゆれ ---
        String dashed = "123e4567-e89b-12d3-a456-426614174000";
        checkBool(fail, pass, "ハイフン付き UUID を読める",
                dashed.equals(String.valueOf(SkillLevelRepository.parse(dashed))));
        checkBool(fail, pass, "ハイフン無し UUID を読める",
                dashed.equals(String.valueOf(SkillLevelRepository.parse(dashed.replace("-", "")))));
        checkBool(fail, pass, "壊れた UUID は null", SkillLevelRepository.parse("zzz") == null);
        checkBool(fail, pass, "null は null", SkillLevelRepository.parse(null) == null);

        return new Result(pass[0], fail);
    }

    private static void check(List<String> fail, int[] pass, String name, int expected, int actual) {
        if (expected == actual) {
            pass[0]++;
        } else {
            fail.add(name + " : 期待 " + expected + " / 実際 " + actual);
        }
    }

    private static void checkBool(List<String> fail, int[] pass, String name, boolean ok) {
        if (ok) {
            pass[0]++;
        } else {
            fail.add(name + " : false");
        }
    }

    public static void main(String[] args) {
        Result r = run();
        for (String f : r.failures) {
            System.out.println("NG  " + f);
        }
        System.out.println("自己検査: " + r.passed + "/" + r.total() + " 項目 OK");
        if (!r.ok()) {
            System.exit(1);
        }
    }
}
