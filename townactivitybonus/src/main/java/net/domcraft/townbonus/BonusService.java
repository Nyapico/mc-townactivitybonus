package net.domcraft.townbonus;

import com.palmergames.bukkit.towny.object.Resident;
import com.palmergames.bukkit.towny.object.Town;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * 町ごとのボーナスをキャッシュし、必要になったときだけ非同期で作り直す。
 *
 * <p>{@code TownCalculateMaxTownBlocksEvent} はメインスレッドで、しかも頻繁に飛ぶ。
 * ここで DB を引くとサーバーが固まるので、イベント側は<b>キャッシュを読むだけ</b>にして、
 * 古くなっていたら非同期タスクを 1 本投げて、その回は古い値（または 0）で返す。</p>
 *
 * <p>DB が落ちている間は 0 を入れて TTL 分だけ黙る。Towny は素の上限で通常どおり動く。</p>
 */
public final class BonusService {

    private static final class Entry {
        volatile BonusCalculator.Breakdown breakdown = BonusCalculator.Breakdown.zero();
        volatile long computedAt;
        volatile long lastAttempt;
        volatile boolean ok;
        final AtomicBoolean refreshing = new AtomicBoolean(false);
    }

    private final Plugin plugin;
    private final ConcurrentHashMap<UUID, Entry> cache = new ConcurrentHashMap<>();

    private volatile PluginConfig config;
    private volatile BonusCalculator calculator;
    private volatile SkillLevelRepository repository;
    private volatile boolean shuttingDown;

    public BonusService(Plugin plugin, PluginConfig config) {
        this.plugin = plugin;
        apply(config);
    }

    public void apply(PluginConfig config) {
        this.config = config;
        this.calculator = config.newCalculator();
        this.repository = new SkillLevelRepository(config, plugin.getLogger());
        cache.clear();
    }

    public void shutdown() {
        shuttingDown = true;
        cache.clear();
    }

    public PluginConfig config() {
        return config;
    }

    /** イベントから呼ぶ側。メインスレッド。DB には触らない。 */
    public int bonusFor(Town town) {
        PluginConfig cfg = config;
        if (!cfg.enabled || town == null) {
            return 0;
        }

        UUID id = town.getUUID();
        if (id == null) {
            return 0;
        }

        Entry entry = cache.get(id);
        long now = System.currentTimeMillis();
        boolean stale = entry == null || (now - entry.computedAt) > cfg.cacheTtlMillis;

        if (stale) {
            // 失敗直後に毎イベント再試行しないよう、クールダウンを見る
            long lastAttempt = entry == null ? 0L : entry.lastAttempt;
            if ((now - lastAttempt) > cfg.refreshCooldownSeconds * 1000L) {
                scheduleRefresh(town, null);
            }
        }

        return entry == null ? 0 : entry.breakdown.total();
    }

    /** 管理コマンド用。強制的に読み直し、結果をメインスレッドで {@code done} に渡す。 */
    public void refresh(Town town, Consumer<BonusCalculator.Breakdown> done) {
        scheduleRefresh(town, done);
    }

    /** 直近の値（無ければ null）。 */
    public BonusCalculator.Breakdown peek(Town town) {
        Entry e = town == null || town.getUUID() == null ? null : cache.get(town.getUUID());
        return e == null ? null : e.breakdown;
    }

    public boolean lastAttemptOk(Town town) {
        Entry e = town == null || town.getUUID() == null ? null : cache.get(town.getUUID());
        return e != null && e.ok;
    }

    /**
     * Towny のオブジェクトはメインスレッドでしか触らない。住民 UUID と建国日をここで写し取り、
     * 非同期側にはただの値だけを渡す。
     */
    private void scheduleRefresh(Town town, Consumer<BonusCalculator.Breakdown> done) {
        if (shuttingDown || !plugin.isEnabled()) {
            return;
        }

        UUID townId = town.getUUID();
        if (townId == null) {
            return;
        }

        Entry entry = cache.computeIfAbsent(townId, k -> new Entry());
        if (!entry.refreshing.compareAndSet(false, true)) {
            return; // すでに 1 本走っている
        }
        entry.lastAttempt = System.currentTimeMillis();

        final List<UUID> residents = new ArrayList<>();
        for (Resident r : town.getResidents()) {
            UUID ru = r.getUUID();
            if (ru != null) {
                residents.add(ru);
            }
        }
        final long days = daysSinceFounded(town);
        final PluginConfig cfg = config;
        final BonusCalculator calc = calculator;
        final SkillLevelRepository repo = repository;

        new BukkitRunnable() {
            @Override
            public void run() {
                BonusCalculator.Breakdown result;
                boolean ok;
                try {
                    long levelSum = (cfg.dbEnabled && cfg.hasCredentials())
                            ? repo.sumOfMaxLevels(residents)
                            : 0L;
                    result = calc.calculate(levelSum, days);
                    ok = true;
                } catch (SQLException | RuntimeException e) {
                    // DB が落ちていてもここで止める。Towny 側は素の上限のまま動く
                    result = calc.calculate(0L, days);
                    ok = false;
                    if (cfg.debug) {
                        plugin.getLogger().log(Level.WARNING,
                                "[TownActivityBonus] DB を読めませんでした: " + e.getMessage());
                    }
                }

                entry.breakdown = result;
                entry.computedAt = System.currentTimeMillis();
                entry.ok = ok;
                entry.refreshing.set(false);

                if (done != null && plugin.isEnabled()) {
                    final BonusCalculator.Breakdown fixed = result;
                    plugin.getServer().getScheduler().runTask(plugin, () -> done.accept(fixed));
                }
            }
        }.runTaskAsynchronously(plugin);
    }

    /** 建国からの日数。{@code Town#getRegistered()} は epoch ミリ秒（javap 確認済み）。 */
    public static long daysSinceFounded(Town town) {
        long registered = town.getRegistered();
        if (registered <= 0L) {
            return 0L;
        }
        long diff = System.currentTimeMillis() - registered;
        return diff <= 0L ? 0L : diff / 86_400_000L;
    }
}
