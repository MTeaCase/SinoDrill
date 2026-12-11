# SinoDrill Android Client Handoff (`android/`)

This guide provides exact implementation instructions for the `android/` workspace (**Kotlin 2.x + Jetpack Compose + Material 3 + Hilt + Room + `FSRS-Kotlin` + `TextToSpeech` + WorkManager**) consuming the shared contracts in `../public/`.

---

## 1. Tech Stack & Module Baseline

- **Language & SDK**: Kotlin 2.x, `compileSdk = 35`, `minSdk = 26` (Android 8.0+ for clean `java.time.Instant` and adaptive fonts), `targetSdk = 35`
- **UI**: Jetpack Compose BOM, Material 3, Navigation Compose (type-safe Kotlinx Serialization routes), `activity-compose` (`enableEdgeToEdge`)
- **DI & Async**: Hilt (`ksp`), Kotlin Coroutines & `Flow`
- **Persistence**: Room (`ksp`), Jetpack DataStore (Preferences) for lightweight settings cache
- **Serialization & Networking**: `kotlinx.serialization.json`, OkHttp (streaming downloads + ETag caching), WorkManager (`hilt-work`)
- **Spaced Repetition**: `FSRS-Kotlin` (configured identically from `assets/shared/schema/fsrs_config.json`)

---

## 2. Gradle Asset Sync Task (`../public/` → Generated Assets)

Never duplicate `../public/` files into version-controlled `android/app/src/main/assets/`. Instead, generate them into `build/generated/sharedAssets/` via a Gradle `Sync` task in `android/app/build.gradle.kts`:

```kotlin
val sharedPublicDir = rootProject.projectDir.resolve("../public").canonicalFile
val generatedSharedAssetsDir = layout.buildDirectory.dir("generated/sharedAssets")

val syncSharedAssets by tasks.registering(Sync::class) {
    into(generatedSharedAssetsDir)
    from(sharedPublicDir.resolve("design/tokens.json")) { into("design") }
    from(sharedPublicDir.resolve("schema/fsrs_config.json")) { into("schema") }
    from(sharedPublicDir.resolve("packs/registry.json")) { into("packs") }
    from(sharedPublicDir.resolve("packs/core-exam-v1")) { into("packs/core-exam-v1") }
}

android {
    sourceSets["main"].assets.srcDir(generatedSharedAssetsDir)
}

tasks.named("preBuild") {
    dependsOn(syncSharedAssets)
}
```

At runtime, read bundled assets via `context.assets.open("packs/core-exam-v1/manifest.json")`, `"design/tokens.json"`, and `"schema/fsrs_config.json"`.

---

## 3. Room Database Entity Mapping

Create `SinoDrillDatabase` with **content entities** (owned by `packId`) and **user state entities** (owned by the learner).

### 3.1 Content Entities
| Table | Primary Key | Key Columns & Indexes |
| :--- | :--- | :--- |
| `wordbooks` | `wordbookId` | `packId`, `title`, `stage`, `kind`, `textbookVolume`, `orderIndex`, `entryIdsJson`, `drillIdsJson` |
| `entries` | `entryId` | `packId`, `char`, `category`, `radical`, `idsDecomposition`, `stageTagsJson`, `wordbookIdsJson`, `etymologyBranchesJson` (`@Index("char")`) |
| `senses` | `senseId` | `entryId`, `branchId`, `packId`, `tradForm`, `pinyin`, `pos`, `gloss`, `textbookGlossAlign`, `mnemonicTip`, `conflictGroup`, `verified`, `stageTagsJson`, `grammarTagsJson`, `extraDistractorsJson` (`@Index("entryId")`, `@Index("conflictGroup")`) |
| `sentences` | `sentenceId` | `entryId`, `senseId`, `packId`, `text`, `targetStart`, `targetEnd`, `translation`, `sourceWork`, `sourceAuthor`, `sourceDynasty`, `textbookVolume`, `isTextbook`, `contextPinyinJson`, `ttsText`, `audioKey`, `verified`, `stageTagsJson`, `grammarTagsJson` (`@Index("senseId")`, `@Index("entryId")`) |
| `grammar_drills` | `drillId` | `packId`, `drillType`, `subType`, `promptSentence`, `highlightStart`, `highlightEnd`, `sourceWork`, `question`, `choicesJson`, `explanation`, `ttsText`, `audioKey`, `entryId`, `contextPinyinJson`, `stageTagsJson` (`@Index("drillType")`) |
| `passages` | `passageId` | `packId`, `textbookVolume`, `stage`, `title`, `author`, `dynasty`, `unitTitle`, `backgroundNote`, `paragraphsJson` (`@Index("textbookVolume")`) |
| `seal_glyphs` | `glyphKey` | `packId`, `char`, `tradForm`, `pathD`, `unicodeSeal` |
| `installed_packs` | `packId` | `packType`, `title`, `version`, `installedAtIso` |
| `installed_shards` | `(packId, file)` | `kind`, `sha256`, `sizeBytes` |

### 3.2 User State Entities (No Foreign Keys to Content Tables!)
| Table | Primary Key | Key Columns & Indexes |
| :--- | :--- | :--- |
| `sense_states` | `senseId` | `state`, `dueEpochMs`, `dueIso`, `stability`, `difficulty`, `elapsedDays`, `scheduledDays`, `learningSteps`, `reps`, `lapses`, `lastReviewIso`, `recentSentenceIdsJson` (`@Index(value = ["state", "dueEpochMs"])`) |
| `drill_states` | `drillId` | `state`, `dueEpochMs`, `dueIso`, `stability`, `difficulty`, `elapsedDays`, `scheduledDays`, `learningSteps`, `reps`, `lapses`, `lastReviewIso` (`@Index(value = ["state", "dueEpochMs"])`) |
| `review_logs` | `logId` | `targetType`, `targetId`, `exerciseMode`, `sentenceId`, `rating`, `stateBefore`, `dueBeforeIso`, `stabilityBefore`, `difficultyBefore`, `elapsedDays`, `scheduledDays`, `responseMs`, `usedHint`, `isCorrect`, `reviewedAtIso` (`@Index("reviewedAtIso")`) |
| `bookmarks` | `(targetType, targetId)` | `note`, `createdAtIso` |

> **Critical Invariant**: Do NOT attach Room `@ForeignKey` constraints from `sense_states` / `drill_states` to `senses` / `grammar_drills`. This guarantees pack uninstalls and cross-platform `sinodrill-backup-v1.json` imports preserve progress for not-yet-downloaded textbook packs.

---

## 4. 2×2 Theme System (`CompositionLocalProvider` + `enableEdgeToEdge`)

### 4.1 Token Parity with `public/design/tokens.json`
Define immutable `@Immutable data class SinoDrillColors`, `SinoDrillRadii`, and `SinoDrillThemeMeta` matching every hex color, radius, and font role in `tokens.json` for:
- `ThemeStyle.PAPER` × `ResolvedMode.LIGHT` (`paper-light`)
- `ThemeStyle.PAPER` × `ResolvedMode.DARK` (`paper-dark`)
- `ThemeStyle.MINIMAL` × `ResolvedMode.LIGHT` (`minimal-light`)
- `ThemeStyle.MINIMAL` × `ResolvedMode.DARK` (`minimal-dark`)

Provide them alongside Material 3 `colorScheme` and `typography`:

```kotlin
val LocalSinoDrillColors = staticCompositionLocalOf<SinoDrillColors> { error("No SinoDrillColors") }
val LocalSinoDrillRadii = staticCompositionLocalOf<SinoDrillRadii> { error("No SinoDrillRadii") }
val LocalSinoDrillStyle = staticCompositionLocalOf { ThemeStyle.PAPER }

@Composable
fun SinoDrillTheme(
    themeStyle: ThemeStyle,
    colorMode: ColorMode,
    content: @Composable () -> Unit
) {
    val isDark = when (colorMode) {
        ColorMode.LIGHT -> false
        ColorMode.DARK -> true
        ColorMode.SYSTEM -> isSystemInDarkTheme()
    }
    val palette = resolvePalette(themeStyle, isDark) // exact hex values from tokens.json
    val m3Scheme = palette.toMaterial3ColorScheme(isDark)
    val typography = buildSinoDrillTypography(themeStyle) // Serif for PAPER, SansSerif for MINIMAL

    // Adapt status & navigation bar icon contrast cleanly across all 4 themes
    val activity = LocalContext.current as? ComponentActivity
    DisposableEffect(activity, isDark) {
        activity?.enableEdgeToEdge(
            statusBarStyle = if (isDark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT
                )
            },
            navigationBarStyle = if (isDark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT
                )
            }
        )
        onDispose {}
    }

    CompositionLocalProvider(
        LocalSinoDrillColors provides palette,
        LocalSinoDrillRadii provides resolveRadii(themeStyle),
        LocalSinoDrillStyle provides themeStyle,
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = typography,
            content = content,
        )
    }
}
```

> **Status Bar Check**: In `tokens.json`, `lightStatusBarIcons: true` (dark themes) maps to `SystemBarStyle.dark(...)` (`androidIsAppearanceLightStatusBars: false`), and `lightStatusBarIcons: false` (light themes) maps to `SystemBarStyle.light(...)` (`androidIsAppearanceLightStatusBars: true`).

---

## 5. `FSRS-Kotlin` Integration

Load `schema/fsrs_config.json` once via Hilt singleton:
- Configure `FSRS` with the exact 21 `w` doubles, `requestRetention = 0.90`, `maximumInterval = 365`, `enableShortTerm = true`, and `enableFuzz = userSettings.enableFuzz` (default `false`).
- Always compute intervals in UTC (`java.time.Instant.now()`), persisting both `dueEpochMs` (for fast indexed SQL range queries `WHERE dueEpochMs <= :nowMs`) and `dueIso` (`Instant.toString()`) for exact `sinodrill-backup-v1.json` round-trips.
- Write a shared unit test vector verifying that rating a new card `[Good, Good, Again, Hard, Good]` with `enableFuzz = false` produces matching `stability`, `difficulty`, and `scheduled_days` (within `1e-4`) against Web's `ts-fsrs`.

---

## 6. Native Compose Renderers & TTS

### 6.1 Code-Point Safe Classical Text & Ruby Pinyin
- Convert 0-based code-point indices (`target_span`, `highlight_span`, `annotation.span`, `context_pinyin[].index`) using `Character.offsetByCodePoints(text, 0, cpIndex)` so CJK Extension characters never crash or misalign `AnnotatedString`.
- Render sentences with selective ruby pinyin via a lightweight `FlowRow` of character cells (or inline `Layout` composable) where annotated characters display `11.sp` `FontFamily.SansSerif` pinyin centered `2.dp` above the character.

### 6.2 Small Seal (`glyphs_seal.json`) & `sense_graph` Canvas
- **Small Seal**: Parse `path_d` using `androidx.compose.ui.graphics.vector.PathParser().parsePathString(pathD).toPath()`, apply a `Matrix` scale `min(width, height) / 1000f`, and draw with `LocalSinoDrillColors.current.sealGlyphFill`. Cache parsed `Path` objects in `remember(glyphKey)`.
- **Sense Graph**: Use the same deterministic `node.tier` layout as Web inside a Compose `BoxWithConstraints` + background `Canvas` (for cubic Bezier edges & arrows) with Compose `Surface` nodes positioned via `offset` so nodes inherit full ripple, accessibility semantics, and tap-to-scroll.

### 6.3 3-Tier TTS Engine (`TtsController`)
1. Check local downloaded audio pack directory (`filesDir/audio/<audio_key>.opus`) -> play via `MediaPlayer` if present.
2. Otherwise call Android `TextToSpeech` initialized with `Locale.SIMPLIFIED_CHINESE`, `setSpeechRate(settings.ttsRate)` (default `0.88f`), speaking **`tts_text`** (`QUEUE_FLUSH`).
3. If `TextToSpeech.isLanguageAvailable(Locale.SIMPLIFIED_CHINESE) < TextToSpeech.LANG_AVAILABLE`, emit a `TtsFallbackEvent` to auto-expand `context_pinyin` annotations and show a Snackbar hint.

---

## 7. Pack Downloads (`WorkManager`) & Backup SAF Flow

- **PackDownloadWorker (`CoroutineWorker`)**:
  1. Downloads `manifest.json`, verifies `SHA-256` against `registry.json`'s `manifest_sha256` using `MessageDigest.getInstance("SHA-256")`.
  2. Queries `installed_shards` for `packId`; downloads only missing or hash-changed shards into `cacheDir/pack_staging/<packId>/`.
  3. Streams each shard through `DigestInputStream` to verify `shard.sha256`; aborts and cleans staging on mismatch.
  4. Calls `database.withTransaction { ... }` to upsert shards and update `installed_packs` / `installed_shards`.
- **Cross-Platform Backup (`sinodrill-backup-v1.json`)**:
  - Export via `ActivityResultContracts.CreateDocument("application/json")` (suggested name `sinodrill-backup-v1-YYYYMMDD.json`, `client_platform = "android"`).
  - Import via `ActivityResultContracts.OpenDocument(arrayOf("application/json"))`, showing a dialog for **Smart Merge (推荐)** vs **Replace All**, preserving orphan states for uninstalled packs per `docs/DATA_CONTRACT.md §7`.

---

## 8. Live Production Endpoints, Cloud Sync & In-App Update

See [DEPLOY_EDGEONE_R2.md](DEPLOY_EDGEONE_R2.md) for full deployment details. Wire these as `BuildConfig` fields in `app/build.gradle.kts`:

| Constant (`BuildConfig`) | Production Value | Notes |
| :--- | :--- | :--- |
| `PACK_BASE_URL` | `https://sinodrill-edge.mteacase.dpdns.org/packs` | Remote registry + incremental TongBian 11-volume pack downloads (`WorkManager` + SHA-256). Large/audio packs may use `https://sinodrill-cdn.mteacase.dpdns.org/packs`. |
| `SYNC_API_BASE_URL` | `https://sinodrill-edge.mteacase.dpdns.org` | Cloud sync endpoints: `POST /api/sync/push` and `GET /api/sync/pull` (supports `If-None-Match` -> `304 Not Modified` with Sync Key; merges `sinodrill-backup-v1.json` by `last_review`). |
| `APP_VERSION_URL` | `https://gitee.com/MTeaCase/SinoDrill/raw/main/app-version.json` | Primary Mainland China version manifest (Gitee Raw); fallback: `https://sinodrill-cdn.mteacase.dpdns.org/releases/android/app-version.json`. |

### 8.1 Fixed Package ID, Release Signing & Overwrite Install Contract
- **Fixed `applicationId`**: `com.mteacase.sinodrill` (NEVER change after v1.0.0; required for in-place overwrite install preserving Room DB & FSRS state).
- **Fixed Release Signing**: Read `storeFile`, `storePassword`, `keyAlias`, `keyPassword` from gitignored `android/keystore.properties` (never commit `.jks`/`.keystore`/`keystore.properties`).
- **Update Manifest (`app-version.json`)**:
  - Fields: `latest_version_code`, `latest_version_name`, `min_supported_code`, `apk_url` (Gitee Release direct link), `fallback_urls[]` (EdgeOne CDN R2 mirror), `release_page_url` (browser fallback), `apk_sha256`, `apk_size_bytes`, `changelog`.
- **Safe Overwrite Install Flow**:
  1. Check `latest_version_code > BuildConfig.VERSION_CODE`.
  2. Download APK to `cacheDir/updates/` trying `apk_url` first, then `fallback_urls[]`; verify ZIP magic bytes (`PK\x03\x04`, rejecting Gitee HTML login pages) AND exact `apk_sha256`.
  3. Request `Manifest.permission.REQUEST_INSTALL_PACKAGES` (`Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` on Android 8+) and launch `Intent.ACTION_VIEW` with `FileProvider` URI (`application/vnd.android.package-archive`). If all mirrors fail, open `release_page_url` in system browser.
