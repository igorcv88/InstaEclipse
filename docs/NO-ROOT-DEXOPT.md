# No-root Instagram is never compiled (dexopt), plan for after 1.0.0

Checked 2026-12-24 on the Android 17 VM (patched copy of Instagram 459) and the S20 FE (Android 13, patched copy).

## What happens today

- The patched APK that Android installs holds only the small LSPatch loader dex. Instagram's own code lives in
  `assets/lspatch/origin.apk`; at first start the loader copies it to `cache/lspatch/origin/<crc>.apk` and runs
  Instagram from there. Android lists that file as a *secondary dex* of the app.
- LSPatch keeps the copy between starts (it only copies again when the file is missing). It is lost, with its
  compiled code, when the app cache is cleared or trimmed, and every new patch has a new crc, so it starts again.
- LSPatch turns profiles off on purpose (`disableProfile`: `primary.prof` and `*.split.prof` become empty
  read-only files), and because the origin is registered as the app's own code path, no secondary profile
  (`oat/<name>.cur.prof`) is ever written either.
- Result: Android never compiles Instagram by itself.
  - Android 14+ (ART Service): the daily background job (idle + charging) does include secondary dex files, but
    with `speed-profile` and no profile it falls back to `verify`: `pm compile -r bg-dexopt --full` answers
    SKIPPED.
  - Android 13 and older: the origin has a variable class loader context, which the old background job skips.
- `cmd package compile -m speed -f <pkg>` without `--secondary-dex` (or `--full`) only compiles the loader.

## Why LSPatch blocks it, and what breaks when it is compiled

Compiled (AOT) code inlines small methods into their callers, and a hook on an inlined method no longer runs.
LSPosed with root avoids this by giving dex2oat `--inline-max-code-units=0`; LSPatch can't, so it blocks profiles.

Seen on the VM: after `pm compile -m speed -f --full`, NoRootBrowserHook (`installLazy` on the Helium installer)
stopped running on every start (2 of 2 starts with speed, it ran on 2 of 2 starts with verify). Other hooks
logged as usual, but nobody checked every feature.

## Gain measured (A17 VM, x86_64, 5 cold starts + 3 Home scroll runs each)

| state | cold start (ms) | janky frames |
| --- | --- | --- |
| verify (before) | 3799 3946 3908 1818 4297 | 9.4% 9.7% 8.0% |
| speed | 3602 3593 1974 3481 4118 | 7.1% 2.4% 3.9% |
| verify (after, order swapped) | 4039 3695 4271 4149 2201 | 10.4% 6.3% 4.4% |

On the VM the start barely changes (the host CPU is fast); scrolling gets smoother. The owner saw 4.7 s to
1.2-1.5 s on an S24 Ultra (one run before).

S20 FE (Android 13, patched copy): `cmd package compile -m speed -f --secondary-dex` answers Success, but the
odex header says `compiler-filter = verify` and only the vdex is mapped: Android 13 does not compile a secondary
dex with a variable class loader context, even by command. Its two runs (both really verify) show the noise:
cold start 3542 4554 3280 5737 6583 vs 4718 7453 8388 4232 5520 ms, janky 36/27/40% vs 21/16/38%.

## Options

1. `.dm` file in the install session, or a profile in the outer APK: only applies to the outer APK's own dex
   (the loader). No gain.
2. Embedded profile in the origin (`assets/art-profile/baseline.prof`, Android 15+ only; ART Service reads it for
   secondary dex too, keys must match the origin's `classes*.dex`). Instagram ships `assets/dexopt/baseline.prof`
   which could be converted. Still compiled only by the daily idle + charging job, and inlining breaks hooks.
3. Register a secondary profile from the module (`VMRuntime.registerAppInfo` with
   `CODE_PATH_TYPE_SECONDARY_DEX`, 5 arguments since API 31): the daily job then compiles with `speed-profile`.
   Same inlining problem.
4. Load Instagram's dex from the installed APK (put its `classes*.dex` next to the loader, as NPatch does when no
   signature bypass is needed): Android compiles it at install like a normal app, `.dm`/embedded profiles work.
   Biggest change (loader + patcher + update path), same inlining problem.
5. Shizuku (only if the user already has it and agrees): `pm compile -m speed-profile|speed --secondary-dex`
   works with shell rights. Same inlining problem; report only, not built.

Every option needs the inlining problem solved first.

## Plan (after 1.0.0)

1. Hook safety: for each hooked method that is small enough to be inlined, find its callers (DexKit
   `findMethod` with `invokeMethods`) and `deoptimizeMethod` them, as FeedPostPartsHook and DisappearingSwipeHook
   already do. Add a debug check that compiles with `speed` and compares which hooks ran against `verify`
   (the A/B in this doc, over the whole hook list).
2. When the hook check is clean: option 3 (secondary profile) is the smallest step and needs no patcher change;
   option 2 adds a profile for the first day. Measure on a real phone (5 starts, 3 scrolls, both orders).
3. Later, option 4 if install-time compilation is still wanted.
