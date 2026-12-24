# Intentionally unverified installs

These installs in `Xposed/Module.java` run outside the skip-gated one-line
install form that the hook-verify Runner exercises offline. The Runner does
not cover them; a green hook-verify run says nothing about these paths.
Search `Module.java` for each name; line numbers are left out because they move.

| # | Install |
|---|---|
| 1 | `CrashReporter.install(...)` bootstrap |
| 2 | `Application.attach` bootstrap hook (`findAndHookMethod("android.app.Application", ..., "attach", ...)`) |
| 3 | `DeviceSpoofHook.apply(...)` / `syncOverrides(...)` (inside the attach bootstrap) |
| 4 | `CurrentConversation.install(...)` |
| 5 | `ConversationMenuHook.install()` |
| 6 | `LinkageShield` |
| 7 | `NoRootBrowserHook` |
| 8 | `CloneResources` |
| 9 | `OwnPicker` |
| 10 | `registerLegacyFrameworkSignal` |

Why they are listed separately: each of these is deliberately not a
skip-gated install (no `skip("...")` guard in the parsable one-line form),
so the Runner's step list cannot attach/exercise them offline. They are
covered only by device/runtime evidence, not by hook-verify.

## Runtime installs outside Module.java

The glass hooks started from `GlassLive.watchActivity` (GlassChatHook,
GlassBubbleHook, GlassCallHook) are installed when a screen opens, not from
`Module.java`, so the Runner never sees them either. They use no Instagram
classes: only framework methods (`AndroidComposeView.dispatchDraw`,
BaseCanvas `drawRoundRect`/`drawPath`/`drawRect`/`drawTextRun`) and view ids
(`direct_thread_lazy_column_host`), and each logs one line when it finds its
screen ("chat list found", "canvas hooks on (n)"). Check those log lines on a
phone after an Instagram update.
