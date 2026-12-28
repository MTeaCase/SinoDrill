package com.sinodrill.app.data.pack

import android.content.Context
import androidx.room.withTransaction
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.model.CultureDrillsShard
import com.sinodrill.app.core.model.DictationDrillsShard
import com.sinodrill.app.core.model.EntriesShard
import com.sinodrill.app.core.model.Entry
import com.sinodrill.app.core.model.EtymologyBranch
import com.sinodrill.app.core.model.GrammarDrillsShard
import com.sinodrill.app.core.model.PackManifest
import com.sinodrill.app.core.model.PackRegistry
import com.sinodrill.app.core.model.PassagesShard
import com.sinodrill.app.core.model.PunctuationDrillsShard
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.model.SealGlyphsShard
import com.sinodrill.app.core.model.Sense
import com.sinodrill.app.core.model.SentencesShard
import com.sinodrill.app.core.model.ShardDescriptor
import com.sinodrill.app.core.model.TranslationDrillsShard
import com.sinodrill.app.core.model.WordbooksShard
import com.sinodrill.app.core.unicode.PinyinNormalizer
import com.sinodrill.app.core.unicode.UnicodeSpan
import com.sinodrill.app.data.db.CultureDrillEntity
import com.sinodrill.app.data.db.DictationDrillEntity
import com.sinodrill.app.data.db.EntryEntity
import com.sinodrill.app.data.db.GrammarDrillEntity
import com.sinodrill.app.data.db.InstalledPackEntity
import com.sinodrill.app.data.db.InstalledShardEntity
import com.sinodrill.app.data.db.LexiconIndexEntity
import com.sinodrill.app.data.db.PassageEntity
import com.sinodrill.app.data.db.PunctuationDrillEntity
import com.sinodrill.app.data.db.SealGlyphEntity
import com.sinodrill.app.data.db.SenseEntity
import com.sinodrill.app.data.db.SentenceEntity
import com.sinodrill.app.data.db.SinoDrillDatabase
import com.sinodrill.app.data.db.TranslationDrillEntity
import com.sinodrill.app.data.db.WordbookEntity
import com.sinodrill.app.widget.WidgetRefreshHelper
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

    companion object {
        private val PACK_ID_REGEX = Regex("^[a-z0-9]+(?:-[a-z0-9]+)*$")
        private val SAFE_REL_PATH_REGEX = Regex("^[a-zA-Z0-9._/-]+$")
        val ALLOWED_PACK_HOSTS = setOf(
            "sinodrill-cdn.mteacase.dpdns.org",
            "sinodrill-edge.mteacase.dpdns.org",
            "gitee.com",
            "github.com"
        )

        fun validatePackId(packId: String): String {
            require(packId.length in 1..64 && PACK_ID_REGEX.matches(packId)) {
                "非法的资源包标识"
            }
            return packId
        }

        fun validateRelativePath(path: String): String {
            val cleaned = path.trimStart('/')
            require(
                cleaned.isNotEmpty() &&
                    !cleaned.contains("..") &&
                    !cleaned.contains('\\') &&
                    !cleaned.contains('?') &&
                    !cleaned.contains('#') &&
                    SAFE_REL_PATH_REGEX.matches(cleaned)
            ) {
                "非法的资源包文件路径"
            }
            return cleaned
        }

        fun isAllowedHttpsUrl(url: String): Boolean {
            return runCatching {
                val uri = java.net.URI(url)
                uri.scheme.equals("https", ignoreCase = true) &&
                    uri.host?.lowercase(java.util.Locale.US) in ALLOWED_PACK_HOSTS
            }.getOrDefault(false)
        }

        fun compareSemVer(a: String, b: String): Int {
            fun parse(v: String): List<Int> = v.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore("-")
                .substringBefore("+")
                .split(".")
                .map { it.toIntOrNull() ?: 0 }
            val pa = parse(a)
            val pb = parse(b)
            val maxLen = maxOf(pa.size, pb.size, 3)
            for (i in 0 until maxLen) {
                val ai = pa.getOrElse(i) { 0 }
                val bi = pb.getOrElse(i) { 0 }
                if (ai != bi) return ai.compareTo(bi)
            }
            return 0
        }

        fun checkMinAppVersion(
            minAppVersion: String,
            currentAppVersion: String = BuildConfig.VERSION_NAME
        ) {
            val required = minAppVersion.trim()
            if (required.isEmpty()) return
            require(compareSemVer(currentAppVersion, required) >= 0) {
                "该数据包需要应用版本 $required 及以上（当前为 $currentAppVersion），请先更新应用后再安装"
            }
        }
    }

    private fun resolveSafeChild(rootDir: File, relativeName: String): File {
        val rootCanonical = rootDir.canonicalFile
        val child = File(rootCanonical, relativeName).canonicalFile
        require(child.path.startsWith(rootCanonical.path + File.separator)) {
            "检测到非法路径访问"
        }
        return child
    }

    fun candidatePackBaseUrls(overrideBaseUrl: String? = null): List<String> {
        if (!overrideBaseUrl.isNullOrBlank()) {
            val cleaned = overrideBaseUrl.trimEnd('/')
            require(isAllowedHttpsUrl(cleaned)) { "不支持的词库下载域名" }
            return listOf(cleaned)
        }
        return listOf(
            BuildConfig.PACK_CDN_BASE_URL.trimEnd('/'),
            BuildConfig.PACK_BASE_URL.trimEnd('/')
        ).filter { isAllowedHttpsUrl(it) }.distinct()
    }

    suspend fun fetchRemoteOrBundledRegistry(): PackRegistry = withContext(Dispatchers.IO) {
        for (base in candidatePackBaseUrls()) {
            val url = "$base/registry.json"
            val remote = runCatching {
                val req = Request.Builder().url(url).get().build()
                okHttpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("HTTP ${res.code}")
                    val body = res.body?.string() ?: error("Empty registry")
                    json.decodeFromString<PackRegistry>(body)
                }
            }.getOrNull()
            if (remote != null) return@withContext remote
        }
        loadBundledRegistry()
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
        val coreMissingRows = contentDao.countWordbooksByPack("core-exam-v1") == 0 ||
            contentDao.countEntriesByPack("core-exam-v1") == 0 ||
            contentDao.countSentencesByPack("core-exam-v1") == 0
        if (existing != null && existing.version == coreItem.version && !coreMissingRows) {
            if (contentDao.countLexiconIndex() == 0) {
                rebuildLexiconIndexFromDatabase()
            }
        } else {
            installPackFromAssets(coreItem, verifySha256 = true, force = coreMissingRows, onProgress = onProgress)
        }

        // v1.2+: auto-import any additional bundled packs (e.g. extra-exam-v1) if bundled in APK assets
        for (bundledItem in registry.packs) {
            if (!bundledItem.bundled || bundledItem.packId == "core-exam-v1") continue
            if (!hasLocalDevPackAsset(bundledItem.packId)) continue
            val existingExtra = contentDao.getInstalledPack(bundledItem.packId)
            val missingExpectedRows = hasMissingPreviewKinds(bundledItem)
            if (existingExtra == null || existingExtra.version != bundledItem.version || missingExpectedRows) {
                installPackFromAssets(
                    registryItem = bundledItem,
                    verifySha256 = true,
                    force = missingExpectedRows,
                    onProgress = onProgress
                )
            }
        }
        WidgetRefreshHelper.refreshAsync(context)
    }

    private suspend fun countRowsForKind(packId: String, kind: String): Int = when (kind) {
        "wordbooks" -> contentDao.countWordbooksByPack(packId)
        "entries" -> contentDao.countEntriesByPack(packId)
        "sentences" -> contentDao.countSentencesByPack(packId)
        "grammar_drills" -> contentDao.countGrammarDrillsByPack(packId)
        "punctuation_drills" -> contentDao.countPunctuationDrillsByPack(packId)
        "dictation_drills" -> contentDao.countDictationDrillsByPack(packId)
        "translation_drills" -> contentDao.countTranslationDrillsByPack(packId)
        "culture_drills" -> contentDao.countCultureDrillsByPack(packId)
        "passages" -> contentDao.countPassagesByPack(packId)
        "glyphs_seal" -> contentDao.countSealGlyphsByPack(packId)
        else -> 0
    }

    private suspend fun deleteRowsForKind(packId: String, kind: String) {
        when (kind) {
            "wordbooks" -> contentDao.deleteWordbooksByPack(packId)
            "entries" -> {
                val db = database.openHelper.writableDatabase
                db.execSQL(
                    "DELETE FROM lexicon_fts WHERE entryId IN (SELECT entryId FROM lexicon_index WHERE packId = ?)",
                    arrayOf(packId)
                )
                contentDao.deleteLexiconIndexByPack(packId)
                contentDao.deleteEntriesByPack(packId)
                contentDao.deleteSensesByPack(packId)
            }
            "sentences" -> contentDao.deleteSentencesByPack(packId)
            "grammar_drills" -> contentDao.deleteGrammarDrillsByPack(packId)
            "punctuation_drills" -> contentDao.deletePunctuationDrillsByPack(packId)
            "dictation_drills" -> contentDao.deleteDictationDrillsByPack(packId)
            "translation_drills" -> contentDao.deleteTranslationDrillsByPack(packId)
            "culture_drills" -> contentDao.deleteCultureDrillsByPack(packId)
            "passages" -> contentDao.deletePassagesByPack(packId)
            "glyphs_seal" -> contentDao.deleteSealGlyphsByPack(packId)
        }
    }

    private fun expectedCountForKind(counts: com.sinodrill.app.core.model.PackCounts, kind: String): Int =
        when (kind) {
            "wordbooks" -> counts.wordbooks
            "entries" -> counts.entries
            "sentences" -> counts.sentences
            "grammar_drills" -> counts.grammarDrills
            "punctuation_drills" -> counts.punctuationDrills
            "dictation_drills" -> counts.dictationDrills
            "translation_drills" -> counts.translationDrills
            "culture_drills" -> counts.cultureDrills
            "passages" -> counts.passages
            "glyphs_seal" -> counts.sealGlyphs
            else -> 0
        }

    private suspend fun hasMissingPreviewKinds(item: RegistryPackItem): Boolean {
        val cp = item.countsPreview
        val packId = item.packId
        if (cp != null) {
            if (cp.wordbooks > 0 && contentDao.countWordbooksByPack(packId) == 0) return true
            if (cp.entries > 0 && contentDao.countEntriesByPack(packId) == 0) return true
            if (cp.sentences > 0 && contentDao.countSentencesByPack(packId) == 0) return true
            if (cp.grammarDrills > 0 && contentDao.countGrammarDrillsByPack(packId) == 0) return true
            if (cp.punctuationDrills > 0 && contentDao.countPunctuationDrillsByPack(packId) == 0) return true
            if (cp.dictationDrills > 0 && contentDao.countDictationDrillsByPack(packId) == 0) return true
            if (cp.translationDrills > 0 && contentDao.countTranslationDrillsByPack(packId) == 0) return true
            if (cp.cultureDrills > 0 && contentDao.countCultureDrillsByPack(packId) == 0) return true
            if (cp.passages > 0 && contentDao.countPassagesByPack(packId) == 0) return true
            if (cp.sealGlyphs > 0 && contentDao.countSealGlyphsByPack(packId) == 0) return true
        }
        val installedShards = contentDao.getInstalledShards(packId)
        for (kind in installedShards.map { it.kind }.distinct()) {
            if (kind in setOf(
                    "wordbooks", "entries", "sentences", "grammar_drills",
                    "punctuation_drills", "dictation_drills", "translation_drills",
                    "culture_drills", "passages", "glyphs_seal"
                ) && countRowsForKind(packId, kind) == 0
            ) {
                return true
            }
        }
        return false
    }

    private suspend fun detectMissingShardKinds(packId: String, manifest: PackManifest): Set<String> {
        val missing = LinkedHashSet<String>()
        for (kind in manifest.shards.map { it.kind }.distinct()) {
            val expected = expectedCountForKind(manifest.counts, kind)
            val actual = countRowsForKind(packId, kind)
            if (expected > 0 && actual == 0) {
                missing.add(kind)
            } else if (expected == 0 && actual == 0 && manifest.shards.any { it.kind == kind && (it.itemCount ?: 0) > 0 }) {
                missing.add(kind)
            }
        }
        return missing
    }

    suspend fun rebuildLexiconIndexFromDatabase() = withContext(Dispatchers.IO) {
        database.withTransaction {
            val entries = contentDao.getAllEntries()
            if (entries.isEmpty()) return@withTransaction
            val sensesByEntry = contentDao.getAllSenses().groupBy { it.entryId }
            val db = database.openHelper.writableDatabase
            db.execSQL("DELETE FROM lexicon_fts")
            val indexRows = ArrayList<LexiconIndexEntity>(entries.size)
            for (e in entries) {
                val branches = json.decodeFromString<List<EtymologyBranch>>(e.etymologyBranchesJson)
                val senses = sensesByEntry[e.entryId].orEmpty()
                indexRows.add(
                    buildLexiconIndexEntity(
                        entryId = e.entryId,
                        packId = e.packId,
                        char = e.char,
                        category = e.category,
                        radical = e.radical,
                        branches = branches,
                        senses = senses
                    )
                )
            }
            indexRows.chunked(400).forEach { chunk ->
                contentDao.upsertLexiconIndex(chunk)
            }
            insertFtsRows(indexRows)
        }
    }

    suspend fun installPackFromAssets(
        registryItem: RegistryPackItem,
        verifySha256: Boolean = true,
        force: Boolean = false,
        appVersion: String = BuildConfig.VERSION_NAME,
        onProgress: (PackInstallProgress) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val packId = validatePackId(registryItem.packId)
        checkMinAppVersion(registryItem.minAppVersion, appVersion)
        val manifestRel = validateRelativePath(registryItem.manifestUrl)
        val manifestAssetPath = "packs/$manifestRel"
        onProgress(PackInstallProgress(packId, "manifest", 0, 1, "manifest.json"))

        val manifestBytes = context.assets.open(manifestAssetPath).use { input ->
            Sha256Util.readAndVerify(
                input,
                if (verifySha256) registryItem.manifestSha256 else null,
                maxBytes = 2L * 1024L * 1024L
            )
        }
        val manifest = json.decodeFromString<PackManifest>(manifestBytes.toString(Charsets.UTF_8))
        checkMinAppVersion(manifest.minAppVersion, appVersion)
        checkDependencies(manifest)

        val existingShards = contentDao.getInstalledShards(packId)
        val existingHashes = existingShards.associate { it.file to it.sha256 }
        val newFiles = manifest.shards.map { it.file }.toHashSet()
        val newKinds = manifest.shards.map { it.kind }.toHashSet()
        val removedShards = existingShards.filter { it.file !in newFiles }
        val removedKinds = removedShards.map { it.kind }.toHashSet()
        val missingKinds = detectMissingShardKinds(packId, manifest)
        val kindsNeedingFullReload = if (force) newKinds else (missingKinds + (removedKinds intersect newKinds))

        val changedShards = manifest.shards.filter { shard ->
            force ||
                shard.kind in kindsNeedingFullReload ||
                !existingHashes[shard.file].equals(shard.sha256, ignoreCase = true)
        }

        if (changedShards.isEmpty() && removedKinds.isEmpty()) {
            contentDao.upsertInstalledPack(
                InstalledPackEntity(
                    packId = packId,
                    packType = manifest.packType,
                    title = manifest.title,
                    version = manifest.version,
                    installedAtIso = Instant.now().toString()
                )
            )
            if (contentDao.countLexiconIndex() == 0) {
                rebuildLexiconIndexFromDatabase()
            }
            return@withContext
        }

        val packDirPrefix = "packs/${manifestRel.removeSuffix("/manifest.json")}"
        val stagingRoot = File(context.cacheDir, "pack_staging").apply { mkdirs() }
        val stagingDir = resolveSafeChild(stagingRoot, packId)
        if (stagingDir.exists()) stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        try {
            val stagedPayloads = changedShards.mapIndexed { idx, shard ->
                val safeShardFile = validateRelativePath(shard.file)
                val shardAssetPath = "$packDirPrefix/$safeShardFile"
                val stagedFile = resolveSafeChild(stagingDir, safeShardFile.replace("/", "_"))
                context.assets.open(shardAssetPath).use { input ->
                    Sha256Util.streamAndVerifyToFile(
                        inputStream = input,
                        targetFile = stagedFile,
                        expectedSha256Hex = if (verifySha256) shard.sha256 else null,
                        maxBytes = Sha256Util.MAX_SHARD_SIZE_BYTES
                    )
                }
                onProgress(
                    PackInstallProgress(
                        packId = packId,
                        phase = "importing",
                        completedShards = idx + 1,
                        totalShards = changedShards.size,
                        currentFile = safeShardFile
                    )
                )
                shard to stagedFile
            }

            commitPackShards(
                manifest = manifest,
                isFullReplace = force || changedShards.size == manifest.shards.size,
                payloads = stagedPayloads,
                removedKindsToClear = removedKinds - newKinds,
                reloadedKindsToClear = kindsNeedingFullReload
            )
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    suspend fun installPackFromRemote(
        registryItem: RegistryPackItem,
        baseUrl: String? = null,
        force: Boolean = false,
        appVersion: String = BuildConfig.VERSION_NAME,
        onProgress: (PackInstallProgress) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val packId = validatePackId(registryItem.packId)
        checkMinAppVersion(registryItem.minAppVersion, appVersion)
        val manifestRel = validateRelativePath(registryItem.manifestUrl)
        val bases = candidatePackBaseUrls(baseUrl)
        var lastError: Throwable? = null

        for (candidateBase in bases) {
            val stagingRoot = File(context.cacheDir, "pack_staging").apply { mkdirs() }
            val stagingDir = resolveSafeChild(stagingRoot, packId)
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            stagingDir.mkdirs()

            try {
                val manifestUrl = resolveUrl(candidateBase, manifestRel)
                onProgress(PackInstallProgress(packId, "manifest", 0, 1, "manifest.json"))

                val manifestBytes = downloadAndVerifyBytes(manifestUrl, registryItem.manifestSha256)
                val manifest = json.decodeFromString<PackManifest>(manifestBytes.toString(Charsets.UTF_8))
                checkMinAppVersion(manifest.minAppVersion, appVersion)
                checkDependencies(manifest)

                val existingShards = contentDao.getInstalledShards(packId)
                val existingHashes = existingShards.associate { it.file to it.sha256 }
                val newFiles = manifest.shards.map { it.file }.toHashSet()
                val newKinds = manifest.shards.map { it.kind }.toHashSet()
                val removedShards = existingShards.filter { it.file !in newFiles }
                val removedKinds = removedShards.map { it.kind }.toHashSet()
                val missingKinds = detectMissingShardKinds(packId, manifest)
                val kindsNeedingFullReload = if (force) newKinds else (missingKinds + (removedKinds intersect newKinds))

                val changedShards = manifest.shards.filter { shard ->
                    force ||
                        shard.kind in kindsNeedingFullReload ||
                        !existingHashes[shard.file].equals(shard.sha256, ignoreCase = true)
                }

                if (changedShards.isEmpty() && removedKinds.isEmpty()) {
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

                val packRelDir = manifestRel.removeSuffix("/manifest.json")
                val payloads = ArrayList<Pair<ShardDescriptor, File>>(changedShards.size)

                changedShards.forEachIndexed { idx, shard ->
                    val safeShardFile = validateRelativePath(shard.file)
                    val shardUrl = resolveUrl(candidateBase, "$packRelDir/$safeShardFile")
                    val stagedFile = resolveSafeChild(stagingDir, safeShardFile.replace("/", "_"))
                    val maxCap = if (shard.sizeBytes > 0L) {
                        minOf(shard.sizeBytes, Sha256Util.MAX_SHARD_SIZE_BYTES)
                    } else {
                        Sha256Util.MAX_SHARD_SIZE_BYTES
                    }
                    downloadAndVerifyToFile(shardUrl, shard.sha256, stagedFile, maxCap)
                    payloads.add(shard to stagedFile)
                    onProgress(
                        PackInstallProgress(
                            packId = packId,
                            phase = "downloading",
                            completedShards = idx + 1,
                            totalShards = changedShards.size,
                            currentFile = safeShardFile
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
                commitPackShards(
                    manifest = manifest,
                    isFullReplace = force || changedShards.size == manifest.shards.size,
                    payloads = payloads,
                    removedKindsToClear = removedKinds - newKinds,
                    reloadedKindsToClear = kindsNeedingFullReload
                )
                return@withContext
            } catch (t: Throwable) {
                lastError = t
            } finally {
                stagingDir.deleteRecursively()
            }
        }
        throw (lastError ?: IllegalStateException("数据包下载失败: $packId"))
    }

    suspend fun uninstallPack(packId: String) = withContext(Dispatchers.IO) {
        require(packId != "core-exam-v1") { "核心离线包 core-exam-v1 不可卸载" }
        database.withTransaction {
            // Only remove pack-owned content tables; NEVER delete user FSRS states/logs/bookmarks!
            val db = database.openHelper.writableDatabase
            db.execSQL(
                "DELETE FROM lexicon_fts WHERE entryId IN (SELECT entryId FROM lexicon_index WHERE packId = ?)",
                arrayOf(packId)
            )
            contentDao.deleteLexiconIndexByPack(packId)
            contentDao.deleteWordbooksByPack(packId)
            contentDao.deleteEntriesByPack(packId)
            contentDao.deleteSensesByPack(packId)
            contentDao.deleteSentencesByPack(packId)
            contentDao.deleteGrammarDrillsByPack(packId)
            contentDao.deletePunctuationDrillsByPack(packId)
            contentDao.deleteDictationDrillsByPack(packId)
            contentDao.deleteTranslationDrillsByPack(packId)
            contentDao.deleteCultureDrillsByPack(packId)
            contentDao.deletePassagesByPack(packId)
            contentDao.deleteSealGlyphsByPack(packId)
            contentDao.deleteInstalledShardsByPack(packId)
            contentDao.deleteInstalledPack(packId)
        }
        WidgetRefreshHelper.refreshAsync(context)
    }

    private suspend fun checkDependencies(manifest: PackManifest) {
        if (manifest.dependencies.isEmpty()) return
        val installedIds = contentDao.getInstalledPacks().map { it.packId }.toHashSet()
        for (dep in manifest.dependencies) {
            require(dep in installedIds) { "请先安装前置依赖包：$dep" }
        }
    }

    private fun downloadAndVerifyBytes(url: String, expectedSha256: String): ByteArray {
        require(isAllowedHttpsUrl(url)) { "不支持的词库下载域名或非加密链接" }
        val req = Request.Builder().url(url).get().build()
        okHttpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("下载失败，请稍后重试")
            val body = res.body ?: error("空响应体")
            return Sha256Util.readAndVerify(body.byteStream(), expectedSha256, maxBytes = 2L * 1024L * 1024L)
        }
    }

    private fun downloadAndVerifyToFile(
        url: String,
        expectedSha256: String,
        target: File,
        maxBytes: Long = Sha256Util.MAX_SHARD_SIZE_BYTES
    ) {
        require(isAllowedHttpsUrl(url)) { "不支持的词库下载域名或非加密链接" }
        val req = Request.Builder().url(url).get().build()
        okHttpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("下载失败，请稍后重试")
            val body = res.body ?: error("空响应体")
            Sha256Util.streamAndVerifyToFile(body.byteStream(), target, expectedSha256, maxBytes)
        }
    }

    private fun resolveUrl(base: String, relOrAbs: String): String {
        val resolved = if (relOrAbs.startsWith("http://", ignoreCase = true) ||
            relOrAbs.startsWith("https://", ignoreCase = true)
        ) {
            relOrAbs
        } else {
            val safeRel = validateRelativePath(relOrAbs)
            "${base.trimEnd('/')}/$safeRel"
        }
        require(isAllowedHttpsUrl(resolved)) { "不支持的词库下载域名或非加密链接" }
        return resolved
    }

    private suspend fun commitPackShards(
        manifest: PackManifest,
        isFullReplace: Boolean,
        payloads: List<Pair<ShardDescriptor, File>>,
        removedKindsToClear: Set<String> = emptySet(),
        reloadedKindsToClear: Set<String> = emptySet()
    ) {
        val packId = manifest.packId
        val changedKinds = payloads.map { it.first.kind }.toHashSet()
        val fullClearKinds = changedKinds.filter {
            it in reloadedKindsToClear || isFullReplace
        }.toHashSet()

        database.withTransaction {
            val db = database.openHelper.writableDatabase
            // Clear rows for kinds whose shards were completely removed in this upgrade
            for (kind in removedKindsToClear) {
                deleteRowsForKind(packId, kind)
            }
            if ("wordbooks" in changedKinds) contentDao.deleteWordbooksByPack(packId)
            if ("entries" in changedKinds && ("entries" in fullClearKinds)) {
                deleteRowsForKind(packId, "entries")
            }
            if ("sentences" in changedKinds && ("sentences" in fullClearKinds)) {
                contentDao.deleteSentencesByPack(packId)
            }
            if ("grammar_drills" in changedKinds) contentDao.deleteGrammarDrillsByPack(packId)
            if ("punctuation_drills" in changedKinds) contentDao.deletePunctuationDrillsByPack(packId)
            if ("dictation_drills" in changedKinds) contentDao.deleteDictationDrillsByPack(packId)
            if ("translation_drills" in changedKinds) contentDao.deleteTranslationDrillsByPack(packId)
            if ("culture_drills" in changedKinds) contentDao.deleteCultureDrillsByPack(packId)
            if ("passages" in changedKinds) contentDao.deletePassagesByPack(packId)
            if ("glyphs_seal" in changedKinds) contentDao.deleteSealGlyphsByPack(packId)

            val insertedByKind = mutableMapOf<String, Int>()
            for ((shard, shardFile) in payloads) {
                val rawJson = shardFile.readText(Charsets.UTF_8)
                when (shard.kind) {
                    "wordbooks" -> {
                        val parsed = json.decodeFromString<WordbooksShard>(rawJson)
                        insertedByKind[shard.kind] = (insertedByKind[shard.kind] ?: 0) + parsed.wordbooks.size
                        if (parsed.wordbooks.isNotEmpty()) {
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
                    }
                    "entries" -> {
                        val parsed = json.decodeFromString<EntriesShard>(rawJson)
                        insertedByKind[shard.kind] = (insertedByKind[shard.kind] ?: 0) + parsed.entries.size
                        val entryEntities = ArrayList<EntryEntity>(parsed.entries.size)
                        val senseEntities = ArrayList<SenseEntity>(parsed.entries.size * 2)
                        val lexiconRows = ArrayList<LexiconIndexEntity>(parsed.entries.size)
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
                            val mappedSenses = ArrayList<SenseEntity>(e.senses.size)
                            for (s in e.senses) {
                                val se = SenseEntity(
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
                                senseEntities.add(se)
                                mappedSenses.add(se)
                            }
                            lexiconRows.add(
                                buildLexiconIndexEntity(
                                    entryId = e.entryId,
                                    packId = packId,
                                    char = e.char,
                                    category = e.category,
                                    radical = e.radical,
                                    branches = e.etymologyBranches,
                                    senses = mappedSenses
                                )
                            )
                        }
                        entryEntities.chunked(400).forEach { contentDao.upsertEntries(it) }
                        senseEntities.chunked(400).forEach { contentDao.upsertSenses(it) }
                        if (!isFullReplace) {
                            val delStmt = db.compileStatement("DELETE FROM lexicon_fts WHERE entryId = ?")
                            for (row in lexiconRows) {
                                delStmt.clearBindings()
                                delStmt.bindString(1, row.entryId)
                                delStmt.executeUpdateDelete()
                            }
                        }
                        lexiconRows.chunked(400).forEach { contentDao.upsertLexiconIndex(it) }
                        insertFtsRows(lexiconRows)
                    }
                    "sentences" -> {
                        val parsed = json.decodeFromString<SentencesShard>(rawJson)
                        insertedByKind[shard.kind] = (insertedByKind[shard.kind] ?: 0) + parsed.sentences.size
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
                        }.chunked(400).forEach { contentDao.upsertSentences(it) }
                    }
                    "grammar_drills" -> {
                        val parsed = json.decodeFromString<GrammarDrillsShard>(rawJson)
                        insertedByKind[shard.kind] = (insertedByKind[shard.kind] ?: 0) + parsed.drills.size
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
                        }.chunked(400).forEach { contentDao.upsertGrammarDrills(it) }
                    }
                    "punctuation_drills" -> {
                        val parsed = json.decodeFromString<PunctuationDrillsShard>(rawJson)
                        insertedByKind[shard.kind] = (insertedByKind[shard.kind] ?: 0) + parsed.drills.size
                        parsed.drills.map { d ->
                            PunctuationDrillEntity(
                                drillId = d.drillId,
                                packId = packId,
                                rawText = d.rawText,
                                punctuatedText = d.punctuatedText,
                                breakIndicesJson = json.encodeToString(d.breakIndices),
                                acceptableExtraBreaksJson = json.encodeToString(d.acceptableExtraBreaks),
                                candidateSlotsJson = json.encodeToString(d.candidateSlots),
                                clueSpansJson = json.encodeToString(d.clueSpans),
                                translation = d.translation,
                                sourceWork = d.source.work,
                                sourceAuthor = d.source.author,
                                sourceDynasty = d.source.dynasty,
                                textbookVolume = d.source.textbookVolume,
                                isTextbook = d.source.isTextbook,
                                stageTagsJson = json.encodeToString(d.stageTags),
                                difficulty = d.difficulty,
                                contextPinyinJson = json.encodeToString(d.contextPinyin),
                                ttsText = d.ttsText,
                                audioKey = d.audioKey,
                                verified = d.verified
                            )
                        }.chunked(400).forEach { contentDao.upsertPunctuationDrills(it) }
                    }
                    "dictation_drills" -> {
                        val parsed = json.decodeFromString<DictationDrillsShard>(rawJson)
                        insertedByKind[shard.kind] = (insertedByKind[shard.kind] ?: 0) + parsed.drills.size
                        parsed.drills.map { d ->
                            DictationDrillEntity(
                                drillId = d.drillId,
                                packId = packId,
                                genre = d.genre,
                                scenarioPrompt = d.scenarioPrompt,
                                quoteText = d.quoteText,
                                errorProneBlanksJson = json.encodeToString(d.errorProneBlanks),
                                translation = d.translation,
                                sourceWork = d.source.work,
                                sourceAuthor = d.source.author,
                                sourceDynasty = d.source.dynasty,
                                textbookVolume = d.source.textbookVolume,
                                isTextbook = d.source.isTextbook,
                                stageTagsJson = json.encodeToString(d.stageTags),
                                difficulty = d.difficulty,
                                contextPinyinJson = json.encodeToString(d.contextPinyin),
                                ttsText = d.ttsText,
                                audioKey = d.audioKey,
                                verified = d.verified
                            )
                        }.chunked(400).forEach { contentDao.upsertDictationDrills(it) }
                    }
                    "translation_drills" -> {
                        val parsed = json.decodeFromString<TranslationDrillsShard>(rawJson)
                        insertedByKind[shard.kind] = (insertedByKind[shard.kind] ?: 0) + parsed.drills.size
                        parsed.drills.map { d ->
                            TranslationDrillEntity(
                                drillId = d.drillId,
                                packId = packId,
                                sourceText = d.sourceText,
                                referenceTranslation = d.referenceTranslation,
                                scoringPointsJson = json.encodeToString(d.scoringPoints),
                                sourceWork = d.source.work,
                                sourceAuthor = d.source.author,
                                sourceDynasty = d.source.dynasty,
                                textbookVolume = d.source.textbookVolume,
                                isTextbook = d.source.isTextbook,
                                stageTagsJson = json.encodeToString(d.stageTags),
                                difficulty = d.difficulty,
                                contextPinyinJson = json.encodeToString(d.contextPinyin),
                                ttsText = d.ttsText,
                                audioKey = d.audioKey,
                                verified = d.verified
                            )
                        }.chunked(400).forEach { contentDao.upsertTranslationDrills(it) }
                    }
                    "culture_drills" -> {
                        val parsed = json.decodeFromString<CultureDrillsShard>(rawJson)
                        insertedByKind[shard.kind] = (insertedByKind[shard.kind] ?: 0) + parsed.drills.size
                        parsed.drills.map { d ->
                            CultureDrillEntity(
                                drillId = d.drillId,
                                packId = packId,
                                subtype = d.subtype,
                                category = d.category,
                                term = d.term,
                                summary = d.summary,
                                prompt = d.prompt,
                                contextSentence = d.contextSentence,
                                highlightSpanJson = d.highlightSpan?.let { json.encodeToString(it) },
                                optionsJson = json.encodeToString(d.options),
                                explanation = d.explanation,
                                mnemonicTip = d.mnemonicTip,
                                sourceWork = d.source.work,
                                sourceAuthor = d.source.author,
                                sourceDynasty = d.source.dynasty,
                                textbookVolume = d.source.textbookVolume,
                                isTextbook = d.source.isTextbook,
                                stageTagsJson = json.encodeToString(d.stageTags),
                                difficulty = d.difficulty,
                                contextPinyinJson = json.encodeToString(d.contextPinyin),
                                ttsText = d.ttsText,
                                audioKey = d.audioKey,
                                verified = d.verified
                            )
                        }.chunked(400).forEach { contentDao.upsertCultureDrills(it) }
                    }
                    "passages" -> {
                        val parsed = json.decodeFromString<PassagesShard>(rawJson)
                        insertedByKind[shard.kind] = (insertedByKind[shard.kind] ?: 0) + parsed.passages.size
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
                        }.chunked(200).forEach { contentDao.upsertPassages(it) }
                    }
                    "glyphs_seal" -> {
                        val parsed = json.decodeFromString<SealGlyphsShard>(rawJson)
                        insertedByKind[shard.kind] = (insertedByKind[shard.kind] ?: 0) + parsed.glyphs.size
                        parsed.glyphs.entries.map { (key, g) ->
                            SealGlyphEntity(
                                glyphKey = key,
                                packId = packId,
                                char = g.char,
                                tradForm = g.tradForm,
                                pathD = g.pathD,
                                unicodeSeal = g.unicodeSeal
                            )
                        }.chunked(400).forEach { contentDao.upsertSealGlyphs(it) }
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
            // Verify non-zero row counts before committing transaction for expected reloaded kinds
            for (kind in changedKinds) {
                val expectedTotal = expectedCountForKind(manifest.counts, kind)
                val insertedCount = insertedByKind[kind] ?: 0
                if (expectedTotal > 0 || insertedCount > 0) {
                    val actualRows = countRowsForKind(packId, kind)
                    if (actualRows == 0) {
                        error("数据包写入校验失败：$packId/$kind 行数为 0")
                    }
                }
            }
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
        if ("entries" in removedKindsToClear || "entries" in reloadedKindsToClear) {
            rebuildLexiconIndexFromDatabase()
        }
        WidgetRefreshHelper.refreshAsync(context)
    }

    private fun insertFtsRows(rows: List<LexiconIndexEntity>) {
        if (rows.isEmpty()) return
        val db = database.openHelper.writableDatabase
        val stmt = db.compileStatement("INSERT INTO lexicon_fts(entryId, searchText) VALUES (?, ?)")
        for (row in rows) {
            stmt.clearBindings()
            stmt.bindString(1, row.entryId)
            stmt.bindString(2, row.searchTokens)
            stmt.executeInsert()
        }
    }

    private fun buildLexiconIndexEntity(
        entryId: String,
        packId: String,
        char: String,
        category: String,
        radical: String,
        branches: List<EtymologyBranch>,
        senses: List<SenseEntity>
    ): LexiconIndexEntity {
        val isCore = packId == "core-exam-v1"
        val hasTextbookAlign = isCore || senses.any {
            it.textbookGlossAlign.isNotBlank() || it.mnemonicTip.contains("统编版教材")
        }
        val sourceTier = when {
            isCore -> 0
            hasTextbookAlign -> 1
            else -> 2
        }
        val tradList = branches.map { it.tradForm }.distinct()
        val firstBranch = branches.firstOrNull()
        val pinyins = senses.map { it.pinyin }.filter { it.isNotBlank() }.distinct()
        val pinyinNormTokens = pinyins
            .map { PinyinNormalizer.normalize(it) }
            .filter { it.isNotBlank() }
            .distinct()
        val textbookSenses = senses.filter { it.textbookGlossAlign.isNotBlank() || it.pos != "字源" }
        val orderedSenses = (textbookSenses + senses).distinctBy { it.senseId }
        val previewGloss = orderedSenses
            .map { it.gloss.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(3)
            .joinToString("；")
        val normalizedRadical = UnicodeSpan.normalizeDisplayCjk(radical).trim()

        val glossAndNotes = ArrayList<String>(8)
        orderedSenses.take(6).forEach { s ->
            glossAndNotes.add(s.gloss)
            if (s.textbookGlossAlign.isNotBlank()) glossAndNotes.add(s.textbookGlossAlign)
        }
        branches.take(2).forEach { b ->
            if (b.shuowenRaw.isNotBlank()) glossAndNotes.add(b.shuowenRaw.take(48))
        }
        val sourceWorks = senses.mapNotNull { s ->
            val tip = s.mnemonicTip
            if (tip.contains("《")) tip else null
        }

        val searchText = PinyinNormalizer.buildFtsSearchText(
            headword = char,
            tradForms = tradList,
            pinyins = pinyins,
            radical = normalizedRadical,
            glossParts = glossAndNotes,
            sourceWorks = sourceWorks
        )

        return LexiconIndexEntity(
            entryId = entryId,
            packId = packId,
            char = char,
            category = category,
            sourceTier = sourceTier,
            hasTextbookAlign = hasTextbookAlign,
            tradForms = tradList.joinToString("/"),
            primaryTradForm = firstBranch?.tradForm ?: char,
            primarySealKey = firstBranch?.sealGlyphKey,
            pinyinsDisplay = pinyins.joinToString(" · "),
            pinyinNorm = pinyinNormTokens.joinToString(" "),
            radical = normalizedRadical,
            previewGloss = previewGloss,
            senseCount = senses.size,
            searchTokens = searchText
        )
    }
}
