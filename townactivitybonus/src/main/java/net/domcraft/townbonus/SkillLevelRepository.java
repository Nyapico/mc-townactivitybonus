package net.domcraft.townbonus;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 既存プラグインの MySQL からレベルを読む。<b>読むだけ</b>。書き込みも DDL も一切行わない。
 *
 * <ul>
 *   <li>採掘 = {@code player_ranks.resource}</li>
 *   <li>釣り = {@code player_ranks.fishing_level}（採掘と同じ表なので 1 クエリ）</li>
 *   <li>料理 = {@code cooking_players.level}</li>
 *   <li>農業 = {@code agriculture_levels.total_exp} を曲線でレベルに換算</li>
 * </ul>
 *
 * <p>表ごとに別クエリにしてある。JOIN しないので、{@code player_ranks.uuid} と
 * {@code cooking_players.uuid} の照合順序の差（{@code Illegal mix of collations}）を踏まない。</p>
 *
 * <p>uuid 列の表記（ハイフン有無）は表ごとに違う可能性があるため、両方の形で問い合わせる。</p>
 */
public final class SkillLevelRepository {

    /** IN 句 1 回あたりの UUID 数。実際のパラメータ数はこの 2 倍（ハイフン有無）。 */
    private static final int CHUNK = 200;

    private final PluginConfig config;
    private final Logger logger;

    /** 見つからなかった表を毎回 WARNING で流さないための記憶。 */
    private final Map<String, Boolean> missingTables = new HashMap<>();

    public SkillLevelRepository(PluginConfig config, Logger logger) {
        this.config = config;
        this.logger = logger;
    }

    /**
     * 住民ひとりずつの「有効なスキルの中での最高 Lv」を求め、全員分を合計する。
     *
     * @throws SQLException 接続できない場合。呼び出し側はボーナス 0 で素通しすること
     */
    public long sumOfMaxLevels(Collection<UUID> residents) throws SQLException {
        if (residents == null || residents.isEmpty() || !config.anySkillEnabled()) {
            return 0L;
        }

        Map<UUID, Integer> best = new HashMap<>();
        List<UUID> all = new ArrayList<>(residents);

        try (Connection conn = open()) {
            for (int i = 0; i < all.size(); i += CHUNK) {
                List<UUID> chunk = all.subList(i, Math.min(all.size(), i + CHUNK));

                if (config.useMining || config.useFishing) {
                    readPlayerRanks(conn, chunk, best);
                }
                if (config.useCooking) {
                    readSimple(conn, chunk, best, "cooking_players", "level", false);
                }
                if (config.useAgriculture) {
                    readSimple(conn, chunk, best, "agriculture_levels", "total_exp", true);
                }
            }
        }

        long sum = 0L;
        for (Integer v : best.values()) {
            sum += Math.max(0, v);
        }
        return sum;
    }

    Connection open() throws SQLException {
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException ignored) {
            // Paper の libraries 経由で既に登録されていることが多い。無ければ下で SQLException になる
        }
        return DriverManager.getConnection(config.jdbcUrl(), config.dbUser, config.dbPassword);
    }

    private void readPlayerRanks(Connection conn, List<UUID> chunk, Map<UUID, Integer> best) {
        StringBuilder sql = new StringBuilder("SELECT uuid, ");
        sql.append(config.useMining ? "resource" : "0 AS resource").append(", ");
        sql.append(config.useFishing ? "fishing_level" : "0 AS fishing_level");
        sql.append(" FROM player_ranks WHERE uuid IN (").append(placeholders(chunk.size() * 2)).append(')');

        try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            bind(ps, chunk);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    UUID id = parse(rs.getString(1));
                    if (id == null) {
                        continue;
                    }
                    merge(best, id, rs.getInt(2));
                    merge(best, id, rs.getInt(3));
                }
            }
        } catch (SQLException e) {
            warnOnce("player_ranks", e);
        }
    }

    /** 1 列だけ読む表。{@code asExp} なら値を累計経験値として扱い、曲線でレベルに直す。 */
    private void readSimple(Connection conn, List<UUID> chunk, Map<UUID, Integer> best,
                            String table, String column, boolean asExp) {
        String sql = "SELECT uuid, " + column + " FROM " + table
                + " WHERE uuid IN (" + placeholders(chunk.size() * 2) + ')';

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, chunk);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    UUID id = parse(rs.getString(1));
                    if (id == null) {
                        continue;
                    }
                    long raw = rs.getLong(2);
                    merge(best, id, asExp ? config.agricultureCurve.levelFor(raw) : (int) raw);
                }
            }
        } catch (SQLException e) {
            warnOnce(table, e);
        }
    }

    private void warnOnce(String table, SQLException e) {
        if (missingTables.put(table, Boolean.TRUE) == null) {
            logger.log(Level.WARNING, "[TownActivityBonus] " + table
                    + " を読めませんでした。このスキルは 0 として扱います: " + e.getMessage());
        }
    }

    private static void merge(Map<UUID, Integer> best, UUID id, int level) {
        if (level <= 0) {
            return;
        }
        Integer cur = best.get(id);
        if (cur == null || cur < level) {
            best.put(id, level);
        }
    }

    private static void bind(PreparedStatement ps, List<UUID> chunk) throws SQLException {
        int i = 1;
        for (UUID id : chunk) {
            ps.setString(i++, id.toString());
        }
        for (UUID id : chunk) {
            ps.setString(i++, id.toString().replace("-", ""));
        }
    }

    private static String placeholders(int n) {
        StringBuilder sb = new StringBuilder(n * 2);
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('?');
        }
        return sb.toString();
    }

    /** ハイフン有無のどちらでも UUID にする。壊れていれば null。 */
    static UUID parse(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        try {
            if (s.length() == 32) {
                s = s.substring(0, 8) + '-' + s.substring(8, 12) + '-' + s.substring(12, 16)
                        + '-' + s.substring(16, 20) + '-' + s.substring(20);
            }
            return UUID.fromString(s);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
