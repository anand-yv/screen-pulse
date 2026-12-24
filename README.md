# Screen Pulse

**A tiny, ad-free, offline screen-time tracker for Android.**
See how long you use your phone — today, this week, this month, this quarter, this year — with a
friendly Material-style interface. No account, no ads, no internet permission. Your data never leaves
your phone.

<p align="center">
  <a href="https://github.com/anand-yv/screen-pulse/releases/download/v1.0.0/screen-pulse-v1.0.apk"><img src="https://img.shields.io/badge/%E2%AC%87%20Download%20APK-Screen%20Pulse%201.0-2E7D32?style=for-the-badge&logo=android&logoColor=white" alt="Download Screen Pulse APK" /></a>
</p>

<p align="center">
  <b>On your phone? Tap the green button, open the downloaded file, and install.</b><br />
  <sub>Android 8.0+ · 55 KB · free · no ads · <a href="#install-step-by-step">need help installing?</a> · <a href="https://github.com/anand-yv/screen-pulse/releases/latest">all releases</a></sub>
</p>

<p align="center">
  <img src="docs/screenshots/banner.png" alt="Screen Pulse: Home and Insights in light and dark" />
</p>

> The screenshots show the author's own usage.

## Why

Android only remembers about the last 9 days of app usage, and most screen-time apps are heavy,
cluttered, or full of ads. Screen Pulse copies Android's numbers into its own small database, so weeks,
months and years build up, and shows them in a calm, readable way.

- **~55 KB** APK, **no libraries**, no network access.
- History grows by about **1 MB per year**.
- Light, Dark and System themes, six accent colours.

## Features

| | |
|---|---|
| **Home** | Today's total, change vs. yesterday, a 7-day chart you can **tap or slide across**, week/month totals, most-used apps (switch between Today / Week / Month / Year), and the year activity calendar. **Press and hold the top card** to show this week / month / quarter / year or your own dates instead, and use **Customize Home** to reorder or hide the cards |
| **Insights** | Day · Week · Month · Quarter · Year · **Custom date range**; a chart you **swipe through** (one bar per day / week / month / quarter / year) with a goal line; busiest / calmest day and days over goal; **Top apps** as a share bar or a pie chart; a ranked list of every app |
| **App detail** | Tap any app for its own charts, totals, share of your screen time and busiest day |
| **Activity calendar** | A GitHub-style grid for the whole year, one box per day with the day number; the busiest day is ringed |
| **Goal colours** | Set a daily goal (2 h / 3 h / 4 h / 6 h / custom). Green = under half the goal, orange = up to it, red = over |
| **History kept** | Uninstalling an app keeps its history, name and icon; reinstalling carries on from the old total |
| **Settings** | Theme, accent colour, goal, which range Insights opens on (Day by default), Material or classic pie chart, line or wavy progress bars, week start, sync and clear history, and how much space the app itself uses |

<p align="center">
  <img src="docs/screenshots/features.png" alt="Insights, Top apps, Activity calendar and Settings" />
</p>

### Light and dark

<p align="center">
  <img src="docs/screenshots/light-dark.png" alt="Light and dark themes" />
</p>

## Install (step by step)

Requires **Android 8.0 (API 26)** or newer. You don't need a Google account, and nothing is uploaded.

1. **Download.** On your phone, open this link: **[screen-pulse-v1.0.apk](https://github.com/anand-yv/screen-pulse/releases/download/v1.0.0/screen-pulse-v1.0.apk)**
   (or go to the [Releases page](https://github.com/anand-yv/screen-pulse/releases/latest) and tap `screen-pulse-v1.0.apk` under *Assets*).
2. **Open the file.** Tap the download notification, or find it in your *Downloads* folder.
3. **Allow the install.** If Android says *"For your security, your phone isn't allowed to install
   unknown apps from this source"*, tap **Settings**, switch on **Allow from this source**, press back,
   then tap **Install**. If it says *Play Protect* doesn't recognise the app, choose **Install anyway**;
   that's because the app isn't on the Play Store.
4. **Give access.** Open **Screen Pulse** and tap **Open settings**. Android shows *Usage access*:
   switch it on for Screen Pulse. This is the one permission the app needs. It is how Android lets
   any app read screen time.
5. **Done.** The first sync collects the last ~9 days that Android still has. After that, your history
   grows by itself.

## Build from source

You need a **JDK 17 or newer** and the **Android SDK** (platform 34 and build-tools).

```bash
git clone git@github.com:anand-yv/screen-pulse.git
cd screen-pulse

# tell Gradle where your Android SDK is (this file is git-ignored)
echo "sdk.dir=$HOME/Android/Sdk" > local.properties

./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

Install on a connected phone (USB debugging on):

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

Other useful commands:

```bash
./gradlew lintRelease                  # static checks (must show 0 errors)
adb logcat -s AndroidRuntime:E         # crash log while testing
```

> **Note:** the release build is signed with the *debug* key so it installs without extra setup.
> That is fine for personal use. If you publish it, create your own keystore first.

## How it works

1. **Collect** — `Collector` reads Android's `UsageStatsManager` events (app resumed / paused, screen off)
   and turns them into *milliseconds per app per day*.
2. **Keep** — `Store` saves one row per `(day, app)` in a small SQLite table. A background job runs about
   every 6 hours (and on every app open) so no day is missed. Finished days are never rewritten.
3. **Show** — custom-drawn views (`ChartView`, `PieView`, `HeatView`, `WaveBar`) render the charts; there is
   no chart library.

```
app/src/main/java/app/pulse/screentime/
├── MainActivity   screens: Home, Insights, App detail, Settings
├── Collector      Android usage events → daily totals
├── Store          SQLite history
├── SyncJob        periodic background sync
├── Periods        Day / Week / Month / Quarter / Year / Custom maths
├── AppCache       remembers names + icons of uninstalled apps
├── Ui             colours, preferences, view helpers
├── Sheet          the app's own pop-ups (confirm, input, choose, arrange, date range)
├── TimelineChart  per-day / week / month bar chart you slide across (Insights)
└── ChartView · PieView · HeatView · WaveBar   custom views
```

The project's working rules (privacy, size budgets, UI and code standards, test checklist) are in
[`RULES.md`](RULES.md).

## Privacy

- No `INTERNET` permission — the app cannot send anything anywhere.
- No analytics, ads, or crash reporters.
- Data lives only in the app's private storage (and in Android's own backup of it, if you have backup on).
- **Settings → Clear history** deletes it all.

## Known limitations

- History starts the day you install the app; Android doesn't keep older data.
- App names and labels are English only for now.
- Charts have no screen-reader descriptions yet.
- The first release build uses the debug signing key.

## Roadmap

Things that would make it better, roughly in order:

- [ ] Automated tests for the date maths and storage
- [ ] Translations (move text into `strings.xml`)
- [ ] Screen-reader descriptions for charts
- [ ] Optional daily-limit reminder
- [ ] Home-screen widget
- [ ] Export history as CSV
- [ ] Proper release signing

## Author

Built by **Anand Yadav**, a full-stack software engineer based in Mumbai.

- Portfolio: [helloanand.vercel.app](https://helloanand.vercel.app)
- GitHub: [@anand-yv](https://github.com/anand-yv)
- LinkedIn: [anandyv](https://www.linkedin.com/in/anandyv/)

Issues and pull requests are welcome.

## License

[MIT](LICENSE) © 2026 anand-yv — free to use, change and share.
