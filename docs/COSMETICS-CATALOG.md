# Cosmetics catalog, format v1

Shared by the app (InstaEclipse), the worker live page (Cosmetics tab, upload + browser preview) and the submissions repo.
Change it only together in all three places.

## Hosting

- R2 bucket `eclipse-mods`, prefix `instaeclipse/cosmetics/`, public at `https://get.eclipsemods.com/instaeclipse/cosmetics/`.
- `catalog.json` at the prefix root, `Cache-Control: max-age=300`. Every write first backs up to `_history/catalog-<UTC ts>.json`.
- Files are immutable: `<kind-folder>/<id>-<sha8>.<ext>`; a change is a new file name. Kind folders: `wallpaper/`, `shader/`, `pack/`, `preview/`, `licence/`.

## catalog.json

```json
{
  "version": 1,
  "updated": "2026-12-23T10:30:00Z",
  "items": [
    {
      "id": "DuneNight",                 // CamelCase, [A-Za-z0-9], unique, never reused
      "kind": "wallpaper.static",        // see Kinds
      "title": "Dune night",
      "author": "Eclipse Mods",
      "licence": "CC BY 4.0",            // one of the fonts LICENCES list, or "Eclipse Mods original"
      "licence_file": "licence/DuneNight-1a2b3c4d.txt",   // optional for "Eclipse Mods original"
      "tags": ["dark", "calm"],
      "min_module": "1.0.0",
      "added": "2026-12-23",
      "files": {
        "main":    {"path": "wallpaper/DuneNight-1a2b3c4d.webp", "sha256": "<64 hex>", "size": 482113},
        "preview": {"path": "preview/DuneNight-1a2b3c4d.webp",   "sha256": "<64 hex>", "size": 40211}
      },
      "params": {}                       // kind-specific, see below
    }
  ]
}
```

## Kinds

| kind | main file | params |
|---|---|---|
| `wallpaper.static` | png / jpg / webp, ≤ 8 MB, ≤ 4096 px | `{"dim_light": 0..1, "dim_dark": 0..1}` |
| `wallpaper.moving` | mp4 (H.264) or webm, ≤ 24 MB, ≤ 30 s, loops | same as static + `{"muted": true}` |
| `wallpaper.live` | AGSL shader text `.agsl`, ≤ 64 KB | `{"fps": 10..30, "uniforms": {...}}` |
| `ring` | AGSL `.agsl` | `{"fps", "uniforms", "small": "<path of the small-avatar .agsl>"}` |
| `chatscene` | AGSL `.agsl` | `{"fps", "uniforms"}` |
| `storybar` / `typingdots` | AGSL `.agsl` | `{"fps", "uniforms"}` |
| `pack` | zip, ≤ 24 MB: `pack.json` + the shaders/images it names | pack.json lists `ring`, `ring_small`, `chatscene`, `storybar`, `typingdots`, `like`, `wallpaper` entries, each a file in the zip |

Preview file: png / webp, ≤ 512 KB, shows the item as it looks in the app.

## Shader contract (AGSL, Android 13+ RuntimeShader)

```
uniform float2 iResolution;   // view size in px
uniform float  iTime;         // seconds, wraps every 3600
uniform float  iDark;         // 1.0 in dark mode, 0.0 in light
uniform float4 iAccent;       // theme accent colour, premultiplied
// ring and small ring only:
uniform float  iInner;        // inner radius in px (avatar edge)
uniform float  iOuter;        // outer radius in px
uniform float  iProgress;     // 0..1 story seen progress (1 = unseen ring full)
// optional textures named in params.uniforms as {"name": "iImage0", "file": "..."}:
uniform shader iImage0;       // sample with iImage0.eval(p)

half4 main(float2 p) { ... }
```

- Allowed: the AGSL subset above, `half`/`float` vectors, `sin cos mix smoothstep clamp fract floor length dot normalize pow exp`.
- Not allowed: loops whose bound isn't a constant ≤ 64, more than 4 `iImageN`, any other uniforms.
- The app compiles off the UI thread, caches the program, falls back to the built-in default if compile fails, and never loads code from a download.
- The live page previews the same text in WebGL by translating: `half`/`halfN`→`float`/`vecN`, `float2/3/4`→`vec2/3/4`, `iImageN.eval(p)`→`texture(iImageN, p / iResolution)`, `half4 main(float2 p)`→`vec4 cosmetic_main(vec2 p)` called from a wrapper with `gl_FragCoord.xy` (flipped to top-left origin like Android).

## Safety (app, live page and validator alike)

HTTPS only. sha256 of every file checked before use. Paths must match `^[a-z]+/[A-Za-z0-9]+-[0-9a-f]{8}(-[a-z0-9]+)?\.[a-z0-9]+$`. Size caps above. Names, titles and file metadata go through the fonts `BANNED` + `BANNED_WORDS` filters (no brand or proprietary art). Nothing auto-publishes: every submission is reviewed by the owner.
