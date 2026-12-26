package ps.reso.instaeclipse.utils.feature;

import ps.reso.instaeclipse.R;

/**
 * The Downloader page, the same in the InstaEclipse app and in the menu inside Instagram: its
 * sections in order, and each row's short name and second line under them. Keys are settings
 * (FeatureFlags fields or catalog keys) or one of the action ids below. A menu skips the rows it
 * has nothing for, and puts settings this table doesn't know under "More", so none can get lost.
 */
public final class DownloaderLayout {

    /** Action rows: open the Media Center, pick the download quality, see or choose kept stories. */
    public static final String OPEN_MEDIA_CENTER = "@mediaCenter", QUALITY = "@quality",
            CACHED_STORIES = "@cachedStories", PINNED_STORIES = "@pinnedStories";

    /** The four switches the "all on/off" switch of the first download section flips. */
    public static final String[] MASTER_KEYS = {
            "enablePostDownload", "enableStoryDownload", "enableReelDownload", "enableProfileDownload"};

    public static final class Row {
        public final String key;
        public final int title, summary, icon;

        Row(String key, int title, int summary, int icon) {
            this.key = key;
            this.title = title;
            this.summary = summary;
            this.icon = icon;
        }
    }

    public static final class Section {
        public final int title;
        public final Row[] rows;

        Section(int title, Row... rows) {
            this.title = title;
            this.rows = rows;
        }
    }

    public static final Section[] SECTIONS = {
            new Section(R.string.mc_section,
                    new Row(OPEN_MEDIA_CENTER, R.string.mc_open, R.string.mc_open_sub, R.drawable.ic_ui_gallery),
                    new Row("mediaCenter", R.string.mc_keep, R.string.mc_keep_sub, R.drawable.ic_ui_save),
                    new Row("mediaCenterByAccount", R.string.mc_by_account, R.string.mc_by_account_sub, R.drawable.ic_ui_person)),
            new Section(R.string.dl_where,
                    new Row("enablePostDownload", R.string.dl_posts, 0, R.drawable.ic_ui_gallery),
                    new Row("enableStoryDownload", R.string.dl_stories, 0, R.drawable.ic_ui_story_ring),
                    new Row("enableReelDownload", R.string.dl_reels, 0, R.drawable.ic_ui_movie),
                    new Row("enableProfileDownload", R.string.dl_profiles, 0, R.drawable.ic_ui_person),
                    new Row("download_buttons", R.string.dl_buttons, R.string.dl_buttons_sub, R.drawable.ic_download),
                    new Row("download_button_posts", R.string.dl_button_posts, R.string.dl_button_posts_sub, R.drawable.ic_download),
                    new Row("download_button_reels", R.string.dl_button_reels, R.string.dl_button_reels_sub, R.drawable.ic_download),
                    new Row("download_button_view_once", R.string.dl_button_view_once, R.string.dl_button_view_once_sub, R.drawable.ic_download),
                    new Row("profile_select", R.string.dl_profile_select, R.string.dl_profile_select_sub, R.drawable.ic_download)),
            new Section(R.string.dl_chats,
                    new Row("enableDmMediaDownload", R.string.dl_media, 0, R.drawable.ic_download),
                    new Row("enableVoiceDownload", R.string.dl_voice, 0, R.drawable.ic_download),
                    new Row("enableStickerDownload", R.string.dl_stickers, 0, R.drawable.ic_ui_sticker_face)),
            new Section(R.string.dl_quality,
                    new Row(QUALITY, R.string.dl_video_quality, R.string.dl_video_quality_sub, R.drawable.ic_download),
                    new Row("downloaderCompatibility", R.string.dl_compat, R.string.dl_compat_sub, R.drawable.ic_tune),
                    new Row("downloaderAllowFallback", R.string.dl_lower, R.string.dl_lower_sub, R.drawable.ic_download),
                    new Row("offerAudioDownload", R.string.dl_audio, R.string.dl_audio_sub, R.drawable.ic_download),
                    new Row("externalDownloader", R.string.ig_external_downloader_title, 0, R.drawable.ic_link),
                    new Row("quick_carousel_download", R.string.dl_quick_carousel, R.string.dl_quick_carousel_sub, R.drawable.ic_download),
                    new Row("normal_hdr_brightness", R.string.dl_hdr, R.string.dl_hdr_sub, R.drawable.ic_eye)),
            new Section(R.string.dl_files,
                    new Row("downloaderUsernameFolder", R.string.dl_folder_each, 0, R.drawable.ic_folder),
                    new Row("split_media_by_type", R.string.dl_split_type, R.string.dl_split_type_sub, R.drawable.ic_folder),
                    new Row("downloaderAddTimestamp", R.string.dl_date, 0, R.drawable.ic_timer),
                    new Row("keep_post_date", R.string.dl_post_date, R.string.dl_post_date_sub, R.drawable.ic_timer),
                    new Row("download_collections", R.string.dl_collections, R.string.dl_collections_sub, R.drawable.ic_folder)),
            new Section(R.string.dl_keep,
                    new Row("cacheStories", R.string.dl_stories_kept, R.string.dl_stories_kept_sub, R.drawable.ic_download),
                    new Row(CACHED_STORIES, R.string.ig_story_cache_view, 0, R.drawable.ic_eye),
                    new Row(PINNED_STORIES, R.string.ig_story_pinned_title, 0, R.drawable.ic_download)),
    };

    private DownloaderLayout() { }

    /** The row for {@code key}, or null when the table doesn't place it. */
    public static Row row(String key) {
        for (Section s : SECTIONS) for (Row r : s.rows) if (r.key.equals(key)) return r;
        return null;
    }
}
