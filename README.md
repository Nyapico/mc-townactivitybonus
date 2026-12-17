# TownActivityBonus

Towny の claim 上限（`maxTownBlocks`）に、**住民の活動量**と**建国からの年数**を上乗せするプラグイン。

対象: Paper/Purpur 1.21.x + Towny 0.103.2.0

## 何をするか

Towny が「この町は何チャンク claim できるか」を数えるたびに飛ぶ
`TownCalculateMaxTownBlocksEvent` を購読し、戻り値に足すだけ。

```
ボーナス = min(30, floor(住民全員の「採掘/釣り/農業/料理の最高Lv」の合計 / 10))
         + min(12, floor(建国からの日数 / 30) * 2)
```

住民ひとりにつき数えるのは**4スキルのうち最高の1つだけ**（全部を足すのではない）。
既定値での上限は **+42 チャンク**。

### Towny のデータは書き換えない

足しているのはイベントの戻り値だけで、Towny の `bonus` / `purchased` などの列や
ファイルには一切書き込まない。**jar を外せば次の上限計算から素の値に戻る。**
移行も後始末も要らないのが設計上の要件。

### レベルの出どころ（すべて読むだけ）

既存プラグインが使っている MySQL を `SELECT` するだけ。書き込みも DDL も行わない。

| スキル | 表 . 列 |
|---|---|
| 採掘 | `player_ranks.resource` |
| 釣り | `player_ranks.fishing_level` |
| 料理 | `cooking_players.level` |
| 農業 | `agriculture_levels.total_exp`（レベル未保存。曲線で導出するため**既定 off**） |

表ごとに別のクエリにしてある。JOIN しないので、`player_ranks.uuid` と
`cooking_players.uuid` の**照合順序の差**（`Illegal mix of collations`）を踏まない。
UUID はハイフン有無の両方の表記で問い合わせる。

### 壊れにくくするための約束

- **DB が落ちていてもサーバーは壊れない。** 接続できなければ活動量ボーナスを 0 にして
  素通しする（年数ぶんは設定どおり動く）。Towny は素の上限で通常どおり動作する
- **メインスレッドで DB を引かない。** イベント側はキャッシュを読むだけ。古くなったら
  非同期タスクを1本だけ投げ、その回は直前の値（初回は 0）を返す
- 失敗直後に毎イベント再試行しないよう、クールダウンを持つ
- 起動時に計算部分の自己検査を走らせ、結果をログに出す

## ビルド

```bash
bash build.sh          # → dist/TownActivityBonus-<version>.jar
```

Gradle は使わない。JDK 21 で直接コンパイルする。差し替えたいときは環境変数で。

| 変数 | 既定 |
|---|---|
| `JAVA_HOME` | `/usr/lib/jvm/java-21-openjdk-amd64` |
| `SERVER_API` | 開発サーバーの `purpur-api-1.21.8-R0.1-SNAPSHOT.jar` |
| `TOWNY_JAR` | 未指定なら `libs/Towny-*.jar` → `$LIBS_DIR` → `/opt/minecraft/plugins` の順に探す |
| `LIBROOT` | `/opt/minecraft/libraries`（guava / adventure / bungeecord-chat を拾う） |

ビルドの最後に `SelfCheck` が走る。**1つでも落ちたら jar を作らない。**

Towny の jar は再配布しないのでリポジトリに入れていない。`libs/` に置く（symlink 可）か
`TOWNY_JAR` で指す。`libs/` は `.gitignore` 済み。

MySQL ドライバは jar に同梱していない。サーバーの `libraries/` にある
`mysql-connector-j` を使う（CookingPlugin と同じやり方）。

## 導入

1. `dist/TownActivityBonus-<version>.jar` を `plugins/` に置く
2. 一度起動して `plugins/TownActivityBonus/config.yml` を作る
3. `database:` の `CHANGE_ME` を **CookingPlugin の config.yml と同じ値**で埋める
   （このリポジトリには実値を書かない）
   - ⚠ `charset` は **UTF-8**。`utf8mb4` と書くと接続できない
4. `/townbonus reload`

Towny は `depend`（必須）。Towny が無いサーバーでは読み込まれない。

## コマンド

`/townbonus`（別名 `/tabonus`）。権限 `townbonus.admin`（既定 op）。

| | |
|---|---|
| `info [町名]` | その町のボーナスの**内訳**。住民の最高Lv合計・建国からの日数・活動量ぶん・年数ぶん。町名を省くと自分の町 |
| `reload` | config.yml を読み直してキャッシュを捨てる |
| `selftest` | 計算部分の自己検査 |
| `status` | 設定の要約。資格情報は表示しない |

## 設定（`config.yml`）

| キー | 既定 | 意味 |
|---|---|---|
| `enabled` | `true` | false で常にボーナス 0（アンインストールせず止められる） |
| `debug` | `false` | DB を読めなかった理由をログに出す |
| `bonus.activity.enabled` | `true` | 活動量ぶんの有効/無効 |
| `bonus.activity.level-divisor` | `10` | 合計Lv をこの値で割った商がボーナス |
| `bonus.activity.max` | `30` | 活動量ぶんの上限 |
| `bonus.age.enabled` | `true` | 年数ぶんの有効/無効 |
| `bonus.age.days-per-step` | `30` | 何日ごとに |
| `bonus.age.blocks-per-step` | `2` | 何チャンク増やすか |
| `bonus.age.max` | `12` | 年数ぶんの上限 |
| `skills.mining` | `true` | 採掘を数える |
| `skills.fishing` | `true` | 釣りを数える |
| `skills.cooking` | `true` | 料理を数える |
| `skills.agriculture` | `false` | 農業を数える（下の曲線が必要） |
| `agriculture-curve.a` / `.b` / `.c` | `0.01` / `0.25` / `2.0` | `次のLvまで = a*Lv^3 + b*Lv^2 + c` |
| `agriculture-curve.max-level` | `100` | 導出レベルの上限 |
| `cache.ttl-seconds` | `300` | 町ごとの結果の有効期間（最低 30） |
| `cache.refresh-cooldown-seconds` | `30` | 失敗後の再試行間隔（最低 5） |
| `database.enabled` | `true` | false で DB を引かない（活動量は 0） |
| `database.host` | `CHANGE_ME` | |
| `database.port` | `3306` | |
| `database.name` | `CHANGE_ME` | 本番は `minecraft` |
| `database.username` | `CHANGE_ME` | |
| `database.password` | `CHANGE_ME` | |
| `database.useSSL` | `false` | |
| `database.allowPublicKeyRetrieval` | `true` | |
| `database.charset` | `UTF-8` | **`utf8mb4` と書くと接続できない** |
| `database.connect-timeout-seconds` | `5` | 接続 5 秒 / 読み取り 20 秒で諦める |

`skills.agriculture` を true にするときは、**係数を Agriculture 側の設定と必ず揃える**こと。
ずれると導出レベルがずれる。揃えられないなら false のままにする。

## 戻し方

| 度合い | やること |
|---|---|
| 一時的に止める | `config.yml` の `enabled: false` → `/townbonus reload`。再起動不要 |
| 活動量ぶんだけ止める | `bonus.activity.enabled: false` → `/townbonus reload` |
| 完全に外す | `plugins/` から jar を削除。`plugman unload TownActivityBonus` でも即時に外れる |

**どの方法でも Towny 側のデータ修復は要らない。** 書き込んでいないので、
上限は次の計算から自動的に素の値に戻る。設定を残したくなければ
`plugins/TownActivityBonus/` ごと消してよい（このプラグイン専用のフォルダ）。

## 構成

```
build.sh                                 ビルド（Gradle 不使用）
dist/TownActivityBonus-1.0.0.jar         成果物
townactivitybonus/src/main/
  resources/plugin.yml, config.yml
  java/net/domcraft/townbonus/
    TownActivityBonusPlugin.java   有効化・設定の読み直し
    MaxTownBlocksListener.java     イベントに加算するだけ（Towny へ書き込まない）
    BonusService.java              町ごとのキャッシュと非同期更新
    BonusCalculator.java           計算そのもの（Bukkit/Towny/DB に依存しない）
    SkillLevelRepository.java      MySQL から読むだけ
    LevelCurve.java                累計経験値 → レベル（農業用）
    PluginConfig.java              config.yml を1個の不変オブジェクトに
    BonusCommand.java              /townbonus
    SelfCheck.java                 計算部分の自己検査
```
