package net.domcraft.townbonus;

import org.bukkit.configuration.file.FileConfiguration;

/** config.yml を読んだ結果を 1 個の不変オブジェクトにまとめたもの。reload は作り直すだけ。 */
public final class PluginConfig {

    public final boolean enabled;
    public final boolean debug;

    public final boolean activityEnabled;
    public final int levelDivisor;
    public final int activityMax;

    public final boolean ageEnabled;
    public final int daysPerStep;
    public final int blocksPerStep;
    public final int ageMax;

    public final boolean useMining;
    public final boolean useFishing;
    public final boolean useCooking;
    public final boolean useAgriculture;

    public final LevelCurve agricultureCurve;

    public final long cacheTtlMillis;
    public final int refreshCooldownSeconds;

    public final boolean dbEnabled;
    public final String dbHost;
    public final int dbPort;
    public final String dbName;
    public final String dbUser;
    public final String dbPassword;
    public final boolean dbUseSsl;
    public final boolean dbAllowPublicKeyRetrieval;
    public final String dbCharset;
    public final int dbConnectTimeoutSeconds;

    public PluginConfig(FileConfiguration c) {
        this.enabled = c.getBoolean("enabled", true);
        this.debug = c.getBoolean("debug", false);

        this.activityEnabled = c.getBoolean("bonus.activity.enabled", true);
        this.levelDivisor = c.getInt("bonus.activity.level-divisor", 10);
        this.activityMax = c.getInt("bonus.activity.max", 30);

        this.ageEnabled = c.getBoolean("bonus.age.enabled", true);
        this.daysPerStep = c.getInt("bonus.age.days-per-step", 30);
        this.blocksPerStep = c.getInt("bonus.age.blocks-per-step", 2);
        this.ageMax = c.getInt("bonus.age.max", 12);

        this.useMining = c.getBoolean("skills.mining", true);
        this.useFishing = c.getBoolean("skills.fishing", true);
        this.useCooking = c.getBoolean("skills.cooking", true);
        this.useAgriculture = c.getBoolean("skills.agriculture", false);

        this.agricultureCurve = new LevelCurve(
                c.getDouble("agriculture-curve.a", 0.01D),
                c.getDouble("agriculture-curve.b", 0.25D),
                c.getDouble("agriculture-curve.c", 2.0D),
                c.getInt("agriculture-curve.max-level", 100));

        this.cacheTtlMillis = Math.max(30L, c.getLong("cache.ttl-seconds", 300L)) * 1000L;
        this.refreshCooldownSeconds = Math.max(5, c.getInt("cache.refresh-cooldown-seconds", 30));

        this.dbEnabled = c.getBoolean("database.enabled", true);
        this.dbHost = c.getString("database.host", "127.0.0.1");
        this.dbPort = c.getInt("database.port", 3306);
        this.dbName = c.getString("database.name", "minecraft");
        this.dbUser = c.getString("database.username", "");
        this.dbPassword = c.getString("database.password", "");
        this.dbUseSsl = c.getBoolean("database.useSSL", false);
        this.dbAllowPublicKeyRetrieval = c.getBoolean("database.allowPublicKeyRetrieval", true);
        // utf8mb4 と書くと接続できない（既知の罠）。既定は UTF-8。
        this.dbCharset = c.getString("database.charset", "UTF-8");
        this.dbConnectTimeoutSeconds = Math.max(1, c.getInt("database.connect-timeout-seconds", 5));
    }

    public BonusCalculator newCalculator() {
        return new BonusCalculator(activityEnabled, levelDivisor, activityMax,
                ageEnabled, daysPerStep, blocksPerStep, ageMax);
    }

    /** 資格が空のままだと接続を試みるだけ無駄なので、その判定。 */
    public boolean hasCredentials() {
        return dbUser != null && !dbUser.isEmpty() && !"CHANGE_ME".equals(dbUser);
    }

    public String jdbcUrl() {
        return "jdbc:mysql://" + dbHost + ":" + dbPort + "/" + dbName
                + "?useSSL=" + dbUseSsl
                + "&allowPublicKeyRetrieval=" + dbAllowPublicKeyRetrieval
                + "&characterEncoding=" + dbCharset
                + "&connectTimeout=" + (dbConnectTimeoutSeconds * 1000)
                + "&socketTimeout=" + (dbConnectTimeoutSeconds * 4000);
    }

    public boolean anySkillEnabled() {
        return useMining || useFishing || useCooking || useAgriculture;
    }
}
