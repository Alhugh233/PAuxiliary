# PAuxiliary

[简体中文](README.md) | **English** | [日本語](README.ja.md)

PAuxiliary is an LSPosed helper module for [Pixiv](https://play.google.com/store/apps/details?id=jp.pxv.android) (jp.pxv.android).

> **Note**: This module is developed with Vibe Coding, so code quality varies. Use it at your own risk.

### Features

- **Unlimited popular-sort trial** — The 7-day trial for popularity-sorted search never expires. Premium accounts keep Pixiv's original behavior and are not affected by this hook.

- **Ad blocking** — Enabled by default and can be disabled in module settings. Hides Pixiv's in-feed, work detail, overlay, and interstitial ads. DexKit locates the ad-enable gates structurally instead of hardcoded obfuscated class names, without touching global remote config.

- **PID search** — Adds a "PID" segment to the top bar of the main search page and opens a dedicated PID search page. Enter a PID and tap "Search" once to query illust/manga works, novels, users, manga series, and novel series at the same time. Results are shown as cards; tap a card to open its detail page. Work cards show preview images; user cards show the avatar, account, bio, illust/novel/following counts, and a Premium badge for premium accounts. A "Direct open" button lets you choose illust/manga, novel, user, manga series, or novel series from a dialog and jump directly. The search result page does not get an extra PID segment.

- **Browsing history unlock** — Non-premium accounts can open Pixiv's original browsing history entry. Enabled by default; can be disabled in module settings. The list itself still depends on Pixiv's server response.

- **Local browsing history** — Adds a "Pixiv / Local" switch at the top of the browsing history page. The local tab reuses Pixiv's native history list (native history adapter and native item layouts); records are written to MMKV and metadata is filled from the app API on demand. Long-pressing a work in local mode offers "Delete this record"; after confirmation it removes the record and writes a deletion tombstone. Non-premium accounts open the local tab by default.
The two top tabs only switch the data source: server history or local MMKV; the list UI remains Pixiv's native history page.

- **GitHub cloud sync** — Configure a GitHub repository, branch, file path and token in module settings to merge local browsing history into a JSON file in that repository. Supports manual sync, auto sync on startup/history page open/new records, and a 6-hour periodic sync. The token is encrypted with Android Keystore and never included in the uploaded data.

- **Cover badges** — Shows `R18`, `R18G`, and `AI` badges at the bottom-left of illust covers. Enabled by default; can be disabled in module settings.

- **R18/R18G blur** — Blurs R18/R18G illust covers and work detail previews. The blur radius is adjustable (5–50dp, default 24dp). Enabled by default; cover blur and detail blur can be disabled separately in module settings. Android 12+ uses `RenderEffect` for real-time blur; Android 11 and below falls back to reduced opacity plus a dark color filter.

- **Module settings** — Adds a "Module settings" entry to the sidebar and opens the module's own full-screen Compose Material 3 Expressive settings page with "Config" and "About" tabs:
  - Toggleable: ad blocking, cover badges, cover blur, detail preview blur, M3E dialogs, browsing history unlock
  - Adjustable: blur radius
  - Always on: PID search, module settings entry, work details dialog, trial bypass

- **Trend tag long-press** — Long-press a trend tag on the search page to open an action menu: search the tag, open an example work, or view work info. A normal tap keeps the original search behavior.

- **M3E dialogs** — Off by default. When enabled, Pixiv's own title/message/button alerts and list menus are replaced with Material 3 Expressive dialogs; list menus use a bottom sheet. Restart Pixiv after changing the toggle. Dialogs with custom views, Spinners, and overflow menus remain native for now.

- **Work details** — Long-press a work → "View details" in the menu. The dialog shows the work title, author name, work PID, and user PID; the text can be long-pressed to copy.

- **Display settings** — Keeps the "Display settings" entry in the sidebar; tapping it opens the web-based browsing/display settings.

- **Localization** — Follows Pixiv's current language; includes English / Simplified Chinese / Japanese.

### Screenshots & demos

#### UI

<table>
<tr>
<td><img src="images/pid-search.png" width="260" alt="PID search and direct open"></td>
<td><img src="images/module-settings-entry.png" width="260" alt="Module settings entry"></td>
</tr>
<tr>
<td><img src="images/r18-blur.png" width="260" alt="R18 cover blur and badges"></td>
<td><img src="images/trial-bypass.png" width="260" alt="Popular-sort trial"></td>
</tr>
</table>

#### GIF demos

**PID all-type search and direct open**

<img src="images/pid-search-demo.gif" width="300" alt="PID search demo">

**M3E dialogs and work details**

<img src="images/m3e-dialogs-demo.gif" width="300" alt="M3E dialogs and work details demo">

**Trend tag long-press to open a work**

<img src="images/trend-tag-demo.gif" width="300" alt="Trend tag long-press demo">

### How it works

| Feature | Hook target | Detection |
|---|---|---|
| Trial days | `su3.q()` | DexKit: `86400000L` number + `SharedPreferences.getLong` invoke + `long()` signature |
| Ad blocking | Ad-enable gates for feed / detail / overlay / self-serve ads and interstitials | DexKit finds the Premium state class via an `AccountManager` field + `"isPremium"`, then finds the ad gates by "single field of that state type + no-arg boolean method" and returns `false`; fallback class names are shape-validated too |
| PID search | `SegmentedLayout` top bar on the main search page | Direct class name + DexKit fallback; hooks `setOnSelectSegmentListener`, appends a 4th segment and injects the PID page |
| All-type PID search | `app-api.pixiv.net` App API | Uses the host's `AccountManager` `net.pixiv` token to query illust/novel/user/series |
| Cover badges / cover blur | `ThumbnailView.d(bk7, boolean, Integer)`, ranking `fb4.a()` | DexKit locates the bind method and work model; falls back to `toString` if field reads fail |
| Detail preview blur | `DetailImageViewHolder.bind`, `DetailUgoiraViewHolder.bind` | Direct class names; reads the work model's `xRestrict` and applies blur to the preview View |
| Trend tag long-press | Trend tag click callback on the search page | DexKit uses `"TrendTag(tag="` / `"SearchIllustAtTrendTag"` to locate the data class and callback; hooks `AbstractComposeView` to detect long presses |
| M3E dialogs | Dialog builder `create()` / `show()` | DexKit locates the params, builder and dialog classes; `create()` reads title, message, buttons, and items; `show()` replaces the native dialog with a Compose M3E dialog |
| Browsing history unlock | Sidebar navigation item click | Locates `ef6.p(MenuItem)`; when non-Premium and the toggle is on, starts `BrowsingHistoryActivity` directly |
| Local browsing history | `BrowsingHistoryActivity` history screen | Hooks `onCreate` for the Compose M3E switch; local mode reuses the host native history adapter, merges records into MMKV, and maps them to Pixiv native illust/novel models via the app API |
| GitHub cloud sync | `api.github.com` Contents API | GET/PUT with `sha` conditional update; pull → merge by `contentType+workId` → push; refetch on conflict; token stored in Android Keystore |
| Module settings | `MainActivity` sidebar | Finds `NavigationView`, adds a menu item, and opens a full-screen Compose Dialog |
| Display settings | `MainActivity` sidebar | Finds `NavigationView`, adds a menu item, and opens the web settings |
| View details | Dialog builder's `create()` | DexKit: `"layout_inflater"` → builder params class → `addInvoke` → builder → `create()` |

Named classes are preferred when available. For obfuscated classes, DexKit bytecode search is preferred, with a fallback to the 6.208.0 direct class/field names.

### GitHub cloud sync

- Create the repository first. The token needs Contents read/write access (classic token: `repo`; fine-grained token: Contents: Read and write)
- Default branch `main`, default file `pauxv/history-v1.json`
- Merge rule: deduplicate by `contentType + workId`, keep the newer `createdAt`, at most 300 entries; deletions are synced as tombstones so remote entries are not resurrected
- If the remote file exists but is not a PAuxiliary archive, it is not overwritten. Uploads use the remote `sha` for conditional updates and re-fetch/re-merge once on conflict
- The token is encrypted with Android Keystore AES-GCM in a separate preferences file and never enters the sync payload

### Build

```bash
./gradlew assembleDebug
```

Requirements:

- `compileSdk 37.1` / `buildTools 37.0.0`
- AGP `9.5.3` / Gradle `9.8.2` / Kotlin `2.4.21`
- JDK 21
- Compose BOM `2026.11.01` / Material3 `1.5.0`

CI uses `assembleRelease` and uploads the uncompressed APK directly.

### Installation

1. Install the APK
2. Enable the module in LSPosed and select `jp.pxv.android` as the scope (or use the static scope)
3. Force stop Pixiv

### Supported versions

- Pixiv: developed and tested against **6.208.0**; DexKit is used when obfuscated classes/fields change
- Android: **9.0+** (API 28+); real GPU blur requires Android 12+ (API 31+)
- LSPosed API: **102**
- Local history uses MMKV 2.x and requires a 64-bit Pixiv process; on 32-bit processes it falls back to legacy SQLite rows.

### Third-party open source

- [libxposed](https://github.com/libxposed/api) — Apache-2.0
- [DexKit](https://github.com/LuckyPray/DexKit) — Apache-2.0 (`Core/` is LGPL-3.0)
- [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) — Apache-2.0
- [MMKV](https://github.com/Tencent/MMKV) — BSD-3-Clause
- AndroidX / Jetpack Compose / Material Components — Apache-2.0

See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for the full notices.

### License

[Apache-2.0](LICENSE)
