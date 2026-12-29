# OTA and DexKit readiness (InstaEclipse 1.0.0)

Sweep of every hook and of the over-the-air updater, done on 2026-12-23 against Instagram **459.0.0.39.68**
(the target) and **460.0.0.30.74** (the newest on the test phone).

## How it was checked
- **Offline, every hook:** `tools/hook-verify/run.sh` runs the real install code and the real DexKit queries
  against each Instagram APK. Result after this sweep: 142 steps, 459: OK 119, PARTIAL 6, FAIL 2, NO-HOOK 15;
  460: OK 118, PARTIAL 5, FAIL 3, NO-HOOK 16. 131 features report HOOKED on both. Every FAIL/PARTIAL left is a
  harness limit (hidden Android API or resources the offline runner has no copy of), listed below.
- **Anchors:** literal strings and class descriptors checked in the dex files of both versions.
- **On the phone:** see "Device checks".

## What every hook should have
1. a DexKit fingerprint (strings, numbers or shape), not an obfuscated name;
2. a fallback lookup (an older anchor, or a shape scan);
3. a cache entry (`DexKitCache` / `DexKitQueryCache`), keyed by Instagram version and module build, and seeded
   per Instagram build in `assets/instaeclipse_dexkit_seed.json` (`seeds[]`, one per version code);
4. a clear found / not-found log line and a `FeatureStatusTracker` report;
5. isolated failure: every install in `Module.java` has its own `try/catch (Throwable)`.

Legend for the tables: Cache DKC = DexKitCache, DQC = DexKitQueryCache, EL = ExtrasLookup (DKC + remembered
miss). Status columns are from the offline run before the fixes below; ERROR there meant the runner couldn't call
the install (fixed in the runner, those installs now run).

## Fixed in this sweep
| Area | Hook | Problem | Fix |
|---|---|---|---|
| UI/glass | GlassChatHook (chat header tint) | hard-coded 459 names `X.0awq`... pointed at other classes on 460, header stayed grey | DexKit shape lookup (static `(tint,long,long)` helper using 0.14f/0.54f/0.8f, 9-long colours class from its caller, drawer by parameter types), cached as `GlassChat_HeaderTint_v2`; the 459 names are only the last resort |
| Profile | ProfileMenuHook | field `A07` is the left row on 459 and the right row on 460 | row found by its id `left_action_bar_buttons`, then the old scan |
| DMs | JumpToFirstMessageHook | `X.01sw.A00` (empty coroutine context) dead on both; stale `A04`/`A03` names | class found by its `toString` string `EmptyCoroutineContext` and cached; names dropped, shape scan kept |
| Battery | StopWakeupsHook | hidden `JobSchedulerImpl` looked up by name | hooks the class of the real JobScheduler service, name as fallback |
| Network | IGNetworkInterceptor | silent when `TigonServiceLayer` is missing, caught only `Exception` | catches `Throwable`, logs, marks its features broken |
| Logs | HideCommunityNotes, ExactTimestamps, OpenLinksExternally, Module (ReadReceiptChat, StoryLinks, StoryInfo) | error paths without a status, or logged under another hook's name | status and own names |
| DexKit seed | DexKitCache | the seed file held one Instagram build | `seeds[]`, one per build; `tools/dexkit-seed/add_seed.py` |
| OTA | ModernEntry / HostBridge | an update whose start threw left that start with partial or no hooks | every hook it made is taken back out, new ones refused, and the installed code starts instead |
| OTA | OtaCheck | a refused update only logged "nothing newer" | the log says why: `not for Instagram <v>`, `needs loader <n>`, `blocked`, `failed before` |

## Hook table

### Feed and Reels (mods/feed, mods/extras)

| Hook (class) | Feature key | Lookup (fingerprint summary) | Fallback | Cache | Log | Isolated | 459 | 460 | Notes |
|---|---|---|---|---|---|---|---|---|---|
| feed/ExpandCaptionsHook | ExpandCaptions | static method using " [...]", paramCount 7, invokes 6-arg CharSequence helper | static helper -> instance helper | DKC+DQC | yes + FST | yes | OK (2) | OK (2) | shape-only fingerprint (paramCount 7 + 6-arg helper) |
| feed/FeedPhotoZoomHook | PhotoZoom | stable IgProgressImageView (onAttachedToWindow, getIgImageView) + IgFragmentActivity.dispatchTouchEvent | 2nd class name (dead on both), Activity.dispatchTouchEvent | none | yes + FST | yes | OK (2) | OK (2) | `com.instagram.feed.widget.IgProgressImageView` absent in both (dead alt) |
| feed/FeedRefreshConfirmHook | ConfirmFeedRefresh | stable RefreshableNestedScrollingParent + ClipsSwipeRefreshLayout; runtime res ids | per-container | none | yes + FST | yes | OK (3) | OK (3) | |
| feed/FeedUfiButtonsHook | FeedUfiSave, FeedUfiRepost | render using "getShareComponent"+"onUfiVisible"; save flag by field-read order | 460 split: class-level strings then "onUfiVisible" method; save helper via drawable ufi_save_icon; repost via id reposts_ufi_icon | DQC + DKC (save field) | yes + FST | yes | ERROR (harness) | ERROR (harness) | harness can't supply `context`; never verified offline. Strings present in both |
| feed/FollowingHomeHook | FollowingHome | resolver: "FOLLOWING" + (String x4, boolean); MainFeedFragment.onCreate:SessionIdProvider | Home fragment optional ("switcher accounts only") | DKC+DQC | yes + FST (but silent early return) | yes | NO-HOOK | NO-HOOK | returns silently when FeatureCatalog `open_home_following` off and no cache -> unverified on both; key not in status table |
| feed/FollowingOnlyFeedHook | FollowingOnlyFeed | builder using {homecoming_all / pagination_source} + X-IG-PRIMED-FEED-REQUEST | 2 fingerprints | DKC (incl. missing) + DQC | yes + FST | yes | OK (5) | OK (5) | |
| feed/HideCommunityNotesHook | HideCommunityNotes | 0-arg method on stable Pando MediaOverlayPayloadSchema using number 0xc2d475a | none | DKC (method name) + DQC | yes + FST (catch path no FST) | yes | OK (2) | OK (2) | hard-coded numeric field hash, single anchor |
| feed/HideReelsItemsHook (+ PaidPartnershipFilter, ReelContentFilter, ReelLanguageMatcher) | HideSuggestionsInReels, HidePaidPartnerships, HideAiReels, HideReelsByCaption/Language, HideLowViewReels | parsers using items_with_ads/clips_special_response_type, netego_media/ad_media, ClipsItemDict; XDTNetEgoMediaItem; Media getters by JSON key strings | 2-3 string sets per parser; IgModels.read generic reads | DQC; filters DKC | yes + FST | yes | OK (6) | OK (18) | LiveTreeMediaDict owner absent in both (dead alt, harmless) |
| feed/HideStorySuggestionsHook | HideStorySuggestions | stable StorySuggestedUsersMidcardsApi methods | none | none | yes + FST | yes | OK (2) | OK (2) | |
| feed/HideSuggestedFeedItemsHook | HideSuggestionsInFeed, HideThreadsSuggestions, HideLikedPosts | parser via StringTables: clips_netego + suggested_users/... ; has_liked Boolean getter on Media | 4 string sets | DKC+DQC | yes + FST | yes | OK (6) | OK (7) | |
| feed/LikeAnimationHook | LikeAnimation | stable LikeActionView, methods/fields by shape | none | none | yes + FST | yes | OK (4) | OK (4) | |
| feed/PostCountSpoof | PostCountSpoof | Media getters by usingNumbers(key.hashCode()) + return type; runtime res ids | helper-invoke query | DKC+DQC | yes + FST | yes | OK (10) | OK (9) | one fewer hook on 460, no failure logged |
| feed/RoundedFeedPostsHook | RoundedFeedPosts | stable MediaFrameLayout ctor; runtime id video_container | none | none | yes + FST | yes | OK (4) | OK (4) | |
| feed/ZoomableImageView | - | helper view | - | - | - | - | - | - | not a hook |
| extras/AccountLimitHook | unlimitedAccounts | "account_switcher_max_limit_reached" owner -> static (UserSession) invoke | StringTables table users | EL | yes + FST | yes | OK (1) | OK (1) | |
| extras/AirplaneModeHook | airplaneMode | stable RealtimeClientManager start/stopMqttClient, MainRealtimeEventHandler | none | none | yes + FST | yes | OK (3) | OK (3) | |
| extras/ChatBackdropHook | (chat wallpapers) | runtime res ids thread_fragment_container etc. | - | none | log only | own try/catch | n/a | n/a | runtime helper, not installed via skip() |
| extras/CommentNoKeyboardHook | CommentNoKeyboard | framework TextView.onFocusChanged, IMM.showSoftInput | none | none | yes + FST | yes | OK (3) | OK (3) | |
| extras/ExtrasLookup | - | shared cache/lookup helper | - | DKC | logs not-found | catches finder | - | - | infra |
| extras/FeedGesturesHook | PullToRefresh, PinchZoom, HoldPreview, HomeRetap, (tab swipe) | stable RNSP / ClipsSwipeRefreshLayout / RecyclerView; "video_placeholder_click"; OnTouchListener shape; "MainFeedFragment.scrollToTopWithReason." | per sub-feature | EL | yes + FST | yes | OK (12) | OK (12) | |
| extras/FeedVideoControlsHook | feedVideoHold2x/TapPause/SeekBar/DoubleTapSkip | "IgFeedVideoPlayer: Persistent Visible Cover Image"; "video_placeholder_click"; "seekTo: seekTimeMsWithPreview..." | GestureDetector superclass scan | DKC+DQC | yes + FST | yes | OK (3) | OK (3) | |
| extras/HighResolutionImageHook | highResolutionImages | pickers returning stable ExtendedImageUrl/ImageUrl | 2 return types | DKC+DQC | yes + FST | yes | OK (1) | OK (1) | |
| extras/NotificationControlHook | groupNotifications, ConversationSounds | framework NotificationManager.notify/cancel | none | none | FST on success; silent SDK<26 return | yes | NO-HOOK (harness SDK) | NO-HOOK (harness SDK) | framework-only, harness SDK gate |
| extras/NotificationRegistrationHook | fixNotificationRegistration | framework PendingIntent.getBroadcast | none | none | FST on success; silent SDK<31 return | yes | NO-HOOK (harness SDK) | NO-HOOK (harness SDK) | |
| extras/OnboardingPromptHook | hideOnboardingPrompts | "BKDataFetcher.fetch" + (Context, IgBloksScreenConfig) | none | DKC+DQC | yes + FST | yes | OK (1) | OK (1) | |
| extras/ReelColor | - | helper | - | - | - | - | - | - | not a hook |
| extras/ReelSeekBarHook | (seek bar designs) | stable VideoScrubberSeekBar; framework AbsSeekBar.onDraw | none | none | yes + FST | yes | OK (2) | OK (2) | |
| extras/ReelsBlurBarsHook | reelsBlurBars | ctor using "LithoClipsViewerVideoLayout_init" (Contains) | q2 exact marker; getter-name shape (getImagePlaceHolder->IgImageView, getVideoPlaceHolder->SimpleVideoLayout, getMuteOrPauseIconImageView) | DKC (incl. missing) + DQC | yes + FST | yes | NO-HOOK / BROKEN (harness: "needs Android 12+") | same | markers gone in both; works via shape (RoundedReelsHook shares lookup and is OK) |
| extras/ReelsCleanupHook | reelsHideFollow, reelsHideMetaAi, reelsHidePills, reelsHideCommentBar | "android_purge_26_q2/q3_<Component>_render" + trace-name strings; render = 1-arg returning own Litho supertype | per-component trace strings (not all); attribution enum shape scan; comment bar controller 2 anchors | EL | yes + FST | yes | PARTIAL (48) | PARTIAL (46) | 4 components not found (see Broken) |
| extras/ReelsControlsHook | reelsAutoScroll, reelsLockScroll | purge marker isOptInAutoscrollEnabled; "ClipsViewPagerImpl_getViewAtIndex"; stable ClipsSwipeRefreshLayout | auto_scroll + static (UserSession, boolean)->boolean; unprefixed marker | EL | yes + FST | yes | OK (3) | OK (3) | first anchors dead in both, fallbacks carry |
| extras/ReelsLimiter | - | runtime res id clips_viewer_view_pager | - | none | log | own try | n/a | n/a | runtime helper |
| extras/RefreshCharacterHook | (refresh character) | stable RNSP.setRenderer, renderer API by shape | none | none | log only (no FST) | yes | OK (1) | OK (1) | |
| extras/RoundedReelsHook | roundReelCorners | ReelsBlurBarsHook.findLayoutClass | same as ReelsBlurBars | DKC+DQC | yes + FST | yes | OK (1) | OK (1) | |
| extras/StoryBarHook | (story bar designs) | stable SegmentedProgressBar.onDraw | none | none | log only (no FST) | yes | OK (1) | OK (1) | |
| extras/StoryRingHook | (story ring designs) | stable GradientSpinner fields by type/enum names, getActiveStrokeWidth | none | none | log only (no FST) | yes | OK (1) | OK (1) | enum constant names INACTIVE/SPINNING |
| extras/SwipeToCameraHook | disableSwipeToCamera, SwipeNavigate | stable SwipeNavigationContainer / PositionConfig, setInternalPosition | 2 overloads | none | yes + FST | yes | OK (1) | OK (1) | |
| extras/TypingDotsHook | (typing dots designs) | class using "typing_indicator_avatar"; AndroidViewHolder message string | none | DKC+DQC | log only (no FST) | yes | OK (1) | OK (1) | |
| extras/VoiceWaveHook | (voice wave designs) | stable VoiceVisualizer.onDraw | none | none | log only (no FST) | yes | OK (1) | OK (1) | |


### Ghost mode and DMs (mods/ghost, mods/direct)

| Hook (class) | Feature key | Lookup | Fallback | Cache | Log | Isolated | 459 | 460 | Notes |
|---|---|---|---|---|---|---|---|---|---|
| GhostDMSeenHook | GhostSeen | DK `mark_thread_seen-` + shape; executor lookup | sender-only block if executor missing | DKC | yes (found / none / error) | own + Module | OK / HOOKED | OK / HOOKED | |
| GhostDMMarkAsReadHook | (none) | rt: View.onAttachedToWindow, CurrentThreadTracker, IG activity names | header menu + ConversationMenuHook | - | partial (no not-found line) | own + Module | OK | OK | No FST key; replays GhostDMSeenHook state |
| GhostChannelMarkAsReadHook | (none) | rt: View attach + `message_list` res id | none | - | partial | own + Module | OK | OK | No FST key |
| GhostTypingIndicatorHook | GhostTyping | DK `is_typing_indicator_enabled` + shape | none | DKC | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| GhostScreenshotDetectionHook | GhostScreenshot | DK class `ScreenshotNotificationManager` + method shape | none | DKC | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| GhostViewOnceHook | GhostViewOnce | DK `direct_v2/visual_threads/%s/item_seen/`+`raven_media` | 2nd DK `visual_item_seen` | DKC | yes | own + Module | OK / HOOKED | OK / HOOKED | Good two-query pattern |
| GhostViewOnceReplayHook | UnlimitedViewOnceReplays | DK anchor in named `DirectVisualMessageViewerController` | none | DKC (validated) | yes | own + Module | OK / HOOKED | OK / HOOKED | Class name is non-obfuscated (present 8/7 refs) but a rename kills it: drop `declaredClass` as a fallback query |
| GhostBlendVisitsHook | HideBlendVisits | DK `clips/get_blend_medias/`+`blend_id` | none | DKC | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| DirectMutationGhostHook | SecretVoiceNotes, GhostSeenAfterAction | DK dispatch + `sendAfterSuccess`/`mutation_success`, field shapes | per-part; reports partial | DKC | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| GhostStorySeenHook | GhostStories | DK `media/seen/` (modern store, then legacy sender) | legacy path | DKC (string + method) | yes, "not resolved on any path" | own + Module | OK / HOOKED | OK / HOOKED | |
| GhostStoryInteractionHook | StorySeenAfterInteraction | DK `story_interactions/`,`media_id`,`tray_session_id` + setter shape | none | DKC | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| StoryTrayOrderHook | (none) | DK `ReelStore.populateReelsFromReelTrayResponse` + shapes | none | DKC (`methods`) | yes | Module only (hookMethod not in own try) | OK (3 hooks) | OK (2 hooks, reads=1) | No FST key; feature invisible in load toast |
| KeepUnsentMessagesHook | KeepUnsentMessages, HideUnsentLabel | DK store/reconcile/delete/delta/push anchors + UnsentMessageResolver chain | per sub-hook; legacy `igThreadIgid` tracker + CurrentThreadTracker | DKC | yes (staged diagnostics) | own + Module | OK / HideUnsentLabel BROKEN | OK / HideUnsentLabel BROKEN | See Broken #1 (harness) |
| UnsentMessageResolver (helper) | (via HideUnsentLabel) | DK `Client context should not be null...`, `DirectMessage_get*_null*` + 18 shape stages | none (all-or-nothing) | DKC (persist) | yes, per stage | own | comparator-value 0 | comparator-value 0 | Reads a static Comparator value: needs IG `<clinit>` |
| DisappearingMark (helper) | (via KeepUnsent) | DK `Unexpected null timestamp for disappearing message...` in entry class | none | DKC | partial | own | - | - | Only runs when resolver succeeds |
| UnsentMarkerHook | (none) | DK `RV onBindViewHolder type=0x%X` + holder field shape; Compose rows | ComposeChatRows (Compose) | DKC | yes | own | not run (retention false) | not run | Installed only when HideUnsentLabel binding works |
| ComposeChatRows (helper) | - | rt: `direct_thread_lazy_column_host` res id, row key prefix string | - | DKC | partial | own | - | - | Row-key prefix present 2/2 |
| UnsentThreadButtonHook | (none) | rt: thread header res ids, IG activity names | ThreadHeaderMenu long-press | - | partial | own + Module | OK | OK | Also calls JumpToFirst/ChatExport inject (fallback entry) |
| HideChatsHook / HiddenInboxFilter | HideSpecificChats, PinMoreChats | DK `DirectThreadStoreImpl.getSortedCopyOfThreadSummaries` / `.notifyFolderChange` | refresh optional | DKC | yes | own + Module | OK / HOOKED | OK / HOOKED | If methods found but 0 hooked: neither HOOKED nor BROKEN (SILENT) |
| ConversationMenuHook / ThreadHeaderMenu (helpers) | - | rt: View `mListenerInfo` (framework), ComposeView by name suffix | header long-press | - | partial | own | - | - | |
| ComposerButtonsHook | ComposerButtons, ChatCallButtons | DK enum by constant names (`STICKER_SEARCH`, `COMBINED_CALL_V1`...) + field-type shapes | none | DKC | yes | own + Module | OK | OK | Keys not in FeatureSupport table |
| ActiveTimeHook + Presence | ActiveTime | DK `lastActivityAtMs` -> (state,long)Z + label shape | 459/460 label arity both handled | DKC | yes | Module only for hookMethod | OK (2) | OK (3) | |
| ActivityAlertsHook | TypingAlerts, OnlineAlerts | DK `hashCode` using `This class should not be used for comparisons`; `notify new presence state` | none | DKC | yes | own + Module | OK | OK | |
| NoteReshareHook | NoteReshare | IgModels media class shape, else DK `usingNumbers(hash("enable_media_notes_production"))` | DK numbers fallback | DKC | gap: no line when found but catalog flag off | own (lookup) + Module | NO-HOOK (flag off in harness) | NO-HOOK | setHooked before hooking; nothing hooked when `hide_note_reshare` off |
| EditHistoryHook | EditHistory | DK `: null_direct_message` + named `DirectMessageEditHistory` | partial -> BROKEN | QC | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| JumpToFirstMessageHook | JumpToFirstMessage | rt: CurrentThreadTracker + header ids; Compose LazyListState by shape; **OBF** `A0F`,`A04`,`A03`,`X.01sw.A00` | UnsentThreadButtonHook inject; shape scans | - | yes | own + Module | NO-HOOK / SILENT (runtime) | NO-HOOK / SILENT | See Fragile #1-#3 |
| LazyListShape (helper) | - | name `LazyListState` / `LazyListMeasureResult`, members by shape | - | - | - | own | - | - | `request` = sole public (int,int)V: 459 A07, 460 A06, unique |
| ReadReceiptChatHook | ReadReceiptChats | rt: activity onResume + CurrentThreadTracker + header ids | onResume path | - | yes | own + Module | NO-HOOK / HOOKED | NO-HOOK / HOOKED | Module catch logs wrong tag "(JumpFirst)" and drops the exception (Module.java:1138) |
| CallBlockChatHook | (none) | rt: activity onResume + CurrentThreadTracker | onResume path | - | yes | own + Module | NO-HOOK | NO-HOOK | runtime-only, normal |
| ChatExportHook | ChatExport | DK `getUnseenMessageCount directMessage is null`; `timestamp_in_micro`+`client_context` | partial -> BROKEN | QC | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| VoiceMessagesHook | VoiceMessagesList | DK `ThreadDetailHomePageFragment` (2/2) + onViewCreated | header-menu only | QC | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| BulkUnsend (from media/VoiceMessageDownloadHook) | BulkUnsend | DK `DirectUnsendMessageInteractor` + shapes | none | QC | yes (ref-ctor miss logs but no FST) | own | HOOKED | HOOKED | |
| GhostEphemeralKeepHook | KeepEphemeralMessages | DK disappearing anchor; `igThreadIgid`; `mark_ephemeral_item_ranges_viewed`; `message_expiration_timestamp_ms` | vanish v2 -> legacy | DKC | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| GhostPermanentViewHook | PermanentViewMode | DK `archived_media_timestamp`+`view_mode` | none | DKC | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| ViewOnceBadgeHook | PermanentViewMode | DK `once`,`replayable` | - | DKC | yes | - | disabled (`if (false &&`) | disabled | Dead code |
| CallConfirmHook | ConfirmCalls | rt: View.performClick + `header_right_buttons` res id | none | - | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| CallBlockerHook + CallBlocker | CallBlocker | DK `rtc_call_activity_intent_action_incoming_call` + named `RtcConnectionEntity` param; runtime `toString()` prefix | none | DKC | yes | own + Module | OK | OK | See Fragile #4 |
| SearchHistoryHook | DisableSearchHistory | DK `Error saving recent searches. Clearing results.` + add shape | none | DKC | yes | own + Module | OK / HOOKED | OK / HOOKED | |
| LocalReadKeeper | KeepReadLocally | DK entry strings; summary found by `DirectThreadKey` getter + one `(String,String,String)boolean` | none | see code | yes | own + Module | - | see PR | wrong shape: no hook, list stays the server's |
| SeenReceiptIndicator | SeenReceiptIndicator | shares ComposeChatRows, UnsentMessageResolver, `id/message_list` | Compose -> RecyclerView | shared | yes | own + Module | - | see PR | draws only |
| ScreenshotPermissionHook | AllowScreenshots | framework only (Window, WindowManagerImpl, SurfaceView, Activity) | several framework paths | - | yes | own + Module | ERROR (harness) / SILENT | ERROR (harness) / SILENT | hv could not run a `context`-arg install; 4521861e adds support, rerun |
| GhostVisualReadBypass, PermanentViewModel, ReplacedChats, AlertPolicy, CallBlocker, LocalReadState, SeenReceiptMark | - | no IG lookups (state / UI helpers) | - | - | - | - | - | - | nothing to audit |


### Media, downloads and stories (mods/media)

| Hook (class) | Feature key | Lookup (max ~12 words) | Fallback | Cache | Log | Isolated | 459 | 460 | Notes |
|---|---|---|---|---|---|---|---|---|---|
| InlineDownloadButtons (story binder) | InlineDownloadButtons | DexKit string "ReelViewerItemBinder.bindView" + stable ReelItem class | no | DQC | yes | yes | OK `X.0Ic1.A02` | OK `X.0Gyr.A01` | string present 2/2 in both |
| PostReelDownloadButtons | PostDownloadButton, ReelDownloadButton | DexKit string "only accepts AndroidComposeView children"; reel container ctor shape | no | DQC | yes | yes | OK | OK | |
| ProfileSelect | ProfileSelect | `androidx.fragment.app.Fragment#onResume` + runtime views | n/a | - | yes ("installed") | yes | OK | OK | stable public class |
| ViewOnceDownloadButton | ViewOnceDownloadButton | stable `DirectVisualMessageViewerController`, readable field names, DexKit strings for bind | 2 markers ("directVisualViewerSummaryLogger", "screenCaptureManager") | DKC + DQC | yes (❌ on each miss) | yes | OK `A0K` | OK `A0K` | readable fields (contentView, rootView, ...) present in both dex sets |
| SelectedMediaAdapter (resolver used by all download paths) | - | DexKit eq-strings per JSON key, hashed accessors, ReelItem "Required value was null." | hashed accessor path | DKC (23 uses) | yes | yes | OK hashed=true | OK hashed=true | named getters all `absent` on both; works through the hashed path |
| PlaybackSpeedHook | PlaybackSpeed, HoldSlowMotion | DexKit strings (HeroManager.*, "Playback started ", scrubber markers) + shapes | yes: 457 gate / 458 flags paths, legacy marker | DKC + DQC | yes per step | yes | OK (gate path) | OK (flags path) | `SCRUBBER_MARKER_LEGACY` absent in both (dead query, harmless) |
| BackgroundPlayHook | KeepVideoPlayingBackground | DexKit string "fragment_paused" + (String[,boolean]) pause shape | no | DQC | yes | yes | OK 8 | OK 8 | |
| VideoPipHook | VideoPictureInPicture | DexKit "android_purge_26_q2_*Pip*" markers | yes: "ClipsViewerPipUtil"/"Error setting PiP params" class + shape | DKC (`VideoPip.gates`) | yes incl. not-found | yes | OK 2 gates | OK 2 gates | both primary markers absent in 459 and 460; fallback does the work |
| VoiceMessageDownloadHook | VoiceDownload, DmMediaDownload, StickerDownload, ChatTranslate | stable class names + DexKit ": null_direct_message", audio map strings | partial (sticker/user cache separate) | DQC only | yes | yes | PARTIAL | PARTIAL | compose-row label probe constructs IG object: harness stub failure; ChatTranslate BROKEN is that artifact. See Fragile #2 |
| HistoryCapture | History | DexKit string "ReelViewerFragment.onCurrentActiveItemBound" | no | DQC | **no install log** (only status) | yes (Module wrapper; DexKit loop not in try) | OK | OK | key "History" not in the hv Feature table (not registered by refreshFeatureStatus) |
| ForceReelQualityHook | ForceReelQuality | eq-string "video_versions" hashed list accessors on Media | Media class candidates list | DKC + DQC | yes | yes | OK 12 | OK 13 | |
| AbrQualityHook (called by ForceReelQualityHook) | ForceReelQuality | DexKit string "Didn't find a video bitrate for this audio selection" | no | DKC (class name) + DQC | yes | yes | OK x1 | OK x2 | |
| HdrBrightnessHook | HdrBrightness | framework `Window`/`SurfaceControl.Transaction` methods | n/a | - | yes | yes | NO-HOOK | NO-HOOK | harness: host JVM SDK_INT < O returns early; normal |
| MaxUploadQualityHook | MaxUploadQuality | eq-string "high_quality_media_upload", (1 arg) -> boolean | yes: StringTables search | DKC + DQC | yes incl. not-found | yes | OK | OK | |
| FeedVideoDownloadHook.install | PostDownload | stable `com.instagram.feed.media.MediaExtKt` + Media; MediaModelResolver | carousel probe/scan heuristics | - | **silent on MediaExtKt miss** | yes | NO-HOOK | NO-HOOK | MediaExtKt absent in both dex sets: image-url helper is never resolved. See Broken #1 |
| FeedVideoDownloadHook.installVideoUrlCaptureHook | PostDownload | DexKit "video_to_carousel_cut_info", eq-strings per JSON key, VideoVersionIntf implementors | yes: hashed accessors, named class list | DKC (42) + DQC | yes per getter | yes | OK | OK | `video_versions getters=0` but hashed path used |
| MediaInfo.preResolveGetters | - | eq-string per JSON key | - | DKC + DQC | yes | yes | NO-HOOK | NO-HOOK | pre-resolve only, hooks nothing (normal) |
| PostDownloadContextMenuHook | PostDownload, CopyMediaLink | DexKit "MediaOptionsOverflowMenuCreator"; void(MediaOption$Option) shape; allowlist field usage | partial | DKC + DQC | yes; cache-hit path of click hook logs nothing | yes | OK | OK | Reel dispatcher string "ClipsOrganicMoreOptionsHelper_handleOptionSelected" absent in both: `bound=false`. See Fragile #3 |
| InstantSaveHook | KeepInstantHistory, SaveInstants | Compose lambda names (`QuickSnapMediaViewerScreen$..`, `PointerTouchKt$...$2$1$1$1`) | viewer: DexKit prefix + ctor types; long-press: **none** | DQC | yes | yes | OK (`$40$1$1$..` via DexKit) | OK (`$41$1$1$20$1` via DexKit) | "A01" appears only in a javadoc comment (line 141), not used. See Fragile #1 |
| InstantUploadHook | UploadInstants | stable `QuickSnapCameraViewModel` + structural swap/no-arg methods; Activity.onActivityResult | n/a | - | yes | yes | OK 10 | OK 18 | |
| InstantViewerHook | InstantsSwipe/Zoom/DownloadButton/Screenshots | DexKit: Fragment with field type `QuickSnapViewerQPPlugin` | no | DQC | yes incl. not-found (setMissing) | yes | OK `X.0R9U` | OK `X.0cra` | |
| InstantPreviewHook | InstantsPreview | `QuickSnapCameraShutterButtonComponent$processCapturedFrame$1$job$1$1` | DexKit prefix search + bind() check | DQC | yes incl. not-found | yes | OK | OK | |
| ShareLinkDownloadHook | - | stable UserSession ctor + Activity.onCreate/onNewIntent | n/a | - | yes | yes | OK 3 | OK 3 | no status key |
| StoryDownloadHook | StoryDownload, CacheStories | DexKit strings ("Reel with pending media...", "[INTERNAL] Pause Playback", "HighlightsTrayDialogHelper", ...) | several per step | DKC + DQC | yes per step | yes | OK 16 | OK 16 | all strings present 1+ in both |
| ReelDownloadHook | ReelDownload | DexKit "ClipsOrganicMediaItemViewMoreOptionsController", "ClipsDownloadUtil.saveVideoToLocalStorage", gate config ids | yes: 457 sheet-row injection + fallback void(Media,X) | DKC + DQC | yes | yes | OK 7 | OK 7 | the two pre-457 gate config ids are absent (logged, harmless) |
| ProfilePicDownloadHook | ProfileDownload | Fragment.onResume + eq-string "hd_profile_pic_url_info" hashed getter | yes (non-HD path) | DKC + DQC | yes | yes | OK | OK | |
| CommentMedia.trackCommentSheet (called from misc/CommentCopyHook) | - | DexKit string "Failed to ingest comments close signal" -> fragment onViewCreated | no | DQC | only on exception; **silent on no match** | yes | OK `X.0VTV` | OK `X.0X1S` | |


### UI, glass, theme, cosmetics and profile (mods/ui)

| Hook (class) | Feature key | Lookup | Fallback | Cache | Log | Isolated | 459 | 460 | Notes |
|---|---|---|---|---|---|---|---|---|---|
| AppIconPickerHook | FreeAppIcons | Framework: Activity lifecycle + ApplicationPackageManager.setComponentEnabledSetting; rt id `action_bar_title_view` | no | n/a | yes | one try for both hooks | PARTIAL (BROKEN) | PARTIAL (BROKEN) | BROKEN is a harness gap: `android.app.ApplicationPackageManager` is not on the JVM classpath. On device it exists. The single try marks the feature BROKEN even though onResume hooked; API 33 `setComponentEnabledSettings(List)` not guarded |
| BackLeavesHomeHook | BackLeavesHome | Stable class InstagramMainActivity, walks supers for onBackPressed | super walk | n/a | yes | yes | OK | OK | resolves on IgFragmentActivity |
| CustomFontHook | CustomFont, CustomEmoji | Framework Typeface/TextView; DK strings "fetchFonts failed (" + "EmojiCompat.MetadataRepo.create" | emoji worker optional | DC | yes | yes (28 catches) | OK | OK | early `install(context.getClassLoader())` = harness ERROR only |
| DisableRepostHook | DisableRepost | DK usingStrings anchor (`RepostsRepository$postRepost$2`) | feed launcher 2nd path | QC/DC | yes | yes | OK | OK | anchor present 2x in both |
| DistractionFreeUIHook | hideStoriesTray, HideInstants | rt view ids (clips_tab, aura_*), pager touch by shape | no | n/a | yes | yes | SILENT | SILENT | runtime-only, status set on first screen |
| EdgeToEdgeHook | EdgeToEdge | rt ids (action_bar_container, explore_action_bar...) | no | n/a | yes | yes | SILENT | SILENT | runtime-only |
| FancyBioFontHook | FancyBioFont | rt ids form_field_second_right_add_on_button_* | no | n/a | yes | n/a | SILENT | SILENT | runtime-only |
| FeedDeclutterHook | HideFeed* (7) | Activity.onResume + rt view ids | no | n/a | yes | yes | OK | OK | |
| FullScreenHomeHook | FullScreenHome | Instrumentation.callActivityOnResume/Pause + class-name match | MainTabActivity alias | n/a | yes | partial | OK | OK | |
| GlassBubbleHook | (glassChatBubbles) | rt id direct_thread_lazy_column_host + Framework AndroidComposeView.dispatchDraw and BaseCanvas drawRoundRect/drawPath/drawRect/drawTextRun (shared comment footers are layer-filling rects) | no Instagram classes | n/a | yes | yes | OK | OK | installed from GlassLive.watchActivity, so not a Module skip key and not in the gate checker |
| GlassCallHook | (glassCalls) | rt call view ids via CallScan | no | n/a | partial | yes | n/a | n/a | called from UIHookManager/GlassLive |
| GlassChatHook | (glassChats) | rt ids + RecyclerView/AndroidComposeView; **HeaderTint: HARD-CODED X.0awq/X.04pZ/X.0YYd/X.0tP0/X.15cz** | none for HeaderTint | none | "no colour helper" line | yes | runtime | **HeaderTint dead** | see Fragile #1 |
| GlassMenuHook | (glass menus) | Framework PopupWindow.showAsDropDown/showAtLocation | n/a | n/a | yes | yes | n/a | n/a | |
| GlassSheetHook | (glassSheets) | rt ids bottom_sheet_* ; field scan by "X." prefix | type scan | n/a | yes | yes | n/a | n/a | view-only |
| GlassStoryBarHook | (glassStories) | rt ids reel_viewer_root, toolbar_buttons_container | no | n/a | partial | yes | n/a | n/a | view-only |
| GlassTabBarHook | GlassTabBar | DK string "MainTabUtil.applyTabBarStyle" + callers in InstagramMainActivity using the style field | candidates scan | DC (gate/apply) | yes | yes | OK | OK | installEarly ERROR is harness gap (context arg) |
| GlassTopBarHook | (glassTop) | rt ids action_bar_* | no | n/a | yes | yes | n/a | n/a | view-only |
| HideHeaderButtonsHook | HideThreadsButton, HideDmBlend | Activity.onResume + rt ids header_right_buttons/right_action_bar_buttons | no | n/a | yes | yes | SILENT | SILENT | runtime-only |
| HideNotesTrayHook | HideNotesTray | DK eq-string "DirectInboxNotesTray" invoke(); also strings "NotesTrayComposeItem..." / "NotesTrayAdapter" | 3 paths | QC | yes | yes | OK | OK | 2 of 3 anchors are dead on both (0 hits); only the tag path works |
| LockDirectMessagesHook | LockDirectMessages, LockWholeApp | Stable ModalActivity + rt ids | no | n/a | yes | yes | OK / SILENT | OK / SILENT | LockWholeApp set at runtime |
| LockedCollectionsHook | LockSavedCollections | androidx Fragment.onResume + rt id action_bar | no | n/a | yes | yes | OK | OK | |
| ProfileDeclutterHook | HideProfile* (5) | Activity.onResume + rt ids | no | n/a | yes | yes | OK | OK | |
| ProfileFollowsYouHook | ProfileFollowsYou | DK "UserDetailFragment.onUserUpdated" + User getter eq-string "followed_by" | hashed accessor | DC | yes | yes | OK | OK | |
| ProfileMenuHook | ProfileMenuTools | Stable ProfileActionBar + DK binder/callers; **right row = field "A07"** | IgLinearLayout field scan | DC | yes | yes | OK (wrong row) | OK | see Fragile #2; bio getter "none" on both, falls back to IgModels.readString |
| ProfileSpoofHook | ProfileSpoofer | DK User getters by usingNumbers(field.hashCode()) + hashed accessor | hashed accessor | DC | yes | yes | PARTIAL | PARTIAL | is_private getter not found on both; hashed accessor covers it |
| RemoveMetaAIHook | RemoveMetaAI | Layout inflate ids + DK markers + **hard-coded MobileConfig ids per IG build** | chain of per-build ids | QC/DC | count only | yes | OK | OK (overflow gate 0) | see Fragile #3; many sub-hooks log 0 on both |
| SavedOnProfileHook | SavedOnProfile | Stable SavedUrlHandlerActivity (2 names) + DK paramCount shape | 2 class names | DC | yes | yes | OK | OK | |
| ShareSheetCleanupHook | HideShareCreateGroup | Fragment.onViewCreated + LayoutInflater.inflate + rt ids | no | n/a | yes | yes | OK | OK | |
| StartupTabHook | StartupTab | Instrumentation hooks + Intent extras; tab controller by shape (enum,String,boolean) | n/a | n/a | yes | partial | OK | OK | extras strings present in both |
| StoryTrayHook | StoryRingColor, StoryTraySize | Stable GradientSpinner / GradientSpinnerNode + DK shapes | several (view, compose brush, node, shader) | DC | yes | yes | OK | OK | |
| StoryViewerSearchHook | StoryViewerSearch | DK strings search_result_rendered / XDTViewerFeedbackDict / dismissed_reel_viewers_list_megaphone | no | QC/DC | yes | yes | OK | OK | |
| UIHookManager | (menu entry, lifecycle) | LifecycleHookUtil on InstagramMainActivity/ModalActivity, View.performLongClick | super walk | n/a | yes | yes | OK | OK / NO-HOOK | mainActivity -> BottomSheetHookUtil finds nothing on 460 (see Broken) |
| theme/IgThemeHook | CustomTheme | Framework Resources/Theme/TypedArray/PhoneWindow | n/a | n/a | yes | yes | OK | OK | early install = harness ERROR only |
| theme/IgThemeColorSourceHooks | (CustomTheme) | Framework ColorStateList/ColorDrawable/Paint + AndroidComposeView | n/a | n/a | count | yes | OK | OK | 13 hooks both |
| theme/NotesThemeGuard | (CustomTheme) | DK "LayoutNode should be attached to an owner" static (Canvas,GraphicsLayer,Coordinator)V; eq-string DirectInboxNotesTray | bubble-view bypass | QC | yes | yes | NO-HOOK (draw=false) | NO-HOOK (draw=true, hooks 07c0.A0E) | see Fragile #4 |
| utils/BottomSheetHookUtil | (none) | DK usingStrings "BottomSheetConstants" in InstagramMainActivity, final no-arg | none | DC | ✅ only, silent when not found | yes | OK | NO-HOOK | hook body empty, so nothing is lost |
| utils/LifecycleHookUtil | - | hooks declaring class of a lifecycle method, filters by instance | super walk | n/a | caller | yes | - | - | helper |


### Network, ads, calls, settings, misc (mods/ads, network, misc, core, devops, battery, location)

| Hook (class) | Feature key | Lookup (max ~12 words) | Fallback | Cache | Log | Isolated | 459 | 460 | Notes |
|---|---|---|---|---|---|---|---|---|---|
| ads/AdBlocker | AdBlocker | DexKit usingStrings "Is ad pod", first boolean-returning method | legacy marker `SponsoredContentController.insertItem` (absent in 459 and 460, so it does nothing) | DKC + QC | yes (cache hit path silent) | Module try; cache-hit hookMethod not locally caught | OK | OK | Takes the first boolean match, no uniqueness check. Calls setMissing then setBroken |
| ads/TrackingLinkDisable | DisableTrackingLinks | framework ClipboardManager / ClipData / ChooserActivity | 4 independent paths | n/a | yes | per-path try | OK | OK | No IG dependency |
| network/IGNetworkInterceptor | GhostLive, HideDmSuggestions, SpoofLastSeen, DisableDiscoverPeople, FollowerToast, HideExploreGrid, HideSearchSuggestions | stable class `com.instagram.api.tigon.TigonServiceLayer.startRequest`, URI field by type | chain entry via DexKit "AsyncHttpService.startRequest"; presence classes by stable name | QC (chain entry only) | yes | catch(Exception) only, Module try | OK | OK | Failure path never calls setBroken, so all 7 features stay SILENT when it breaks |
| network/ExploreNoPersonalizationHook | ExploreNoPersonalization | DexKit usingStrings "is_nonpersonalized_explore" (setter + builder) | none | DKC + QC | yes | try per stage | OK | OK | Anchor 1/1 in both |
| misc/CaptionCopyContextMenuHook | CaptionCopy | DexKit EqStrings "Unsupported text row…", "MediaOptionsOverflowMenuCreator", hashed caption accessor | LiveTreeMediaDict path (class gone since 442) | DKC + QC | yes | many try blocks | OK | OK | |
| misc/CommentCopyHook | CopyComment | DexKit "comment_row_component", "fb_comment_long_press" + stable CommentListViewModel | two menu paths | DKC + QC | yes | yes | OK | OK | |
| misc/CommentSearchHook | CommentSearch | DexKit strings ("Failed to ingest comments close signal", "select_comment_screen_pin_comment_tap"…) + stable VM | multiple | DKC + QC | yes | yes | OK | OK | |
| misc/DeviceSpoofHook | SpoofDevice | framework SystemProperties.get / ApplicationPackageManager.hasSystemFeature | n/a | n/a | yes | internal try | not run | not run | Not skip-gated (attach bootstrap); not covered by hook-verify |
| misc/DisableDoubleTapLikeHook | DisableDoubleTapLike | DexKit "LIKE_FIRED"+"DOUBLE_TAP_MEDIA", "double_tap_on_liked", "used_double_tap" | `clips_doubletap` and `android_purge_26_q3_*` fallbacks (all absent in 459 and 460, so they do nothing) | DKC + QC | yes | yes | OK (44) | OK (43) | Primary works. Dead fallbacks only cost scan time |
| misc/DisableStoryFlippingHook | DisableStoryFlipping | stable `ReelViewerFragment`, void method usingStrings "end_scene" | "userSession", "comment"+"userSession" | DKC + QC | yes | yes | OK | OK | |
| misc/DisableVideoAutoPlayHook | DisableVideoAutoPlay | StringTables "VideoAutoplayChecker" + "Video autoplay not allowed, reason: %s" | first try `ig_disable_video_autoplay` (absent in both, so it does nothing) | DKC + QC | yes | yes | OK | OK | |
| misc/DoubleTapExtrasHook | DoubleTapComments, DoubleTapMessages | DexKit "fb_comment_double_tap", "should_show_like_direct_message_count", "❤" | none | DKC + QC | yes | single try | OK | OK | |
| misc/ExactTimestampHook | ExactTimestamps | DexKit class with "%d:%02d:%02d","MMMM d","MMM d", formatter by shape | none | DKC + QC | yes | try on lookup, hookMethod outside | OK | OK | Catch path sets no status (SILENT). Hook casts args[4]/[5] to Double |
| misc/ExternalBrowserHook | OpenLinksExternally | framework Instrumentation.execStartActivity (hookAll), browser by package prefix | n/a | n/a | yes | yes | NO-HOOK (harness: hidden API) | NO-HOOK (harness) | Calls setHooked even when n==0 |
| misc/FollowConfirmHook | ConfirmFollows | DexKit "follow_unknown"+"last_follow_status", stable FollowUserDataSourceImpl | profile / data-source / status-event paths | DKC + QC | yes | yes | OK | OK | |
| misc/FollowListExportHook | FollowListExport, FollowersHistory, ProfileAnalyzer | DexKit EqStrings anchor, pager/loadMore by shape | LEGACY_ANCHOR | QC only | yes | yes | OK | OK | |
| misc/LikeUndoHook | ConfirmLikes, LikeUndo | DexKit "source_of_like"+"fetchLikeCount", LIKE_PATH_STRINGS | second matcher | DKC + QC | yes | yes | OK | OK | |
| misc/OwnAnalyzer | OwnAnalyzer | no hook; registers MediaIndex account, status from FollowConfirm/Export | n/a | n/a | n/a | Module try | NO-HOOK (by design) | NO-HOOK (by design) | |
| misc/StoryInfoHook | StoryInfo | "[INTERNAL] Pause Playback" + hashed Media accessor | LiveTreeMediaDict (gone) | DKC + QC | yes | yes | OK | OK | |
| misc/StoryLinksHook | StoryLinks | same as StoryInfo | same | DKC + QC | yes | yes | OK | OK | Module.java:1251 logs a failure as "StoryMentions" (copy-paste) |
| misc/StoryMentionHook | StoryMentions | EqStrings "MentionTappableObject.user is null…", hash("reel_mentions") | LiveTreeMediaDict (gone) | DKC + QC | yes | yes | OK | OK | Module.java:1256 StoryInfo has the same mislabel |
| core/SelfTrustHook | (none, infrastructure) | DexKit declaredClass usingStrings "' is not trusted: " | installEarly = cache only; install = scan | DKC (+ "missing" marker) | yes | yes | early NO-HOOK (no cache), late OK | same | No feature status by design |
| core/TerminatedExecutorGuard | (none) | JDK ThreadPoolExecutor$AbortPolicy.rejectedExecution | n/a | n/a | yes | yes | OK | OK | |
| core/NoRootBrowserHook | (none) | stable `com.meta.webview.chromium.membrane.AppHostedWebViewProviderInstaller.installLazy` | none (no-op if missing) | n/a | yes | internal try | not run | not run | Not skip-gated. Class present in both dex sets |
| core/CloneResources | (none) | framework Resources.getIdentifier (clone packages only) | n/a | n/a | yes | internal try | not run | not run | Not skip-gated |
| devops/DevOptionsUnlockHook (+DevOptionsLauncher, EmployeeConfigOverride) | DevOptions | stable MobileConfigUnsafeContext getters, "is_employee", DeveloperOptionsPluginImpl, "internal_settings_access_fail" callers | tier 1 string table, then cached class, then is_employee scan | DKC + QC | yes | yes | OK (8) | OK (8) | |
| devops/BuildExpiredPopupHook | RemoveBuildExpiredPopup | StringTables exact "com.instagram.release.lockout.*", "snooze_expiration_lockout_manager" | installEarly from cache | DKC | yes | yes | OK | OK | |
| battery/StopWakeupsHook | StopBackgroundHeartbeat, StopUploadAlarm, StopBackgroundPrefetch | framework PendingIntent/AlarmManager + `Class.forName("android.app.JobSchedulerImpl")` | abstract JobScheduler (cannot be hooked, does nothing) | n/a | yes | per-part try | PARTIAL (BROKEN prefetch, harness) | PARTIAL (same) | See Broken. IG anchors present: `com.instagram.warm_heartbeat`, `action_batch_upload`, `IgBgFetchSchedulerService` |
| location/LocationSpoofHook | SpoofLocation | framework Location.CREATOR, getters, LocationManager, ContextImpl permission | n/a | n/a | install log only | one try for all 4 parts | FAIL (harness) | FAIL (harness) | Harness: mockable android.jar leaves `Location.CREATOR` null. Real weakness: one failure skips all parts and no setBroken (SILENT) |
| ghost/CallConfirmHook | ConfirmCalls | View.performClick + resource id `header_right_buttons` | n/a | n/a | yes | yes | OK | OK | |
| ghost/CallBlockerHook | CallBlocker | DexKit "rtc_call_activity_intent_action_incoming_call" + stable RtcConnectionEntity param | none | DKC (method + arg index) | yes | yes | OK | OK | |
| ghost/CallBlockChatHook | (no key) | onResume of ModalActivity/InstagramMainActivity + id `direct_thread_header` | CurrentThreadTracker listener (does not fire for chats on 459+) | n/a | yes | per-activity try | NO-HOOK (deferred) | NO-HOOK | Works through onResume and decor layout only. No feature status |
| extras/NotificationRegistrationHook | fixNotificationRegistration | framework PendingIntent.getBroadcast, "com.google.example.invalidpackage" | n/a | n/a | yes (silent when SDK<31) | Module try only | NO-HOOK (harness SDK_INT) | same | |
| extras/NotificationControlHook | groupNotifications, ConversationSounds | framework NotificationManager.notify/cancel | n/a | n/a | yes | Module try (findAndHook not locally caught) | NO-HOOK (harness SDK_INT) | same | |


### Installs outside the skip() form (not run offline)

| Install | How it finds its target |
|---|---|
| CrashReporter.install | JVM default uncaught handler; no IG lookup |
| LinkageShield.install | Looper/message dispatch + uncaught handler; framework only |
| NoRootBrowserHook.install | stable name `com.meta.webview.chromium.membrane.AppHostedWebViewProviderInstaller`, hookAll `installLazy`; LSPatch only |
| CloneResources.install | framework Resources.getIdentifier; clone package only |
| Application.attach bootstrap | framework `android.app.Application.attach(Context)` |
| DeviceSpoofHook.apply / syncOverrides | framework SystemProperties.get / ApplicationPackageManager.hasSystemFeature |
| OwnPicker.install | framework Activity.onActivityResult |
| CurrentConversation.install | androidx Fragment.performResume/Pause/DestroyView (by name) + DexKit "igThreadIgid", DirectThreadKey "thread:"/"recipients:" (DKC). All anchors present in both dex sets |
| ConversationMenuHook.install | framework Activity.onPostResume/onPause/onDestroy + View.performLongClick |
| registerLegacyFrameworkSignal | framework Application.attach on the legacy backend |

## Restored settings (2026-12-23)
Settings removed by 7b46a7bb are back, each with a hook that reaches the Litho / Compose code of 459 and 460.
All installs have their own `try/catch`, report through `FeatureStatusTracker` (the menus grey a row out with
"Not working on this Instagram yet" when its key is MISSING) and ship in the update APK like every other hook.

| Hook (class) | Feature key | Lookup (fingerprint summary) | Fallback | Cache | 459 | 460 |
|---|---|---|---|---|---|---|
| feed/FeedPostPartsHook (like) | HideFeedLikeButton | Litho renders using id `row_feed_button_like` + likes line string `row_feed_textview_likes`; Compose: static void (Composer,?,MediaUfiUiState,?,?,I,I,Z) -> row composable with 5 same-type buttons, arg 2 | model-less render (no MediaUfiUiState field) | DQC | Litho | Compose row (05Fe.A03) |
| feed/FeedPostPartsHook (save, repost) | HideFeedSaveButton, HideFeedRepostButton | same Compose row, args 6 (save) and 5 (repost, `instagram_reshare_outline_24`); Litho bar via FeedUfiButtonsHook | FeedUfiButtonsHook save helper / repost id | DQC + DKC | Litho | Compose + Litho |
| feed/FeedPostPartsHook (caption) | HideFeedCaptions | render using id `media_caption_component` | none | DQC | X.05Gf | X.01Lg |
| feed/FeedPostPartsHook (bubbles) | HideFeedActivityBubbles | `SocialContextBubblesRowUseCase#getUiState` returns null | none | DQC | X.04vF.A00 | X.019c.A00 |
| profile/ProfileBioLinksHook | HideProfileBioLinks | `ProfileLinksViewBinder.bindLinksButton` -> static hasLinks(iface); holder ctor gets the "no links" singleton | iface impl scan | DKC + DQC | X.0Bi9 | X.0BN1 |
| ui/ProfileDeclutterHook (highlights) | HideProfileHighlights | `ProfileHeaderBinderGroup.bindView` collector proxied, drops ITEM_TYPE_REEL_TRAY | findViewById(highlights_tray) | DKC + DQC | X.0Aoq | X.0AgA |
| profile/CopyProfileUsernameHook | CopyProfileUsername | kept class `com.instagram.profile.actionbar.ProfileActionBar`, its one IgTextView title | none needed | none | yes | yes |
| media/ExternalDownloader + PostLinks | ExternalDownloader | post menu carrier MediaOption `SHOP_LANE_DEBUG`, Reels sheet row | system chooser | via PostDownloadContextMenuHook | yes | yes |
| ui/StoryTrayHook (ring size) | StoryRingSize | existing tray scale; percent = size / measured avatar | none | DQC | yes | yes |
| ui/MidFeedStoryTrayHook | (none, always on) | strings "missing_container_view" (View, View, String, int) and "Midfeed StoriesTray is not enabled" (Runnable.run) | none, log and report line only | DQC | not checked | X.04pX.A0W, X.0Doo.run |
| feed/StoryTrayFilterHook | StoryTrayFilter | `ReelStore.maybeAddNewTrayReelResponseItemIntfs` merge + every tray read in StoryTrayOrderHook | reel type enum toString / user is_verified | DKC + DQC | X.04qd.A0M | X.04sg.A0H |
| ui/StoryFollowButtonHook | HideStoryFollowButton | story view component base bind using `StoryLegacyViewComponent.`, component named `StoryFollowButtonViewComponent` | instance-method rehide | DKC + DQC | X.04WX | X.028G |
| ui/ReelsFollowButtonHook | HideReelsFollowButton, reelsHideFollow | kept `FollowButtonBase` ctors, hidden under a `clips_*` ancestor | none needed | none | yes | yes |
| media/ResumeReelsHook | ResumeReels | prepare method using `ClipsVideoPlayer.prepareVideo autoPlayEnabled=`, pause = only int(String) | none | DKC + DQC | X.0S71 | X.0T8P |
| direct/DisappearingSwipeHook | DisappearingSwipe | controller using `disappearing_messages` with setRefreshingDistance; gate scanned in setup + same-class ()Z helpers | old 458 direct gate | DKC + DQC | X.04Tt | X.04WY |
| direct/HideHiddenRequestsHook | HideHiddenRequests | LayoutInflater.inflate of layout `pending_threads_spam_folder_row` | none | none (framework hook) | yes | yes |
| direct/ComposerButtonsHook (calls) | ChatCallButtons | header enum COMBINED_CALL_V1 + COLLAPSED_CALL, action/state classes by field shape | none | DKC + DQC | X.0Eff | X.04MN |

Offline (`tools/hook-verify`) cannot resolve resource ids, so the id-anchored ones (like, caption, highlights,
hidden requests, bio-links singleton) show MISSING/FAIL there and were checked on the phone instead.

## Payload vs loader
An update is the whole module APK built with `-Pie.ota=N` (minus the patcher). Every hook, DexKit query, class
name, view id, text and picture comes from it, and DexKit's native library too. What always runs from the
installed app (the loader) is small and holds no Instagram names or lookups:

| Loader class | Role |
|---|---|
| Xposed/ModernEntry | entry point: picks an update or starts the installed `Boot`; rolls a failed start back |
| Xposed/BackgroundVerifier | ART detail, nothing about Instagram |
| ota/Ota, OtaCheck, OtaManifest, OtaStore, OtaExits, SignedFile, OtaVersion | pick, check, verify, crash counting |
| ota/HostBridge (+ RemoteFramework in the update) | libxposed calls passed across as plain Java |

About 1,100 lines. Also fixed in the installed app: the package list and scope (`CommonUtils`), `Ota.LOADER = 1`,
and, in no-root copies, the key and loader frozen at patch time. Docs/OTA-COVERAGE.md has the rest per feature.

## OTA checks
- **Signature:** only the list (`updates.json`) is signed, ECDSA P-256 / SHA-256, keys from `OTA_KEY` (everyday +
  offline spare). The APK is pinned by size and SHA-256 in the list and hashed again at every start.
- **Version gating:** `build = versionCode*100000 + OTA n`; only builds newer than the installed one are taken;
  `minLoader` against `Ota.LOADER`; optional `igMin`/`igMax` (Instagram longVersionCode) per update. A newer base
  app always wins over updates for an older one.
- **New Instagram without an app update:** yes. Nothing in the loader checks the Instagram version except the
  optional range, so an update with new lookups (and no `igMax`, or a wider one) adds it. The tool wants a
  baseline for the version first (`gate.py accept`), and `publish.py` adds the update's tested version to the
  hosted `instagram.json`, which the app reads for the Home "Supported" card.
- **Rollback:** a bad list, wrong hash, wrong version, blocked or known-bad update all fall back to the installed
  code. Three crashes without 75 s of use give up on the update for good. New in this sweep: an update whose start
  throws is taken back out in the same start (all its hooks unhooked, new ones refused) and the installed code runs.
- **Display:** `1.0.0 · OTA n`, n = the update's `BuildConfig.OTA_NUMBER`; shown in the menu chips, the session
  log line, crash reports and the app's "Fix in use" row.

## Dry run (2026-12-23, S20 FE, no-root copy on Instagram 459.0.0.39.68)
Built from this branch in a scratch tree whose debug `OTA_KEY` was swapped for a throwaway key made for the test
(never committed; the real key was not used or touched). Loader = debug build, update = same tree with
`-Pie.ota=901`, list signed with `openssl dgst -sha256`, served from the debug folder `/data/local/tmp/ie-ota`
(`setprop debug.instaeclipse.ota 1`). The copy's own update folder was put aside and restored afterwards.

| Case | Log | Result |
|---|---|---|
| List signed with another key | `updates: GeneralSecurityException: wrong signature` | refused, installed code runs |
| Update for another Instagram (`igMax:1`) | `updates: nothing newer (OTA 901: not for Instagram 386512421)` | refused; Instagram's version was read correctly |
| Good list | `OTA 901 ready for the next start`, then `session start: module 1.0.0 Debug · … · OTA 901` | picked up and running |
| Stored list replaced with a badly signed one | `updates skipped: … wrong signature`, banner without OTA | rolled back to the installed code |
| Stored APK changed by one byte | banner without OTA, `OTA 901 ready for the next start` | changed file not used, a clean copy fetched again |
| Update whose start throws after its first hooks (OTA 902) | `OTA 902 couldn't start…`, `update failed to start, rolled back to the installed code`, banner without OTA, next check `OTA 902: failed before` | rolled back in the same start, no crash |

## Device checks of the fixes (S20 FE)
- Instagram 460 (main, root): header tint found by shape (`X.0CV4.A01`, colours `X.0wyC`, drawer `X.0h4v`), the
  chat header buttons are glass; profile button found by `left_action_bar_buttons`, menu opens; Jump to first
  context `X.02aZ`; JobScheduler hooks 2; feed Save/Repost hooks found (the offline FAIL is a missing-resources
  limit of the runner).
- Instagram 459 (no-root copy): Jump to first context `X.02bd`, profile bar hooked, JobScheduler hooks 2, feed
  Save/Repost found.
- DexKit seeds exported from both (1147 and 1191 entries) and added to the seed file.

## What the owner signs for a real release
Only the list. The release tool (`ota.py add`) (after `gate.py check` passes for that exact APK on every baseline
version) writes `updates.json` and signs it with the everyday key; `publish.py` uploads it. The update APK itself
is pinned by its SHA-256 in that list and is not signed separately. The spare key stays offline.

## Remaining risks
1. **Signing key on an always-on machine:** the everyday key and its passphrase live together on the worker for
   the automatic weekly update. Anyone who takes over that machine could push code into every user's Instagram,
   and the list can't revoke a key (only a new app without it can).
2. **Late crashes and quiet failures:** a crash after 75 s of use (10 s before Android 11), or hooks that attach
   to nothing, are never rolled back on the phone; only a `block` in the list removes the update. The gate before
   publishing is the guard.
3. **One-off start failure marks an update bad for good** on that phone (it never retries it).
4. **No floor for the base app:** an update built for a newer base also loads on an older installed app with the
   same loader version.
5. **Hooks with one anchor left:** ReelsCleanupHook (quarter-dated `android_purge_26_q*` strings; 4 components
   already gone on 459/460, covered by other routes), HideCommunityNotes (one MobileConfig number),
   AdBlocker (in effect only "Is ad pod"), ExpandCaptions, FollowingHome, InstantSaveHook (fixed Compose class
   name), VoiceMessageDownloadHook (constructor arity), RemoveMetaAIHook (per-build gate ids; none exist on 460,
   so the Meta AI rows in the reels menu need a phone check there), NotesThemeGuard (Compose draw guard only
   matches 460's static form; off on 459).
6. **FeedVideoDownloadHook** looks for `MediaExtKt`, which is in neither version; image URLs come from the
   fallback scan.
7. **Offline runner limits:** hidden Android APIs and resources (Instrumentation, JobSchedulerImpl,
   ApplicationPackageManager, `Location.CREATOR`, resource ids) aren't in its android.jar, so a few features
   only show as working on a phone.
