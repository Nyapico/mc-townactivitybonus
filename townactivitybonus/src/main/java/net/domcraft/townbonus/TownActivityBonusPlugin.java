package net.domcraft.townbonus;

import org.bukkit.plugin.java.JavaPlugin;

/**
 * Towny の claim 上限に「住民の活動量」と「建国からの年数」を上乗せするだけのプラグイン。
 *
 * <p><b>Towny のデータは一切書き換えない。</b>{@code TownCalculateMaxTownBlocksEvent} の
 * 戻り値に足しているだけなので、この jar を外せば次の計算から素の上限に戻る。
 * {@code bonus} / {@code purchased} といった Towny 側の列には触れていない。</p>
 */
public final class TownActivityBonusPlugin extends JavaPlugin {

    private BonusService service;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        PluginConfig cfg = new PluginConfig(getConfig());
        this.service = new BonusService(this, cfg);

        getServer().getPluginManager().registerEvents(new MaxTownBlocksListener(service), this);

        BonusCommand command = new BonusCommand(this, service);
        if (getCommand("townbonus") != null) {
            getCommand("townbonus").setExecutor(command);
            getCommand("townbonus").setTabCompleter(command);
        }

        // 起動時に一度だけ計算部分を検査する。ここが壊れていると全町の上限がずれるので、
        // 黙って動かすよりログに出して気づけるようにしておく。
        SelfCheck.Result r = SelfCheck.run();
        if (r.ok()) {
            getLogger().info("自己検査 " + r.passed + "/" + r.total() + " 項目 OK");
        } else {
            getLogger().warning("自己検査に失敗があります（" + r.failures.size() + " 件）。"
                    + "ボーナス計算が設計どおりでない可能性があります");
            for (String f : r.failures) {
                getLogger().warning("  NG " + f);
            }
        }

        if (!cfg.enabled) {
            getLogger().warning("enabled: false のため、ボーナスは常に 0 です");
        } else if (!cfg.dbEnabled || !cfg.hasCredentials()) {
            getLogger().warning("database の設定が未入力のため、活動量ボーナスは 0 のままです"
                    + "（年数ボーナスは設定どおり動きます）");
        }

        getLogger().info("有効化しました（Towny " + towny() + "）");
    }

    @Override
    public void onDisable() {
        if (service != null) {
            service.shutdown();
        }
    }

    /** config.yml を読み直し、キャッシュを捨てる。 */
    public void reloadAll() {
        reloadConfig();
        service.apply(new PluginConfig(getConfig()));
    }

    private String towny() {
        org.bukkit.plugin.Plugin p = getServer().getPluginManager().getPlugin("Towny");
        return p == null ? "未検出" : p.getDescription().getVersion();
    }
}
