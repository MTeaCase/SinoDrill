package com.sinodrill.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.ExamGoal
import com.sinodrill.app.core.model.ExamScopePref
import com.sinodrill.app.core.model.ThemeStyle
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sinodrill_settings"
)

data class UserSettingsState(
    val themeStyle: ThemeStyle = ThemeStyle.PAPER,
    val colorMode: ColorMode = ColorMode.SYSTEM,
    val activeWordbookId: String = "wb_gk_120_shici",
    val ttsRate: Float = 0.88f,
    val dailyNewLimit: Int = 15,
    val dailyReviewLimit: Int = 80,
    val enableFuzz: Boolean = false,
    val autoPlayTts: Boolean = false,
    val syncKey: String = "",
    val syncEtag: String? = null,
    val syncUpdatedAt: String? = null,
    val syncContentHash: String? = null,
    val lastUpdateCheckEpochMs: Long = 0L,
    val lastPassageId: String? = null,
    val readerFontSizeSp: Int = 19,
    val readerMode: String = "parallel",
    val recentSearches: List<String> = emptyList(),
    val examGoal: ExamGoal? = null,
    // v1.3.0 settings
    val showFsrsRatingBar: Boolean = false,
    val dailyMixedExamPerMode: Int = 3,
    val mixedSessionModules: Set<String> = setOf("vocab_core"),
    val examScopes: Map<String, ExamScopePref> = emptyMap(),
    val privacyAcceptedVersion: Int = 0,
    val readPassageIds: Set<String> = emptySet()
)

@Singleton
class UserPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val THEME_STYLE = stringPreferencesKey("theme_style")
        val COLOR_MODE = stringPreferencesKey("color_mode")
        val ACTIVE_WORDBOOK_ID = stringPreferencesKey("active_wordbook_id")
        val TTS_RATE = doublePreferencesKey("tts_rate")
        val DAILY_NEW_LIMIT = intPreferencesKey("daily_new_limit")
        val DAILY_REVIEW_LIMIT = intPreferencesKey("daily_review_limit")
        val ENABLE_FUZZ = booleanPreferencesKey("enable_fuzz")
        val AUTO_PLAY_TTS = booleanPreferencesKey("auto_play_tts")
        val SYNC_KEY = stringPreferencesKey("sync_key")
        val SYNC_ETAG = stringPreferencesKey("sync_etag")
        val SYNC_UPDATED_AT = stringPreferencesKey("sync_updated_at")
        val SYNC_CONTENT_HASH = stringPreferencesKey("sync_content_hash")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_epoch_ms")
        val LAST_PASSAGE_ID = stringPreferencesKey("last_passage_id")
        val READER_FONT_SIZE_SP = intPreferencesKey("reader_font_size_sp")
        val READER_MODE = stringPreferencesKey("reader_mode")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches")
        val EXAM_GOAL_ENABLED = booleanPreferencesKey("exam_goal_enabled")
        val EXAM_GOAL_TYPE = stringPreferencesKey("exam_goal_type")
        val EXAM_GOAL_LABEL = stringPreferencesKey("exam_goal_label")
        val EXAM_GOAL_TARGET_DATE = stringPreferencesKey("exam_goal_target_date")
        val SHOW_FSRS_RATING_BAR = booleanPreferencesKey("show_fsrs_rating_bar")
        val DAILY_MIXED_EXAM_PER_MODE = intPreferencesKey("daily_mixed_exam_per_mode")
        val MIXED_SESSION_MODULES = stringPreferencesKey("mixed_session_modules")
        val EXAM_SCOPES_JSON = stringPreferencesKey("exam_scopes_json")
        val PRIVACY_ACCEPTED_VERSION = intPreferencesKey("privacy_accepted_version")
        val READ_PASSAGE_IDS = stringPreferencesKey("read_passage_ids")
    }

    val settingsFlow: Flow<UserSettingsState> = context.userPrefsDataStore.data.map { prefs ->
        UserSettingsState(
            themeStyle = if (prefs[Keys.THEME_STYLE] == "minimal") ThemeStyle.MINIMAL else ThemeStyle.PAPER,
            colorMode = when (prefs[Keys.COLOR_MODE]) {
                "light" -> ColorMode.LIGHT
                "dark" -> ColorMode.DARK
                else -> ColorMode.SYSTEM
            },
            activeWordbookId = prefs[Keys.ACTIVE_WORDBOOK_ID] ?: "wb_gk_120_shici",
            ttsRate = (prefs[Keys.TTS_RATE] ?: 0.88).toFloat().coerceIn(0.5f, 1.5f),
            dailyNewLimit = (prefs[Keys.DAILY_NEW_LIMIT] ?: 15).coerceIn(1, 200),
            dailyReviewLimit = (prefs[Keys.DAILY_REVIEW_LIMIT] ?: 80).coerceIn(1, 500),
            enableFuzz = prefs[Keys.ENABLE_FUZZ] ?: false,
            autoPlayTts = prefs[Keys.AUTO_PLAY_TTS] ?: false,
            syncKey = SyncKeyCrypto.decrypt(prefs[Keys.SYNC_KEY] ?: ""),
            syncEtag = prefs[Keys.SYNC_ETAG],
            syncUpdatedAt = prefs[Keys.SYNC_UPDATED_AT],
            syncContentHash = prefs[Keys.SYNC_CONTENT_HASH],
            lastUpdateCheckEpochMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L,
            lastPassageId = prefs[Keys.LAST_PASSAGE_ID],
            readerFontSizeSp = (prefs[Keys.READER_FONT_SIZE_SP] ?: 19).coerceIn(15, 25),
            readerMode = when (prefs[Keys.READER_MODE]) {
                "plain", "cloze", "parallel" -> prefs[Keys.READER_MODE]!!
                else -> "parallel"
            },
            recentSearches = (prefs[Keys.RECENT_SEARCHES] ?: "")
                .split('\u001F')
                .map { it.trim() }
                .filter { it.isNotEmpty() },
            examGoal = prefs[Keys.EXAM_GOAL_TARGET_DATE]?.takeIf { it.isNotBlank() }?.let { date ->
                ExamGoal(
                    enabled = prefs[Keys.EXAM_GOAL_ENABLED] ?: false,
                    examType = prefs[Keys.EXAM_GOAL_TYPE] ?: "gaokao",
                    label = prefs[Keys.EXAM_GOAL_LABEL] ?: "2027 高考",
                    targetDate = date
                )
            },
            showFsrsRatingBar = prefs[Keys.SHOW_FSRS_RATING_BAR] ?: false,
            dailyMixedExamPerMode = (prefs[Keys.DAILY_MIXED_EXAM_PER_MODE] ?: 3).coerceIn(1, 15),
            mixedSessionModules = prefs[Keys.MIXED_SESSION_MODULES]?.takeIf { it.isNotBlank() }
                ?.let { raw -> runCatching { json.decodeFromString<List<String>>(raw).toSet() }.getOrNull() }
                ?.ifEmpty { setOf("vocab_core") }
                ?: setOf("vocab_core"),
            examScopes = prefs[Keys.EXAM_SCOPES_JSON]?.takeIf { it.isNotBlank() }
                ?.let { raw -> runCatching { json.decodeFromString<Map<String, ExamScopePref>>(raw) }.getOrNull() }
                ?: emptyMap(),
            privacyAcceptedVersion = prefs[Keys.PRIVACY_ACCEPTED_VERSION] ?: 0,
            readPassageIds = prefs[Keys.READ_PASSAGE_IDS]?.takeIf { it.isNotBlank() }
                ?.split('\u001F')?.filter { it.isNotBlank() }?.toSet()
                ?: emptySet()
        )
    }

    suspend fun getCurrentSettings(): UserSettingsState = settingsFlow.first()

    suspend fun setThemeStyle(style: ThemeStyle) {
        context.userPrefsDataStore.edit { it[Keys.THEME_STYLE] = style.wireValue }
    }

    suspend fun setColorMode(mode: ColorMode) {
        context.userPrefsDataStore.edit { it[Keys.COLOR_MODE] = mode.wireValue }
    }

    suspend fun setActiveWordbookId(wordbookId: String) {
        context.userPrefsDataStore.edit { it[Keys.ACTIVE_WORDBOOK_ID] = wordbookId }
    }

    suspend fun setTtsRate(rate: Float) {
        context.userPrefsDataStore.edit { it[Keys.TTS_RATE] = rate.coerceIn(0.5f, 1.5f).toDouble() }
    }

    suspend fun setDailyNewLimit(limit: Int) {
        context.userPrefsDataStore.edit { it[Keys.DAILY_NEW_LIMIT] = limit.coerceIn(1, 200) }
    }

    suspend fun setDailyReviewLimit(limit: Int) {
        context.userPrefsDataStore.edit { it[Keys.DAILY_REVIEW_LIMIT] = limit.coerceIn(1, 500) }
    }

    suspend fun setEnableFuzz(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[Keys.ENABLE_FUZZ] = enabled }
    }

    suspend fun setAutoPlayTts(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[Keys.AUTO_PLAY_TTS] = enabled }
    }

    suspend fun applyBackupSettings(
        themeStyle: String,
        colorMode: String,
        activeWordbookId: String,
        ttsRate: Double,
        dailyNewLimit: Int,
        dailyReviewLimit: Int,
        enableFuzz: Boolean,
        autoPlayTts: Boolean,
        examGoal: ExamGoal? = null,
        showFsrsRatingBar: Boolean? = null,
        dailyMixedExamPerMode: Int? = null,
        mixedSessionModules: List<String>? = null,
        examScopes: Map<String, ExamScopePref>? = null,
        privacyAcceptedVersion: Int? = null
    ) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.THEME_STYLE] = if (themeStyle == "minimal") "minimal" else "paper"
            prefs[Keys.COLOR_MODE] = when (colorMode) {
                "light", "dark", "system" -> colorMode
                else -> "system"
            }
            prefs[Keys.ACTIVE_WORDBOOK_ID] = activeWordbookId
            prefs[Keys.TTS_RATE] = ttsRate.coerceIn(0.5, 1.5)
            prefs[Keys.DAILY_NEW_LIMIT] = dailyNewLimit.coerceIn(1, 200)
            prefs[Keys.DAILY_REVIEW_LIMIT] = dailyReviewLimit.coerceIn(1, 500)
            prefs[Keys.ENABLE_FUZZ] = enableFuzz
            prefs[Keys.AUTO_PLAY_TTS] = autoPlayTts
            if (examGoal != null && examGoal.targetDate.isNotBlank()) {
                prefs[Keys.EXAM_GOAL_ENABLED] = examGoal.enabled
                prefs[Keys.EXAM_GOAL_TYPE] = examGoal.examType
                prefs[Keys.EXAM_GOAL_LABEL] = examGoal.label
                prefs[Keys.EXAM_GOAL_TARGET_DATE] = examGoal.targetDate
            } else if (examGoal == null) {
                prefs.remove(Keys.EXAM_GOAL_ENABLED)
                prefs.remove(Keys.EXAM_GOAL_TYPE)
                prefs.remove(Keys.EXAM_GOAL_LABEL)
                prefs.remove(Keys.EXAM_GOAL_TARGET_DATE)
            }
            if (showFsrsRatingBar != null) {
                prefs[Keys.SHOW_FSRS_RATING_BAR] = showFsrsRatingBar
            }
            if (dailyMixedExamPerMode != null) {
                prefs[Keys.DAILY_MIXED_EXAM_PER_MODE] = dailyMixedExamPerMode.coerceIn(1, 15)
            }
            if (!mixedSessionModules.isNullOrEmpty()) {
                prefs[Keys.MIXED_SESSION_MODULES] = json.encodeToString(mixedSessionModules.distinct())
            }
            if (examScopes != null) {
                prefs[Keys.EXAM_SCOPES_JSON] = json.encodeToString(examScopes)
            }
            if (privacyAcceptedVersion != null && privacyAcceptedVersion > (prefs[Keys.PRIVACY_ACCEPTED_VERSION] ?: 0)) {
                prefs[Keys.PRIVACY_ACCEPTED_VERSION] = privacyAcceptedVersion
            }
        }
    }

    suspend fun setShowFsrsRatingBar(show: Boolean) {
        context.userPrefsDataStore.edit { it[Keys.SHOW_FSRS_RATING_BAR] = show }
    }

    suspend fun setDailyMixedExamPerMode(limit: Int) {
        context.userPrefsDataStore.edit { it[Keys.DAILY_MIXED_EXAM_PER_MODE] = limit.coerceIn(1, 15) }
    }

    suspend fun setMixedSessionModules(modules: Set<String>) {
        val safe = modules.ifEmpty { setOf("vocab_core") }
        context.userPrefsDataStore.edit { it[Keys.MIXED_SESSION_MODULES] = json.encodeToString(safe.toList()) }
    }

    suspend fun setExamScope(modeWire: String, pref: ExamScopePref) {
        context.userPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.EXAM_SCOPES_JSON]?.takeIf { it.isNotBlank() }
                ?.let { raw -> runCatching { json.decodeFromString<Map<String, ExamScopePref>>(raw) }.getOrNull() }
                ?: emptyMap()
            val next = current.toMutableMap()
            next[modeWire] = pref
            prefs[Keys.EXAM_SCOPES_JSON] = json.encodeToString(next)
        }
    }

    suspend fun setPrivacyAcceptedVersion(version: Int) {
        context.userPrefsDataStore.edit { it[Keys.PRIVACY_ACCEPTED_VERSION] = version }
    }

    suspend fun markPassageRead(passageId: String) {
        val clean = passageId.trim()
        if (clean.isEmpty()) return
        context.userPrefsDataStore.edit { prefs ->
            val cur = (prefs[Keys.READ_PASSAGE_IDS] ?: "")
                .split('\u001F')
                .filter { it.isNotBlank() }
                .toMutableSet()
            cur.add(clean)
            prefs[Keys.READ_PASSAGE_IDS] = cur.joinToString("\u001F")
        }
    }

    suspend fun mergeReadPassages(passageIds: Collection<String>) {
        val incoming = passageIds.map { it.trim() }.filter { it.isNotEmpty() }
        if (incoming.isEmpty()) return
        context.userPrefsDataStore.edit { prefs ->
            val merged = ((prefs[Keys.READ_PASSAGE_IDS] ?: "")
                .split('\u001F')
                .map { it.trim() }
                .filter { it.isNotEmpty() } + incoming)
                .distinct()
                .sorted()
            prefs[Keys.READ_PASSAGE_IDS] = merged.joinToString("\u001F")
        }
    }

    suspend fun replaceReadPassages(passageIds: Collection<String>) {
        val cleaned = passageIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        context.userPrefsDataStore.edit { prefs ->
            if (cleaned.isEmpty()) {
                prefs.remove(Keys.READ_PASSAGE_IDS)
            } else {
                prefs[Keys.READ_PASSAGE_IDS] = cleaned.joinToString("\u001F")
            }
        }
    }

    suspend fun setExamGoal(goal: ExamGoal?) {
        context.userPrefsDataStore.edit { prefs ->
            if (goal == null || goal.targetDate.isBlank()) {
                prefs[Keys.EXAM_GOAL_ENABLED] = false
                if (goal == null) {
                    prefs.remove(Keys.EXAM_GOAL_TYPE)
                    prefs.remove(Keys.EXAM_GOAL_LABEL)
                    prefs.remove(Keys.EXAM_GOAL_TARGET_DATE)
                }
            } else {
                prefs[Keys.EXAM_GOAL_ENABLED] = goal.enabled
                prefs[Keys.EXAM_GOAL_TYPE] = goal.examType
                prefs[Keys.EXAM_GOAL_LABEL] = goal.label
                prefs[Keys.EXAM_GOAL_TARGET_DATE] = goal.targetDate
            }
        }
    }

    suspend fun saveSyncKey(syncKey: String) {
        val trimmed = syncKey.trim()
        context.userPrefsDataStore.edit { prefs ->
            val prev = SyncKeyCrypto.decrypt(prefs[Keys.SYNC_KEY] ?: "")
            if (prev != trimmed) {
                prefs.remove(Keys.SYNC_ETAG)
                prefs.remove(Keys.SYNC_UPDATED_AT)
                prefs.remove(Keys.SYNC_CONTENT_HASH)
            }
            if (trimmed.isNotEmpty()) {
                prefs[Keys.SYNC_KEY] = SyncKeyCrypto.encrypt(trimmed)
            } else {
                prefs.remove(Keys.SYNC_KEY)
            }
        }
    }

    suspend fun migrateLegacyPlaintextSyncKeyIfNeeded() {
        context.userPrefsDataStore.edit { prefs ->
            val raw = prefs[Keys.SYNC_KEY].orEmpty()
            if (raw.isNotEmpty() && !SyncKeyCrypto.isEncrypted(raw) && SyncKeyCrypto.isKeystoreAvailable()) {
                val encrypted = SyncKeyCrypto.encrypt(raw)
                if (SyncKeyCrypto.isEncrypted(encrypted)) {
                    prefs[Keys.SYNC_KEY] = encrypted
                }
            }
        }
    }

    suspend fun saveSyncRemoteMeta(
        etag: String? = null,
        updatedAt: String? = null,
        contentHash: String? = null,
        updateEtag: Boolean = false,
        updateUpdatedAt: Boolean = false,
        updateContentHash: Boolean = false
    ) {
        context.userPrefsDataStore.edit { prefs ->
            if (updateEtag) {
                if (etag != null) prefs[Keys.SYNC_ETAG] = etag else prefs.remove(Keys.SYNC_ETAG)
            }
            if (updateUpdatedAt) {
                if (updatedAt != null) prefs[Keys.SYNC_UPDATED_AT] = updatedAt else prefs.remove(Keys.SYNC_UPDATED_AT)
            }
            if (updateContentHash) {
                if (contentHash != null) prefs[Keys.SYNC_CONTENT_HASH] = contentHash else prefs.remove(Keys.SYNC_CONTENT_HASH)
            }
        }
    }

    suspend fun setLastUpdateCheckEpochMs(epochMs: Long) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.LAST_UPDATE_CHECK_MS] = epochMs
        }
    }

    suspend fun setLastPassageId(passageId: String) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.LAST_PASSAGE_ID] = passageId
        }
    }

    suspend fun setReaderFontSizeSp(sp: Int) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.READER_FONT_SIZE_SP] = sp.coerceIn(15, 25)
        }
    }

    suspend fun setReaderMode(mode: String) {
        val safe = when (mode) {
            "plain", "cloze", "parallel" -> mode
            else -> "parallel"
        }
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.READER_MODE] = safe
        }
    }

    suspend fun recordSearchQuery(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        context.userPrefsDataStore.edit { prefs ->
            val current = (prefs[Keys.RECENT_SEARCHES] ?: "")
                .split('\u001F')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != clean }
            val next = (listOf(clean) + current).take(8)
            prefs[Keys.RECENT_SEARCHES] = next.joinToString("\u001F")
        }
    }

    suspend fun clearSearchHistory() {
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(Keys.RECENT_SEARCHES)
        }
    }
}
