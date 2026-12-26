# F-Droid Submission Guide

Piano Trainer is GPL-3.0-only, 100% FOSS dependencies (no Play Services, no trackers, no ads, no `INTERNET` or `RECORD_AUDIO` permissions), bundles `Bravura.otf` alongside `OFL.txt`, strips AGP's `dependenciesInfo` block in release APKs, and ships Fastlane metadata under `fastlane/metadata/android/en-US/`.

## Draft `fdroiddata` Recipe

Save as `metadata/dev.daz.pianotrainer.yml` in a fork of `https://gitlab.com/fdroid/fdroiddata`:

```yaml
Categories:
  - Multimedia
  - Education
License: GPL-3.0-only
AuthorName: daz-9
SourceCode: https://github.com/daz-9/piano-trainer
IssueTracker: https://github.com/daz-9/piano-trainer/issues
Changelog: https://github.com/daz-9/piano-trainer/releases

AutoName: Piano Trainer

RepoType: git
Repo: https://github.com/daz-9/piano-trainer.git

Builds:
  - versionName: 0.4.0
    versionCode: 4
    commit: v0.4.0
    subdir: app
    gradle:
      - yes

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: 0.4.0
CurrentVersionCode: 4
```

## Notes Before Opening the Merge Request
- **Release tag:** Push a new tag (e.g. `v0.4.1` with `versionCode = 5`) that includes `dependenciesInfo { includeInApk = false; includeInBundle = false }` and `fastlane/metadata/android/en-US/`, and update `versionName`, `versionCode`, `commit`, `CurrentVersion`, and `CurrentVersionCode` in the recipe to match.
- **SDK / AGP / Gradle compatibility:** Verify the F-Droid buildserver supports the repo's `compileSdk = 37`, AGP `9.1.0`, Kotlin `2.3.21`, and Gradle `9.3.1` (note: F-Droid's `fdroid build` runs with its own Gradle version pinned by `srclibs` or system Gradle if no `gradle-wrapper.properties` is committed).
- **Signing:** F-Droid builds from source and signs APKs with F-Droid's release key automatically.
- **Local check (optional):** `fdroid lint dev.daz.pianotrainer` and `fdroid build -v -l dev.daz.pianotrainer`.
