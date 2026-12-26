# InstaEclipse cosmetics

Welcome, and thanks for making something for InstaEclipse. This repo holds the cosmetics members send in:
chat wallpapers, story rings, chat scenes, story bars, typing dots and packs. It's private and invite-only.
Nothing here goes out on its own: the owner looks at every submission, and only what he publishes reaches
the app's store (Cosmetics > Get more).

## How to send something

1. Make a branch on Eclipse Git.
2. Add one folder per item: `items/<Id>/`. The folder name is the id, CamelCase letters and digits only
   (`DuneNight`, `NeonRing2`). Ids are never reused, so pick one nobody has had.
3. Put in the folder:
   - `item.json`, the details (see [SCHEMA.md](SCHEMA.md)),
   - the main file (`main.agsl`, `main.png`, `main.mp4`, `main.zip`, ...),
   - `preview.png` or `preview.webp`, showing the item the way it looks in the app,
   - `LICENCE.txt` with the full licence text (not needed for "Eclipse Mods original"),
   - any extra files your params point at (a small ring program, textures).
4. Run the validator (below) until it says everything is ok.
5. Open a pull request. Say in a line or two what it is and that it's your own work.

`items/ExampleRing/` is a complete example with a texture and a small ring. Copy it to start.

## Rules

- Original work only. You made it, or it's under one of the licences below and you include that licence.
- No brands, logos, app or phone maker art, emoji sets, characters from films, games or shows, or anything
  else copyrighted or proprietary. No likenesses of real people.
- Names, titles, tags and file names are checked against the same blocked words as the fonts tab
  (Apple, Samsung, WhatsApp and similar).
- A licence is required, one of: `SIL OFL 1.1`, `Apache 2.0`, `MIT`, `CC BY 4.0`, `CC BY-SA 4.0`,
  `Ubuntu Font Licence`, `Eclipse Mods original`.
- A preview is required.
- Keep it friendly for everyone: nothing hateful, adult or shocking.

## Size limits

| what | kind | files | limit |
|---|---|---|---|
| still wallpaper | `wallpaper.static` | png, jpg, webp | 8 MB, 4096 px a side |
| moving wallpaper | `wallpaper.moving` | mp4 (H.264) or webm, loops, no sound needed | 24 MB, 30 s |
| live wallpaper | `wallpaper.live` | agsl | 64 KB |
| ring, chat scene, story bar, typing dots | `ring`, `chatscene`, `storybar`, `typingdots` | agsl | 64 KB |
| small ring program | `ring` (params.small) | agsl | 64 KB |
| texture | params.uniforms | png, jpg, webp | 2 MB, 2048 px a side |
| pack | `pack` | zip with `pack.json` | 24 MB zipped, 48 MB unpacked, 64 entries |
| preview | all | png, webp | 512 KB |
| licence | all | LICENCE.txt | 64 KB |

## Shader contract (AGSL)

Shaders run with Android 13+ `RuntimeShader`. Your program may only declare these uniforms:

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

- The centre of a ring is `iResolution / 2`.
- Up to 4 textures, `iImage0` to `iImage3`, and only the ones you name in params.uniforms.
- Loops must look like `for (int i = 0; i < 8; i++)` (or `float`) with a constant bound of 64 or less.
  No `while`, no `do`, no `#` lines, no `layout`.
- Plain ASCII outside comments. Start the file with a one-line comment: `// <Title> by <you> (<licence>)`.
- Live wallpapers don't get a tilt uniform: the app moves the whole layer a little instead.
- Keep it light: it draws every frame on phones. 20 fps is the default (`params.fps`, 10 to 30).

## Check your work

You need Python 3.9 or newer. Nothing else to install.

```
python3 validate.py items/DuneNight          # one item
python3 validate.py --all                    # everything
python3 validate.py --catalog catalog.json   # a published catalog
```

It prints one line per problem and ends with a summary; it exits with 0 only when every item passes.
If [skia-python](https://pypi.org/project/skia-python/) is installed (`pip install skia-python`), it also
compiles every shader and shows the compiler's errors. Without it the shader checks are the text checks only.

`tools/render_preview.py items/<Id>` draws a preview for shader items with skia-python (270x480 for
wallpapers and chat scenes, 256x256 for rings). Then `tools/small_still.py items/<Id>` turns it into
`preview.webp`, a still of 15 KB or less: the app's lists load only these small pictures.

## What the owner does to publish

1. Reviews the pull request: the look on a phone, the licence, the rules above.
2. Merges it.
3. Runs `python3 publish.py items/<Id>` to see what would change, then the same with `--yes`.
   The script checks everything again, uploads the files under names that never change, backs up the old
   catalog and writes the new one. The app picks it up within a few minutes.
4. To take something down: `python3 publish.py --remove <Id> --yes`. The id is then retired for good
   (`retired.json`).

Items marked `"example": true` are never published unless the owner asks for it.

## Folder map

| path | what |
|---|---|
| `items/<Id>/` | one item each |
| `SCHEMA.md`, `item.schema.json` | the item.json format |
| `validate.py` | the same checks the app runs |
| `publish.py` | owner only: upload and update the catalog |
| `retired.json` | ids that were removed and can't come back |
| `tools/convert_wallshaders.py` | made the built-in live wallpapers into items (one-off, kept for re-runs) |
| `tools/render_preview.py` | draws previews for shader items |
| `tools/small_still.py` | turns a drawn preview into the small WebP still the app lists (270x480, 15 KB or less) |
