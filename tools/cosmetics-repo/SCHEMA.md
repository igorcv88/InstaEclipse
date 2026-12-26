# item.json

Every item folder `items/<Id>/` has an `item.json`. It's the repo side of a catalog entry: file names are
local names in the same folder, and `publish.py` turns them into the published paths, hashes and sizes.
The JSON Schema is in [item.schema.json](item.schema.json); `validate.py` runs the full checks.

```json
{
  "id": "DuneNight",
  "kind": "wallpaper.live",
  "title": "Dune night",
  "author": "Your name",
  "licence": "CC BY 4.0",
  "tags": ["dark", "calm"],
  "min_module": "1.0.0",
  "params": {"fps": 20, "uniforms": {}},
  "files": {"main": "main.agsl", "preview": "preview.png"}
}
```

## Fields

| field | required | rule |
|---|---|---|
| `id` | yes | `^[A-Za-z0-9]{1,48}$`, equal to the folder name, never used before (`retired.json`) |
| `kind` | yes | `wallpaper.static`, `wallpaper.moving`, `wallpaper.live`, `ring`, `chatscene`, `storybar`, `typingdots`, `pack` |
| `title` | yes | 1 to 60 characters, no control characters, sentence case |
| `author` | yes | 1 to 60 characters, the name you want shown |
| `licence` | yes | `SIL OFL 1.1`, `Apache 2.0`, `MIT`, `CC BY 4.0`, `CC BY-SA 4.0`, `Ubuntu Font Licence` or `Eclipse Mods original` |
| `tags` | yes | up to 8, each `^[a-z0-9 -]{1,20}$` (`[]` for none) |
| `min_module` | yes | `X.Y.Z`, the oldest InstaEclipse that can use it (`1.0.0` for now) |
| `params` | yes | depends on the kind, see below (`{}` for none) |
| `files` | yes | `main` and `preview`, plus extra keys the params point at |
| `example` | no | `true` keeps the item out of publishing (examples for members) |

id, title, author, tags and file names must not hit the blocked words list (brands, proprietary art).

The licence text goes in `LICENCE.txt` in the folder (UTF-8, up to 64 KB). It's required for every licence
except `Eclipse Mods original`. It's published as `licence/<Id>-<sha8>.txt`.

## files

Keys are `^[a-z0-9_]{1,24}$`, values are file names in the folder (`^[A-Za-z0-9_-]{1,48}\.[a-z0-9]+$`, no
folders). Every file must be used:

| key | what | type and limit |
|---|---|---|
| `main` | the item | by kind, see the README size table |
| `preview` | how it looks in the app | png or webp, 512 KB |
| any other | a file `params.small` or `params.uniforms` names | small ring: agsl, 64 KB; texture: png, jpg or webp, 2 MB, 2048 px |

Published names: `main` goes to `<folder>/<Id>-<sha8>.<ext>` (`wallpaper/`, `shader/` or `pack/`), `preview`
to `preview/<Id>-<sha8>.<ext>`, other keys to `shader/<Id>-<sha8>-<key>.<ext>` (key lower-cased, letters and
digits only). `<sha8>` is the first 8 hex of the file's sha256, so a changed file gets a new name.

## params

| kind | params |
|---|---|
| `wallpaper.static` | `dim_light`, `dim_dark`: numbers 0 to 1 (default 0), how much the app darkens it |
| `wallpaper.moving` | the same, plus `muted`: true or false (the app always mutes anyway) |
| `wallpaper.live`, `chatscene`, `storybar`, `typingdots` | `fps`: whole number 10 to 30 (default 20); `uniforms`: textures |
| `ring` | the same, plus `small`: the file name of the program for small avatars |
| `pack` | `{}`; everything is in the zip's `pack.json` |

`uniforms` is either an object or a list, naming local files:

```json
"uniforms": {"iImage0": {"file": "texture.png"}}
"uniforms": [{"name": "iImage0", "file": "texture.png"}]
```

Names are `iImage0` to `iImage3`; the program may only declare the ones listed here.

## Packs

`main.zip` holds a `pack.json` (up to 16 KB) and the files it names, no folders. Entry names are
`^[A-Za-z0-9_-]{1,48}\.(agsl|png|webp|jpg|json)$`, stored or deflated, at most 64 entries and 48 MB unpacked.

```json
{
  "ring": {"file": "ring.agsl", "fps": 20, "uniforms": {"iImage0": {"file": "grain.png"}}},
  "ring_small": "ring_small.agsl",
  "chatscene": "scene.agsl",
  "storybar": "bar.agsl",
  "typingdots": "dots.agsl",
  "like": "like.agsl",
  "wallpaper": "wall.webp"
}
```

Any of the keys, at least one. `wallpaper` is an image (8 MB, 4096 px); the others are AGSL programs that
pass the shader checks. Only `ring` and `ring_small` may use `iInner`, `iOuter` and `iProgress`.

## What publish.py writes to the catalog

The same fields, plus `added` (the first publish date, kept on updates), `licence_file` when there's a
LICENCE.txt, and `files` values as `{"path", "sha256", "size"}`. `params.small` and the `uniforms` files are
rewritten to the published paths. The shared format is `docs/COSMETICS-CATALOG.md` in the app repo.
