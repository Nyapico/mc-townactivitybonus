package net.domcraft.townbonus;

import com.palmergames.bukkit.towny.TownyAPI;
import com.palmergames.bukkit.towny.object.Town;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 運用用のコマンド。{@code /townbonus}
 *
 * <ul>
 *   <li>{@code info [町名]} … その町のボーナスの<b>内訳</b>。なぜその値なのかを答えるためのもの</li>
 *   <li>{@code reload} … config.yml を読み直してキャッシュを捨てる</li>
 *   <li>{@code selftest} … 計算部分の自己検査</li>
 *   <li>{@code status} … 設定の要約（資格情報は出さない）</li>
 * </ul>
 */
public final class BonusCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUB = Arrays.asList("info", "reload", "selftest", "status");

    private final TownActivityBonusPlugin plugin;
    private final BonusService service;

    public BonusCommand(TownActivityBonusPlugin plugin, BonusService service) {
        this.plugin = plugin;
        this.service = service;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("townbonus.admin")) {
            sender.sendMessage(ChatColor.RED + "権限がありません");
            return true;
        }

        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload":
                plugin.reloadAll();
                sender.sendMessage(ChatColor.GREEN + "[TownActivityBonus] 設定を読み直しました");
                return true;
            case "selftest":
                selftest(sender);
                return true;
            case "status":
                status(sender);
                return true;
            case "info":
                info(sender, args);
                return true;
            default:
                sender.sendMessage(ChatColor.YELLOW + "/" + label + " info [町名] | reload | selftest | status");
                return true;
        }
    }

    private void selftest(CommandSender sender) {
        SelfCheck.Result r = SelfCheck.run();
        for (String f : r.failures) {
            sender.sendMessage(ChatColor.RED + "NG " + f);
        }
        sender.sendMessage((r.ok() ? ChatColor.GREEN : ChatColor.RED)
                + "自己検査: " + r.passed + "/" + r.total() + " 項目 OK");
    }

    private void status(CommandSender sender) {
        PluginConfig c = service.config();
        sender.sendMessage(ChatColor.AQUA + "== TownActivityBonus ==");
        sender.sendMessage(" 有効: " + c.enabled);
        sender.sendMessage(" 活動量: " + c.activityEnabled + " / " + c.levelDivisor + "Lv ごとに 1、上限 " + c.activityMax);
        sender.sendMessage(" 年数: " + c.ageEnabled + " / " + c.daysPerStep + "日ごとに " + c.blocksPerStep
                + "、上限 " + c.ageMax);
        sender.sendMessage(" 対象スキル: 採掘=" + c.useMining + " 釣り=" + c.useFishing
                + " 料理=" + c.useCooking + " 農業=" + c.useAgriculture);
        sender.sendMessage(" キャッシュ: " + (c.cacheTtlMillis / 1000L) + "秒");
        // 資格情報そのものは出さない。入っているかどうかだけ
        sender.sendMessage(" DB: " + (c.dbEnabled ? (c.hasCredentials() ? "設定あり" : "資格未設定") : "無効"));
    }

    private void info(CommandSender sender, String[] args) {
        Town town = resolve(sender, args);
        if (town == null) {
            return;
        }

        sender.sendMessage(ChatColor.AQUA + "== " + town.getName() + " ==");
        sender.sendMessage(" 住民: " + town.getResidents().size() + "人 / 建国から "
                + BonusService.daysSinceFounded(town) + "日");
        sender.sendMessage(ChatColor.GRAY + " 読み込み中…");

        // DB を引くので非同期。終わったらメインスレッドで返ってくる
        service.refresh(town, b -> {
            sender.sendMessage(" 住民の最高Lv合計: " + b.levelSum());
            sender.sendMessage(" 活動量ボーナス: +" + b.activityBonus());
            sender.sendMessage(" 年数ボーナス: +" + b.ageBonus());
            sender.sendMessage(ChatColor.GREEN + " 合計ボーナス: +" + b.total()
                    + ChatColor.GRAY + "（現在の上限 " + town.getMaxTownBlocks() + " に含まれています）");
            if (!service.lastAttemptOk(town)) {
                sender.sendMessage(ChatColor.RED + " ※ DB を読めませんでした。活動量は 0 として扱っています");
            }
        });
    }

    private Town resolve(CommandSender sender, String[] args) {
        if (args.length >= 2) {
            String name = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
            Town t = TownyAPI.getInstance().getTown(name);
            if (t == null) {
                sender.sendMessage(ChatColor.RED + "その名前の町は見つかりません: " + name);
            }
            return t;
        }
        if (sender instanceof Player) {
            Town t = TownyAPI.getInstance().getTown((Player) sender);
            if (t == null) {
                sender.sendMessage(ChatColor.RED + "町に所属していません。町名を指定してください");
            }
            return t;
        }
        sender.sendMessage(ChatColor.RED + "コンソールからは町名の指定が要ります");
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (!sender.hasPermission("townbonus.admin")) {
            return out;
        }
        if (args.length == 1) {
            String p = args[0].toLowerCase(Locale.ROOT);
            for (String s : SUB) {
                if (s.startsWith(p)) {
                    out.add(s);
                }
            }
        } else if (args.length == 2 && "info".equalsIgnoreCase(args[0])) {
            String p = args[1].toLowerCase(Locale.ROOT);
            for (Town t : TownyAPI.getInstance().getTowns()) {
                if (t.getName().toLowerCase(Locale.ROOT).startsWith(p)) {
                    out.add(t.getName());
                }
                if (out.size() >= 40) {
                    break;
                }
            }
        }
        return out;
    }
}
