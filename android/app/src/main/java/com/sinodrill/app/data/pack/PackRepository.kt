package com.sinodrill.app.data.pack

import android.content.Context
import androidx.room.withTransaction
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.model.EntriesShard
import com.sinodrill.app.core.model.GrammarDrillsShard
import com.sinodrill.app.core.model.PackManifest
import com.sinodrill.app.core.model.PackRegistry
import com.sinodrill.app.core.model.PassagesShard
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.model.SealGlyphsShard
import com.sinodrill.app.core.model.SentencesShard
import com.sinodrill.app.core.model.ShardDescriptor
import com.sinodrill.app.core.model.WordbooksShard
import com.sinodrill.app.data.db.EntryEntity
import com.sinodrill.app.data.db.GrammarDrillEntity
import com.sinodrill.app.data.db.InstalledPackEntity
import com.sinodrill.app.data.db.InstalledShardEntity
import com.sinodrill.app.data.db.PassageEntity
import com.sinodrill.app.data.db.SealGlyphEntity
import com.sinodrill.app.data.db.SenseEntity
import com.sinodrill.app.data.db.SentenceEntity
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.db.WordbookEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

data class PackInstallProgress(
    val packId: String,
    val phase: String,
    val completedShards: Int,
    val totalShards: Int,
    val currentFile: String? = null
)

@Singleton
class PackRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: SinoDrillDatabase,
    private val okHttpClient: OkHttpClient,
    private val json: Json
) {
    private val contentDao = database.contentDao()

    fun observeInstalledPacks(): Flow<List<InstalledPackEntity>> = contentDao.observeInstalledPacks()

    fun loadBundledRegistry(): PackRegistry {
        val raw = context.assets.open("packs/registry.json").bufferedReader().use { it.readText() }
        return json.decodeFromString(raw)
    }

    suspend fun fetchRemoteOrBundledRegistry(): PackRegistry = withContext(Dispatchers.IO) {
        val url = "${BuildConfig.PACK_BASE_URL.trimEnd('/')}/registry.json"
        runCatching {
            val req = Request.Builder().url(url).get().build()
            okHttpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) error("HTTP ${res.code}")
                val body = res.body?.string() ?: error("Empty registry")
                json.decodeFromString<PackRegistry>(body)
            }
        }.getOrElse {
            loadBundledRegistry()
        }
    }

    fun hasLocalDevPackAsset(packId: String): Boolean {
        return runCatching {
            context.assets.list("packs/$packId")?.contains("manifest.json") == true
        }.getOrDefault(false)
    }

    suspend fun ensureCorePackSeeded(
        onProgress: (PackInstallProgress) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val registry = loadBundledRegistry()
        val coreItem = registry.packs.firstOrNull { it.packId == "core-exam-v1" }
            ?: error("registry.json 缺少 core-exam-v1")
        val existing = contentDao.getInstalledPack("core-exam-v1")
        if (existing != null && existing.version == coreItem.version) {
            return@withContext
        }
        installPackFromAssets(coreItem, verifySha256 = true, onProgress = onProgress)
    }

    suspend fun installPackFromAssets(
        registryItem: RegistryPackItem,
        verifySha256: Boolean = true,
        onProgress: (PackInstallProgress) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val packId = registryItem.packId
        val manifestAssetPath = "packs/${registryItem.manifestUrl.trimStart('/')}"
        onProgress(PackInstallProgress(packId, "manifest", 0, 1, "manifest.json"))

        val manifestBytes = context.assets.open(manifestAssetPath).use { input ->
            Sha256Util.readAndVerify(
                input,
                if (verifySha256) registryItem.manifestSha256 else null
            )
        }
        val manifest = json.decodeFromString<PackManifest>(manifestBytes.toString(Charsets.UTF_8))
        checkDependencies(manifest)

        val existingHashes = contentDao.getInstalledShards(packId).associate { it.file to it.sha256 }
        val changedShards = manifest.shards.filter {
            !existingHashes[it.file].equals(it.sha256, ignoreCase = true)
        }

        if (changedShards.isEmpty()) {
            contentDao.upsertInstalledPack(
                InstalledPackEntity(
                    packId = packId,
                    packType = manifest.packType,
                    title = manifest.title,
                    version = manifest.version,
                    installedAtIso = Instant.now().toString()
                )
            )
            return@withContext
        }

        val packDirPrefix = "packs/${registryItem.manifestUrl.removeSuffix("/manifest.json").trimStart('/')}"
        val loadedPayloads = changedShards.mapIndexed { idx, shard ->
            val shardAssetPath = "$packDirPrefix/${shard.file}"
            val rawBytes = context.assets.open(shardAssetPath).use { input ->
                Sha256Util.readAndVerify(input, if (verifySha256) shard.sha256 else null)
            }
            onProgress(
                PackInstallProgress(
                    packId = packId,
                    phase = "importing",
                    completedShards = idx + 1,
                    totalShards = changedShards.size,
                    currentFile = shard.file
                )
            )
            shard to rawBytes.toString(Charsets.UTF_8)
        }

        commitPackShards(manifest, changedShards.size == manifest.shards.size, loadedPayloads)
    }

    suspend fun installPackFromRemote(
        registryItem: RegistryPackItem,
        baseUrl: String = BuildConfig.PACK_BASE_URL,
        onProgress: (PackInstallProgress) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val packId = registryItem.packId
        val stagingDir = File(context.cacheDir, "pack_staging/$packId")
        if (stagingDir.exists()) stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        try {
            val cleanBase = baseUrl.trimEnd('/')
            val manifestUrl = resolveUrl(cleanBase, registryItem.manifestUrl)
            onProgress(PackInstallProgress(packId, "manifest", 0, 1, "manifest.json"))

            val manifestBytes = downloadAndVerifyBytes(manifestUrl, registryItem.manifestSha256)
            val manifest = json.decodeFromString<PackManifest>(manifestBytes.toString(Charsets.UTF_8))
            checkDependencies(manifest)

            val existingHashes = contentDao.getInstalledShards(packId).associate { it.file to it.sha256 }
            val changedShards = manifest.shards.filter {
                !existingHashes[it.file].equals(it.sha256, ignoreCase = true)
            }

            if (changedShards.isEmpty()) {
                contentDao.upsertInstalledPack(
                    InstalledPackEntity(
                        packId = packId,
                        packType = manifest.packType,
                        title = manifest.title,
                        version = manifest.version,
                        installedAtIso = Instant.now().toString()
                    )
                )
                return@withContext
            }

            val packRelDir = registryItem.manifestUrl.removeSuffix("/manifest.json").trimStart('/')
            val payloads = ArrayList<Pair<ShardDescriptor, String>>(changedShards.size)

            changedShards.forEachIndexed { idx, shard ->
                val shardUrl = resolveUrl(cleanBase, "$packRelDir/${shard.file}")
                val shardBytes = downloadAndVerifyBytes(shardUrl, shard.sha256)
                val stagedFile = File(stagingDir, shard.file.replace("/", "_"))
                stagedFile.writeBytes(shardBytes)
                payloads.add(shard to stagedFile.readText(Charsets.UTF_8))
                onProgress(
                    PackInstallProgress(
                        packId = packId,
                        phase = "downloading",
                        completedShards = idx + 1,
                        totalShards = changedShards.size,
                        currentFile = shard.file
                    )
                )
            }

            onProgress(
                PackInstallProgress(
                    packId = packId,
                    phase = "committing",
                    completedShards = changedShards.size,
                    totalShards = changedShards.size
                )
            )
            commitPackShards(manifest, changedShards.size == manifest.shards.size, payloads)
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    suspend fun uninstallPack(packId: String) = withContext(Dispatchers.IO) {
        require(packId != "core-exam-v1") { "核心离线包 core-exam-v1 不可卸载" }
        database.withTransaction {
            // Only remove pack-owned content tables; NEVER delete user FSRS states/logs/bookmarks!
            contentDao.deleteWordbooksByPack(packId)
            contentDao.deleteEntriesByPack(packId)
            contentDao.deleteSensesByPack(packId)
            contentDao.deleteSentencesByPack(packId)
            contentDao.deleteGrammarDrillsByPack(packId)
            contentDao.deletePassagesByPack(packId)
            contentDao.deleteSealGlyphsByPack(packId)
            contentDao.deleteInstalledShardsByPack(packId)
            contentDao.deleteInstalledPack(packId)
        }
    }

    private suspend fun checkDependencies(manifest: PackManifest) {
        if (manifest.dependencies.isEmpty()) return
        val installedIds = contentDao.getInstalledPacks().map { it.packId }.toHashSet()
        for (dep in manifest.dependencies) {
            require(dep in installedIds) { "请先安装前置依赖包：$dep" }
        }
    }

    private fun downloadAndVerifyBytes(url: String, expectedSha256: String): ByteArray {
        val req = Request.Builder().url(url).get().build()
        okHttpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("下载失败 (${res.code}): $url")
            val body = res.body ?: error("空响应体: $url")
            return Sha256Util.readAndVerify(body.byteStream(), expectedSha256)
        }
    }

    private fun resolveUrl(base: String, relOrAbs: String): String {
        return if (relOrAbs.startsWith("http://", ignoreCase = true) ||
            relOrAbs.startsWith("https://", ignoreCase = true)
        ) {
            relOrAbs
        } else {
            "$base/${relOrAbs.trimStart('/')}"
        }
    }

    private suspend fun commitPackShards(
        manifest: PackManifest,
        isFullReplace: Boolean,
        payloads: List<Pair<ShardDescriptor, String>>
    ) {
        val packId = manifest.packId
        val changedKinds = payloads.map { it.first.kind }.toHashSet()

        database.withTransaction {
            if ("wordbooks" in changedKinds) contentDao.deleteWordbooksByPack(packId)
            if ("entries" in changedKinds && isFullReplace) {
                contentDao.deleteEntriesByPack(packId)
                contentDao.deleteSensesByPack(packId)
            }
            if ("sentences" in changedKinds && isFullReplace) {
                contentDao.deleteSentencesByPack(packId)
            }
            if ("grammar_drills" in changedKinds) contentDao.deleteGrammarDrillsByPack(packId)
            if ("passages" in changedKinds) contentDao.deletePassagesByPack(packId)
            if ("glyphs_seal" in changedKinds) contentDao.deleteSealGlyphsByPack(packId)

            for ((shard, rawJson) in payloads) {
                when (shard.kind) {
                    "wordbooks" -> {
                        val parsed = json.decodeFromString<WordbooksShard>(rawJson)
                        contentDao.upsertWordbooks(
                            parsed.wordbooks.map { w ->
                                WordbookEntity(
                                    wordbookId = w.wordbookId,
                                    packId = packId,
                                    title = w.title,
                                    stage = w.stage,
                                    kind = w.kind,
                                    textbookVolume = w.textbookVolume,
                                    description = w.description,
                                    orderIndex = w.order,
                                    entryIdsJson = json.encodeToString(w.entryIds),
                                    drillIdsJson = json.encodeToString(w.drillIds)
                                )
                            }
                        )
                    }
                    "entries" -> {
                        val parsed = json.decodeFromString<EntriesShard>(rawJson)
                        val entryEntities = ArrayList<EntryEntity>(parsed.entries.size)
                        val senseEntities = ArrayList<SenseEntity>()
                        for (e in parsed.entries) {
                            entryEntities.add(
                                EntryEntity(
                                    entryId = e.entryId,
                                    packId = packId,
                                    char = e.char,
                                    category = e.category,
                                    radical = e.radical,
                                    idsDecomposition = e.idsDecomposition,
                                    stageTagsJson = json.encodeToString(e.stageTags),
                                    wordbookIdsJson = json.encodeToString(e.wordbookIds),
                                    etymologyBranchesJson = json.encodeToString(e.etymologyBranches)
                                )
                            )
                            for (s in e.senses) {
                                senseEntities.add(
                                    SenseEntity(
                                        senseId = s.senseId,
                                        entryId = e.entryId,
                                        branchId = s.branchId,
                                        packId = packId,
                                        tradForm = s.tradForm,
                                        pinyin = s.pinyin,
                                        pos = s.pos,
                                        gloss = s.gloss,
                                        textbookGlossAlign = s.textbookGlossAlign,
                                        mnemonicTip = s.mnemonicTip,
                                        conflictGroup = s.conflictGroup,
                                        verified = s.verified,
                                        stageTagsJson = json.encodeToString(s.stageTags),
                                        grammarTagsJson = json.encodeToString(s.grammarTags),
                                        extraDistractorsJson = json.encodeToString(s.extraDistractors)
                                    )
                                )
                            }
                        }
                        contentDao.upsertEntries(entryEntities)
                        contentDao.upsertSenses(senseEntities)
                    }
                    "sentences" -> {
                        val parsed = json.decodeFromString<SentencesShard>(rawJson)
                        contentDao.upsertSentences(
                            parsed.sentences.map { s ->
                                SentenceEntity(
                                    sentenceId = s.sentenceId,
                                    entryId = s.entryId,
                                    senseId = s.senseId,
                                    packId = packId,
                                    text = s.text,
                                    targetStart = s.targetSpan.getOrElse(0) { 0 },
                                    targetEnd = s.targetSpan.getOrElse(1) { 1 },
                                    translation = s.translation,
                                    sourceWork = s.source.work,
                                    sourceAuthor = s.source.author,
                                    sourceDynasty = s.source.dynasty,
                                    textbookVolume = s.source.textbookVolume,
                                    isTextbook = s.source.isTextbook,
                                    contextPinyinJson = json.encodeToString(s.contextPinyin),
                                    ttsText = s.ttsText,
                                    audioKey = s.audioKey,
                                    verified = s.verified,
                                    stageTagsJson = json.encodeToString(s.stageTags),
                                    grammarTagsJson = json.encodeToString(s.grammarTags)
                                )
                            }
                        )
                    }
                    "grammar_drills" -> {
                        val parsed = json.decodeFromString<GrammarDrillsShard>(rawJson)
                        contentDao.upsertGrammarDrills(
                            parsed.drills.map { d ->
                                GrammarDrillEntity(
                                    drillId = d.drillId,
                                    packId = packId,
                                    drillType = d.drillType,
                                    subType = d.subType,
                                    promptSentence = d.promptSentence,
                                    highlightStart = d.highlightSpan.getOrElse(0) { 0 },
                                    highlightEnd = d.highlightSpan.getOrElse(1) { 1 },
                                    sourceWork = d.sourceWork,
                                    question = d.question,
                                    choicesJson = json.encodeToString(d.choices),
                                    explanation = d.explanation,
                                    ttsText = d.ttsText,
                                    audioKey = d.audioKey,
                                    entryId = d.entryId,
                                    contextPinyinJson = json.encodeToString(d.contextPinyin),
                                    stageTagsJson = json.encodeToString(d.stageTags),
                                    verified = d.verified
                                )
                            }
                        )
                    }
                    "passages" -> {
                        val parsed = json.decodeFromString<PassagesShard>(rawJson)
                        contentDao.upsertPassages(
                            parsed.passages.map { p ->
                                PassageEntity(
                                    passageId = p.passageId,
                                    packId = packId,
                                    textbookVolume = p.textbookVolume,
                                    stage = p.stage,
                                    title = p.title,
                                    author = p.author,
                                    dynasty = p.dynasty,
                                    unitTitle = p.unitTitle,
                                    backgroundNote = p.backgroundNote,
                                    paragraphsJson = json.encodeToString(p.paragraphs)
                                )
                            }
                        )
                    }
                    "glyphs_seal" -> {
                        val parsed = json.decodeFromString<SealGlyphsShard>(rawJson)
                        contentDao.upsertSealGlyphs(
                            parsed.glyphs.entries.map { (key, g) ->
                                SealGlyphEntity(
                                    glyphKey = key,
                                    packId = packId,
                                    char = g.char,
                                    tradForm = g.tradForm,
                                    pathD = g.pathD,
                                    unicodeSeal = g.unicodeSeal
                                )
                            }
                        )
                    }
                }
            }

            contentDao.deleteInstalledShardsByPack(packId)
            contentDao.upsertInstalledShards(
                manifest.shards.map { s ->
                    InstalledShardEntity(
                        packId = packId,
                        file = s.file,
                        kind = s.kind,
                        sha256 = s.sha256,
                        sizeBytes = s.sizeBytes
                    )
                }
            )
            contentDao.upsertInstalledPack(
                InstalledPackEntity(
                    packId = packId,
                    packType = manifest.packType,
                    title = manifest.title,
                    version = manifest.version,
                    installedAtIso = Instant.now().toString()
                )
            )
        }
    }
}
