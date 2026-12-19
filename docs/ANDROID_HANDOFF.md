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

---

## 9. v1.2 Feature, Room Migration & Glance Widget Additions

### 9.1 Non-Destructive Room Migration (`punctuation_drills` & `dictation_drills`)
Bump `SinoDrillDatabase` version with an explicit `Migration` (NEVER use `fallbackToDestructiveMigration` so existing FSRS states are preserved) adding two content tables with **no foreign keys** from `drill_states`:

| Table | Primary Key | Key Columns & Indexes |
| :--- | :--- | :--- |
| `punctuation_drills` | `drillId` | `packId`, `rawText`, `punctuatedText`, `breakIndicesJson`, `acceptableExtraBreaksJson`, `candidateSlotsJson`, `clueSpansJson`, `translation`, `sourceWork`, `sourceAuthor`, `sourceDynasty`, `textbookVolume`, `isTextbook`, `stageTagsJson`, `difficulty`, `contextPinyinJson`, `ttsText`, `audioKey`, `verified` (`@Index("packId")`, `@Index("difficulty")`) |
| `dictation_drills` | `drillId` | `packId`, `genre`, `scenarioPrompt`, `quoteText`, `errorProneBlanksJson`, `translation`, `sourceWork`, `sourceAuthor`, `sourceDynasty`, `textbookVolume`, `isTextbook`, `stageTagsJson`, `difficulty`, `contextPinyinJson`, `ttsText`, `audioKey`, `verified` (`@Index("packId")`, `@Index("genre")`) |

Extend `PackDownloadWorker` to ingest `kind == "punctuation_drills"` and `kind == "dictation_drills"` shards with the same `DigestInputStream` SHA-256 verification and `database.withTransaction` upsert flow.

### 9.2 Study Mode Switcher (`刷词 / 断句 / 默写`) & Pre-Bundled `extra-exam-v1`
- Extend the Gradle asset sync task to bundle `../public/packs/extra-exam-v1/` into APK `assets/packs/` alongside `core-exam-v1/` (skip gracefully if the directory is not yet generated during early dev). On first launch or v1.2 app upgrade, auto-import `extra-exam-v1` into Room inside a single transaction (updating `installed_packs`/`installed_shards`), while still allowing `PackDownloadWorker` to pull future OTA updates from `PACK_BASE_URL`.
- Add a top segmented mode switcher (`SingleChoiceSegmentedButtonRow`) in the Study screen for **`刷词`**, **`断句`** (`自由插 /` + `新高考 A–H 涂卡`), and **`默写`** (`易错字挖空点选` + `全句键盘盲写 Diff`, filterable by `prose` / `poetry`), immediately usable offline out of the box.

### 9.3 Unified Mistake Notebook, Passage Bookmarks & Exam Countdown
- **Unified Mistake Notebook + Error Diagnosis (Stats)**:
  - Apply the exact active-mistake filter (`docs/QUIZ_ENGINE_SPEC.md §6.3`) across all 5 `exercise_mode` types, show mode/tag weakness breakdown, and offer 1-tap **"一键重练错题"**.
- **Passage Bookmarks**:
  - Add a 1-tap **"收藏生词"** toggle in the Passage Reader annotation bottom sheet writing to Room `bookmarks` (`targetType = "sense" | "entry"`, optional `note` = source passage title), plus a **生词收藏夹** screen/tab with targeted drill launch.
- **Exam Countdown**:
  - Persist optional `examGoal` (`enabled`, `examType`, `label`, `targetDate`) in Preferences DataStore and `sinodrill-backup-v1.json`.
  - Compute countdown strictly in `ZoneId.of("Asia/Shanghai")` (`UTC+08:00`), clamping `< 0` days to `0` with `"已开考/已结束"`, and display a badge on the Dashboard screen.

### 9.4 Jetpack Glance Home Screen Widget (`每日一字 + 今日待复习角标`)
Add `androidx.glance:glance-appwidget` and `androidx.glance:glance-material3` to ship a lightweight, offline-first home screen widget (`SinoDrillDailyWidget : GlanceAppWidget` + `SinoDrillDailyWidgetReceiver : GlanceAppWidgetReceiver`):
- **Content**:
  - **每日一字**: Deterministic daily classical headword selected by `Asia/Shanghai` date hash from installed `entries` (`char`, `pinyin`, primary `gloss`, and short textbook quote).
  - **今日待复习角标**: Live count of due cards (`sense_states` + `drill_states` where `dueEpochMs <= now` and `state != "New"`), rendered as a themed pill badge (styled cleanly for both Light and Dark system palettes matching `tokens.json`).
- **Refresh & Deep Links**:
  - Call `SinoDrillDailyWidget().updateAll(context)` whenever a review session commits or a pack installs, plus schedule a lightweight periodic `WorkManager` refresh (`ExistingPeriodicWorkPolicy.KEEP`, e.g., every 6 hours / post-midnight CST rollover).
  - Tapping the daily character opens `/lexicon/{entryId}`; tapping the due badge or CTA opens `/study`.

### 9.5 JUnit Cross-Platform Parity Assertions
- Extend Android JUnit unit tests (loading `../public/schema/parity_test_vectors.json` directly or via synced test resources) to assert 100% pass rate on all `v1_2_vectors`:
  - `punctuation_grading_cases` (verifying `Character.offsetByCodePoints` for CJK Ext B surrogate pairs),
  - `dictation_grading_cases.blank_tile_cases` and `blind_write_diff_cases` (`normalizeForDictation`, char-level diff, `missed_error_prone_blanks`, rating),
  - `mistake_notebook_cases`,
  - `exam_countdown_cases` (`ZoneId.of("Asia/Shanghai")`).

---

## 10. v1.2.1 UX Audit Sync & Parity Additions

Keep Android 100% behaviorally and visually aligned with Web per [QUIZ_ENGINE_SPEC.md §7](./QUIZ_ENGINE_SPEC.md) and `public/design/tokens.json#surfaceSemantics`:

1. **Dark-Mode Segmented Control Fix (`ThemeSwitcherCard.kt`)**:
   - Change active segment `Surface` background from `colors.surface` to **`colors.surfaceElevated`** with `BorderStroke(1.dp, colors.border)` so `paper-dark` and `minimal-dark` active pills are visibly brighter than the `surfaceVariant` track.
2. **Study Flow, Anti-Spoiler & Mode Guardrails (`StudyScreen.kt`, `StudyExamModeCards.kt`, `StudyViewModel.kt`)**:
   - **One-Tap FSRS Advance**: Pre-select recommended FSRS rating on answer submit and keep a single compact override strip above the primary 「下一题」 button (eliminating double footers in punctuation/dictation and protecting small-screen explanation visibility).
   - **Anti-Spoiler Hints**: Replace `q.sense.mnemonicTip` in pre-answer `context_choice` hint with radical/IDS/source/masked-shuowen cues (move `mnemonicTip` exclusively to post-answer explanation); change `punctuation_drill` hint to progressive 1-by-1 clue reveal (first clue non-penalizing when `>= 2` clues exist); ensure blind `dictation_drill` hint only reveals clause-initial chars + blank slots and never leaks non-initial `error_prone_blanks`.
   - **Mode Guardrails**: Hide 「太简单 · 斩」 in `mistakes`, `punctuation_drill`, and `dictation_drill`; hide or disable the pinyin toggle when `contextPinyin.isEmpty()` (standardize copy to 「显示注音 / 隐藏注音」); keep unselected distractors dimly visible after submit; reset `streakCount` on top mode switch; ensure free-slash punctuation hit targets are `>= 36dp` (or right-half character tap).
   - **Session & Empty-Grammar Safety**: Verify returning from `EntryDetailScreen` preserves `StudyViewModel` queue/cursor/streak without reloading; auto-fallback to an installed grammar wordbook with a notice pill when launching `grammar_drill` on a wordbook with `drillIds.isEmpty()`.
3. **Dashboard, Wordbooks, Stats & Bookmarks Parity**:
   - **Dashboard (`DashboardScreen.kt`)**: Split practice section into **「词书核心刷题」** and **「中高考专项突破」** (showing independent today-due & mastered counts for punctuation and dictation).
   - **Wordbooks (`WordbooksScreen.kt`)**: Format pack subtitles dynamically via `countsPreview` (`250 道断句 · 300 道默写` for `extra-exam-v1`, never `0 词条`); default `stageFilter` to the active wordbook's stage; add search & mastery filter in the wordbook preview sheet.
   - **Stats & Bookmarks (`StatsAndSettingsViewModels.kt`, `StudyRepository.kt`, `StatsScreen.kt`)**: Bucket the 7-day chart in `ZoneId.of("Asia/Shanghai")`; split bookmark counts into `playableVocabBookmarkCount` (used on the 「专项重练」 CTA) vs `referenceOnlyBookmarkCount` (explicitly labeled `仅查阅 / 字卡自测`).
4. **De-Jargonized Copy, Dynamic Shuowen Count & IDS/Annotation Formatting**:
   - Replace `Sync Key`, `Fuzz`, `DAG`, `Hard/Good/Easy/Lapses` across `SettingsScreen.kt`, `StatsScreen.kt`, and `EntryDetailScreen.kt` per `QUIZ_ENGINE_SPEC.md §7.6`.
   - Replace hardcoded `10,075 词` in `PassageReaderScreen.kt` with dynamic count from `registry.json` (`countsPreview.entries`).
   - Add structural IDS formatting (`⿰亻爱` → `左右结构：亻 + 爱`) and 「课下注释参考」 label detection for legacy `（篇名）...` translations.
   - Prioritize exact-syllable pinyin matches in `LexiconViewModels.kt` / `StudyRepository.kt` and handle uninstalled/missing passage or entry IDs gracefully without infinite loading.
5. **JUnit + Robolectric Verification**:
   - Assert 100% pass on `parity_test_vectors.json#v1_2_1_ux_vectors` and refresh Robolectric screenshot checks for dark `ThemeSwitcherCard`, `StudyScreen` compact footer, and `WordbooksScreen` `extra-exam-v1` subtitle.

---

## 11. v1.3.0 5-Tab Restructure, Room Migration, Learn Module, Privacy Consent & `extra-exam-v2`

Bump `versionCode = 10300`, `versionName = "1.3.0"`. Follow [QUIZ_ENGINE_SPEC.md §8](./QUIZ_ENGINE_SPEC.md), [COPYWRITING_STYLE_GUIDE.md](./COPYWRITING_STYLE_GUIDE.md), `public/schema/fsrs_config.json`, `public/schema/badges_config.json`, and `public/legal/privacy_policy.json`.

### 11.1 Non-Destructive Room Migration & Asset Sync
- Bump `SinoDrillDatabase` with an explicit `Migration` (NEVER destructive) adding two content tables with no foreign keys from `drill_states`:
  - `translation_drills` (`drillId`, `packId`, `sourceText`, `referenceTranslation`, `scoringPointsJson`, `sourceWork`, `sourceAuthor`, `sourceDynasty`, `textbookVolume`, `isTextbook`, `stageTagsJson`, `difficulty`, `contextPinyinJson`, `ttsText`, `audioKey`, `verified`)
  - `culture_drills` (`drillId`, `packId`, `subtype`, `category`, `term`, `summary`, `prompt`, `contextSentence`, `highlightSpanJson`, `optionsJson`, `explanation`, `mnemonicTip`, `sourceWork`, `sourceAuthor`, `sourceDynasty`, `textbookVolume`, `isTextbook`, `stageTagsJson`, `difficulty`, `contextPinyinJson`, `ttsText`, `audioKey`, `verified`)
- Extend Gradle asset sync to copy `../public/schema/badges_config.json` and `../public/legal/privacy_policy.json` into APK assets (do NOT bundle `extra-exam-v2`—it stays `bundled: false` on-demand via `PackDownloadWorker`).

### 11.2 New 5-Tab Scaffold (`SinoDrillAppScaffold.kt`)
Update bottom `NavigationBar` to **`练习 ｜ 学习 ｜ 词典 ｜ 统计 ｜ 我的`** (remove top-right settings gear on Practice Home):
1. **练习 (`PracticeHomeScreen`)**: Top segmented toggle **「综合模式 ｜ 专项练习」**, yesterday-learned reminder banner, in-place **Quota ModalBottomSheet** (tapping daily quota tile or 「调配额」), switch-wordbook/shelf sheet/route, comprehensive module chips (default `vocab_core`, toggleable exam modules at `dailyMixedExamPerMode` each), and clean 2-column 专项练习 grid (remove duplicate Lexicon/Passage cards).
2. **学习 (`LearnScreen`)**: Three sub-tabs — **文言字词** (5-word card learning → 「学会了，明天复习」 / 「已熟悉，跳过」 + optional 「趁热练 5 题」), **文化常识** (6-category directory + card learning), and **课文精读** (merges `PassagesScreen` seamlessly).
3. **词典 (`LexiconScreen`)**: Existing lexicon + FTS5 Shuowen lookup + bookmarks entry.
4. **统计 (`StatsScreen`)**: Beijing-time 7-day chart, mastery progress, **14 offline ancient-seal Learning Badges** (`badges_config.json` + unlock snackbar/toast), and mistake notebook.
5. **我的 (`ProfileSettingsScreen`)**: Upgraded personal center housing Exam Goal, Appearance, Study & Review settings (`showFsrsRatingBar` default `false`), Wordbook & Offline Pack manager (`WordbooksScreen`), Bookmarks, Cloud Sync & SAF Backup, offline **《隐私协议》** viewer, Open-Source License, and Update checker.

### 11.3 Daily FSRS, Study 5-Mode Bar, Privacy First-Launch Dialog & Copywriting Audit
- Upgrade `FsrsEngine.kt` to `fsrs-6-v2-daily` (`enableShortTerm = false`, `>= 1` day intervals, zero `分钟/小时` previews, same-session retry on `Again (1)` without duplicate `review_logs`); hide the 4-button rating bar when `showFsrsRatingBar == false`.
- Update `StudyScreen.kt` top bar to a **horizontally scrollable single-row 5-mode pill strip** (`字词 / 断句 / 默写 / 翻译 / 常识`) + **1 compact scope pill** (`高中 · 必修上 ▾`) opening a 2-level stage + volume/category `ModalBottomSheet`.
- Implement `TranslationDrillCard` (6A blanks + 6B self-eval) and `CultureDrillCard` (`concept_choice` + `error_spot`), plus an inline **one-tap download card** when `extra-exam-v2` is uninstalled.
- **First-Launch Privacy Consent Dialog (Android only)**: When `privacyAcceptedVersion < 1`, show a non-dismissible consent dialog on launch with summary from `privacy_policy.json`, expandable full text, 「同意并继续」 (persists `privacyAcceptedVersion = 1` in DataStore), and 「暂不同意并退出」 (`finishAffinity()`).
- Full-app copywriting audit per `docs/COPYWRITING_STYLE_GUIDE.md` (zero developer jargon, zero AI-slop phrasing).
- **JUnit + Robolectric**: Assert 100% pass on `parity_test_vectors.json#v1_3_0_vectors` and refresh Robolectric visual screenshot checks for the new 5-Tab scaffold, Learn card flow, Quota BottomSheet, Badges wall, and Privacy dialog.
