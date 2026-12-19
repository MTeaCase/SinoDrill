package com.sinodrill.app.ui.navigation

import kotlinx.serialization.Serializable

sealed interface SinoDrillRoute {
    @Serializable
    data object Dashboard : SinoDrillRoute

    @Serializable
    data object Learn : SinoDrillRoute

    @Serializable
    data class Study(
        val mode: String = "mixed",
        val wordbookId: String? = null,
        val queueSource: String = "daily", // "daily" | "mistakes" | "bookmarks" | "warmup"
        val mistakeModeFilter: String? = null,
        val includeMixedModules: Boolean = false,
        val warmupTargetIds: String? = null
    ) : SinoDrillRoute

    @Serializable
    data object Lexicon : SinoDrillRoute

    @Serializable
    data class EntryDetail(
        val entryId: String,
        val senseId: String? = null
    ) : SinoDrillRoute

    @Serializable
    data object Passages : SinoDrillRoute

    @Serializable
    data class PassageReader(
        val passageId: String
    ) : SinoDrillRoute

    @Serializable
    data object Wordbooks : SinoDrillRoute

    @Serializable
    data object Stats : SinoDrillRoute

    @Serializable
    data object Settings : SinoDrillRoute
}
