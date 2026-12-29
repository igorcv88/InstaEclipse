# Changelog

## 1.0.0 (versionCode 102), for Instagram 454.0.0.0.55

This fork's version of upstream 1.0.0. The section below is upstream's own list; these are the differences.

- **Made for Instagram 454.0.0.0.55.** Some new features need a newer Instagram and are greyed out there: active time, online
  alerts, expand captions, resume Reels, the repost button in the feed and the hidden requests row
  ([details](docs/COMPATIBILITY_MATRIX.md)).
- **Instagram 460.0.0.30.74 is supported too**, checked offline only: the Direct library, the mirror, unsent messages, view-once
  media and the older messages offline find their place in both versions.
- **Update check fixed.** It read a file of another repository that no longer exists. It now reads this fork's GitHub releases.
  Builds before this one can't find it by themselves and have to be updated by hand once.
- **No code updates over the air.** Upstream's signed module updates would replace this fork's code, so they are off. Fonts, emoji,
  wallpapers and the extra looks still come from upstream's server.
- **The fork's patcher stays.** Upstream's new on-phone patching, the copy under another name and the signing key per phone are
  not included.
- **Unsent messages** keep this fork's capture and in-chat rows, and gain your own unsent messages, saved media, a notification, a
  limit and an export. The list has no limit unless you set one.
- **Glass** uses the material of WaEnhancerX: clear, with refraction and split colours at the edges and no white veil, on every
  surface and also on message bubbles, whichever way Instagram draws the message (Views or Compose). The old "Frosted" default is replaced by it unless you had adjusted it. The glass follows the
  page behind it at the full frame rate, and the bars at the top bend the picture along their lower edge. The floating bottom bar
  keeps a small gap from the edge of the screen.
- **Glass on profiles** (Following, Message, "Suggested for you"): the same clear glass as the message bubbles. It is drawn in
  place of Instagram's grey each time, so it no longer turns white or falls back to grey after a press.
- **Glass bars at the top of Home and profiles** stay in place while the page scrolls, like the header of a conversation: one blur from
  the clock down, fading out at its foot, and round glass behind the buttons. The tabs of a profile stop under the bar. This no
  longer needs the edge-to-edge option. A page laid out in an unknown way keeps its bar below the clock.
- **"Follows you" on profiles** is a small box with a glyph below the bio, with the same glass as the profile's buttons.
- **Full-screen stories** (new switch in Stories, on from the start): the picture covers the whole screen behind the header and the
  reply bar. A tall screen crops the sides by about 9% each. With the glass story bar, the pill and the buttons keep 16dp from the sides.
- **Story opening**: the page Instagram animates while a story opens has the black background and the raised reply bar too,
  on your own stories as well. With only the AMOLED surfaces on, the background alone changes. The reply
  pill grows and shrinks with a short animation when the next story has other buttons.
- **View-once photos** shown in the chat carry a mark: a "1" for view once, an arrow for allow replay. They cover Instagram's own
  photo exactly and follow its sideways swipes with Instagram's own offsets.
- **Read chats stay read with "Hide DM seen"**: refreshing the inbox no longer brings back chats and view-once media you already
  opened. What you read is kept on the phone, per account. The sender still gets "Seen" only when you reply, react or mark the chat
  as read, also after Instagram was restarted, and the "Opened" of a view-once photo shown in the chat waits for the same moment.
- **Read receipt mark** (new switch under "Hide DM seen", on from the start): an eye beside the last received message. Red and
  struck out while the receipt is held, amber while it is sent, green only after Instagram's server accepted it.
- **The ghost on the Direct button** of the navigation bar is gone.
- **Stories stay at the top of the feed**: Instagram no longer lays the story tray over the posts, under the top bar, when you come
  back to a scrolled feed or tap Home.
- **Reels behind Comments and Save**: the rounded cut Instagram makes for its small preview no longer leaves a black band at the
  top that grows as the sheet goes up.
- **Profiles**: on your own profile the tabs stop under the title and share its glass, as on other profiles. Coming back from a post,
  the tabs stay under the title instead of dropping and showing the highlights in the middle of the grid. Opening a post no longer
  leaves the profile showing behind the clock. The photos now pass blurred behind the tabs, the title
  and the clock in the middle of the grid too, and the grid keeps its place when you come back. The highlights
  fade out as the photos come up over them. The glass is there from the first
  frame when you come back from a post, and stays while you swipe between the tabs.
- **DM inbox**: equal space between the header, the search bar, the notes and the list, with glass on Home.
- **Download buttons**: in stories the button is at the top, left of the menu, also on your own; in Reels it is between Save and the
  menu; on posts it also works with the two other ways Instagram 460 builds the action bar. The report says where each one went.
- **Glass behind the Reels side buttons** is gone.
- **Glass controls** (Liquid glass, Customize glass, Advanced): refraction strength, rim width, dynamic light and bevel light join
  blur, refraction, depth, dispersion, tint and the others, for all glass or for one surface.
- **Toasts** show a glyph for what they say (follows you, download, error, copy) in place of the module logo.
- **Older messages offline** (experimental) are now shown in the conversation. Without a connection Instagram did not even make the
  request for them: it waited for the sync, and for the first page of the conversation, which never ended. Right after the
  connection is lost it also gave the request away before the saved messages were read; that now waits.
- **Full backup and restore** (Backup & restore, in the app and in the menu inside Instagram): one compressed file, encrypted
  with your password (AES-256), with everything InstaEclipse keeps in its app and inside Instagram: unsent messages and their
  media, offline conversations, the media library, histories, kept Stories, the locked folder, lists and settings. It warns first,
  asks for the phone's screen lock, and reads the finished file back to check it. A restore checks the whole file before it changes
  anything, then puts everything back where it was; nothing is added twice. Not included: the Instagram login, the passcode of the
  locks, files already in your gallery and the patcher's key. Without the password the file can't be opened by anyone.
- **Kept:** the Direct media library and offline mirror, seen after keep, sorting story viewers and the story diagnostics. These
  texts are only in English and Portuguese.

## Upstream 1.0.0, for Instagram 460.0.0.30.74 and 459.0.0.39.68

The first stable release. It installs over 0.8.3 and keeps your settings.

### Before you update
- With root you need **Vector 2.2 or newer**. Frameworks that only support the classic Xposed API stay on 0.8.3-L.
- Without root, patch Instagram once more after updating the app. It installs over your patched Instagram. Until then, downloads and settings sync are paused in it.
- Get Instagram from APKMirror, not the Play Store. Home shows which Instagram versions are supported and links to the right one.

### The app and setup
- **New look.** The app and the menu inside Instagram share one design, in light and dark. Search finds every row inside each page, in your language and in English, and opens it.
- **Guided setup.** The app checks your phone and shows the way that fits it: Vector, Shizuku or neither. Home says honestly whether InstaEclipse is active in Instagram.
- **Home knows your Instagram.** It shows if your version is supported, tells you when a newer supported one is out and has a Get Instagram button.
- **Patching on the phone**, without downloading anything, in clear steps. It continues in the background with a progress pill, checks free space first and explains what went wrong. Afterwards it can clean up, and later it tells you when the patched Instagram needs patching again.
- **Instagram as a separate app** (no root): a second Instagram under its own name next to the official one. Patching again updates the same copy and keeps its login.
- **Your own signing key** for the patched Instagram, made on your phone, with a password-protected backup.
- **Small updates without a new install.** Fixes can arrive when Instagram starts. They are signed, the Updates page shows the one in use, and you can turn them off.
- **Backup and restore** keep everything, also your lock, ring speeds and chosen looks.
- **Honest switches.** A feature that doesn't work on your Instagram version is greyed out and says so.
- **Quick buttons** for the Analyzer and Media Center at the top of the menu, New labels that go away once seen, and a Fix problems group.
- **Clearer logs.** The release only records errors. Share sends the log with the app version and build, Instagram version, Android version and phone at the top.
- **18 languages**, a Support page, and contributors with links to their pages.

### Liquid glass
- A **Glass menu** with a live preview and a choice of glass styles. Each surface has its own switch.
- Glass for the **tab bar** and the **top bars** of Home, Explore and Profile, the search field, and the buttons on profiles.
- Glass in **chats**: the header, the message bar and the messages, with blur, tint and readable text.
- Glass **sheets, pop-up menus and share sheet**, the **call screen**, the Reels side buttons, the story reply bar and your own story's buttons.
- **Bar size**: change the height and width of the tab bar and the size of the selected tab's bubble, with Reset.

### Cosmetics and themes
- **Characters** for the Reels and feed video seek bar, double-tap like, pull to refresh, story rings, the story progress bar, typing dots and the voice recording wave. Use one for everything or pick one for each place, see it play before you choose, or use your own picture or GIF.
- **Story ring speed**, from 0.25x to 3x, or still.
- **Chat wallpapers**: live, moving, characters and countries, or your own picture or video, also from the chat's own menu.
- **Get more store** with more characters, rings, scenes and wallpapers to download.
- **Fonts and emoji**: built-in text fonts and emoji packs, and free ones to download.
- **Themes** for light and dark mode, picked from preview cards. A Restart button instead of a restart on its own.
- **Edge to edge**: Instagram uses the whole screen, also behind the clock and the navigation buttons. Off by default.

### Messages
- **Unsent messages** stay in the chat with an Unsent label, also those unsent while you were offline. Choose which kinds to keep (text, photos, videos, voice messages, GIFs, stickers, shared posts), how many and for how long. Optional: your own unsent messages, saved media, a notification and a lock.
- **Ghost mode** in one place, with a badge on the DM button while it is on, and separate mark-as-read switches.
- **Exact active time** and a more accurate active status.
- **Typing and online alerts**, for everyone or only for people you choose.
- **Pin more chats** (on your phone only) and **conversation sounds**.
- **Hide buttons in the message box**: camera, gallery, sticker, voice message. Also hide the call buttons, sharing as a note and Hidden requests.
- **Turn off** double tap reactions, and the swipe up that turns on vanish mode.
- **InstaEclipse button in chats**: choose where it sits.

### Downloads, Media Center, Instants and History
- **Download buttons** on posts, Reels, Stories and in View Once, each with its own switch.
- **Select posts on a profile** to download them together, and quick carousel download.
- **Split media by type**, keep the original post date, save to a collection, and a progress notification with Retry.
- **Media Center**: everything InstaEclipse downloaded in one place, with who posted it and when, collections, a locked folder and a mini player.
- **Instants**: keep the ones you open, swipe to the next one, pinch to zoom, a save button, a preview before sending, and allowing screenshots only there.
- **History** of the posts, Reels, stories, highlights and profiles you looked at. You choose what is kept, after how many seconds, for how long and how much space it uses, with an optional lock. It stays on your phone.

### Feed, Reels, stories and profiles
- **Home on Following** and **full screen Home**. Keep Home in place when you tap its tab again.
- **Hide Repost and Save**, separately on Home and on other posts.
- **Turn off gestures** one by one: pull to refresh, swipes between tabs, double tap on comments, pinch to zoom, hold to preview.
- **Comments** open without the keyboard, and comment GIFs show their name.
- **Select text** in posts, Reels, comments and bios.
- **Reels**: resume where you left off, Data saver on mobile data, hold for quality, and normal brightness for HDR videos.
- **Reels limit**: Reels close after a number of Reels or minutes you type, then open again after a break.
- **Focus schedule**: pick days and times when only messages work. It can't be changed while it runs.
- **Stories**: hide the Suggested page between stories.
- **Analyzer**, much bigger: who's new, who left, who doesn't follow back, a 14-day chart, a keep list, an update log and a lock. It only notes what Instagram already shows you and stays on your phone.
- **Profiles**: "Follows you" on its own line that also shows when you follow each other, and copy the username with a long press.

### Safer
- Names, chat titles and ids are kept out of the log, so it is safer to share. Still look through it first.
- An app lock needs a passcode before it can go on, and turning it off needs the passcode.
- The patcher checks that every part of the Instagram you picked was made by Meta, and refuses a file made to fill your storage.
- Another app can't pose as InstaEclipse to read or change your settings.
- Downloaded looks and updates are checked before they are used.
- The raw crash file, which can hold private data, is only saved when you allow it, for one report at a time.

## 0.8.3

Earlier versions were announced in the [Telegram channel](https://t.me/Eclipse_mods_a).
