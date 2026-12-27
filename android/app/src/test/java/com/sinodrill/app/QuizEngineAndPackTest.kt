package com.sinodrill.app

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.sinodrill.app.core.fsrs.FsrsEngine
import com.sinodrill.app.core.graph.SenseGraphLayout
import com.sinodrill.app.core.model.DictationDrillsShard
import com.sinodrill.app.core.model.EntriesShard
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.FsrsConfig
import com.sinodrill.app.core.model.GrammarDrillsShard
import com.sinodrill.app.core.model.PackManifest
import com.sinodrill.app.core.model.PackRegistry
import com.sinodrill.app.core.model.PassagesShard
import com.sinodrill.app.core.model.PunctuationDrillsShard
import com.sinodrill.app.core.model.SealGlyphsShard
import com.sinodrill.app.core.model.Sense
import com.sinodrill.app.core.model.SentencesShard
import com.sinodrill.app.core.model.WordbooksShard
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.quiz.QuizEngine
import com.sinodrill.app.core.unicode.PinyinNormalizer
import com.sinodrill.app.core.unicode.UnicodeSpan
import com.sinodrill.app.data.db.DrillStateEntity
import com.sinodrill.app.data.db.PassageEntity
import com.sinodrill.app.data.db.SenseStateEntity
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.pack.PackRepository
import com.sinodrill.app.data.pack.Sha256Util
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.study.StudyRepository
import okhttp3.OkHttpClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QuizEngineAndPackTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun resolvePublicDir(): File {
        val prop = System.getProperty("sinodrill.publicDir")
        if (!prop.isNullOrBlank()) {
            val f = File(prop)
            if (f.exists()) return f
        }
        return listOf(File("../public"), File("../../public"), File("public"))
            .firstOrNull { it.exists() }
            ?: error("Cannot locate ../public directory")
    }

    @Test
    fun allPacks_verifySha256CountsAndCodePointSpans() {
        val packsDir = resolvePublicDir().resolve("packs")
        val registry = json.decodeFromString<PackRegistry>(
            packsDir.resolve("registry.json").readText(Charsets.UTF_8)
        )
        assertEquals(15, registry.packs.size)

        var coreEntries = 0
        var coreSenses = 0
        var coreSentences = 0
        var extraEntries = 0
        var extraSenses = 0
        var extraSentences = 0
        var totalDrills = 0
        var totalPunctDrills = 0
        var totalDictDrills = 0
        var totalTransDrills = 0
        var totalCultDrills = 0
        var totalPassages = 0
        var totalAnnotations = 0
        var totalSeals = 0

        for (regItem in registry.packs) {
            val manifestFile = packsDir.resolve(regItem.manifestUrl)
            val manifestBytes = manifestFile.readBytes()
            assertEquals(
                "Manifest SHA-256 mismatch for ${regItem.packId}",
                regItem.manifestSha256,
                Sha256Util.sha256Hex(manifestBytes)
            )
            val manifest = json.decodeFromString<PackManifest>(manifestBytes.toString(Charsets.UTF_8))
            val packDir = manifestFile.parentFile!!

            for (shard in manifest.shards) {
                val shardBytes = packDir.resolve(shard.file).readBytes()
                assertEquals(
                    "Shard SHA-256 mismatch for ${regItem.packId}/${shard.file}",
                    shard.sha256,
                    Sha256Util.sha256Hex(shardBytes)
                )
                val raw = shardBytes.toString(Charsets.UTF_8)
                when (shard.kind) {
                    "wordbooks" -> {
                        val wb = json.decodeFromString<WordbooksShard>(raw)
                        if (regItem.packId == "extra-shuowen-dict-v1" || regItem.packId == "extra-exam-v1" || regItem.packId == "extra-exam-v2") {
                            assertTrue(wb.wordbooks.isEmpty())
                        } else {
                            assertTrue(wb.wordbooks.isNotEmpty())
                        }
                    }
                    "entries" -> {
                        val shardData = json.decodeFromString<EntriesShard>(raw)
                        if (regItem.packId == "extra-shuowen-dict-v1") {
                            extraEntries += shardData.entries.size
                            for (e in shardData.entries) {
                                assertTrue("Extra dict entry must have empty wordbookIds", e.wordbookIds.isEmpty())
                                extraSenses += e.senses.size
                            }
                        } else {
                            coreEntries += shardData.entries.size
                            for (e in shardData.entries) {
                                coreSenses += e.senses.size
                            }
                        }
                    }
                    "sentences" -> {
                        val shardData = json.decodeFromString<SentencesShard>(raw)
                        if (regItem.packId == "extra-shuowen-dict-v1") {
                            extraSentences += shardData.sentences.size
                        } else {
                            coreSentences += shardData.sentences.size
                        }
                        for (s in shardData.sentences) {
                            val slice = UnicodeSpan.sliceByCodePoints(s.text, s.targetSpan)
                            assertTrue("Empty target_span in ${s.sentenceId}", slice.slice.isNotEmpty())
                            for (py in s.contextPinyin) {
                                val ch = UnicodeSpan.sliceByCodePoints(s.text, py.index, py.index + 1).slice
                                assertEquals("context_pinyin mismatch in ${s.sentenceId}", py.char, ch)
                            }
                        }
                    }
                    "grammar_drills" -> {
                        val shardData = json.decodeFromString<GrammarDrillsShard>(raw)
                        totalDrills += shardData.drills.size
                        for (d in shardData.drills) {
                            assertEquals(4, d.choices.size)
                            assertEquals(1, d.choices.count { it.isCorrect })
                        }
                    }
                    "punctuation_drills" -> {
                        val shardData = json.decodeFromString<PunctuationDrillsShard>(raw)
                        totalPunctDrills += shardData.drills.size
                        for (d in shardData.drills) {
                            assertTrue("break_indices empty in ${d.drillId}", d.breakIndices.isNotEmpty())
                            if (d.candidateSlots.isNotEmpty()) {
                                assertTrue(
                                    "candidate_slots not superset of break_indices in ${d.drillId}",
                                    d.candidateSlots.toSet().containsAll(d.breakIndices)
                                )
                            }
                            for (py in d.contextPinyin) {
                                val ch = UnicodeSpan.sliceByCodePoints(d.rawText, py.index, py.index + 1).slice
                                assertEquals("context_pinyin mismatch in ${d.drillId}", py.char, ch)
                            }
                        }
                    }
                    "dictation_drills" -> {
                        val shardData = json.decodeFromString<DictationDrillsShard>(raw)
                        totalDictDrills += shardData.drills.size
                        for (d in shardData.drills) {
                            assertTrue("genre invalid in ${d.drillId}", d.genre == "prose" || d.genre == "poetry")
                            assertTrue("blanks empty in ${d.drillId}", d.errorProneBlanks.isNotEmpty())
                            for (b in d.errorProneBlanks) {
                                val actual = UnicodeSpan.sliceByCodePoints(d.quoteText, b.span).slice
                                assertEquals("blank slice mismatch in ${d.drillId}", b.char, actual)
                                assertTrue("distractors must not include char in ${d.drillId}", b.char !in b.distractors)
                            }
                            for (py in d.contextPinyin) {
                                val ch = UnicodeSpan.sliceByCodePoints(d.quoteText, py.index, py.index + 1).slice
                                assertEquals("context_pinyin mismatch in ${d.drillId}", py.char, ch)
                            }
                        }
                    }
                    "passages" -> {
                        val shardData = json.decodeFromString<PassagesShard>(raw)
                        totalPassages += shardData.passages.size
                        for (p in shardData.passages) {
                            for (para in p.paragraphs) {
                                for (ann in para.annotations) {
                                    totalAnnotations += 1
                                    val sliced = UnicodeSpan.sliceByCodePoints(para.text, ann.span).slice
                                    assertEquals(
                                        "Annotation surface mismatch in ${p.passageId} p${para.paraIndex}",
                                        ann.surface,
                                        sliced
                                    )
                                }
                            }
                        }
                    }
                    "glyphs_seal" -> {
                        val shardData = json.decodeFromString<SealGlyphsShard>(raw)
                        assertEquals("0 0 1000 1000", shardData.viewBox)
                        totalSeals += shardData.glyphs.size
                        for ((k, g) in shardData.glyphs) {
                            assertTrue("Empty path_d for $k", g.pathD.isNotBlank())
                        }
                    }
                    "translation_drills" -> {
                        val shardData = json.decodeFromString<com.sinodrill.app.core.model.TranslationDrillsShard>(raw)
                        totalTransDrills += shardData.drills.size
                        for (d in shardData.drills) {
                            assertTrue("scoring_points invalid in ${d.drillId}", d.scoringPoints.size in 2..4)
                            for (sp in d.scoringPoints) {
                                val actual = UnicodeSpan.sliceByCodePoints(d.sourceText, sp.span).slice
                                assertEquals("scoring_point mismatch in ${d.drillId}", sp.term, actual)
                                assertEquals(3, sp.distractors.size)
                            }
                        }
                    }
                    "culture_drills" -> {
                        val shardData = json.decodeFromString<com.sinodrill.app.core.model.CultureDrillsShard>(raw)
                        totalCultDrills += shardData.drills.size
                        for (d in shardData.drills) {
                            assertEquals(4, d.options.size)
                            assertEquals(1, d.options.count { it.isCorrect })
                        }
                    }
                }
            }
        }

        assertEquals(274, coreEntries)
        assertEquals(933, coreSenses)
        assertEquals(2684, coreSentences)
        assertEquals(10506, extraEntries)
        assertEquals(11839, extraSenses)
        assertEquals(1037, extraSentences)
        assertEquals(109, totalDrills)
        assertEquals(250, totalPunctDrills)
        assertEquals(300, totalDictDrills)
        assertEquals(250, totalTransDrills)
        assertEquals(250, totalCultDrills)
        assertEquals(101, totalPassages)
        assertEquals(5590, totalAnnotations)
        assertEquals(241, totalSeals)
    }

    @Test
    fun quizEngineClosedLoop_generatesThreeModesAndDagLayout() {
        val coreDir = resolvePublicDir().resolve("packs/core-exam-v1")
        val wordbooks = json.decodeFromString<WordbooksShard>(coreDir.resolve("wordbooks.json").readText())
        val entries = json.decodeFromString<EntriesShard>(coreDir.resolve("entries_01.json").readText())
        val sentences = json.decodeFromString<SentencesShard>(coreDir.resolve("sentences_01.json").readText())
        val drills = json.decodeFromString<GrammarDrillsShard>(coreDir.resolve("grammar_drills.json").readText())

        val entry = entries.entries.first { it.entryId == "e_ai_7231" }
        val targetSense: Sense = entry.senses.first()
        val entrySentences = sentences.sentences.filter { it.entryId == entry.entryId }
        val targetSentences = entrySentences.filter { it.senseId == targetSense.senseId }

        // Rotation prevents repeat
        val s1 = QuizEngine.selectSentenceForSense(targetSentences, emptyList(), reps = 0)!!
        val recent1 = QuizEngine.updateRecentSentenceIds(emptyList(), s1.sentenceId)
        val s2 = QuizEngine.selectSentenceForSense(targetSentences, recent1, reps = 1)!!
        assertTrue(s1.sentenceId != s2.sentenceId)

        // Mode 1: Context 4-Choice
        val q1 = QuizEngine.buildContextChoiceQuestion(
            entry = entry,
            targetSense = targetSense,
            sentence = s1,
            sameEntrySenses = entry.senses,
            conflictGroupSenses = emptyList(),
            wordbookSenses = entry.senses,
            allSenses = entry.senses
        )
        assertEquals(4, q1.choices.size)
        assertEquals(1, q1.choices.count { it.isCorrect })
        assertEquals(4, q1.choices.map { it.gloss }.toSet().size)

        // Anti-spoiler Mode 1 hint must mask glosses and exclude mnemonicTip
        val fakeSpoilerSense = targetSense.copy(
            gloss = "关爱，喜爱",
            mnemonicTip = "UNIQUE_MNEMONIC_SHOULD_NEVER_LEAK"
        )
        val spoilerQ = q1.copy(sense = fakeSpoilerSense)
        val preHint = QuizEngine.buildContextChoiceNonSpoilerHint(spoilerQ)
        assertTrue(!preHint.contains("UNIQUE_MNEMONIC_SHOULD_NEVER_LEAK"))
        assertTrue(!preHint.contains("关爱"))
        assertTrue(!preHint.contains("喜爱"))

        // Mode 2: Same-char compare
        val q2 = QuizEngine.buildSameCharCompareQuestion(
            entry = entry,
            targetSense = targetSense,
            entrySenses = entry.senses,
            entrySentences = entrySentences,
            reps = 2
        )
        assertNotNull(q2)

        // Mode 3: Grammar drill
        val q3 = QuizEngine.buildGrammarDrillQuestion(drills.drills.first())
        assertEquals(4, q3.choices.size)
        assertEquals(1, q3.choices.count { it.isCorrect })

        // DAG layout
        val branch = entry.etymologyBranches.first()
        val layout = SenseGraphLayout.compute(branch.senseGraph.nodes, branch.senseGraph.edges)
        assertEquals(branch.senseGraph.nodes.size, layout.nodes.size)
        assertEquals(branch.senseGraph.edges.size, layout.edges.size)

        // Daily queue builder
        val wb = wordbooks.wordbooks.first().copy(entryIds = listOf(entry.entryId), drillIds = listOf(drills.drills.first().drillId))
        val queueStats = QuizEngine.buildDailySessionQueue(
            wordbook = wb,
            entriesById = mapOf(entry.entryId to entry),
            sensesByEntryId = mapOf(entry.entryId to entry.senses),
            sentencesBySenseId = entrySentences.groupBy { it.senseId },
            drillsById = mapOf(drills.drills.first().drillId to drills.drills.first()),
            senseStatesById = emptyMap(),
            drillStatesById = emptyMap(),
            reviewLogs = emptyList(),
            dailyNewLimit = 15,
            dailyReviewLimit = 80,
            now = Instant.now()
        )
        assertTrue(queueStats.queue.isNotEmpty())
        assertTrue(queueStats.queue.any { it.mode == ExerciseMode.GRAMMAR_DRILL })
    }

    @Test
    fun roomPackUninstall_preservesUserSenseStates() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SinoDrillDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db.userStateDao().upsertSenseState(
                SenseStateEntity(
                    senseId = "s_ai_7231_01",
                    state = FsrsCardState.Review.name,
                    dueEpochMs = 1797724800000L,
                    dueIso = "2026-12-20T00:00:00.000Z",
                    stability = 12.5,
                    difficulty = 4.1,
                    elapsedDays = 5.0,
                    scheduledDays = 12.0,
                    learningSteps = 0,
                    reps = 4,
                    lapses = 0,
                    lastReviewIso = "2026-12-08T10:00:00.000Z",
                    recentSentenceIdsJson = "[\"sent_ai_7231_01_001\"]"
                )
            )
            db.contentDao().upsertPassages(
                listOf(
                    PassageEntity(
                        passageId = "p_g7a_yongxue",
                        packId = "textbook-g7a-v1",
                        textbookVolume = "g7a",
                        stage = "junior",
                        title = "咏雪",
                        author = "刘义庆",
                        dynasty = "南朝宋",
                        unitTitle = "第二单元",
                        backgroundNote = null,
                        paragraphsJson = "[]"
                    )
                )
            )
            db.contentDao().deletePassagesByPack("textbook-g7a-v1")
            assertEquals(null, db.contentDao().getPassage("p_g7a_yongxue"))
            val preserved = db.userStateDao().getSenseState("s_ai_7231_01")
            assertNotNull(preserved)
            assertEquals(12.5, preserved!!.stability, 1e-4)
        } finally {
            db.close()
        }
    }

    @Test
    fun pinyinNormalizer_andFtsSearch_andMigration1To2_workEndToEnd() = runBlocking {
        assertEquals("zhong", PinyinNormalizer.normalize("zhōnɡ"))
        assertEquals("sang", PinyinNormalizer.normalize("sànɡ"))
        assertEquals("yue", PinyinNormalizer.normalize("yuè"))
        assertEquals("lv lu", PinyinNormalizer.normalize("lǚ"))
        assertTrue(PinyinNormalizer.isAsciiPinyinQuery("yue"))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v1_v2_test.db"
        context.deleteDatabase(dbName)

        // Create authentic v1 SQLite schema + seed user FSRS record
        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `wordbooks` (`wordbookId` TEXT NOT NULL, `packId` TEXT NOT NULL, `title` TEXT NOT NULL, `stage` TEXT NOT NULL, `kind` TEXT NOT NULL, `textbookVolume` TEXT, `description` TEXT NOT NULL, `orderIndex` INTEGER NOT NULL, `entryIdsJson` TEXT NOT NULL, `drillIdsJson` TEXT NOT NULL, PRIMARY KEY(`wordbookId`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `entries` (`entryId` TEXT NOT NULL, `packId` TEXT NOT NULL, `char` TEXT NOT NULL, `category` TEXT NOT NULL, `radical` TEXT NOT NULL, `idsDecomposition` TEXT NOT NULL, `stageTagsJson` TEXT NOT NULL, `wordbookIdsJson` TEXT NOT NULL, `etymologyBranchesJson` TEXT NOT NULL, PRIMARY KEY(`entryId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_char` ON `entries` (`char`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_packId` ON `entries` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `senses` (`senseId` TEXT NOT NULL, `entryId` TEXT NOT NULL, `branchId` TEXT NOT NULL, `packId` TEXT NOT NULL, `tradForm` TEXT NOT NULL, `pinyin` TEXT NOT NULL, `pos` TEXT NOT NULL, `gloss` TEXT NOT NULL, `textbookGlossAlign` TEXT NOT NULL, `mnemonicTip` TEXT NOT NULL, `conflictGroup` TEXT, `verified` INTEGER NOT NULL, `stageTagsJson` TEXT NOT NULL, `grammarTagsJson` TEXT NOT NULL, `extraDistractorsJson` TEXT NOT NULL, PRIMARY KEY(`senseId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_senses_entryId` ON `senses` (`entryId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_senses_conflictGroup` ON `senses` (`conflictGroup`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_senses_packId` ON `senses` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sentences` (`sentenceId` TEXT NOT NULL, `entryId` TEXT NOT NULL, `senseId` TEXT NOT NULL, `packId` TEXT NOT NULL, `text` TEXT NOT NULL, `targetStart` INTEGER NOT NULL, `targetEnd` INTEGER NOT NULL, `translation` TEXT NOT NULL, `sourceWork` TEXT NOT NULL, `sourceAuthor` TEXT, `sourceDynasty` TEXT, `textbookVolume` TEXT, `isTextbook` INTEGER NOT NULL, `contextPinyinJson` TEXT NOT NULL, `ttsText` TEXT NOT NULL, `audioKey` TEXT NOT NULL, `verified` INTEGER NOT NULL, `stageTagsJson` TEXT NOT NULL, `grammarTagsJson` TEXT NOT NULL, PRIMARY KEY(`sentenceId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sentences_senseId` ON `sentences` (`senseId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sentences_entryId` ON `sentences` (`entryId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sentences_packId` ON `sentences` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `grammar_drills` (`drillId` TEXT NOT NULL, `packId` TEXT NOT NULL, `drillType` TEXT NOT NULL, `subType` TEXT NOT NULL, `promptSentence` TEXT NOT NULL, `highlightStart` INTEGER NOT NULL, `highlightEnd` INTEGER NOT NULL, `sourceWork` TEXT NOT NULL, `question` TEXT NOT NULL, `choicesJson` TEXT NOT NULL, `explanation` TEXT NOT NULL, `ttsText` TEXT NOT NULL, `audioKey` TEXT NOT NULL, `entryId` TEXT, `contextPinyinJson` TEXT NOT NULL, `stageTagsJson` TEXT NOT NULL, `verified` INTEGER NOT NULL, PRIMARY KEY(`drillId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_grammar_drills_drillType` ON `grammar_drills` (`drillType`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_grammar_drills_packId` ON `grammar_drills` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `passages` (`passageId` TEXT NOT NULL, `packId` TEXT NOT NULL, `textbookVolume` TEXT NOT NULL, `stage` TEXT NOT NULL, `title` TEXT NOT NULL, `author` TEXT NOT NULL, `dynasty` TEXT NOT NULL, `unitTitle` TEXT, `backgroundNote` TEXT, `paragraphsJson` TEXT NOT NULL, PRIMARY KEY(`passageId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_passages_textbookVolume` ON `passages` (`textbookVolume`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_passages_packId` ON `passages` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `seal_glyphs` (`glyphKey` TEXT NOT NULL, `packId` TEXT NOT NULL, `char` TEXT NOT NULL, `tradForm` TEXT NOT NULL, `pathD` TEXT NOT NULL, `unicodeSeal` TEXT, PRIMARY KEY(`glyphKey`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_seal_glyphs_packId` ON `seal_glyphs` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `installed_packs` (`packId` TEXT NOT NULL, `packType` TEXT NOT NULL, `title` TEXT NOT NULL, `version` TEXT NOT NULL, `installedAtIso` TEXT NOT NULL, PRIMARY KEY(`packId`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `installed_shards` (`packId` TEXT NOT NULL, `file` TEXT NOT NULL, `kind` TEXT NOT NULL, `sha256` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, PRIMARY KEY(`packId`, `file`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sense_states` (`senseId` TEXT NOT NULL, `state` TEXT NOT NULL, `dueEpochMs` INTEGER NOT NULL, `dueIso` TEXT NOT NULL, `stability` REAL NOT NULL, `difficulty` REAL NOT NULL, `elapsedDays` REAL NOT NULL, `scheduledDays` REAL NOT NULL, `learningSteps` INTEGER NOT NULL, `reps` INTEGER NOT NULL, `lapses` INTEGER NOT NULL, `lastReviewIso` TEXT, `recentSentenceIdsJson` TEXT NOT NULL, PRIMARY KEY(`senseId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sense_states_state_dueEpochMs` ON `sense_states` (`state`, `dueEpochMs`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `drill_states` (`drillId` TEXT NOT NULL, `state` TEXT NOT NULL, `dueEpochMs` INTEGER NOT NULL, `dueIso` TEXT NOT NULL, `stability` REAL NOT NULL, `difficulty` REAL NOT NULL, `elapsedDays` REAL NOT NULL, `scheduledDays` REAL NOT NULL, `learningSteps` INTEGER NOT NULL, `reps` INTEGER NOT NULL, `lapses` INTEGER NOT NULL, `lastReviewIso` TEXT, PRIMARY KEY(`drillId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_drill_states_state_dueEpochMs` ON `drill_states` (`state`, `dueEpochMs`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `review_logs` (`logId` TEXT NOT NULL, `targetType` TEXT NOT NULL, `targetId` TEXT NOT NULL, `exerciseMode` TEXT NOT NULL, `sentenceId` TEXT, `rating` INTEGER NOT NULL, `stateBefore` TEXT NOT NULL, `dueBeforeIso` TEXT NOT NULL, `stabilityBefore` REAL NOT NULL, `difficultyBefore` REAL NOT NULL, `elapsedDays` REAL NOT NULL, `scheduledDays` REAL NOT NULL, `responseMs` INTEGER NOT NULL, `usedHint` INTEGER NOT NULL, `isCorrect` INTEGER NOT NULL, `reviewedAtIso` TEXT NOT NULL, PRIMARY KEY(`logId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_review_logs_reviewedAtIso` ON `review_logs` (`reviewedAtIso`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `bookmarks` (`targetType` TEXT NOT NULL, `targetId` TEXT NOT NULL, `note` TEXT, `createdAtIso` TEXT NOT NULL, PRIMARY KEY(`targetType`, `targetId`))")
                        db.execSQL("INSERT INTO sense_states VALUES ('s_bing_5175_01', 'Review', 1797724800000, '2026-12-20T00:00:00Z', 9.5, 4.2, 2.0, 9.0, 0, 3, 0, '2026-12-10T00:00:00Z', '[]')")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        v1Helper.writableDatabase.close()
        v1Helper.close()

        val db = Room.databaseBuilder(context, SinoDrillDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .addMigrations(
                SinoDrillDatabase.MIGRATION_1_2,
                SinoDrillDatabase.MIGRATION_2_3,
                SinoDrillDatabase.MIGRATION_3_4
            )
            .addCallback(SinoDrillDatabase.FTS_CALLBACK)
            .build()

        try {
            val preserved = db.userStateDao().getSenseState("s_bing_5175_01")
            assertNotNull(preserved)
            assertEquals(9.5, preserved!!.stability, 1e-4)

            val pub = resolvePublicDir()
            val packRepo = PackRepository(context, db, OkHttpClient(), json)
            val prefs = UserPreferencesRepository(context)
            val fsrs = FsrsEngine(
                json.decodeFromString<FsrsConfig>(
                    pub.resolve("schema/fsrs_config.json").readText(Charsets.UTF_8)
                )
            )
            val studyRepo = StudyRepository(db, fsrs, prefs, json)

            // Seed subset of real core + extra-shuowen-dict-v1 entries to verify ranking & isolation
            val coreEntries = json.decodeFromString<EntriesShard>(pub.resolve("packs/core-exam-v1/entries_01.json").readText())
            val coreWbs = json.decodeFromString<WordbooksShard>(pub.resolve("packs/core-exam-v1/wordbooks.json").readText())
            val extraEntries = json.decodeFromString<EntriesShard>(pub.resolve("packs/extra-shuowen-dict-v1/entries_01.json").readText())

            db.contentDao().upsertWordbooks(
                coreWbs.wordbooks.map { w ->
                    com.sinodrill.app.data.db.WordbookEntity(
                        w.wordbookId, "core-exam-v1", w.title, w.stage, w.kind, w.textbookVolume,
                        w.description, w.order, json.encodeToString(kotlinx.serialization.builtins.ListSerializer(kotlinx.serialization.serializer<String>()), w.entryIds),
                        json.encodeToString(kotlinx.serialization.builtins.ListSerializer(kotlinx.serialization.serializer<String>()), w.drillIds)
                    )
                }
            )
            val sampleCore = coreEntries.entries.take(15)
            val sampleExtra = extraEntries.entries.take(25)
            db.contentDao().upsertEntries(
                sampleCore.map { e ->
                    com.sinodrill.app.data.db.EntryEntity(
                        e.entryId, "core-exam-v1", e.char, e.category, e.radical, e.idsDecomposition,
                        "[]", "[]", json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.sinodrill.app.core.model.EtymologyBranch.serializer()), e.etymologyBranches)
                    )
                } + sampleExtra.map { e ->
                    com.sinodrill.app.data.db.EntryEntity(
                        e.entryId, "extra-shuowen-dict-v1", e.char, e.category, e.radical, e.idsDecomposition,
                        "[]", "[]", json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.sinodrill.app.core.model.EtymologyBranch.serializer()), e.etymologyBranches)
                    )
                }
            )
            db.contentDao().upsertSenses(
                sampleCore.flatMap { e ->
                    e.senses.map { s ->
                        com.sinodrill.app.data.db.SenseEntity(
                            s.senseId, e.entryId, s.branchId, "core-exam-v1", s.tradForm, s.pinyin, s.pos,
                            s.gloss, s.textbookGlossAlign, s.mnemonicTip, s.conflictGroup, s.verified, "[]", "[]", "[]"
                        )
                    }
                } + sampleExtra.flatMap { e ->
                    e.senses.map { s ->
                        com.sinodrill.app.data.db.SenseEntity(
                            s.senseId, e.entryId, s.branchId, "extra-shuowen-dict-v1", s.tradForm, s.pinyin, s.pos,
                            s.gloss, s.textbookGlossAlign, s.mnemonicTip, s.conflictGroup, s.verified, "[]", "[]", "[]"
                        )
                    }
                }
            )
            packRepo.rebuildLexiconIndexFromDatabase()

            // Verify FTS & tone-stripped pinyin matching ("zhong" -> "zhōnɡ" from extra dict)
            val zhongHits = studyRepo.searchLexicon("zhong")
            assertTrue(zhongHits.any { it.char == "中" })

            // Verify extra dict entries never inflate core wordbook sense targets
            val summaries = studyRepo.getWordbookSummaries()
            val sampleCoreById = sampleCore.associateBy { it.entryId }
            val extraEntryIds = sampleExtra.map { it.entryId }.toHashSet()
            assertTrue(coreWbs.wordbooks.flatMap { it.entryIds }.none { it in extraEntryIds })
            for (summary in summaries) {
                val expectedTargets = summary.wordbook.entryIds.sumOf { eid ->
                    sampleCoreById[eid]?.senses?.size ?: 0
                } + summary.wordbook.drillIds.size
                assertEquals(
                    "Wordbook ${summary.wordbook.wordbookId} polluted by extra pack",
                    expectedTargets,
                    summary.totalTargets
                )
            }

            // Verify candidate CDN URLs prioritize CDN before Edge fallback
            val candidates = packRepo.candidatePackBaseUrls()
            assertEquals("https://sinodrill-cdn.mteacase.dpdns.org/packs", candidates.first())
            assertTrue(candidates.size >= 2)
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migration2To3_preservesFsrsStates_andSeedsExtraExamOffline() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v2_v3_test.db"
        context.deleteDatabase(dbName)

        // Create authentic v2 SQLite schema + seed existing sense & drill FSRS states
        val v2Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `wordbooks` (`wordbookId` TEXT NOT NULL, `packId` TEXT NOT NULL, `title` TEXT NOT NULL, `stage` TEXT NOT NULL, `kind` TEXT NOT NULL, `textbookVolume` TEXT, `description` TEXT NOT NULL, `orderIndex` INTEGER NOT NULL, `entryIdsJson` TEXT NOT NULL, `drillIdsJson` TEXT NOT NULL, PRIMARY KEY(`wordbookId`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `entries` (`entryId` TEXT NOT NULL, `packId` TEXT NOT NULL, `char` TEXT NOT NULL, `category` TEXT NOT NULL, `radical` TEXT NOT NULL, `idsDecomposition` TEXT NOT NULL, `stageTagsJson` TEXT NOT NULL, `wordbookIdsJson` TEXT NOT NULL, `etymologyBranchesJson` TEXT NOT NULL, PRIMARY KEY(`entryId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_char` ON `entries` (`char`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_packId` ON `entries` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `senses` (`senseId` TEXT NOT NULL, `entryId` TEXT NOT NULL, `branchId` TEXT NOT NULL, `packId` TEXT NOT NULL, `tradForm` TEXT NOT NULL, `pinyin` TEXT NOT NULL, `pos` TEXT NOT NULL, `gloss` TEXT NOT NULL, `textbookGlossAlign` TEXT NOT NULL, `mnemonicTip` TEXT NOT NULL, `conflictGroup` TEXT, `verified` INTEGER NOT NULL, `stageTagsJson` TEXT NOT NULL, `grammarTagsJson` TEXT NOT NULL, `extraDistractorsJson` TEXT NOT NULL, PRIMARY KEY(`senseId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_senses_entryId` ON `senses` (`entryId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_senses_conflictGroup` ON `senses` (`conflictGroup`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_senses_packId` ON `senses` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sentences` (`sentenceId` TEXT NOT NULL, `entryId` TEXT NOT NULL, `senseId` TEXT NOT NULL, `packId` TEXT NOT NULL, `text` TEXT NOT NULL, `targetStart` INTEGER NOT NULL, `targetEnd` INTEGER NOT NULL, `translation` TEXT NOT NULL, `sourceWork` TEXT NOT NULL, `sourceAuthor` TEXT, `sourceDynasty` TEXT, `textbookVolume` TEXT, `isTextbook` INTEGER NOT NULL, `contextPinyinJson` TEXT NOT NULL, `ttsText` TEXT NOT NULL, `audioKey` TEXT NOT NULL, `verified` INTEGER NOT NULL, `stageTagsJson` TEXT NOT NULL, `grammarTagsJson` TEXT NOT NULL, PRIMARY KEY(`sentenceId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sentences_senseId` ON `sentences` (`senseId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sentences_entryId` ON `sentences` (`entryId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sentences_packId` ON `sentences` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `grammar_drills` (`drillId` TEXT NOT NULL, `packId` TEXT NOT NULL, `drillType` TEXT NOT NULL, `subType` TEXT NOT NULL, `promptSentence` TEXT NOT NULL, `highlightStart` INTEGER NOT NULL, `highlightEnd` INTEGER NOT NULL, `sourceWork` TEXT NOT NULL, `question` TEXT NOT NULL, `choicesJson` TEXT NOT NULL, `explanation` TEXT NOT NULL, `ttsText` TEXT NOT NULL, `audioKey` TEXT NOT NULL, `entryId` TEXT, `contextPinyinJson` TEXT NOT NULL, `stageTagsJson` TEXT NOT NULL, `verified` INTEGER NOT NULL, PRIMARY KEY(`drillId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_grammar_drills_drillType` ON `grammar_drills` (`drillType`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_grammar_drills_packId` ON `grammar_drills` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `passages` (`passageId` TEXT NOT NULL, `packId` TEXT NOT NULL, `textbookVolume` TEXT NOT NULL, `stage` TEXT NOT NULL, `title` TEXT NOT NULL, `author` TEXT NOT NULL, `dynasty` TEXT NOT NULL, `unitTitle` TEXT, `backgroundNote` TEXT, `paragraphsJson` TEXT NOT NULL, PRIMARY KEY(`passageId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_passages_textbookVolume` ON `passages` (`textbookVolume`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_passages_packId` ON `passages` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `seal_glyphs` (`glyphKey` TEXT NOT NULL, `packId` TEXT NOT NULL, `char` TEXT NOT NULL, `tradForm` TEXT NOT NULL, `pathD` TEXT NOT NULL, `unicodeSeal` TEXT, PRIMARY KEY(`glyphKey`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_seal_glyphs_packId` ON `seal_glyphs` (`packId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `installed_packs` (`packId` TEXT NOT NULL, `packType` TEXT NOT NULL, `title` TEXT NOT NULL, `version` TEXT NOT NULL, `installedAtIso` TEXT NOT NULL, PRIMARY KEY(`packId`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `installed_shards` (`packId` TEXT NOT NULL, `file` TEXT NOT NULL, `kind` TEXT NOT NULL, `sha256` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, PRIMARY KEY(`packId`, `file`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `lexicon_index` (`entryId` TEXT NOT NULL, `packId` TEXT NOT NULL, `char` TEXT NOT NULL, `category` TEXT NOT NULL, `sourceTier` INTEGER NOT NULL, `hasTextbookAlign` INTEGER NOT NULL, `tradForms` TEXT NOT NULL, `primaryTradForm` TEXT NOT NULL, `primarySealKey` TEXT, `pinyinsDisplay` TEXT NOT NULL, `pinyinNorm` TEXT NOT NULL, `radical` TEXT NOT NULL, `previewGloss` TEXT NOT NULL, `senseCount` INTEGER NOT NULL, `searchTokens` TEXT NOT NULL, PRIMARY KEY(`entryId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lexicon_index_char` ON `lexicon_index` (`char`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lexicon_index_packId` ON `lexicon_index` (`packId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lexicon_index_sourceTier_char` ON `lexicon_index` (`sourceTier`, `char`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lexicon_index_category` ON `lexicon_index` (`category`)")
                        db.execSQL(SinoDrillDatabase.FTS_CREATE_SQL)
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sense_states` (`senseId` TEXT NOT NULL, `state` TEXT NOT NULL, `dueEpochMs` INTEGER NOT NULL, `dueIso` TEXT NOT NULL, `stability` REAL NOT NULL, `difficulty` REAL NOT NULL, `elapsedDays` REAL NOT NULL, `scheduledDays` REAL NOT NULL, `learningSteps` INTEGER NOT NULL, `reps` INTEGER NOT NULL, `lapses` INTEGER NOT NULL, `lastReviewIso` TEXT, `recentSentenceIdsJson` TEXT NOT NULL, PRIMARY KEY(`senseId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sense_states_state_dueEpochMs` ON `sense_states` (`state`, `dueEpochMs`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `drill_states` (`drillId` TEXT NOT NULL, `state` TEXT NOT NULL, `dueEpochMs` INTEGER NOT NULL, `dueIso` TEXT NOT NULL, `stability` REAL NOT NULL, `difficulty` REAL NOT NULL, `elapsedDays` REAL NOT NULL, `scheduledDays` REAL NOT NULL, `learningSteps` INTEGER NOT NULL, `reps` INTEGER NOT NULL, `lapses` INTEGER NOT NULL, `lastReviewIso` TEXT, PRIMARY KEY(`drillId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_drill_states_state_dueEpochMs` ON `drill_states` (`state`, `dueEpochMs`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `review_logs` (`logId` TEXT NOT NULL, `targetType` TEXT NOT NULL, `targetId` TEXT NOT NULL, `exerciseMode` TEXT NOT NULL, `sentenceId` TEXT, `rating` INTEGER NOT NULL, `stateBefore` TEXT NOT NULL, `dueBeforeIso` TEXT NOT NULL, `stabilityBefore` REAL NOT NULL, `difficultyBefore` REAL NOT NULL, `elapsedDays` REAL NOT NULL, `scheduledDays` REAL NOT NULL, `responseMs` INTEGER NOT NULL, `usedHint` INTEGER NOT NULL, `isCorrect` INTEGER NOT NULL, `reviewedAtIso` TEXT NOT NULL, PRIMARY KEY(`logId`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_review_logs_reviewedAtIso` ON `review_logs` (`reviewedAtIso`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `bookmarks` (`targetType` TEXT NOT NULL, `targetId` TEXT NOT NULL, `note` TEXT, `createdAtIso` TEXT NOT NULL, PRIMARY KEY(`targetType`, `targetId`))")
                        db.execSQL("INSERT INTO sense_states VALUES ('s_bing_5175_01', 'Review', 1797724800000, '2026-12-20T00:00:00Z', 11.4, 4.0, 3.0, 11.0, 0, 4, 1, '2026-12-10T00:00:00Z', '[]')")
                        db.execSQL("INSERT INTO drill_states VALUES ('d_gram_001', 'Review', 1797724800000, '2026-12-20T00:00:00Z', 6.5, 4.9, 1.0, 6.0, 0, 2, 0, '2026-12-11T00:00:00Z')")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        v2Helper.writableDatabase.close()
        v2Helper.close()

        val db = Room.databaseBuilder(context, SinoDrillDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .addMigrations(
                SinoDrillDatabase.MIGRATION_1_2,
                SinoDrillDatabase.MIGRATION_2_3,
                SinoDrillDatabase.MIGRATION_3_4
            )
            .addCallback(SinoDrillDatabase.FTS_CALLBACK)
            .build()

        try {
            val sensePreserved = db.userStateDao().getSenseState("s_bing_5175_01")
            val drillPreserved = db.userStateDao().getDrillState("d_gram_001")
            assertNotNull(sensePreserved)
            assertNotNull(drillPreserved)
            assertEquals(11.4, sensePreserved!!.stability, 1e-4)
            assertEquals(6.5, drillPreserved!!.stability, 1e-4)

            val packRepo = PackRepository(context, db, OkHttpClient(), json)
            packRepo.ensureCorePackSeeded()

            // Verify both bundled packs auto-seeded with zero mocks
            assertNotNull(db.contentDao().getInstalledPack("core-exam-v1"))
            assertNotNull(db.contentDao().getInstalledPack("extra-exam-v1"))
            assertEquals(250, db.contentDao().getAllPunctuationDrills().size)
            assertEquals(300, db.contentDao().getAllDictationDrills().size)

            // Verify StudyRepository builds Punctuation/Dictation queues & DailyWidgetSnapshot
            val pub = resolvePublicDir()
            val prefs = UserPreferencesRepository(context)
            val fsrs = FsrsEngine(json.decodeFromString<FsrsConfig>(pub.resolve("schema/fsrs_config.json").readText()))
            val studyRepo = StudyRepository(db, fsrs, prefs, json)

            val punctQueue = studyRepo.loadExamDrillQueue(ExerciseMode.PUNCTUATION_DRILL)
            assertTrue(punctQueue.queue.isNotEmpty())
            val dictProseQueue = studyRepo.loadExamDrillQueue(ExerciseMode.DICTATION_DRILL, genreFilter = "prose")
            assertTrue(dictProseQueue.queue.isNotEmpty())
            val snap = studyRepo.getDailyWidgetSnapshot(Instant.parse("2026-12-13T10:00:00Z"))
            assertNotNull(snap)
            assertTrue(snap!!.char.isNotEmpty())

            // Verify Empty-Grammar Wordbook Fallback (v1.2.1 §7.1)
            val shiciOnlyWb = db.contentDao().getAllWordbooks().firstOrNull { it.drillIdsJson == "[]" }
            if (shiciOnlyWb != null) {
                val grammarSession = studyRepo.loadSessionQueue(
                    wordbookId = shiciOnlyWb.wordbookId,
                    modeFilter = ExerciseMode.GRAMMAR_DRILL
                )
                assertTrue(grammarSession.autoSwitchedToGrammarWordbook)
                assertTrue(grammarSession.stats.queue.isNotEmpty())
                assertTrue(grammarSession.stats.queue.all { it.mode == ExerciseMode.GRAMMAR_DRILL })
            }

            // Verify Bookmark Stratification isolates Shuowen/sentence-less entries (v1.2.1 §7.5)
            val coreEntryWithSents = db.contentDao().getEntriesByPack("core-exam-v1").firstOrNull { e ->
                e.wordbookIdsJson != "[]"
            }
            if (coreEntryWithSents != null) {
                studyRepo.toggleBookmark("entry", coreEntryWithSents.entryId, "《测试篇目》")
            }
            db.contentDao().upsertEntries(
                listOf(
                    com.sinodrill.app.data.db.EntryEntity(
                        "e_shuowen_bookmark_test", "extra-shuowen-dict-v1", "亼", "shici", "人", "⿱亼",
                        "[]", "[]", "[]"
                    )
                )
            )
            studyRepo.toggleBookmark("entry", "e_shuowen_bookmark_test", null)
            val strat = studyRepo.getBookmarkStratification()
            assertEquals(1, strat.playableCount)
            assertEquals(1, strat.referenceOnlyCount)

            // v1.3.0: Verify translation_drills & culture_drills tables exist & extra-exam-v2 is NOT bundled
            assertEquals(0, db.contentDao().getAllTranslationDrills().size)
            assertEquals(0, db.contentDao().getAllCultureDrills().size)
            assertEquals(null, db.contentDao().getInstalledPack("extra-exam-v2"))

            // v1.3.0: Verify Learn -> Practice bridge writes Review(reps=1, stability=1.0) & study_learn log
            val firstCoreSense = db.contentDao().getCoreCurriculumSenses().firstOrNull()
            if (firstCoreSense != null) {
                studyRepo.commitStudyLearn("sense", firstCoreSense.senseId, "learn_tomorrow")
                val learnedState = db.userStateDao().getSenseState(firstCoreSense.senseId)
                assertNotNull(learnedState)
                assertEquals("Review", learnedState!!.state)
                assertEquals(1, learnedState.reps)
                assertEquals(1.0, learnedState.stability, 1e-4)
                assertTrue(db.userStateDao().getAllReviewLogs().any { it.exerciseMode == "study_learn" && it.targetId == firstCoreSense.senseId })
            }
            val bmQueue = studyRepo.loadBookmarkDrillQueue()
            assertTrue(bmQueue.none { it.entryId == "e_shuowen_bookmark_test" })
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }
}
