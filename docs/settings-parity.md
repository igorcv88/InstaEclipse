# Settings parity

Every setting is in both menus: the app (`fragments/FeaturesFragment.java`) and the menu inside
Instagram (`utils/dialog/DialogUtils.java` + helpers). Same page, same group, same label, same default.
`SettingsParityTest` checks this on every unit test run.

Print the full list (every key, label and default on both sides):

    cd app && javac -d /tmp/p src/test/java/ps/reso/instaeclipse/utils/dialog/SettingsParitySource.java \
      && java -cp /tmp/p ps.reso.instaeclipse.utils.dialog.SettingsParitySource

## Pages (2026-12-23)

| Page | Group | Switches | Values |
|---|---|---|---|
| ads | Privacy | 6 | 1 |
| app | Tools | 10 | 1 |
| cosmetics | Appearance | 4 | 2 |
| dev | Tools | 2 | 0 |
| distract | Privacy | 7 | 2 |
| downloader | Media | 25 | 5 |
| feed | Browsing | 34 | 3 |
| fix | Tools | 1 | 1 |
| ghost | Privacy | 20 | 0 |
| glass | Appearance | 12 | 0 |
| history | Media | 8 | 0 |
| instants | Messages | 9 | 0 |
| interactions | Browsing | 6 | 0 |
| location | Privacy | 1 | 2 |
| lock | Privacy | 7 | 2 |
| messages | Messages | 26 | 2 |
| navigation | Browsing | 12 | 2 |
| postmenu | Media | 5 | 1 |
| profiles | Browsing | 16 | 8 |
| qt (quick toggles) | hidden | 13 | 0 |
| reels | Browsing | 21 | 8 |
| stories | Browsing | 7 | 1 |
| theme | Appearance | 6 | 3 |
| unsent | Messages | 15 | 0 |

## Allowlist (one menu only)

| Item | Only in | Why |
|---|---|---|
| page appstyle | app | the app's own look, not Instagram's |
| page shortcuts | app | search-only rows that point at other pages |
| page backup | Instagram | the app has its own backup screen |
| page restart | Instagram | restarts Instagram from inside it; the app has its own row |
| page about | Instagram | the app shows this as its own screen |
| app: mutedNotificationChannels | Instagram | lists Instagram's own notification channels |
| downloader: downloaderCustomPath / Uri | app | the system folder picker runs only in the app |
| downloader: pinnedStoryLimit / Users | Instagram | pinned stories are kept inside Instagram |
| lock: lockDirectPasscode / Salt | Instagram | the passcode is set inside Instagram |

## Action rows (not settings, not checked)

- Instagram only: unsent list, open history, instant history, current chat actions, analyzer
  watchlist, manage hidden chats, wallpaper browser, font/emoji pick and browse (files live in
  Instagram), open links here, open IG dev options, pause now, clear cache now, cached/pinned stories.
- App only: patch diagnostics, crash reports, download folder picker.

## In neither menu (on purpose)

- hideAiReels: the AI label is not readable on every Instagram version.
- hideFeedAudioIcon, hideFeedMadeWithEdits, hideProfileInterests, hideProfileSong: hooks kept from 0.8.3, no row.
- confirmFollow, confirmUnfollow, hideFeedLikeCount, hideFeedShareButton, removeEmptyBottomSpace: no hook reads them.
- liquidGlass (old key), isDistractionFree (internal state).
