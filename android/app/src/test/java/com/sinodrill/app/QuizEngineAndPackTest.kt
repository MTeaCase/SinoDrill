package com.sinodrill.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sinodrill.app.core.graph.SenseGraphLayout
import com.sinodrill.app.core.model.EntriesShard
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.FsrsCardState
import com.sinodrill.app.core.model.GrammarDrillsShard
import com.sinodrill.app.core.model.PackManifest
import com.sinodrill.app.core.model.PackRegistry
import com.sinodrill.app.core.model.PassagesShard
import com.sinodrill.app.core.model.SealGlyphsShard
import com.sinodrill.app.core.model.Sense
import com.sinodrill.app.core.model.SentencesShard
import com.sinodrill.app.core.model.WordbooksShard
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.quiz.QuizEngine
import com.sinodrill.app.core.unicode.UnicodeSpan
import com.sinodrill.app.data.db.PassageEntity
import com.sinodrill.app.data.db.SenseStateEntity
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.pack.Sha256Util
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
        assertEquals(12, registry.packs.size)

        var totalEntries = 0
        var totalSenses = 0
        var totalSentences = 0
        var totalDrills = 0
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
                        assertTrue(wb.wordbooks.isNotEmpty())
                    }
                    "entries" -> {
                        val shardData = json.decodeFromString<EntriesShard>(raw)
                        totalEntries += shardData.entries.size
                        for (e in shardData.entries) {
                            totalSenses += e.senses.size
                        }
                    }
                    "sentences" -> {
                        val shardData = json.decodeFromString<SentencesShard>(raw)
                        totalSentences += shardData.sentences.size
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
                }
            }
        }

        assertEquals(274, totalEntries)
        assertEquals(933, totalSenses)
        assertEquals(2684, totalSentences)
        assertEquals(109, totalDrills)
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
}
