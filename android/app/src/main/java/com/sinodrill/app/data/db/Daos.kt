package com.sinodrill.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Dao
interface ContentDao {
    @Query("SELECT * FROM wordbooks ORDER BY orderIndex ASC")
    fun observeWordbooks(): Flow<List<WordbookEntity>>

    @Query("SELECT * FROM wordbooks ORDER BY orderIndex ASC")
    suspend fun getAllWordbooks(): List<WordbookEntity>

    @Query("SELECT * FROM wordbooks WHERE wordbookId = :wordbookId LIMIT 1")
    suspend fun getWordbook(wordbookId: String): WordbookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWordbooks(items: List<WordbookEntity>)

    @Query("DELETE FROM wordbooks WHERE packId = :packId")
    suspend fun deleteWordbooksByPack(packId: String)

    @Query("SELECT * FROM entries ORDER BY entryId ASC")
    fun observeEntries(): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries WHERE packId = :packId ORDER BY entryId ASC")
    fun observeEntriesByPack(packId: String): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries")
    suspend fun getAllEntries(): List<EntryEntity>

    @Query("SELECT * FROM entries WHERE packId = :packId")
    suspend fun getEntriesByPack(packId: String): List<EntryEntity>

    @Query("SELECT * FROM entries WHERE entryId = :entryId LIMIT 1")
    suspend fun getEntry(entryId: String): EntryEntity?

    @Query("SELECT * FROM entries WHERE entryId IN (:entryIds)")
    suspend fun getEntriesByIds(entryIds: List<String>): List<EntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntries(items: List<EntryEntity>)

    @Query("DELETE FROM entries WHERE packId = :packId")
    suspend fun deleteEntriesByPack(packId: String)

    @Query("SELECT * FROM senses")
    fun observeSenses(): Flow<List<SenseEntity>>

    @Query("SELECT * FROM senses")
    suspend fun getAllSenses(): List<SenseEntity>

    @Query("SELECT * FROM senses WHERE packId = :packId")
    fun observeSensesByPack(packId: String): Flow<List<SenseEntity>>

    @Query("SELECT * FROM senses WHERE packId = :packId")
    suspend fun getSensesByPack(packId: String): List<SenseEntity>

    @Query("SELECT COUNT(*) FROM senses")
    fun observeSensesCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM senses WHERE packId = :packId")
    fun observeSensesCountByPack(packId: String): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM senses s
        INNER JOIN entries e ON s.entryId = e.entryId
        WHERE e.wordbookIdsJson != '[]' AND e.wordbookIdsJson != ''
        """
    )
    fun observeCoreCurriculumSensesCount(): Flow<Int>

    @Query(
        """
        SELECT s.* FROM senses s
        INNER JOIN entries e ON s.entryId = e.entryId
        WHERE e.wordbookIdsJson != '[]' AND e.wordbookIdsJson != ''
        """
    )
    fun observeCoreCurriculumSenses(): Flow<List<SenseEntity>>

    @Query(
        """
        SELECT s.* FROM senses s
        INNER JOIN entries e ON s.entryId = e.entryId
        WHERE e.wordbookIdsJson != '[]' AND e.wordbookIdsJson != ''
        """
    )
    suspend fun getCoreCurriculumSenses(): List<SenseEntity>

    @Query("SELECT * FROM senses WHERE senseId = :senseId LIMIT 1")
    suspend fun getSense(senseId: String): SenseEntity?

    @Query("SELECT * FROM senses WHERE senseId IN (:senseIds)")
    suspend fun getSensesByIds(senseIds: List<String>): List<SenseEntity>

    @Query("SELECT * FROM senses WHERE entryId = :entryId")
    suspend fun getSensesByEntry(entryId: String): List<SenseEntity>

    @Query("SELECT * FROM senses WHERE entryId IN (:entryIds)")
    suspend fun getSensesByEntryIds(entryIds: List<String>): List<SenseEntity>

    @Query("SELECT * FROM senses WHERE conflictGroup = :conflictGroup")
    suspend fun getSensesByConflictGroup(conflictGroup: String): List<SenseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSenses(items: List<SenseEntity>)

    @Query("DELETE FROM senses WHERE packId = :packId")
    suspend fun deleteSensesByPack(packId: String)

    @Query("SELECT * FROM sentences WHERE senseId = :senseId")
    suspend fun getSentencesBySense(senseId: String): List<SentenceEntity>

    @Query("SELECT * FROM sentences WHERE entryId = :entryId")
    suspend fun getSentencesByEntry(entryId: String): List<SentenceEntity>

    @Query("SELECT * FROM sentences WHERE entryId IN (:entryIds)")
    suspend fun getSentencesByEntryIds(entryIds: List<String>): List<SentenceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSentences(items: List<SentenceEntity>)

    @Query("DELETE FROM sentences WHERE packId = :packId")
    suspend fun deleteSentencesByPack(packId: String)

    @Query("SELECT * FROM grammar_drills")
    suspend fun getAllGrammarDrills(): List<GrammarDrillEntity>

    @Query("SELECT * FROM grammar_drills WHERE drillId = :drillId LIMIT 1")
    suspend fun getGrammarDrill(drillId: String): GrammarDrillEntity?

    @Query("SELECT * FROM grammar_drills WHERE drillId IN (:drillIds)")
    suspend fun getGrammarDrillsByIds(drillIds: List<String>): List<GrammarDrillEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGrammarDrills(items: List<GrammarDrillEntity>)

    @Query("DELETE FROM grammar_drills WHERE packId = :packId")
    suspend fun deleteGrammarDrillsByPack(packId: String)

    @Query("SELECT * FROM punctuation_drills ORDER BY difficulty ASC, drillId ASC")
    suspend fun getAllPunctuationDrills(): List<PunctuationDrillEntity>

    @Query("SELECT * FROM punctuation_drills ORDER BY difficulty ASC, drillId ASC")
    fun observePunctuationDrills(): Flow<List<PunctuationDrillEntity>>

    @Query("SELECT COUNT(*) FROM punctuation_drills")
    fun observePunctuationDrillsCount(): Flow<Int>

    @Query("SELECT * FROM punctuation_drills WHERE drillId = :drillId LIMIT 1")
    suspend fun getPunctuationDrill(drillId: String): PunctuationDrillEntity?

    @Query("SELECT * FROM punctuation_drills WHERE drillId IN (:drillIds)")
    suspend fun getPunctuationDrillsByIds(drillIds: List<String>): List<PunctuationDrillEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPunctuationDrills(items: List<PunctuationDrillEntity>)

    @Query("DELETE FROM punctuation_drills WHERE packId = :packId")
    suspend fun deletePunctuationDrillsByPack(packId: String)

    @Query("SELECT * FROM dictation_drills ORDER BY difficulty ASC, drillId ASC")
    suspend fun getAllDictationDrills(): List<DictationDrillEntity>

    @Query("SELECT * FROM dictation_drills ORDER BY difficulty ASC, drillId ASC")
    fun observeDictationDrills(): Flow<List<DictationDrillEntity>>

    @Query("SELECT * FROM dictation_drills WHERE genre = :genre ORDER BY difficulty ASC, drillId ASC")
    suspend fun getDictationDrillsByGenre(genre: String): List<DictationDrillEntity>

    @Query("SELECT COUNT(*) FROM dictation_drills")
    fun observeDictationDrillsCount(): Flow<Int>

    @Query("SELECT * FROM dictation_drills WHERE drillId = :drillId LIMIT 1")
    suspend fun getDictationDrill(drillId: String): DictationDrillEntity?

    @Query("SELECT * FROM dictation_drills WHERE drillId IN (:drillIds)")
    suspend fun getDictationDrillsByIds(drillIds: List<String>): List<DictationDrillEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDictationDrills(items: List<DictationDrillEntity>)

    @Query("DELETE FROM dictation_drills WHERE packId = :packId")
    suspend fun deleteDictationDrillsByPack(packId: String)

    @Query("SELECT * FROM translation_drills ORDER BY difficulty ASC, drillId ASC")
    suspend fun getAllTranslationDrills(): List<TranslationDrillEntity>

    @Query("SELECT * FROM translation_drills ORDER BY difficulty ASC, drillId ASC")
    fun observeTranslationDrills(): Flow<List<TranslationDrillEntity>>

    @Query("SELECT COUNT(*) FROM translation_drills")
    fun observeTranslationDrillsCount(): Flow<Int>

    @Query("SELECT * FROM translation_drills WHERE drillId = :drillId LIMIT 1")
    suspend fun getTranslationDrill(drillId: String): TranslationDrillEntity?

    @Query("SELECT * FROM translation_drills WHERE drillId IN (:drillIds)")
    suspend fun getTranslationDrillsByIds(drillIds: List<String>): List<TranslationDrillEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTranslationDrills(items: List<TranslationDrillEntity>)

    @Query("DELETE FROM translation_drills WHERE packId = :packId")
    suspend fun deleteTranslationDrillsByPack(packId: String)

    @Query("SELECT * FROM culture_drills ORDER BY difficulty ASC, drillId ASC")
    suspend fun getAllCultureDrills(): List<CultureDrillEntity>

    @Query("SELECT * FROM culture_drills ORDER BY difficulty ASC, drillId ASC")
    fun observeCultureDrills(): Flow<List<CultureDrillEntity>>

    @Query("SELECT * FROM culture_drills WHERE category = :category ORDER BY difficulty ASC, drillId ASC")
    suspend fun getCultureDrillsByCategory(category: String): List<CultureDrillEntity>

    @Query("SELECT COUNT(*) FROM culture_drills")
    fun observeCultureDrillsCount(): Flow<Int>

    @Query("SELECT * FROM culture_drills WHERE drillId = :drillId LIMIT 1")
    suspend fun getCultureDrill(drillId: String): CultureDrillEntity?

    @Query("SELECT * FROM culture_drills WHERE drillId IN (:drillIds)")
    suspend fun getCultureDrillsByIds(drillIds: List<String>): List<CultureDrillEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCultureDrills(items: List<CultureDrillEntity>)

    @Query("DELETE FROM culture_drills WHERE packId = :packId")
    suspend fun deleteCultureDrillsByPack(packId: String)

    @Query("SELECT * FROM passages ORDER BY textbookVolume ASC, passageId ASC")
    fun observePassages(): Flow<List<PassageEntity>>

    @Query("SELECT * FROM passages ORDER BY textbookVolume ASC, passageId ASC")
    suspend fun getAllPassagesSnapshot(): List<PassageEntity>

    @Query("SELECT * FROM passages WHERE passageId = :passageId LIMIT 1")
    suspend fun getPassage(passageId: String): PassageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPassages(items: List<PassageEntity>)

    @Query("DELETE FROM passages WHERE packId = :packId")
    suspend fun deletePassagesByPack(packId: String)

    @Query("SELECT * FROM seal_glyphs WHERE glyphKey = :glyphKey LIMIT 1")
    suspend fun getSealGlyph(glyphKey: String): SealGlyphEntity?

    @Query("SELECT * FROM seal_glyphs")
    fun observeSealGlyphs(): Flow<List<SealGlyphEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSealGlyphs(items: List<SealGlyphEntity>)

    @Query("DELETE FROM seal_glyphs WHERE packId = :packId")
    suspend fun deleteSealGlyphsByPack(packId: String)

    @Query("SELECT * FROM installed_packs")
    fun observeInstalledPacks(): Flow<List<InstalledPackEntity>>

    @Query("SELECT * FROM installed_packs")
    suspend fun getInstalledPacks(): List<InstalledPackEntity>

    @Query("SELECT * FROM installed_packs WHERE packId = :packId LIMIT 1")
    suspend fun getInstalledPack(packId: String): InstalledPackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInstalledPack(pack: InstalledPackEntity)

    @Query("DELETE FROM installed_packs WHERE packId = :packId")
    suspend fun deleteInstalledPack(packId: String)

    @Query("SELECT * FROM installed_shards WHERE packId = :packId")
    suspend fun getInstalledShards(packId: String): List<InstalledShardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInstalledShards(items: List<InstalledShardEntity>)

    @Query("DELETE FROM installed_shards WHERE packId = :packId")
    suspend fun deleteInstalledShardsByPack(packId: String)

    @Query("SELECT COUNT(*) FROM lexicon_index")
    suspend fun countLexiconIndex(): Int

    @Query("SELECT COUNT(*) FROM lexicon_index")
    fun observeLexiconTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM lexicon_index WHERE sourceTier = 0")
    fun observeCoreLexiconCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM lexicon_index WHERE hasTextbookAlign = 1")
    fun observeTextbookLexiconCount(): Flow<Int>

    @Query("SELECT * FROM lexicon_index WHERE entryId IN (:entryIds)")
    suspend fun getLexiconByIds(entryIds: List<String>): List<LexiconIndexEntity>

    @Query(
        """
        SELECT * FROM lexicon_index
        WHERE char = :ch OR primaryTradForm = :ch OR tradForms LIKE '%' || :ch || '%'
        ORDER BY CASE WHEN char = :ch THEN 0 ELSE 1 END, sourceTier ASC, senseCount DESC
        LIMIT 12
        """
    )
    suspend fun findLexiconByExactChar(ch: String): List<LexiconIndexEntity>

    @RawQuery(observedEntities = [LexiconIndexEntity::class])
    suspend fun rawSearchLexicon(query: SupportSQLiteQuery): List<LexiconIndexEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLexiconIndex(items: List<LexiconIndexEntity>)

    @Query("DELETE FROM lexicon_index WHERE packId = :packId")
    suspend fun deleteLexiconIndexByPack(packId: String)

    @Query("SELECT COUNT(*) FROM wordbooks WHERE packId = :packId")
    suspend fun countWordbooksByPack(packId: String): Int

    @Query("SELECT COUNT(*) FROM entries WHERE packId = :packId")
    suspend fun countEntriesByPack(packId: String): Int

    @Query("SELECT COUNT(*) FROM sentences WHERE packId = :packId")
    suspend fun countSentencesByPack(packId: String): Int

    @Query("SELECT COUNT(*) FROM grammar_drills WHERE packId = :packId")
    suspend fun countGrammarDrillsByPack(packId: String): Int

    @Query("SELECT COUNT(*) FROM punctuation_drills WHERE packId = :packId")
    suspend fun countPunctuationDrillsByPack(packId: String): Int

    @Query("SELECT COUNT(*) FROM dictation_drills WHERE packId = :packId")
    suspend fun countDictationDrillsByPack(packId: String): Int

    @Query("SELECT COUNT(*) FROM translation_drills WHERE packId = :packId")
    suspend fun countTranslationDrillsByPack(packId: String): Int

    @Query("SELECT COUNT(*) FROM culture_drills WHERE packId = :packId")
    suspend fun countCultureDrillsByPack(packId: String): Int

    @Query("SELECT COUNT(*) FROM passages WHERE packId = :packId")
    suspend fun countPassagesByPack(packId: String): Int

    @Query("SELECT COUNT(*) FROM seal_glyphs WHERE packId = :packId")
    suspend fun countSealGlyphsByPack(packId: String): Int

    @Query("SELECT COUNT(*) FROM lexicon_index WHERE packId = :packId")
    suspend fun countLexiconIndexByPack(packId: String): Int
}

@Dao
interface UserStateDao {
    @Query("SELECT * FROM sense_states")
    fun observeSenseStates(): Flow<List<SenseStateEntity>>

    @Query("SELECT * FROM sense_states")
    suspend fun getAllSenseStates(): List<SenseStateEntity>

    @Query("SELECT * FROM sense_states WHERE senseId = :senseId LIMIT 1")
    suspend fun getSenseState(senseId: String): SenseStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSenseState(state: SenseStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSenseStates(states: List<SenseStateEntity>)

    @Query("DELETE FROM sense_states")
    suspend fun clearSenseStates()

    @Query("SELECT * FROM drill_states")
    fun observeDrillStates(): Flow<List<DrillStateEntity>>

    @Query("SELECT * FROM drill_states")
    suspend fun getAllDrillStates(): List<DrillStateEntity>

    @Query("SELECT * FROM drill_states WHERE drillId = :drillId LIMIT 1")
    suspend fun getDrillState(drillId: String): DrillStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDrillState(state: DrillStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDrillStates(states: List<DrillStateEntity>)

    @Query("DELETE FROM drill_states")
    suspend fun clearDrillStates()

    @Query("SELECT * FROM review_logs ORDER BY reviewedAtIso DESC")
    fun observeReviewLogs(): Flow<List<ReviewLogEntity>>

    @Query("SELECT * FROM review_logs")
    suspend fun getAllReviewLogs(): List<ReviewLogEntity>

    @Query("SELECT * FROM review_logs WHERE reviewedAtIso >= :sinceIso ORDER BY reviewedAtIso DESC")
    suspend fun getReviewLogsSince(sinceIso: String): List<ReviewLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReviewLog(log: ReviewLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReviewLogs(logs: List<ReviewLogEntity>)

    @Query("DELETE FROM review_logs")
    suspend fun clearReviewLogs()

    @Query("SELECT * FROM bookmarks ORDER BY createdAtIso DESC")
    fun observeBookmarks(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks")
    suspend fun getAllBookmarks(): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks WHERE targetType = :targetType AND targetId = :targetId LIMIT 1")
    suspend fun getBookmark(targetType: String, targetId: String): BookmarkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bookmark: BookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmarks(bookmarks: List<BookmarkEntity>)

    @Query("DELETE FROM bookmarks WHERE targetType = :targetType AND targetId = :targetId")
    suspend fun deleteBookmark(targetType: String, targetId: String)

    @Query("DELETE FROM bookmarks")
    suspend fun clearBookmarks()
}
