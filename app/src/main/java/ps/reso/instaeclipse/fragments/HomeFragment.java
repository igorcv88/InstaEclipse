package ps.reso.instaeclipse.fragments;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ps.reso.instaeclipse.BuildConfig;
import ps.reso.instaeclipse.MainActivity;
import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.ui.glass.Appearance;
import ps.reso.instaeclipse.ui.glass.GlassDialogs;
import ps.reso.instaeclipse.ui.kit.PeopleStrip;
import ps.reso.instaeclipse.ui.kit.Row;
import ps.reso.instaeclipse.ui.kit.RowGroup;
import ps.reso.instaeclipse.ui.kit.ScreenHeader;
import ps.reso.instaeclipse.ui.kit.TabPage;
import ps.reso.instaeclipse.ui.kit.Ui;
import ps.reso.instaeclipse.ui.screens.DefaultLinksActivity;
import ps.reso.instaeclipse.ui.screens.GetInstagramActivity;
import ps.reso.instaeclipse.utils.backup.SettingsRestore;
import ps.reso.instaeclipse.utils.core.CommonUtils;
import ps.reso.instaeclipse.utils.core.CompanionPrefs;
import ps.reso.instaeclipse.utils.core.CompanionPrefs;
import ps.reso.instaeclipse.utils.core.Credits;
import ps.reso.instaeclipse.utils.core.ExportBrand;
import ps.reso.instaeclipse.utils.core.IgCompat;
import ps.reso.instaeclipse.utils.core.InstagramCopies;
import ps.reso.instaeclipse.utils.core.IpcSecurity;
import ps.reso.instaeclipse.utils.core.PeopleList;
import ps.reso.instaeclipse.utils.core.SupportMemory;
import ps.reso.instaeclipse.utils.feature.DiagnosticReport;
import ps.reso.instaeclipse.utils.feature.HomeStatus;
import ps.reso.instaeclipse.utils.feature.ExtrasFeatures;
import ps.reso.instaeclipse.utils.feature.FeatureCatalog;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.ipc.ModuleReplies;
import ps.reso.instaeclipse.utils.links.AppLinks;
import ps.reso.instaeclipse.utils.patcher.OutdatedCopies;
import ps.reso.instaeclipse.utils.patcher.PatcherActivity;
import ps.reso.instaeclipse.utils.update.UpdateManagerActivity;
import ps.reso.instaeclipse.utils.update.UpdateSource;

/** Is it working, the switches used most, and the things to set up once. */
public class HomeFragment extends Fragment {

    private static final String PREF_PINNED = "homePinnedShortcuts";
    /** Package the user picked when several are installed; wins over the official-first default. */
    private static final String PREF_CHOSEN_PACKAGE = CompanionPrefs.CHOSEN_INSTAGRAM;
    private static final String DEFAULT_PINNED = "isGhostSeen,isGhostTyping,isGhostStory,isAdBlockEnabled";
    private static final int MAX_PINNED = 8;

    /**
     * Switches that count as features in the status row. Quick-toggle choices (quickToggle*),
     * Extreme Mode and derived flags are left out.
     */
    private static final String[] FEATURE_KEYS = {
            // Ghost mode
            "isGhostSeen", "isGhostTyping", "isGhostStory", "storySeenAfterInteraction", "isGhostLive", "allowScreenshots",
            "isGhostScreenshot", "isGhostViewOnce", "unlimitedViewOnceReplays", "permanentViewMode", "keepEphemeralMessages",
            "markReadAfterReply", "seenAfterReacting", "markChatRead", "markReadEyeButton", "secretVoiceNotes", "hideBlendVisits",
            "keepUnsentMessages", "keepEditHistory", "jumpToFirstMessage", "translateMessages", "bulkUnsend", "chatExport",
            // Ads & analytics
            "isAdBlockEnabled", "isAnalyticsBlocked", "disableTrackingLinks", "openLinksExternally",
            // Clean feed
            "hideSuggestionsInFeed", "hideThreadsSuggestions", "hideLikedPosts", "hideCommunityNotes", "followingOnlyFeed",
            "hidePlusUpsells", "expandCaptions",
            // Distraction-free
            "disableStories", "disableFeed", "disableReels", "disableReelsExceptDM", "disableExplore",
            "disableComments", "hideNotesTray", "hideDmBlend", "hideThreadsButton", "readReceiptChats",
            // Navigation bar
            "hideTabHome", "hideTabReels", "hideTabCreate", "hideTabMessages", "hideTabActivity", "hideTabProfile",
            // Misc
            "disableStoryFlipping", "disableVideoAutoPlay", "spoofLastSeen", "disableRepost", "showFollowerToast",
            "showFeatureToasts", "enableStoryMentions", "disableDiscoverPeople", "enableCopyComment",
            "disableDoubleTapLike", "enableCaptionCopy", "enablePhotoZoom", "removeMetaAI",
            "hideShareCreateGroup", "removeEmptyBottomSpace", "confirmCalls", "confirmLikes", "confirmFollows", "confirmFeedRefresh", "backLeavesHome", "disableSearchHistory", "hideInstants", "hideDmSuggestions",
            "externalDownloader", "enableStickerDownload", "profileSpoofer", "profileMenuTools", "postCountSpoof", "profileAnalyzer",
            "exactTimestamps", "likeUndo", "profileFollowsYouLabel", "fancyBioFont", "savedOnProfile",
            "storyViewerSearch", "storyLinks", "storyInfo", "commentSearch", "followListExport", "followersHistory",
            // Lock / hide chats
            "lockDirectMessages", "lockWholeApp", "lockSavedCollections", "lockUseFingerprint",
            "hideSpecificChats",
            // Location / theme
            "spoofLocation", "customThemeEnabled", "customFontEnabled", "customEmojiEnabled",
            // Downloader
            "enablePostDownload", "enableStoryDownload", "enableReelDownload", "enableProfileDownload",
            "downloaderUsernameFolder", "downloaderAddTimestamp", "copyMediaLink", "offerAudioDownload",
            "enableVoiceDownload", "enableDmMediaDownload", "offerCopyImage", "offerMediaInfo", "offerPlaybackSpeed",
            "forceReelScrubber", "holdLeftSlowMotion", "maxUploadQuality", "saveInstants", "uploadInstants", "cacheStories",
            // Developer
            "isDevEnabled", "removeBuildExpiredPopup",
            // Brought over from 0.8.3
            "keepVideoPlayingBackground", "videoPictureInPicture", "hideReelsByCaption", "hideReelsByLanguage", "hideLowViewReels",
            "hideSuggestionsInReels", "hideStorySuggestions", "hidePaidPartnerships", "hideFeedFollowButton", "hideFeedLikeButton", "hideFeedCaptions", "hideFeedActivityBubbles", "feedVideoSeekBar", "feedVideoHold2x",
            "feedVideoDoubleTapSkip", "hideExploreGrid", "exploreNoPersonalization", "hideSearchSuggestions", "hideUnsentLabel",
            "markSeenReadLocally", "voiceMessagesList", "stopBackgroundHeartbeat", "stopUploadAlarm", "stopBackgroundPrefetch",
            "groupNotifications", "groupNotificationsByType", "hideProfileHighlights", "hideProfileBioLinks", "copyProfileUsername", "hideProfileBanners", "freeAppIcons",
            "hideStoryFollowButton", "filterStoryTray", "customStoryRingSize", "hideReelsFollowButton", "resumeReels",
            "disableDisappearingSwipe", "hideHiddenRequests",
            "glassTabBar", "floatingTabBar", "glassSheets", "glassTopBar", "glassChats", "glassChatBubbles", "glassReelsButtons", "glassExploreBar", "glassProfileBar", "glassStoryBar", "glassMenus", "edgeToEdge", "themeDynamicAccent", "themeOledSurfaces", "themeAccentOnly", "keepInstantHistory"
    };

    /** Locked while Extreme Mode is on, as in the Features tab. */
    private static final List<String> EXTREME_LOCKED = Arrays.asList("disableStories", "disableFeed",
            "disableReels", "disableReelsExceptDM", "disableExplore", "disableComments");

    private static final class Quick {
        final String key;
        @StringRes final int label;
        final int icon;

        Quick(String key, int label, int icon) {
            this.key = key;
            this.label = label;
            this.icon = icon;
        }
    }

    private static final List<Quick> QUICK = Arrays.asList(
            new Quick("isGhostSeen", R.string.home_quick_seen, R.drawable.m3_eye),
            new Quick("isGhostTyping", R.string.home_quick_typing, R.drawable.m3_chat),
            new Quick("isGhostStory", R.string.home_quick_story, R.drawable.m3_story),
            new Quick("isAdBlockEnabled", R.string.home_quick_ads, R.drawable.m3_block),
            new Quick("isGhostViewOnce", R.string.ig_dialog_ghost_hide_view_once, R.drawable.m3_eye),
            new Quick("isGhostScreenshot", R.string.ig_dialog_ghost_bypass_screenshot, R.drawable.m3_eye),
            new Quick("enablePostDownload", R.string.ig_dialog_downloader_posts, R.drawable.m3_down),
            new Quick("enableReelDownload", R.string.ig_dialog_downloader_reels, R.drawable.m3_down),
            new Quick("enableStoryDownload", R.string.ig_dialog_downloader_stories, R.drawable.m3_down),
            new Quick("customThemeEnabled", R.string.theme_enable, R.drawable.m3_paint),
            new Quick("disableReels", R.string.ig_dialog_distraction_disable_reels, R.drawable.m3_reel),
            new Quick("disableStories", R.string.ig_dialog_distraction_disable_stories, R.drawable.m3_story),
            new Quick("disableExplore", R.string.ig_dialog_distraction_disable_explore, R.drawable.m3_search),
            new Quick("maxUploadQuality", R.string.ig_dialog_max_upload_quality, R.drawable.m3_share),
            new Quick("confirmCalls", R.string.ig_call_confirm, R.drawable.m3_phone),
            new Quick("enableStickerDownload", R.string.ig_feat_sticker_download, R.drawable.m3_down),
            new Quick("profileAnalyzer", R.string.ig_profile_analyzer, R.drawable.m3_user),
            new Quick("confirmFeedRefresh", R.string.ig_confirm_refresh, R.drawable.m3_restart));

    private SharedPreferences prefs;
    private LinearLayout screen;
    private TextView statusTitle, statusText;
    private ImageButton restart;
    private MaterialButton open;
    private LinearLayout broken;
    private TextView brokenTitle;
    /** A newer checked Instagram than the installed one, and the card that offers it. */
    private Notice newer;
    /** A released Instagram nothing supports yet, and the card that says so. */
    private Notice out;
    /** The installed Instagram, how it stands, and the newest supported build. */
    private Row igRow;
    /** Patched copies with an older InstaEclipse inside, and the notice about them. */
    private LinearLayout stale;
    private TextView staleTitle, staleBody;
    /** An outdated copy still has LSPatch's public key and isn't allowed: no settings or downloads for it. */
    private boolean staleShared;
    private List<String> outdated = new ArrayList<>(), patchedCopies = new ArrayList<>();
    private RowGroup quick;
    private Row downloader, links, which, trust, repatch, repatchNow, patch, updates;
    private android.content.SharedPreferences.OnSharedPreferenceChangeListener otaWatch;

    private List<String> installed = new ArrayList<>();
    private String instagram, version;
    private boolean checked;
    private boolean confirmed, frameworkTooOld;
    private HomeStatus status = HomeStatus.CHECKING;
    private DiagnosticReport health;
    /** What the phone says when Instagram doesn't answer; see HomeStatus. */
    private boolean framework, metaInstagram, answeredBefore, openedNoAnswer, hasCopy;
    @Nullable private Boolean inScope;
    /** When Instagram was last opened or restarted from here (elapsedRealtime), 0 for never. */
    private static long openedAt;
    /** The Instagram that was opened then. */
    @Nullable private static String openedPkg;
    /** The framework connects a moment after this app starts: no "not set up" before then. */
    private static final long FRAMEWORK_GRACE_MS = 3000;
    private static final String PREF_ANSWERED = "home_answered:";
    /** Instagram had this long to start before its silence counts. */
    private static final long ANSWER_WAIT_MS = 5000;
    private static final long OPENED_RECENTLY_MS = 30L * 60 * 1000;
    private final Runnable onFramework = () -> {
        View v = getView();
        if (v != null) v.post(() -> { if (isResumed()) readPhone(); });
    };
    private final Runnable silence = () -> {
        if (!isAdded() || getView() == null || confirmed) return;
        long since = android.os.SystemClock.elapsedRealtime() - openedAt;
        if (openedAt > 0 && since >= ANSWER_WAIT_MS && since < OPENED_RECENTLY_MS
                && instagram != null && instagram.equals(openedPkg)) {
            openedNoAnswer = true;
            showStatus();
        }
    };
    private ModuleReplies.Pending ping, diagnostics;
    /** Once per process. */
    private static boolean frameworkWarningShown;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        Context ctx = requireContext();
        prefs = CompanionPrefs.get(ctx);
        TabPage page = new TabPage(ctx, getString(R.string.app_name));
        screen = page.screen;
        buildStatus(ctx);
        newer = buildNotice(ctx, PREF_NEWER_DISMISSED);
        out = buildNotice(ctx, PREF_OUT_DISMISSED);
        buildBroken(ctx);
        buildStale(ctx);
        buildUpdates(ctx);
        if (BuildConfig.VERBOSE_LOG) { // for testers
            Ui.section(screen, null).addView(new Row(ctx).icon(R.drawable.m3_share).title(R.string.home_send_log)
                    .support(BuildConfig.VERSION_NAME).tap(this::sendLog));
        }
        buildQuick(ctx);
        buildSetup(ctx);
        org.json.JSONObject people = PeopleList.load(ctx);
        PeopleStrip.add(screen, getString(R.string.contributors), Credits.everyone(people));
        PeopleStrip.add(screen, getString(R.string.about_thanks), Credits.thanks(people));
        PeopleList.refresh(ctx);
        ps.reso.instaeclipse.utils.core.IgSupportList.loadCached(ctx);
        releasedOverride();
        showStatus();
        return page.root;
    }

    @Override
    public void onResume() {
        super.onResume();
        // Settings may have changed in the Features tab or inside Instagram, and apps may have
        // been installed or removed.
        showSettings();
        showTrust();
        showUpdates();
        // Instagram's answer can change the update in use while this screen is open.
        otaWatch = CompanionPrefs.watchOta(requireContext(), this::showUpdates);
        ps.reso.instaeclipse.utils.core.RemotePrefsMirror.addConnectListener(onFramework);
        readPhone();
    }

    /** The parts that show settings, besides the number in the status row. */
    private void showSettings() {
        showQuick();
        downloader.support(getString(R.string.home_saving_to, CompanionPrefs.downloadFolder(requireContext())));
    }

    @Override
    public void onPause() {
        super.onPause();
        if (ping != null) ping.cancel();
        if (diagnostics != null) diagnostics.cancel();
        ping = diagnostics = null;
        ps.reso.instaeclipse.utils.core.RemotePrefsMirror.removeConnectListener(onFramework);
        CompanionPrefs.unwatchOta(requireContext(), otaWatch);
        otaWatch = null;
        View v = getView();
        if (v != null) v.removeCallbacks(silence);
    }

    // ------------------------------------------------------------------ views

    private void buildStatus(Context ctx) {
        int onColor = Appearance.color(ctx, com.google.android.material.R.attr.colorOnPrimaryContainer);
        LinearLayout status = new LinearLayout(ctx);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPaddingRelative(Ui.dp(ctx, 20), Ui.dp(ctx, 12), Ui.dp(ctx, 12), Ui.dp(ctx, 12));
        RowGroup.shape(status, Appearance.color(ctx, com.google.android.material.R.attr.colorPrimaryContainer),
                Ui.ripple(ctx), true, true);
        LinearLayout words = new LinearLayout(ctx);
        words.setOrientation(LinearLayout.VERTICAL);
        statusTitle = Ui.text(ctx, R.style.TextAppearance_IE_M3_Status, "");
        statusText = Ui.text(ctx, R.style.TextAppearance_IE_M3_Support, "");
        statusTitle.setTextColor(onColor);
        statusText.setTextColor(onColor);
        words.addView(statusTitle, Ui.matchWrap());
        words.addView(statusText, Ui.matchWrap());
        LinearLayout buttons = status;
        if (Ui.largeText(ctx)) { // no room for words beside two buttons
            status.setOrientation(LinearLayout.VERTICAL);
            status.addView(words, Ui.matchWrap());
            buttons = new LinearLayout(ctx);
            buttons.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            status.addView(buttons, Ui.matchWrap());
        } else {
            status.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        restart = ScreenHeader.iconButton(ctx, R.drawable.m3_restart, R.string.home_restart_instagram, this::askRestart);
        restart.setImageTintList(android.content.res.ColorStateList.valueOf(onColor));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(Ui.dp(ctx, 48), Ui.dp(ctx, 48));
        rlp.setMarginStart(Ui.dp(ctx, 4));
        buttons.addView(restart, rlp);
        open = Ui.button(ctx, getString(R.string.ui_open), true, this::statusAction);
        open.setContentDescription(getString(R.string.home_open_instagram));
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.setMarginStart(Ui.dp(ctx, 4));
        buttons.addView(open, olp);
        status.setOnClickListener(v -> explainStatus());
        screen.addView(status, Ui.matchWrap());
    }

    /** A small card under the status: a title, a line of text, a button and a way to dismiss it. */
    private static final class Notice {
        LinearLayout card;
        TextView title, body;
        MaterialButton get;
        /** The Instagram version it is about; dismissing remembers this one. */
        String version;
        /** What the button opens. */
        String target;
    }

    private Notice buildNotice(Context ctx, String dismissKey) {
        Notice n = new Notice();
        n.card = new LinearLayout(ctx);
        n.card.setOrientation(LinearLayout.VERTICAL);
        n.card.setPaddingRelative(Ui.dp(ctx, 20), Ui.dp(ctx, 8), Ui.dp(ctx, 8), Ui.dp(ctx, 16));
        RowGroup.shape(n.card, Appearance.color(ctx, com.google.android.material.R.attr.colorSurfaceContainerHigh),
                0, true, true);
        LinearLayout top = new LinearLayout(ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        n.title = Ui.text(ctx, R.style.TextAppearance_IE_M3_Row, "");
        ViewCompat.setAccessibilityHeading(n.title, true);
        top.addView(n.title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageButton close = ScreenHeader.iconButton(ctx, R.drawable.m3_close, R.string.home_newer_dismiss, () -> {
            if (n.version != null) notices(ctx).edit().putString(dismissKey, n.version).apply();
            showNotices();
        });
        close.setImageTintList(android.content.res.ColorStateList.valueOf(
                Appearance.color(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant)));
        top.addView(close, new LinearLayout.LayoutParams(Ui.dp(ctx, 48), Ui.dp(ctx, 48)));
        n.card.addView(top, Ui.matchWrap());
        n.body = Ui.text(ctx, R.style.TextAppearance_IE_M3_Support, "");
        n.body.setTextColor(Appearance.color(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant));
        LinearLayout.LayoutParams blp = Ui.matchWrap();
        blp.setMarginEnd(Ui.dp(ctx, 12));
        n.card.addView(n.body, blp);
        n.get = Ui.button(ctx, "", true, () -> {
            if (n.target != null) Ui.openUrl(ctx, ExportBrand.apkMirrorUrl(n.target));
        });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = Ui.dp(ctx, 12);
        glp.setMarginEnd(Ui.dp(ctx, 12));
        glp.gravity = Gravity.END;
        n.card.addView(n.get, glp);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(ctx, 16);
        n.card.setVisibility(View.GONE);
        screen.addView(n.card, lp);
        return n;
    }

    private static final String PREF_NEWER_DISMISSED = "newerSupportedDismissed";
    private static final String PREF_OUT_DISMISSED = "newerReleasedDismissed";

    /** Home's own notes (what was dismissed). Kept out of the settings that go to Instagram. */
    private static SharedPreferences notices(Context ctx) {
        return ctx.getSharedPreferences("home_notices", Context.MODE_PRIVATE);
    }

    /**
     * The two cards and the Instagram row. "Now supported" when a newer checked build exists;
     * otherwise "X is out" when a released build is newer than anything supported and this phone
     * is on the newest supported build or past it. A dismissed card stays away until the version
     * it names changes.
     */
    private void showNotices() {
        Context ctx = getContext();
        if (ctx == null) return;
        boolean has = checked && instagram != null;
        SharedPreferences seen = notices(ctx);
        String v = has ? IgCompat.newerSupported(version) : null;
        newer.version = newer.target = v;
        boolean show = v != null && !v.equals(seen.getString(PREF_NEWER_DISMISSED, null));
        newer.card.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            newer.title.setText(getString(R.string.home_newer_title, v));
            newer.body.setText(R.string.home_newer_body);
            newer.get.setText(getString(R.string.home_compat_get_tested, v));
        }
        String x = has && v == null ? IgCompat.releasedUnsupported(version) : null;
        String stay = x == null ? null : IgCompat.newestSupported(IgCompat.isAlpha(version));
        out.version = x;
        out.target = stay;
        boolean showOut = x != null && stay != null && !x.equals(seen.getString(PREF_OUT_DISMISSED, null));
        out.card.setVisibility(showOut ? View.VISIBLE : View.GONE);
        if (showOut) {
            boolean onIt = IgCompat.compare(version, stay) > 0;
            out.title.setText(getString(R.string.home_out_title, x));
            out.body.setText(onIt ? getString(R.string.home_out_body_on, version, stay)
                    : getString(R.string.home_out_body, stay));
            out.get.setText(getString(R.string.home_compat_get_tested, stay));
            // Someone already on it may go back; someone on the supported build needs no button.
            out.get.setVisibility(onIt ? View.VISIBLE : View.GONE);
        }
        showInstagramRow();
    }

    /** "460.0.0.30.74 · Supported" and the newest supported build under it. */
    private void showInstagramRow() {
        if (igRow == null) return;
        String newest = IgCompat.newestSupported(checked && version != null && IgCompat.isAlpha(version));
        String latest = newest == null ? null : getString(R.string.home_ig_newest, newest);
        if (!checked) {
            igRow.support(getString(R.string.home_checking));
            return;
        }
        if (instagram == null) {
            igRow.support(latest == null ? getString(R.string.home_ig_not_installed)
                    : getString(R.string.home_ig_not_installed) + "\n" + latest);
            return;
        }
        int state;
        switch (IgCompat.classify(version)) {
            case TESTED: state = R.string.home_ig_state_supported; break;
            case CHECKED_OFFLINE: state = R.string.home_ig_state_offline; break;
            case NEWER: case NEWER_ALPHA: state = R.string.home_ig_state_newer; break;
            case OLDER: state = R.string.home_ig_state_older; break;
            case UNTESTED_BUILD: state = R.string.home_ig_state_unchecked; break;
            default: state = R.string.home_ig_state_unknown;
        }
        String line = getString(R.string.home_ig_state, version, getString(state));
        // Someone on the newest build needs no second line saying the same number again.
        igRow.support(latest == null || version.equals(newest) ? line : line + "\n" + latest);
    }

    /**
     * Test builds only: "adb shell setprop debug.ie.igversion 455.0.0.8.72" makes Home act as if
     * that Instagram were installed (Set up reads it too). Empty (the default) means the real version.
     */
    @Nullable
    public static String versionOverride() {
        if (!BuildConfig.VERBOSE_LOG) return null;
        try {
            String v = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "debug.ie.igversion");
            return v == null || v.trim().isEmpty() ? null : v.trim();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Test builds only: "adb shell setprop debug.ie.igreleased 461.0.0.10.70" makes Home act as if
     * the hosted list named that as the newest released Instagram, to see the "is out" card.
     */
    private static void releasedOverride() {
        if (!BuildConfig.VERBOSE_LOG) return;
        try {
            String v = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "debug.ie.igreleased");
            if (v != null && !v.trim().isEmpty()) IgCompat.setReleasedForTest(v.trim());
        } catch (Throwable ignored) { }
    }

    private void buildBroken(Context ctx) {
        broken = new LinearLayout(ctx);
        broken.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(ctx, 18);
        broken.setPadding(p, p, p, p);
        RowGroup.shape(broken, Appearance.color(ctx, com.google.android.material.R.attr.colorSurfaceContainerHigh),
                0, true, true);
        brokenTitle = Ui.text(ctx, R.style.TextAppearance_IE_M3_Status, "");
        ViewCompat.setAccessibilityHeading(brokenTitle, true);
        broken.addView(brokenTitle, Ui.matchWrap());
        TextView body = Ui.text(ctx, R.style.TextAppearance_IE_M3_Note, getString(R.string.home_broken_body));
        body.setTextColor(Appearance.color(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant));
        LinearLayout.LayoutParams blp = Ui.matchWrap();
        blp.topMargin = Ui.dp(ctx, 6);
        broken.addView(body, blp);

        boolean updates = UpdateSource.available();
        // Without updates to look for, the log is the only button and takes the whole row.
        boolean large = !updates || Ui.largeText(ctx);
        LinearLayout buttons = new LinearLayout(ctx);
        buttons.setOrientation(large ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (updates) buttons.addView(Ui.button(ctx, getString(R.string.home_check_update), true,
                        () -> startActivity(new Intent(ctx, UpdateManagerActivity.class))),
                large ? Ui.matchWrap() : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams llp = large ? Ui.matchWrap() : new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (large) llp.topMargin = updates ? Ui.dp(ctx, 8) : 0;
        else llp.setMarginStart(Ui.dp(ctx, 8));
        buttons.addView(Ui.button(ctx, getString(R.string.home_send_log), false, this::sendLog), llp);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(ctx, 14);
        broken.addView(buttons, slp);

        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(ctx, 16);
        broken.setVisibility(View.GONE);
        screen.addView(broken, lp);
    }

    private void buildStale(Context ctx) {
        stale = new LinearLayout(ctx);
        stale.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(ctx, 18);
        stale.setPadding(p, p, p, p);
        RowGroup.shape(stale, Appearance.color(ctx, com.google.android.material.R.attr.colorTertiaryContainer),
                0, true, true);
        int onColor = Appearance.color(ctx, com.google.android.material.R.attr.colorOnTertiaryContainer);
        staleTitle = Ui.text(ctx, R.style.TextAppearance_IE_M3_Status, "");
        staleTitle.setTextColor(onColor);
        ViewCompat.setAccessibilityHeading(staleTitle, true);
        stale.addView(staleTitle, Ui.matchWrap());
        TextView body = staleBody = Ui.text(ctx, R.style.TextAppearance_IE_M3_Note, getString(R.string.home_repatch_body));
        body.setTextColor(onColor);
        LinearLayout.LayoutParams blp = Ui.matchWrap();
        blp.topMargin = Ui.dp(ctx, 6);
        stale.addView(body, blp);
        LinearLayout.LayoutParams bt = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bt.topMargin = Ui.dp(ctx, 14);
        bt.gravity = Gravity.END;
        stale.addView(Ui.button(ctx, getString(R.string.clone_patch_again), true, () -> patchAgain(outdated)), bt);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(ctx, 16);
        stale.setVisibility(View.GONE);
        screen.addView(stale, lp);
    }

    /** Where updates are, and how the menu inside Instagram opens. */
    private void buildUpdates(Context ctx) {
        RowGroup group = Ui.section(screen, null);
        igRow = new Row(ctx).icon(R.drawable.ic_ui_instagram).title(R.string.home_ig_row)
                .opens(this::showCompat);
        group.addView(igRow);
        // How Instagram is installed or upgraded, so it sits with the first actions.
        group.addView(new Row(ctx).icon(R.drawable.m3_phone).title(R.string.get_title).support(R.string.home_get_sub)
                .opens(() -> startActivity(new Intent(ctx, GetInstagramActivity.class))));
        if (UpdateSource.available()) {
            updates = new Row(ctx).icon(R.drawable.m3_down).title(R.string.update_title)
                    .opens(() -> startActivity(new Intent(ctx, UpdateManagerActivity.class)));
            group.addView(updates);
        }
        group.addView(new Row(ctx).icon(R.drawable.m3_menu).title(R.string.qa_menu_title).support(R.string.qa_menu_sub));
    }

    /** The installed version, and when updates were last looked for if they have been. */
    private void showUpdates() {
        if (updates == null || getContext() == null) return;
        Context ctx = requireContext();
        String version = CompanionPrefs.version(ctx);
        long checked = ps.reso.instaeclipse.utils.update.UpdateRepository.prefs(ctx).getLong("fetchedAt", 0);
        updates.support(checked <= 0 ? getString(R.string.qa_updates_version, version)
                : getString(R.string.qa_updates_checked, version, android.text.format.DateUtils.getRelativeTimeSpanString(
                        checked, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS)));
    }

    private void buildQuick(Context ctx) {
        LinearLayout header = new LinearLayout(ctx);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = Ui.label(ctx, getString(R.string.home_quick));
        label.setPaddingRelative(label.getPaddingStart(), 0, 0, 0);
        header.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialButton change = new MaterialButton(ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle);
        change.setText(R.string.ui_change);
        change.setContentDescription(getString(R.string.home_quick_edit));
        change.setMinHeight(Ui.dp(ctx, 48));
        change.setOnClickListener(v -> chooseQuick());
        header.addView(change);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(ctx, 4);
        screen.addView(header, lp);
        quick = Ui.group(ctx);
        screen.addView(quick, Ui.matchWrap());
    }

    private void buildSetup(Context ctx) {
        RowGroup setup = Ui.section(screen, getString(R.string.home_setup));
        setup.addView(new Row(ctx).icon(R.drawable.m3_tune).title(R.string.setup_title).support(R.string.setup_home_sub)
                .opens(() -> startActivity(new Intent(ctx, ps.reso.instaeclipse.ui.screens.SetupActivity.class))));
        // Only without the framework and without a patched Instagram yet; see showStale().
        patch = new Row(ctx).icon(R.drawable.m3_lock).title(R.string.patch_title).support(R.string.home_patch_sub)
                .opens(() -> startActivity(new Intent(ctx, PatcherActivity.class)));
        patch.setVisibility(View.GONE);
        setup.addView(patch);
        // Only with a patched Instagram: put this InstaEclipse into it, outdated or not.
        // Up to date it is a quiet row; the filled button is for copies with an older InstaEclipse.
        repatch = new Row(ctx).icon(R.drawable.m3_restart).title(R.string.setup_again).support(R.string.home_repatch_sub)
                .opens(() -> patchAgain(patchedCopies));
        repatch.setVisibility(View.GONE);
        setup.addView(repatch);
        repatchNow = new Row(ctx).icon(R.drawable.m3_restart).title(R.string.setup_again).support(R.string.home_repatch_sub);
        repatchNow.button(getString(R.string.clone_patch_again), true, () -> patchAgain(outdated));
        repatchNow.setVisibility(View.GONE);
        setup.addView(repatchNow);
        // Only with more than one Instagram on the phone.
        which = new Row(ctx).icon(R.drawable.m3_phone).title(R.string.home_which).opens(this::explainStatus);
        which.setVisibility(View.GONE);
        setup.addView(which);
        downloader = new Row(ctx).icon(R.drawable.m3_down).title(R.string.ig_dialog_menu_downloader)
                .opens(() -> {
                    if (getActivity() instanceof MainActivity) {
                        ((MainActivity) getActivity()).openFeatureSection("downloader");
                    }
                });
        setup.addView(downloader);
        trust = new Row(ctx).icon(R.drawable.m3_shield).title(R.string.clone_home).opens(() -> { }); // see showTrust()
        trust.setVisibility(View.GONE);
        setup.addView(trust);
        links = new Row(ctx).icon(R.drawable.m3_link).title(R.string.links_title).support(R.string.get_links_sub)
                .opens(() -> startActivity(new Intent(ctx, DefaultLinksActivity.class)));
        setup.addView(links);
    }

    /** An Instagram the user hasn't approved yet, or one still signed with the shared key. */
    private void showTrust() {
        Context ctx = requireContext();
        trust.setVisibility(View.GONE);
        for (String pkg : ps.reso.instaeclipse.utils.ipc.CloneTrust.installedClones(ctx)) {
            if (ps.reso.instaeclipse.utils.ipc.CloneTrust.isTrusted(ctx, pkg)) continue;
            boolean sharedKey = ps.reso.instaeclipse.utils.ipc.CloneTrust.hasSharedKey(ctx, pkg);
            trust.title(sharedKey ? R.string.setup_new_key : R.string.clone_home)
                    .support(sharedKey ? R.string.clone_shared_key : R.string.clone_untrusted)
                    // Instagram copies: patch it again, or allow it anyway (shared key), or approve it.
                    .tap(() -> {
                        if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).openFeatureSection("app", getString(R.string.clone_section));
                    });
            trust.setVisibility(View.VISIBLE);
            return;
        }
    }

    // ------------------------------------------------------------------ status

    /** Which Instagram is installed and what opens its links. Kept off the first frame. */
    private void readPhone() {
        Context app = requireContext().getApplicationContext();
        String chosen = prefs.getString(PREF_CHOSEN_PACKAGE, null);
        View view = requireView();
        new Thread(() -> {
            // Another one may have been picked, or the picked one removed.
            boolean otherSettings = InstagramCopies.showPicked(app) > 0;
            PackageManager pm = app.getPackageManager();
            List<String> found = new ArrayList<>();
            for (String pkg : ps.reso.instaeclipse.utils.core.KnownInstagrams.all(app)) {
                if (versionOf(pm, pkg) != null) found.add(pkg);
            }
            String active = found.isEmpty() ? null : found.contains(chosen) ? chosen
                    : found.contains(CommonUtils.IG_PACKAGE_NAME) ? CommonUtils.IG_PACKAGE_NAME : found.get(0);
            String override = active == null ? null : versionOverride();
            String v = active == null ? null : override != null ? override : versionOf(pm, active);
            Map<String, Boolean> hosts = active == null ? null : AppLinks.state(app, active);
            List<String> old = OutdatedCopies.find(app);
            List<String> mine = OutdatedCopies.patched(app);
            boolean sharedOld = false;
            for (String pkg : old) {
                if (ps.reso.instaeclipse.utils.ipc.CloneTrust.hasSharedKey(app, pkg)
                        && !ps.reso.instaeclipse.utils.ipc.CloneTrust.isTrusted(app, pkg)) sharedOld = true;
            }
            boolean sharedPaused = sharedOld;
            boolean fw = ps.reso.instaeclipse.utils.core.RemotePrefsMirror.isConnected();
            long early = FRAMEWORK_GRACE_MS - (android.os.SystemClock.elapsedRealtime()
                    - android.os.Process.getStartElapsedRealtime());
            Boolean scope = active == null || !fw ? null : ps.reso.instaeclipse.utils.core.RemotePrefsMirror.inScope(active);
            boolean meta = active != null && ps.reso.instaeclipse.utils.patcher.InstalledInstagram.read(app, active).maker
                    == ps.reso.instaeclipse.utils.patcher.InstalledInstagram.Maker.META;
            boolean answered = active != null && answeredSinceInstall(app, active);
            // Any other Instagram that isn't Meta's may carry InstaEclipse (patched here or elsewhere).
            boolean copy = !mine.isEmpty();
            for (String pkg : found) {
                if (!copy && !pkg.equals(active) && ps.reso.instaeclipse.utils.patcher.InstalledInstagram.read(app, pkg).maker
                        != ps.reso.instaeclipse.utils.patcher.InstalledInstagram.Maker.META) copy = true;
            }
            boolean otherCopy = copy;
            view.post(() -> {
                if (!isAdded() || getView() != view) return;
                installed = found;
                outdated = old;
                patchedCopies = mine;
                staleShared = sharedPaused;
                showStale();
                if (active == null || !active.equals(instagram)) {
                    confirmed = false;
                    health = null;
                    openedNoAnswer = false;
                }
                instagram = active;
                version = v;
                framework = fw;
                inScope = scope;
                // Right after this app started the framework may still be connecting: wait for it.
                metaInstagram = meta && (fw || early <= 0);
                if (!fw && early > 0) view.postDelayed(() -> {
                    if (isResumed() && getView() == view) readPhone();
                }, early);
                answeredBefore = answered;
                hasCopy = otherCopy;
                checked = true;
                if (otherSettings) showSettings();
                if (hosts != null) {
                    links.support(!hosts.containsValue(false) ? R.string.home_links_on
                            : hosts.containsValue(true) ? R.string.home_links_some : R.string.home_links_off);
                }
                showStatus();
                if (isResumed()) askInstagram();
                ps.reso.instaeclipse.utils.core.IgSupportList.refresh(app, () -> view.post(() -> {
                    if (!isAdded() || getView() != view) return;
                    releasedOverride();
                    showStatus();
                }));
            });
        }, "ie-home-status").start();
    }

    /** The notice about outdated copies, the "patch again" rows and the patch row. */
    private void showStale() {
        stale.setVisibility(outdated.isEmpty() ? View.GONE : View.VISIBLE);
        if (outdated.size() == 1) {
            staleTitle.setText(getString(R.string.home_repatch_one, ps.reso.instaeclipse.utils.core.KnownInstagrams.label(getContext(), outdated.get(0))));
        } else if (!outdated.isEmpty()) {
            staleTitle.setText(getString(R.string.home_repatch_many, outdated.size()));
        }
        staleBody.setText(staleShared ? R.string.home_repatch_body_shared : R.string.home_repatch_body);
        repatch.setVisibility(patchedCopies.isEmpty() || !outdated.isEmpty() ? View.GONE : View.VISIBLE);
        repatchNow.setVisibility(outdated.isEmpty() ? View.GONE : View.VISIBLE);
        patch.setVisibility(patchedCopies.isEmpty() && !ps.reso.instaeclipse.utils.core.RemotePrefsMirror.isConnected()
                ? View.VISIBLE : View.GONE);
    }

    /**
     * One copy: straight to patching it again. Several: the list of Instagram copies, where each
     * one can be patched again, and a note of which ones need it.
     */
    private void patchAgain(List<String> copies) {
        Context ctx = requireContext();
        if (copies.size() == 1) {
            startActivity(new Intent(ctx, PatcherActivity.class)
                    .putExtra(PatcherActivity.EXTRA_USE_INSTALLED, true)
                    .putExtra(PatcherActivity.EXTRA_PACKAGE, copies.get(0)));
            return;
        }
        if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).openFeatureSection("app", getString(R.string.clone_section));
        if (!outdated.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (String pkg : outdated) names.add(ps.reso.instaeclipse.utils.core.KnownInstagrams.label(getContext(), pkg));
            ps.reso.instaeclipse.utils.toast.IeToast.makeText(ctx,
                    getString(R.string.home_repatch_pick, String.join(", ", names)), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    @Nullable
    private static String versionOf(PackageManager pm, String pkg) {
        try {
            String v = pm.getPackageInfo(pkg, 0).versionName;
            return v == null ? "?" : v;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
    }

    /** The Instagram picked on Home, else the official one, else any supported copy; null without one. */
    @Nullable
    static String chosenInstagram(Context ctx) {
        String active = CommonUtils.activeInstagramPackage(ctx);
        return versionOf(ctx.getPackageManager(), active) == null ? null : active;
    }

    private void showStatus() {
        which.setVisibility(instagram != null && installed.size() > 1 ? View.VISIBLE : View.GONE);
        if (instagram != null) which.support(getString(R.string.home_which_now, ps.reso.instaeclipse.utils.core.KnownInstagrams.label(getContext(), instagram), installed.size()));
        boolean has = instagram != null;
        HomeStatus.Facts facts = new HomeStatus.Facts();
        facts.checked = checked;
        facts.hasInstagram = has;
        facts.frameworkTooOld = frameworkTooOld;
        facts.confirmed = confirmed;
        facts.health = confirmed ? health : null;
        facts.framework = framework;
        facts.inScope = inScope;
        facts.metaInstagram = metaInstagram;
        facts.patchedCopy = hasCopy;
        facts.answeredBefore = answeredBefore;
        facts.openedNoAnswer = openedNoAnswer;
        status = HomeStatus.of(facts);
        int failed = status == HomeStatus.SOME_FAILED ? health.failed.size() : 0;
        restart.setVisibility(has && status != HomeStatus.NOT_SET_UP && status != HomeStatus.FRAMEWORK_TOO_OLD
                ? View.VISIBLE : View.GONE);
        open.setVisibility(has ? View.VISIBLE : View.GONE);
        open.setText(status == HomeStatus.NOT_SET_UP ? R.string.home_set_up
                : status == HomeStatus.FRAMEWORK_TOO_OLD ? R.string.home_get_vector : R.string.ui_open);
        open.setContentDescription(status == HomeStatus.NOT_SET_UP || status == HomeStatus.FRAMEWORK_TOO_OLD
                ? null : getString(R.string.home_open_instagram));
        String shown = has ? IgCompat.isVerified(IgCompat.classify(version)) ? version
                : getString(R.string.home_untested, version) : null;
        switch (status) {
            case CHECKING:
                statusTitle.setText(R.string.home_checking);
                statusText.setText("");
                break;
            case NO_INSTAGRAM:
                statusTitle.setText(R.string.home_no_instagram);
                statusText.setText(R.string.home_no_instagram_sub);
                break;
            case FRAMEWORK_TOO_OLD:
                statusTitle.setText(R.string.home_framework_unsupported_title);
                statusText.setText(R.string.home_needs_framework);
                break;
            case PAUSED_AFTER_CRASHES:
                statusTitle.setText(R.string.home_paused);
                statusText.setText(getString(R.string.home_paused_sub) + "\n" + getString(R.string.home_instagram_version, shown));
                break;
            case SOME_FAILED:
                statusTitle.setText(getString(R.string.home_some_working, health.total - failed, health.total));
                statusText.setText(getString(R.string.home_instagram_version, shown));
                break;
            case NOT_SET_UP:
                statusTitle.setText(R.string.home_not_set_up);
                statusText.setText(R.string.home_not_set_up_sub);
                break;
            case NOT_ACTIVE:
                statusTitle.setText(R.string.home_not_active);
                statusText.setText(getString(R.string.home_not_active_sub) + "\n" + getString(R.string.home_instagram_version, shown));
                break;
            default:
                statusTitle.setText(status == HomeStatus.WORKING ? R.string.home_working : R.string.home_not_seen);
                statusText.setText(getString(R.string.home_instagram_version, shown) + "\n" + featuresOn());
        }
        showNotices();
        broken.setVisibility(failed > 0 ? View.VISIBLE : View.GONE);
        if (failed > 0) {
            String first = health.failed.get(0);
            brokenTitle.setText(failed == 1 ? first : getResources().getQuantityString(
                    R.plurals.home_broken_more, failed - 1, first, failed - 1));
        }
    }

    /** This Instagram reported to the app (at its start, or to Home) since it was installed or updated. */
    @androidx.annotation.WorkerThread
    private static boolean answeredSinceInstall(Context app, String pkg) {
        long installed;
        try {
            installed = app.getPackageManager().getPackageInfo(pkg, 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
        long at = Math.max(ps.reso.instaeclipse.utils.core.DiagnosticsMemory.sentAt(app, pkg),
                CompanionPrefs.get(app).getLong(PREF_ANSWERED + pkg, 0));
        return at > installed;
    }

    /**
     * A running Instagram with InstaEclipse loaded answers; silence only means it isn't running.
     * The answer proves the module works. After that it is asked which features failed.
     */
    private void askInstagram() {
        if (instagram == null || ping != null) return;
        String asked = instagram;
        ping = request("ps.reso.instaeclipse.ACTION_REQUEST_PREFS", "ps.reso.instaeclipse.ACTION_SEND_PREFS", intent -> {
            frameworkTooOld = CommonUtils.FRAMEWORK_LEGACY_UNSUPPORTED.equals(
                    intent.getStringExtra(CommonUtils.EXTRA_FRAMEWORK));
            confirmed = !frameworkTooOld;
            openedNoAnswer = false;
            Context c = getContext();
            if (c != null && confirmed) {
                CompanionPrefs.get(c).edit().putLong(PREF_ANSWERED + asked, System.currentTimeMillis()).apply();
                answeredBefore = true;
            }
            if (c != null) {
                CompanionPrefs.setOta(c, intent.getIntExtra(CommonUtils.EXTRA_OTA, 0),
                        intent.getStringExtra(CommonUtils.EXTRA_TESTED));
                PeopleList.refresh(c);
                boolean support = SupportMemory.remember(c, asked, intent.getExtras());
                if (InstagramCopies.received(c, asked, intent.getExtras()) > 0 || support) showSettings();
            }
            showStatus();
            if (frameworkTooOld) warnAboutFramework();
            else if (isResumed()) askHealth();
        });
        View v = getView();
        if (v != null && ping != null) {
            v.removeCallbacks(silence);
            v.postDelayed(silence, ANSWER_WAIT_MS);
        }
    }

    private void askHealth() {
        if (diagnostics != null) return;
        diagnostics = request(CommonUtils.ACTION_REQUEST_DIAGNOSTICS, CommonUtils.ACTION_DIAGNOSTICS_REPLY, intent -> {
            health = DiagnosticReport.parse(intent.getStringExtra(CommonUtils.EXTRA_DIAGNOSTICS_REPORT));
            showStatus();
        });
    }

    private interface Reply { void on(Intent intent); }

    @Nullable
    private ModuleReplies.Pending request(String action, String replyAction, Reply reply) {
        String nonce = IpcSecurity.newNonce();
        try {
            return IpcSecurity.requestReply(requireContext(),
                    new Intent(action).setPackage(instagram).putExtra(IpcSecurity.EXTRA_NONCE, nonce),
                    replyAction, new BroadcastReceiver() {
                        @Override public void onReceive(Context context, Intent intent) {
                            if (replyAction.equals(intent.getAction()) && IpcSecurity.nonceMatches(nonce, intent)
                                    && isAdded() && getView() != null) reply.on(intent);
                        }
                    });
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void warnAboutFramework() {
        if (frameworkWarningShown) return;
        frameworkWarningShown = true;
        GlassDialogs.builder(requireContext()).setTitle(R.string.home_framework_unsupported_title)
                .setMessage(R.string.home_framework_unsupported_message)
                .setPositiveButton(R.string.home_get_vector, (d, w) ->
                        Ui.openUrl(requireContext(), ps.reso.instaeclipse.ui.screens.SetupActivity.VECTOR_URL))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    /** Tapping the status: pick another Instagram when there are several, else how well this one is tested. */
    private void explainStatus() {
        if (status == HomeStatus.NOT_SET_UP && installed.size() <= 1) {
            startActivity(new Intent(requireContext(), ps.reso.instaeclipse.ui.screens.SetupActivity.class));
            return;
        }
        if (instagram == null) {
            startActivity(new Intent(requireContext(), GetInstagramActivity.class));
            return;
        }
        if (installed.size() > 1) {
            PackageManager pm = requireContext().getPackageManager();
            String[] names = new String[installed.size()];
            for (int i = 0; i < names.length; i++) {
                names[i] = ps.reso.instaeclipse.utils.core.KnownInstagrams.label(getContext(), installed.get(i)) + " " + versionOf(pm, installed.get(i));
            }
            GlassDialogs.builder(requireContext()).setTitle(R.string.glass_v7_detected_title)
                    .setSingleChoiceItems(names, installed.indexOf(instagram), (d, which) -> {
                        prefs.edit().putString(PREF_CHOSEN_PACKAGE, installed.get(which)).commit();
                        d.dismiss();
                        if (ping != null) ping.cancel();
                        if (diagnostics != null) diagnostics.cancel();
                        ping = diagnostics = null;
                        readPhone();
                    })
                    .setNegativeButton(android.R.string.cancel, null).show();
            return;
        }
        showCompat();
    }

    /** How the installed Instagram stands against the checked builds, and which one to get. */
    private void showCompat() {
        if (instagram == null || version == null) {
            startActivity(new Intent(requireContext(), GetInstagramActivity.class));
            return;
        }
        IgCompat.Status st = IgCompat.classify(version);
        int message;
        switch (st) {
            case TESTED: message = R.string.home_compat_msg_tested; break;
            case CHECKED_OFFLINE: message = R.string.home_compat_msg_checked_offline; break;
            case UNTESTED_BUILD: message = R.string.home_compat_msg_untested_build; break;
            case NEWER: message = R.string.home_compat_msg_newer; break;
            case NEWER_ALPHA: message = R.string.home_compat_msg_newer_alpha; break;
            case OLDER: message = R.string.home_compat_msg_older; break;
            default: message = R.string.home_compat_msg_unknown;
        }
        String tested = IgCompat.recommendedFor(version);
        String newerOne = IgCompat.newerSupported(version);
        String text = getString(message, version, tested, BuildConfig.VERSION_NAME);
        if (newerOne != null) text += "\n\n" + getString(R.string.home_compat_newer_supported, newerOne);
        com.google.android.material.dialog.MaterialAlertDialogBuilder b = GlassDialogs.builder(requireContext())
                .setTitle(getString(R.string.home_compat_dialog_title, version))
                .setMessage(text)
                .setPositiveButton(android.R.string.ok, null);
        if (newerOne != null && IgCompat.isVerified(st)) {
            // The installed build is checked too, but a newer one is: offer that one.
            b.setNeutralButton(getString(R.string.home_compat_get_tested, newerOne),
                    (d, w) -> Ui.openUrl(requireContext(), ExportBrand.apkMirrorUrl(newerOne)));
        } else if (!IgCompat.isVerified(st)) {
            b.setNeutralButton(getString(R.string.home_compat_get_tested, tested),
                    (d, w) -> Ui.openUrl(requireContext(), ExportBrand.apkMirrorUrl(tested)));
        }
        b.show();
    }

    /** The status block's button: set up, get Vector, or open Instagram. */
    private void statusAction() {
        if (status == HomeStatus.NOT_SET_UP) {
            startActivity(new Intent(requireContext(), ps.reso.instaeclipse.ui.screens.SetupActivity.class));
        } else if (status == HomeStatus.FRAMEWORK_TOO_OLD) {
            Ui.openUrl(requireContext(), ps.reso.instaeclipse.ui.screens.SetupActivity.VECTOR_URL);
        } else {
            openInstagram();
        }
    }

    private void openInstagram() {
        openedAt = android.os.SystemClock.elapsedRealtime();
        openedPkg = instagram;
        openedNoAnswer = false;
        Intent launch = instagram == null ? null
                : requireContext().getPackageManager().getLaunchIntentForPackage(instagram);
        if (launch != null) Ui.start(requireContext(), launch);
        else Ui.toast(requireContext(), R.string.not_installed_instagram);
    }

    private void askRestart() {
        String pkg = instagram;
        if (pkg == null) return;
        GlassDialogs.builder(requireContext()).setTitle(R.string.home_restart_instagram)
                .setMessage(R.string.home_restart_confirm)
                .setPositiveButton(R.string.home_action_restart, (d, w) -> {
                    restart.setEnabled(false);
                    // Not confirmed in the new process until it answers again.
                    confirmed = false;
                    health = null;
                    openedAt = android.os.SystemClock.elapsedRealtime();
                    openedPkg = pkg;
                    openedNoAnswer = false;
                    showStatus();
                    InstagramTools.restart(requireContext(), pkg, () -> {
                        if (isAdded() && getView() != null) restart.setEnabled(true);
                    });
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void sendLog() {
        if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).sendLog();
    }

    private String featuresOn() {
        int on = countEnabledFeatures();
        return getResources().getQuantityString(R.plurals.home_features_on, on, on);
    }

    /** Switches that are on in the settings, not hooks installed inside Instagram. */
    private int countEnabledFeatures() {
        int count = 0;
        Set<String> unsupported = unsupported();
        for (String key : FEATURE_KEYS) {
            // A few default to on, e.g. lockUseFingerprint.
            if (prefs.getBoolean(key, FeatureFlags.defaultOn(key)) && !unsupported.contains(key)) count++;
        }
        for (String key : ExtrasFeatures.flags()) {
            if (prefs.getBoolean(key, false) && !unsupported.contains(key)) count++;
        }
        for (FeatureCatalog.Entry e : FeatureCatalog.ALL) {
            if (e.type == FeatureCatalog.Type.BOOL && e.parent == null && prefs.getBoolean(e.key, e.def == 1)
                    && !unsupported.contains(e.key)) count++;
        }
        return count;
    }

    // ------------------------------------------------------------------ quick switches

    private List<String> pinned() {
        List<String> out = new ArrayList<>();
        for (String part : prefs.getString(PREF_PINNED, DEFAULT_PINNED).split(",")) {
            String key = part.trim();
            if (find(key) != null && !out.contains(key) && out.size() < MAX_PINNED) out.add(key);
        }
        return out;
    }

    @Nullable
    private static Quick find(String key) {
        for (Quick q : QUICK) if (q.key.equals(key)) return q;
        return null;
    }

    private void showQuick() {
        quick.removeAllViews();
        Set<String> unsupported = unsupported();
        // A Focus Lock whose time is up no longer locks, as in the Features tab.
        boolean locked = SettingsRestore.isLocked(prefs.getBoolean("isExtremeMode", false),
                prefs.getString("focusLockUntil", ""), System.currentTimeMillis());
        for (String key : pinned()) {
            Quick q = find(key);
            Row row = new Row(requireContext()).icon(q.icon).title(q.label)
                    .toggle(prefs.getBoolean(key, FeatureFlags.defaultOn(key)), on -> {
                        CompanionPrefs.setFeature(requireContext(), key, on);
                        showStatus();
                    });
            if (locked && EXTREME_LOCKED.contains(key)) {
                row.support(R.string.home_shortcuts_locked_extreme).setEnabled(false);
            }
            if (unsupported.contains(key)) row.unsupported(R.string.feature_unsupported);
            quick.addView(row);
        }
        if (quick.getChildCount() == 0) quick.addView(new Row(requireContext()).title(R.string.home_quick_none));
    }

    /** Settings this Instagram has nothing for: greyed, and neither counted as on nor as broken. */
    private Set<String> unsupported() {
        return SupportMemory.unsupported(requireContext(), chosenInstagram(requireContext()));
    }

    private void chooseQuick() {
        List<String> before = pinned();
        String[] names = new String[QUICK.size()];
        boolean[] on = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = getString(QUICK.get(i).label);
            on[i] = before.contains(QUICK.get(i).key);
        }
        GlassDialogs.builder(requireContext()).setTitle(R.string.home_quick_edit)
                .setMultiChoiceItems(names, on, (d, which, isChecked) -> {
                    on[which] = isChecked;
                    int count = 0;
                    for (boolean b : on) if (b) count++;
                    if (count <= MAX_PINNED) return;
                    on[which] = false;
                    ((androidx.appcompat.app.AlertDialog) d).getListView().setItemChecked(which, false);
                    ps.reso.instaeclipse.utils.toast.IeToast.makeText(requireContext(),
                            getString(R.string.home_shortcuts_limit, MAX_PINNED), android.widget.Toast.LENGTH_SHORT).show();
                })
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    // Ones that stay keep their order, new ones go to the end.
                    List<String> now = new ArrayList<>();
                    for (String key : before) if (on[QUICK.indexOf(find(key))]) now.add(key);
                    for (int i = 0; i < on.length; i++) {
                        if (on[i] && !now.contains(QUICK.get(i).key)) now.add(QUICK.get(i).key);
                    }
                    prefs.edit().putString(PREF_PINNED, String.join(",", now)).commit();
                    CompanionPrefs.makeReadable(requireContext());
                    showQuick();
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }
}
