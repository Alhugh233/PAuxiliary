# PAuxiliary

[简体中文](README.md) | [English](README.en.md) | **日本語**

PAuxiliary は [Pixiv](https://play.google.com/store/apps/details?id=jp.pxv.android) (jp.pxv.android) 向けの LSPosed 補助モジュールです。

> **注意**：本モジュールは Vibe Coding で開発されているため、コード品質にはばらつきがあります。自己責任でご利用ください。

### 機能

- **人気順の無期限トライアル** — 人気順検索の 7 日間トライアルが期限切れになりません。プレミアムアカウントでは Pixiv 本来の動作を維持し、このフックの影響を受けません。

- **広告ブロック** — 初期状態は有効で、モジュール設定から無効にできます。Pixiv のフィード、作品詳細、オーバーレイ、インタースティシャル広告を非表示にします。DexKit で広告有効判定を構造から特定し、固定の難読化クラス名に依存せず、グローバルなリモート設定も変更しません。

- **PID 検索** — メイン検索ページ上部に「PID」セグメントを追加し、専用の PID 検索ページを開きます。PID を入力して「検索」を一度押すと、イラスト/漫画作品、小説、ユーザー、漫画シリーズ、小説シリーズを同時に検索します。結果はカードで表示され、カードをタップすると対応する詳細ページを開きます。作品カードにはプレビュー画像、ユーザーカードにはアイコン、アカウント、自己紹介、作品数/小説数/フォロー数、プレミアムアカウントには Premium バッジを表示します。「直接開く」ボタンでは、イラスト/漫画、小説、ユーザー、漫画シリーズ、小説シリーズをダイアログで選択して直接ジャンプできます。検索結果ページには PID セグメントを追加しません。

- **閲覧履歴の解放** — プレミアムでなくても Pixiv 標準の閲覧履歴入口を開けます。初期状態は有効で、モジュール設定から無効にできます。一覧の内容は Pixiv サーバーの応答に依存します。

- **ローカル閲覧履歴** — 閲覧履歴ページ上部に「Pixiv / ローカル」の切り替えを追加します。ローカルタブは Pixiv 標準の履歴リスト（標準履歴 adapter と標準 item レイアウト）を再利用し、履歴は MMKV に保存、作品メタデータは必要に応じて App API から補完します。ローカルモードでは作品を長押しすると「この履歴を削除」が表示され、確認後に削除して削除用 tombstone も記録されます。非プレミアムアカウントでは初期状態でローカルタブを表示します。
上部の 2 つのタブはデータソース（サーバー履歴 / ローカル MMKV）だけを切り替え、リスト UI は Pixiv 標準の閲覧履歴ページのままです。

- **GitHub クラウド同期** — モジュール設定で GitHub リポジトリ、ブランチ、ファイルパス、Token を設定し、ローカル閲覧履歴をリポジトリ内の JSON ファイルと双方向マージします。手動同期、起動時/閲覧履歴ページを開いた時/新しい履歴の記録後の自動同期、6 時間ごとの定期同期に対応します。Token は Android Keystore で暗号化され、端末内にのみ保存され、同期内容には含まれません。

- **カバーラベル** — イラストカバーの左下に `R18`、`R18G`、`AI` ラベルを表示します。初期状態は有効で、モジュール設定から無効にできます。

- **R18/R18G ぼかし** — R18/R18G のイラストカバーと作品詳細のプレビュー画像をぼかします。ぼかし半径は調整可能（5～50dp、初期値 24dp）。初期状態は有効で、カバーぼかしと詳細ぼかしはモジュール設定で個別に無効にできます。Android 12 以上では `RenderEffect` によるリアルタイムぼかし、Android 11 以下では不透明度を下げて暗いカラーフィルターをかけるフォールバックを使用します。

- **モジュール設定** — サイドバーに「モジュール設定」項目を追加し、モジュール独自の全画面 Compose Material 3 Expressive 設定ページを開きます。「設定」と「このモジュールについて」の 2 つのタブがあります：
  - 切り替え可能：広告ブロック、カバーラベル、カバーぼかし、詳細プレビューぼかし、M3E ダイアログ、閲覧履歴の解放
  - 調整可能：ぼかし半径
  - 常時有効：PID 検索、モジュール設定入口、作品詳細ダイアログ、トライアル回避

- **トレンドタグ長押し** — 検索ページでトレンドタグを長押しすると、操作メニューを表示します：タグを検索、サンプル作品を開く、作品情報を表示。通常のタップは元の検索動作を維持します。

- **M3E ダイアログ** — 初期状態は無効。有効にすると、Pixiv 標準のタイトル/本文/ボタンダイアログとリストメニューを Material 3 Expressive スタイルに置き換えます。リストメニューはボトムシートを使用します。切り替え後は Pixiv の再起動が必要です。カスタム View、Spinner、オーバーフローメニューは現時点では標準のままです。

- **作品詳細** — 作品を長押し → メニューに「詳細を表示」を追加。ダイアログには作品名、作者名、作品 PID、ユーザー PID を表示し、長押しでコピーできます。

- **表示設定** — サイドバーの「表示設定」項目を維持し、タップすると Web 版の閲覧/表示設定を開きます。

- **多言語** — Pixiv の現在の言語に合わせます。English / 简体中文 / 日本語 に対応。

### スクリーンショットとデモ

#### UI

<table>
<tr>
<td><img src="images/pid-search.png" width="260" alt="PID 検索と直接開く"></td>
<td><img src="images/module-settings-entry.png" width="260" alt="モジュール設定入口"></td>
</tr>
<tr>
<td><img src="images/r18-blur.png" width="260" alt="R18 カバーぼかしとラベル"></td>
<td><img src="images/trial-bypass.png" width="260" alt="人気順トライアル"></td>
</tr>
</table>

#### GIF デモ

**PID 全種類検索と直接開く**

<img src="images/pid-search-demo.gif" width="300" alt="PID 検索デモ">

**M3E ダイアログと作品詳細**

<img src="images/m3e-dialogs-demo.gif" width="300" alt="M3E ダイアログと作品詳細デモ">

**トレンドタグ長押しで作品を開く**

<img src="images/trend-tag-demo.gif" width="300" alt="トレンドタグ長押しデモ">

### 仕組み

| 機能 | フック対象 | 検出方法 |
|---|---|---|
| トライアル日数 | `su3.q()` | DexKit：`86400000L` の数値 + `SharedPreferences.getLong` 呼び出し + `long()` シグネチャ |
| 広告ブロック | フィード / 詳細 / オーバーレイ / セルフサーブ広告とインタースティシャルの有効判定 | DexKit で `AccountManager` フィールド + `"isPremium"` から Premium 状態クラスを特定し、「その型のフィールドを 1 つだけ持つ + 引数なし boolean メソッド」という形で広告ゲートを探して `false` を返す。フォールバックのクラス名も構造を検証 |
| PID 検索 | メイン検索ページの `SegmentedLayout` 上部バー | 直接クラス名 + DexKit フォールバック；`setOnSelectSegmentListener` をフックし、4 番目のセグメントを追加して PID ページを注入 |
| 全種類 PID 検索 | `app-api.pixiv.net` App API | ホストの `AccountManager` の `net.pixiv` トークンで illust/novel/user/series を検索 |
| カバーラベル / カバーぼかし | `ThumbnailView.d(bk7, boolean, Integer)`、ランキング `fb4.a()` | DexKit で bind メソッドと作品モデルを特定；フィールド読み取り失敗時は `toString` にフォールバック |
| 詳細プレビューぼかし | `DetailImageViewHolder.bind`、`DetailUgoiraViewHolder.bind` | 直接クラス名；作品モデルの `xRestrict` を読み、プレビュー View にぼかしを適用 |
| トレンドタグ長押し | 検索ページのトレンドタグクリックコールバック | DexKit の `"TrendTag(tag="` / `"SearchIllustAtTrendTag"` でデータクラスとコールバックを特定；`AbstractComposeView` をフックして長押しを判定 |
| M3E ダイアログ | Dialog builder `create()` / `show()` | DexKit でパラメータクラス・builder・Dialog クラスを特定；`create()` でタイトル、本文、ボタン、メニュー項目を読み取り、`show()` 時に Compose M3E ダイアログへ置き換え |
| 閲覧履歴の解放 | サイドバーのナビゲーション項目クリック | `ef6.p(MenuItem)` を特定；非プレミアムかつスイッチが有効なら `BrowsingHistoryActivity` を直接起動 |
| ローカル閲覧履歴 | `BrowsingHistoryActivity` 閲覧履歴ページ | `onCreate` で Compose M3E の切り替えを注入；ローカルモードは宿主の標準履歴 adapter を再利用し、履歴を MMKV に統合、App API 経由で Pixiv 標準のイラスト/小説モデルに変換 |
| GitHub クラウド同期 | `api.github.com` Contents API | GET/PUT と `sha` による条件更新；取得→`contentType+workId` でマージ→アップロード；競合時は再取得して再試行；Token は Android Keystore に保存 |
| モジュール設定 | `MainActivity` サイドバー | `NavigationView` を探し、メニュー項目を追加して全画面 Compose Dialog を開く |
| 表示設定 | `MainActivity` サイドバー | `NavigationView` を探し、メニュー項目を追加して Web 設定を開く |
| 詳細を表示 | ダイアログ builder の `create()` | DexKit：`"layout_inflater"` → builder パラメータクラス → `addInvoke` → builder → `create()` |

特定できるクラスは直接クラス名を優先します。難読化クラスは DexKit のバイトコード検索を優先し、失敗時は 6.208.0 の直接クラス名/フィールド名にフォールバックします。

### GitHub クラウド同期

- リポジトリは事前に作成してください。Token には Contents の読み書き権限が必要です（クラシック Token は `repo`、fine-grained Token は Contents: Read and write）
- 既定のブランチは `main`、既定のファイルは `pauxv/history-v1.json`
- マージ規則：`contentType + workId` で重複を排除し、`createdAt` が新しいレコードを優先、最大 300 件；削除は tombstone として同期し、リモートから復活しないようにします
- リモートファイルが存在しても本モジュールのアーカイブでない場合は上書きしません。アップロードはリモートの `sha` による条件更新で、競合時は再取得して 1 回だけ再マージします
- Token は Android Keystore AES-GCM で暗号化し、専用の prefs に保存します。同期データには含まれません

### ビルド

```bash
./gradlew assembleDebug
```

必要なもの：

- `compileSdk 37.1` / `buildTools 37.0.0`
- AGP `9.5.3` / Gradle `9.8.2` / Kotlin `2.4.21`
- JDK 21
- Compose BOM `2026.11.01` / Material3 `1.5.0`

CI は `assembleRelease` でビルドし、未圧縮の APK を直接アップロードします。

### インストール

1. APK をインストール
2. LSPosed でモジュールを有効にし、スコープに `jp.pxv.android` を選択（または静的スコープを使用）
3. Pixiv を強制停止

### 対応バージョン

- Pixiv: **6.208.0** を基準に開発・テスト。難読化クラス/フィールドが変わった場合は DexKit で特定
- Android: **9.0+**（API 28+）。実際の GPU ぼかしには Android 12+（API 31+）が必要
- LSPosed API: **102**
- ローカル履歴は MMKV 2.x を使用するため、64 ビットの Pixiv プロセスが必要です。32 ビットの場合は旧 SQLite の記録にフォールバックします。

### サードパーティ製オープンソース

- [libxposed](https://github.com/libxposed/api) — Apache-2.0
- [DexKit](https://github.com/LuckyPray/DexKit) — Apache-2.0（`Core/` は LGPL-3.0）
- [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) — Apache-2.0
- [MMKV](https://github.com/Tencent/MMKV) — BSD-3-Clause
- AndroidX / Jetpack Compose / Material Components — Apache-2.0

完全な声明は [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) を参照してください。

### ライセンス

[Apache-2.0](LICENSE)
