# Cosmetics catalog: what InstaEclipse checks

`COSMETICS-CATALOG.md` is the shared format (copied from the worker's spec, change it only together
with the live page and the submissions repo). This file is the app side: the exact checks the app
runs, so the validator in `tools/cosmetics-repo/` can run the same ones. Nothing here changes the
format; it only fills in details the spec leaves open.

## Where things live

| what | where |
|---|---|
| catalog | `https://get.eclipsemods.com/instaeclipse/cosmetics/catalog.json` (UPDATE_URL + `/cosmetics/`) |
| app code | `ui/cosmetics/` (CosmeticCatalog, CosmeticStore, CosmeticShader, Cosmetics), `utils/update/CosmeticsHttp`, `utils/dialog/CosmeticsStorePage` |
| downloads | Instagram's `filesDir/ie_cosmetics/` (`files/<kind-folder>/<name>`, packs unpacked in `pack/<id>-<sha8>/`, `installed.json`) |
| catalog cache | Instagram's `cacheDir/ie_cosmetics/` (catalog.json refreshed after 5 minutes when the store is open, else once a day; a preview is kept as long as the catalog names the same path, and previews it no longer names are removed) |
| submissions | `tools/cosmetics-repo/` (ready folder for the private Eclipse Git repo, validator, publish script) |

## catalog.json

- At most 512 KB, `version` must be `1` (any other version: the store shows nothing new, downloads keep working).
- At most 500 items; a broken item is skipped, the rest still show.
- `id`: `^[A-Za-z0-9]{1,48}$`, unique (the first one wins).
- `kind`: `wallpaper.static`, `wallpaper.moving`, `wallpaper.live`, `ring`, `chatscene`, `storybar`, `typingdots`, `pack`.
- `title` 1..60 chars, `author` 1..60 chars, no control characters.
- `licence`: one of `SIL OFL 1.1`, `Apache 2.0`, `MIT`, `CC BY 4.0`, `CC BY-SA 4.0`, `Ubuntu Font Licence`, `Eclipse Mods original`.
  `licence_file` (a SAFE path in `licence/`) is required for every licence except `Eclipse Mods original`.
- `tags`: at most 8, each `^[a-z0-9 -]{1,20}$`.
- `min_module`: `X.Y.Z`; items needing a newer module than the running one are shown greyed with "Needs a newer InstaEclipse".
- Names: id, title, author, tags and every file name go through `BANNED` and `BANNED_WORDS` (same lists as the fonts tab).

### files

`files` is an object; `main` and `preview` are required. Every value is `{"path", "sha256", "size"}`:
`path` matches `^[a-z]+/[A-Za-z0-9]+-[0-9a-f]{8}(-[a-z0-9]+)?\.[a-z0-9]+$`, starts with `<id>-`, `sha256` is 64 lower-case hex,
`size` > 0 and within the cap. The 8 hex after the id are the first 8 of that file's sha256.
Extra keys (`[a-z0-9_]{1,24}`) are allowed for files the params point at (small ring, textures).
**Every file the app downloads is listed in `files`** with its sha256: params name files by path, and the
path must be one of the `files` paths.

| file | folder | extensions | cap |
|---|---|---|---|
| main of `wallpaper.static` | `wallpaper/` | png jpg webp | 8 MB, ≤ 4096 px each side |
| main of `wallpaper.moving` | `wallpaper/` | mp4 webm | 24 MB, ≤ 30 s |
| main of shader kinds, `small` | `shader/` | agsl | 64 KB |
| main of `pack` | `pack/` | zip | 24 MB |
| textures (`iImageN`) | `shader/` | png jpg webp | 2 MB, ≤ 2048 px each side |
| preview | `preview/` | png webp | 512 KB |
| licence_file | `licence/` | txt md | 64 KB (not downloaded by the app) |

### params

- Wallpapers: `dim_light`, `dim_dark` numbers 0..1 (default 0), moving `muted` (always muted in the app anyway).
- Shader kinds: `fps` integer 10..30 (default 20). `uniforms` lists textures, either
  `{"iImage0": {"file": "<path>"}}` or `[{"name": "iImage0", "file": "<path>"}]`; names `iImage0..iImage3`.
- `ring`: `small` = path of the small-avatar program (one of the `files`), optional.

## Shader checks (static, before compiling)

After removing comments:
- ASCII only, at most 64 KB.
- Has `half4 main(float2 <name>)`.
- Every `uniform` is one of: `float2 iResolution`, `float iTime`, `float iDark`, `float4 iAccent` (or `half4`),
  `float iInner`, `float iOuter` (ring kinds only), `float iProgress` (rings, story bars, likes), `shader iImage0..3` (only the ones
  named in params.uniforms). Anything else is refused.
- `for` loops must look like `for (int|float v = <number>; v <|<= <number>; ...)` with a bound ≤ 64.
  `while` and `do` are refused.
- No `#` directives, no `layout`, no `in`/`out` globals besides the above.

Then it compiles once with `new RuntimeShader(text)` off the UI thread (Android 13+); a failed compile
is remembered by sha256 and the place falls back to the built-in default.

## Pack zip

- At most 64 entries, every name `^[A-Za-z0-9_-]{1,48}\.(agsl|png|webp|jpg|json)$` (no folders),
  stored or deflated, at most 48 MB unpacked in total, each entry within its file type's cap above
  (agsl 64 KB, images 8 MB / 4096 px).
- `pack.json` (≤ 16 KB) has any of `ring`, `ring_small`, `chatscene`, `storybar`, `typingdots`, `like`, `wallpaper`.
  Each is a file name in the zip or `{"file": name, "fps": n, "uniforms": {...}}` (uniforms name zip entries).
  `wallpaper` is an image; the others are AGSL programs that pass the shader checks. At least one entry.

## Uniform values the app sets

| uniform | value |
|---|---|
| `iResolution` | size of the drawn area in px (ring: the square round the avatar; story bar: the bar; typing dots: the bubble) |
| `iTime` | seconds, wraps every 3600 |
| `iDark` | 1 dark mode, 0 light |
| `iAccent` | theme accent (custom theme colour, else Instagram blue), premultiplied |
| `iInner` / `iOuter` | avatar edge / outer ring radius in px, centre = iResolution / 2 |
| `iProgress` | 1 for an unseen ring; 0..1 the story bar's progress; the like's 0..1 time |
| `iImageN` | the texture stretched over iResolution: `iImage0.eval(p)` = the live page's `texture(iImage0, p / iResolution)` |

Live wallpapers get tilt from the view (the drawn layer moves a few %), not from a uniform.

## In the app

- Cosmetics > Get more: search, kind chips, cards with preview, size, Download / Use / Remove / Update.
  Update = the catalog has other files for an installed id (new sha); the old files go after the new ones are in.
- Wallpapers are used from the store or from Chat wallpaper (Live tab: built-in Aurora + downloaded live ones;
  Library tab: downloaded static and moving ones). Saved as `WallpaperSpec` kind 6 (CATALOG), key = id.
- Rings, chat scenes, story bars, typing dots and packs: "Use" sets the pref of that place
  (one JSON pref, `cosmeticsInUse`: place -> id; a pack sets all it has). They draw instead of the
  character's own look while a character is on in that place; "Stop using" clears it.
- A missing or broken download never clears a choice: the built-in default shows until the file is there.

## Built-in default set (one per kind, offline)

| kind | built in |
|---|---|
| wallpaper.live | Aurora (`WallShaders`) |
| wallpaper.moving | the 6 Canvas scenes (`MovingScenes`, Java, stay in the APK) |
| wallpaper.static | none needed: Instagram's own background |
| ring / chatscene / storybar / typingdots / like | the built-in Characters: Duck (1), Cat (2), Koi (9), Reaper (17) and the 7 countries (21-27) |

The other 23 live wallpapers moved to the catalog (ids = the old key, capitalised: `Liquid`, `Starfield`, ...).

## Hosted character packs (2026-12-23)

The other 25 characters keep everything in the app (name, seek bar, like, story bar, typing dots, pull to refresh,
the Canvas looks below Android 13) except their three GPU programs: big ring, small ring and chat scene. Those are
catalog `pack` items, `CharXxx` / `VibeXxx` (table in `ui/cosmetics/CharacterPacks.java`, the same in
`tools/cosmetics-repo/tools/convert_characters.py`).

- Made by `convert_characters.py` from the app's sources (`--ref <commit>` before the programs were removed:
  `cb3e9a27`), moved onto the contract: ring `uC/uR/uW/uA/uT/uDark` become expressions of `iResolution`,
  `iInner`, `iOuter`, `iTime` (the ring square is `2 * (r + 1.7 * stroke)` wide, so the stroke is
  `(iResolution.x - 2 * iOuter) / 2.4`), chat `uRes/uT/uDark` become `iResolution`, `mod(iTime, 120)`, `iDark`.
  Checked pixel for pixel against the built-in programs with skia. Previews: `render_character_preview.py`.
- The character's own ring and chat use the pack when it is downloaded (`Cosmetics.character`), without
  touching `cosmeticsInUse`; until then the shared ring and the plain chat sky draw. A pack chosen in the store
  still works like any pack (it overrides every character's ring and chat).
- Choosing such a character (studio pick, a synced pref arriving, a Character chat wallpaper) fetches its pack
  (`Cosmetics.ensureChosen`), and every Instagram start fetches the packs of the designs in use
  (`idsInUse` includes them, so they are never pruned). The Characters studio shows the catalog preview and a
  download mark on Ring and Chat cards until the pack is in the companion app's own copy; a tap downloads it.

## Migration

On Instagram start, a chat wallpaper choice (all chats, light, per chat) that is a moved live wallpaper is
rewritten to the catalog id. If the file isn't there it downloads on an unmetered network, or the app asks
once (a dialog) on a metered one. Until then Aurora shows. The choice is never cleared.
