# Releasing this fork

Releases are built, signed and published by [`release.yml`](.github/workflows/release.yml). The signing key is only in the
repository's secrets and is never committed. The app's update check reads the GitHub releases of `igorcv88/InstaEclipse`.

## Every release
1. `CHANGELOG.md`: a section for the changes. The Instagram version in its heading must be in `IgCompat` and in
   [docs/COMPATIBILITY_MATRIX.md](docs/COMPATIBILITY_MATRIX.md).
2. The pull request passes [`main.yml`](.github/workflows/main.yml). Its signed preview is an artifact of `release.yml`; try it on
   a phone with that Instagram version.
3. After the merge, run `release.yml` on `main` with mode `release`. It picks the next version (`v1.0.N`, `versionCode` 102 + N) and
   uploads the APK with its `.sha256`.
4. Install it over the previous release: settings must still be there, and Instagram must start.

A build signed with another key can't replace an installed one. Without the release key nobody can update.

## Debug builds
They are signed with a debug key and can't replace a release. To switch between the two, uninstall first.

## What the build downloads, and how it is pinned
- **Gradle**: `distributionSha256Sum` in both `gradle-wrapper.properties`. For a new version, take the hash from
  <https://gradle.org/release-checksums/>.
- **JitPack libraries**: `gradle/verification-metadata.xml`. After changing a version, run
  `./gradlew --write-verification-metadata sha256 help assembleDebug` and check that only the JitPack entries changed.
- **Actions in `.github`**: by major version tag, not by commit.

## Upstream's code updates
[docs/OTA.md](docs/OTA.md) describes upstream's signed module updates. They are off here (`OTA_URL` and `OTA_KEY` are empty),
because they would replace this fork's code.
