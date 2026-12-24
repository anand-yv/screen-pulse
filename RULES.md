# Screen Pulse — Project Rules

The rules every change to this project follows. If a change breaks a rule, either fix the change or
edit this file in the same commit and say why. Keep it short enough to actually be read.

Status words: **MUST** = required, **SHOULD** = default unless there is a reason, **MAY** = optional.

---

## 1. What the app is

A tiny, ad-free, offline screen-time tracker for Android. It reads Android's usage statistics,
keeps its own long-term history on the phone, and shows it as charts, lists and a year calendar.

Non-goals: accounts, cloud sync, ads, analytics, social features, blocking or limiting apps.

---

## 2. Privacy and security (non-negotiable)

1. **No `INTERNET` permission. Ever.** The app MUST NOT make a network call, load a remote font,
   image or config, or include a library that does. Adding the permission needs an explicit decision
   from the owner and an update to this section. The only outward links are the Developer rows in
   Settings, which hand a URL to the user's browser (`ACTION_VIEW`); the app itself sends nothing.
2. **No analytics, crash reporters, ad SDKs or tracking IDs.**
3. **All data stays on the phone.** The only copies are the app's own database and Android's own
   backup of it (see §5.5).
4. **Permissions are minimal and justified.** Current list, each with its reason:
   | Permission | Why |
   |---|---|
   | `PACKAGE_USAGE_STATS` | the whole point: reading per-app foreground time (user grants it in Settings) |
   | `RECEIVE_BOOT_COMPLETED` | re-arm the periodic sync job after a reboot |
   Do NOT add `QUERY_ALL_PACKAGES`; app names/icons come from the `<queries>` launcher intent.
5. **Components.** Only `MainActivity` is exported. The sync service is `exported="false"` and
   protected by `BIND_JOB_SERVICE`. New components default to `exported="false"`.
6. **No secrets in the repo** (keystores, passwords, tokens, `local.properties`). They are git-ignored.
7. **Logs MUST NOT contain package names, usage numbers or any user data.** Prefer no logging.

---

## 3. Size budgets (the app must stay light)

| Thing | Budget | Today (see §13 for how it is measured) |
|---|---|---|
| Release APK | **≤ 150 KB** | ~55 KB |
| History database growth | **≤ ~1 MB per year** of daily use | ~40 bytes × (apps used per day) × 365 |
| Icon/name cache (for uninstalled apps) | **≤ ~1 MB**, pruned automatically | only apps that have history |
| Everything else on disk (prefs) | a few KB | — |

Rules that keep it there:

1. **No third-party libraries.** Plain Android framework only (no AndroidX, Kotlin stdlib, Compose,
   image loaders, chart libraries). A new dependency needs a written reason and a measured size cost.
2. **R8 shrinking and resource shrinking stay on** for release builds.
3. **No bitmaps in `res/`.** Icons are vector drawables. Charts are drawn in code.
4. **Data is stored once.** One row per (day, package) — never per event or per session.
5. **Don't store noise.** Rows under 1 second are dropped. Launcher/home apps are excluded.
6. **Writes must not grow the file.** Re-saving a day replaces its rows inside one transaction;
   it never appends duplicates. Clearing history runs `VACUUM` so the space is returned.
7. **Caches are bounded and pruned.** `AppCache` keeps a name and a 96×96 icon only for packages
   that still have history, and removes the rest after every sync.
8. **No unbounded files:** no log files, no debug dumps, no exported copies written by the app.
9. A change that moves the APK by more than **10 KB**, or adds a recurring write, MUST say so in its
   description.

---

## 4. Architecture

Pure framework Java, programmatic views (no layout XML), `minSdk 26`, `targetSdk 34`.

| File | Responsibility |
|---|---|
| `MainActivity` | shell, bottom navigation, Home / Insights / App detail / Settings screens |
| `Collector` | reads `UsageStatsManager` events → per-day, per-app totals; the only place that talks to it |
| `Store` | SQLite history (`usage(day, pkg, ms)`); all SQL lives here |
| `SyncJob` | `JobScheduler` job, every 6 h, persisted across reboots |
| `Periods` | date maths for Day/Week/Month/Quarter/Year/Custom |
| `AppCache` | remembers names/icons so uninstalled apps still read correctly |
| `Ui` | colours, preferences, small view builders, formatting |
| `ChartView`, `PieView`, `HeatView`, `WaveBar` | custom-drawn views |
| `Sheet` | the app's own pop-ups (confirm, input, date range) |

Rules:
1. **UI code never runs SQL or queries `UsageStatsManager`.** It asks `Store`/`Collector`.
2. **No work on the main thread that can block**: storage-stats queries, `UsageStatsManager`
   scans and file I/O run off-thread. (Local SQLite reads of a few thousand rows are the accepted
   exception; keep them small.)
3. **Custom views allocate nothing in `onDraw`** (paints, paths and arrays are fields).
4. One class, one job. If a file passes ~1,000 lines, split it before adding more.

---

## 5. Data rules

1. **Schema.** `usage(day INTEGER yyyymmdd, pkg TEXT, ms INTEGER, PRIMARY KEY(day, pkg)) WITHOUT ROWID`.
   Day keys are local-time calendar days.
2. **Source of truth is the user's history in `usage.db`.** Android only keeps ~9 days; once a day
   is saved it is final, except today and yesterday, which are refreshed on every sync.
3. **Uninstalling an app MUST NOT delete its history.** Reinstalling continues from the old total.
   Refreshing today/yesterday MUST NOT wipe rows of apps that are no longer installed (Android drops
   their usage). This is covered by the check in §12.
4. **Only "Clear history" deletes history**, always behind a confirmation, and it also clears the
   name/icon cache and vacuums the file.
5. **Backups.** The database is included in Android backups (so a new phone keeps its history);
   the regenerable icon cache is excluded (`res/xml/backup_rules.xml`, `data_extraction_rules.xml`).
6. **Schema changes** bump `Store`'s version. While the project is pre-release and the owner is the
   only user, `onUpgrade` may drop and recreate the table. **Once there is a second user, a schema
   change MUST migrate data in one transaction and be tested on a copy with real rows.**
7. All writes use transactions. Cursors are always closed (try-with-resources).
8. Settings live in `SharedPreferences("prefs")`; keys are constants in `Ui`.

---

## 6. UI rules

1. **No stock Android widgets for interaction chrome.** No `AlertDialog`, `DatePickerDialog`,
   `PopupMenu`, `Spinner` or default `Toast` styling for decisions — use `Sheet`, chips, and the
   custom views. (A plain `Toast` for a short "Synced" confirmation is the only exception.)
2. **Colour meaning is fixed:** green = low, orange = near the daily goal, red = over it
   (`Ui.LEVELS`, `good/warn/bad`). Pie/ranking colours are a separate palette (`Ui.RANK`).
   Never use red/green for anything unrelated to that meaning.
3. **Both themes, always.** Every screen is checked in Light and Dark. Colours come from `Ui` or
   `values`/`values-night`; no hard-coded colours in screens except the shared palettes.
4. **Touch targets ≥ 40 dp** (chevrons, chips, buttons). Text sizes in `sp`, spacing in `dp`.
5. **Text contrast ≥ 4.5:1** against its background for body text, in both themes.
6. **Don't colour-only.** A coloured status always has text next to it ("Over goal", "▲ 54%").
7. **Alignment.** Columns that repeat down a list (rank, value) have fixed widths so 9 → 10 → 100
   never shifts the layout.
8. **Motion is short and optional-feeling:** ≤ 700 ms, ease-out, only on first show of a chart.
   No endless animations (battery).
9. **Charts are interactive where they show numbers:** tap or slide shows the value.
10. Settings that change the look (theme, accent, pie style, progress style, goal) apply
    immediately without restarting the app.

---

## 7. Code standards

1. Java 17, 4-space indent, 120-column soft limit, braces on every `if`/`for` body that spans lines.
2. Naming: classes `PascalCase`, methods/fields `camelCase`, constants `UPPER_SNAKE`.
3. Comments say **why**, not what. Public-ish helpers get a one-line Javadoc.
4. No dead code, no commented-out code, no `TODO` without an owner and reason.
5. Null/empty handling at every boundary with the OS (`UsageStatsManager` may be null; a package may
   be gone; cursors may be empty).
6. Guard newer APIs with `Build.VERSION.SDK_INT`. Lint's `NewApi` error is a build-blocker.
7. Use `Locale` explicitly in `String.format`.
8. Numbers shown to people use `Ui.fmt` (durations) and `Ui.fmtBytes` (sizes) so every screen agrees.

---

## 8. Quality gates (before anything is called done)

1. `./gradlew assembleRelease lintRelease` succeeds with **0 lint errors**. New warnings need a
   reason (fix or suppress with a comment).
2. Installed on a real phone and looked at: the screen changed **and** the screens next to it,
   in Light and Dark.
3. `adb logcat -s AndroidRuntime:E` is empty after exercising the change.
4. Size budgets in §3 re-checked if the change touched storage, assets or dependencies.
5. Manual regression list in §12 run for anything touching data, sync or navigation.

---

## 9. Build, versioning, release

1. Build: `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`.
2. Versioning is SemVer in `versionName` (`MAJOR.MINOR.PATCH`); `versionCode` increases by 1 for
   every build that leaves the machine.
3. **Signing:** the release APK is currently signed with the *debug* key so it installs directly.
   That is fine for personal use and **MUST change before publishing anywhere**: create a private
   release keystore, keep it out of the repo, and back it up (losing it means no updates).
4. `targetSdk` is raised to the newest stable level at least once a year, after testing.
5. Keep `CHANGELOG` entries (below) for every user-visible change.

---

## 10. Git and review

1. Small commits, one purpose each. Message format: `area: what changed` (imperative), e.g.
   `store: keep history for uninstalled apps`. Body explains why when it is not obvious.
2. `main` always builds. Work happens on short branches; merge when §8 passes.
3. Never commit `build/`, `.gradle/`, `local.properties`, keystores, or screenshots of real usage.
4. **Screenshots and recordings taken during testing contain personal usage data.** Keep them out of
   the repo and delete them when done.

---

## 11. Testing and device safety

1. There is no automated suite yet. **SHOULD** add JVM unit tests for the pure logic first:
   `Periods` (week/month/quarter edges, DST days), `Ui.fmt`, `Store` queries (Robolectric-free
   by keeping SQL in `Store`), and `Collector.compute` event stitching.
2. When driving the phone with `adb`: confirm the app is in focus before every tap or swipe; never
   tap blind on a screen that may be the launcher, notification shade or another person's app;
   never touch a phone that is on a call or locked.
3. Never uninstall or modify the user's other apps to test a feature.

---

## 12. Manual regression checklist

Run the relevant lines after any change to data, sync or navigation.

- [ ] Fresh install → grant usage access → Home shows today within a few seconds.
- [ ] Home chart: slide over bars → hero card shows that day; lifts back on today.
- [ ] Insights: Day / Week / Month / Quarter / Year / **Custom**; ‹ › navigate; chart tap + slide.
- [ ] Top apps: Share bar ⇄ Pie chart; tap a pie slice → centre shows app and time.
- [ ] All apps list: ranks 1–99 stay aligned; times right-aligned.
- [ ] Activity grid: full year, scrolled to latest, busiest day ringed, year arrows work.
- [ ] Custom date range: pick start, end, quick picks; future days are disabled.
- [ ] Settings: theme (System/Light/Dark), accent, goal (incl. custom), dashboard default,
      pie style, progress style, week start — each applies immediately.
- [ ] Sync now updates "Last synced"; Clear history asks first, empties the data, and the app
      re-collects the last ~9 days.
- [ ] **Uninstall check:** an app with history is uninstalled → its history, name and icon remain,
      the page says "Uninstalled"; syncing does not remove it; reinstalling continues the total.
- [ ] Rotate / change theme while on a sub-screen → no crash, state kept.
- [ ] Reboot → periodic sync still scheduled.

---

## 13. How to measure size

- APK: `ls -l app/build/outputs/apk/release/app-release.apk`.
- On the phone: Settings → *Storage used by this app* shows app size, data and cache.
- History growth: *Days stored* and *Data stored* in Settings; extrapolate to a year and compare
  with the budget in §3.

---

## 14. Known gaps (be honest, fix over time)

- **Strings are hard-coded in English.** There is no `strings.xml`/translation yet (lint
  `SetTextI18n`). Move them out before adding a second language.
- **No automated tests** (§11).
- **Debug-key signing** (§9.3). Licence: MIT (`LICENSE`).
- **`targetSdk 34`** is one level behind the newest (lint `OldTargetApi`).
- **Accessibility:** custom-drawn charts have no screen-reader descriptions; add
  `contentDescription` summaries (e.g. "Monday 3 hours 46 minutes, over goal").
- Only English month/day names follow the phone's locale; layouts have not been checked with
  right-to-left languages or very large font sizes.

---

## 15. Changelog

- **1.0** — Home, Insights, app detail, Settings; Day/Week/Month/Quarter/Year/Custom ranges;
  year activity calendar; top apps as share bar or pie; goal-based green/orange/red colours;
  Light/Dark/System themes; own pop-ups and date picker; history kept for uninstalled apps;
  leaner history table, bounded icon cache, backup rules.

- **1.1** — Insights bars are one per unit (day, week, month, quarter, year) and you slide a finger
  across them to select, with arrows that move a whole page; thinner bars with tighter gaps and a
  shared 12 px corner radius; the Home chart is drawn exactly like the Insights chart, with a date
  range caption; hold the Home card to change its period (Today, Week, Month, Quarter, Year,
  Custom); Most used can show Today, This week, This month or This year; Customize Home to reorder
  or hide the cards; custom goal shown in Settings; steady pill row on Insights; apps open on Day.
