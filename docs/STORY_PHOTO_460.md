# Story photo selection on Instagram 460

Static target: com.instagram.android 460.0.0.30.74 (386612072), 33 DEX files.
APK SHA-256: 072aa3be8f87d97287766042f28f00ce290253ac1b0bba9dab1fd19ac62aa65f.

## Verified paths

Offsets below are byte offsets in uncompressed DEX files.

- In classes5.dex, X.0Gyr.A01 references ReelViewerItemBinder.bindView at 0x785cdc.
  Argument 2 is ReelItem and argument 9 is X.0Gzi (zero-based). The holder exposes
  A03 through D7h and its ReelViewGroup A1U through D7l. Recheck A03 by identity
  at click time. Keep delayed retries local to the card.
- In classes2.dex, ReelItem.A0H reads A1D (X.06xs) at 0x812774. The existing
  adapter resolves the required-value getter. Do not pick the first Media field.
- In classes.dex, X.06xs.Bym reads X.09a2.A2x at 0x7b7480. X.09a2.A03 maps
  A2x to image_versions2 at 0x90dbe8–0x90dbf8. A2w is carousel_thumbnail.
- X.08zh.A00 serializes ImageInfo.BLp as candidates (0x9025ee) and DVW as
  spins_underlying_media_candidates (0x902690). Both use X.02fA.A00.
  ImageInfoImpl stores these in A06 and A07. ImmutablePandoImageInfo also
  implements both getters in classes5.dex. ExtendedImageUrl exposes getUrl,
  getWidth and getHeight. Its nested A01 is fallback, not evidence of a clean photo.
- In classes3.dex, X.02B0.A00 serializes additional_candidates as first_frame,
  igtv_first_frame and smart_frame. These are excluded from base selection.

## Evidence limits and device checks

The underlying list is a candidate source. Static analysis does not establish
whether ordinary Stories populate it, whether it is specific to Spins, or which
edits remain in its pixels. Do not infer a clean image from resolution or URL
differences. No URL rewriting or image reconstruction is performed.

Use controlled Stories with a known source photo, a copy with text and stickers,
a music still and a real video. Compare the header download visually against the
source and the normal photo from the overflow picker. Check the underlying and
distinct flags without collecting signed URLs. Swipe rapidly between distinct
cards and reopen the viewer to check holder reuse. A missing base must preserve
the usual download. Verify that a real video still saves as video.

## Observed on Galaxy S25 Ultra (IG 460.0.0.30.74, build 1.0.5-pr.222 & 1.0.5-pr.225)

- On two tested music-still Stories with overlays (`1.0.5-pr.222` and `1.0.5-pr.225`),
  `ImageInfo.BLp` (`candidates`) returned 2 entries (`640x1136` and `480x852`), and
  `ImageInfo.DVW` (`spins_underlying_media_candidates`) returned `null` (`count=-1`).
- On a pure photo Story with text/stickers (`music=false`, `1.0.5-pr.225`),
  `ImageInfo.BLp` (`candidates`) returned 2 entries (`1320x2346` and `480x853`), and
  `ImageInfo.DVW` (`spins_underlying_media_candidates`) returned `null` (`count=-1`).
- Header download selected the larger rendition rather than the smaller display
  preview (`header selected=largest`).
- DEX string scan of IG 460 confirmed `rendered_video_without_stickers_path` is a
  creator-local file path (not a viewer payload field). All 7 remaining model keys
  (`original_image_url`, `original_media_download_url`, `original_media_image_url`,
  `original_media`, `ig_original_images`, `source_media`, `raw_media`) returned
  `alt_keys=none` across all 3 tested Stories on `1.0.5-pr.225`.
- Conclusion: for ordinary Stories, Instagram's uploading client flattens text and
  stickers into the JPEG/MP4 pixels before upload; the viewer payload contains no
  separate pre-overlay image. Direct header download saves the highest-resolution
  still for music-still Stories (or `spins_underlying_media_candidates` whenever
  populated by Spins).

