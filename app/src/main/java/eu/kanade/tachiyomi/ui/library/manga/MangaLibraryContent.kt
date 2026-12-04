package eu.kanade.tachiyomi.ui.library.manga

/**
 * Which entries a manga library tab shows: everything, or manga and novels in tabs of their own.
 */
enum class MangaLibraryContent {
    ALL,
    MANGA,
    NOVELS,
    ;

    fun includes(isNovel: Boolean): Boolean = when (this) {
        ALL -> true
        MANGA -> !isNovel
        NOVELS -> isNovel
    }

    /**
     * Of the categories holding entries, the ones whose entries all belong to the other tab, which
     * would only be empty pages here. Categories that are empty anyway still show.
     */
    fun <T> categoriesOfOtherTab(entriesByCategory: Map<Long, List<T>>, isNovel: (T) -> Boolean): Set<Long> {
        if (this == ALL) return emptySet()
        return entriesByCategory
            .filterValues { entries -> entries.isNotEmpty() && entries.none { includes(isNovel(it)) } }
            .keys
    }

    companion object {
        fun of(isNovelTab: Boolean, novelsInOwnTab: Boolean): MangaLibraryContent = when {
            isNovelTab -> NOVELS
            novelsInOwnTab -> MANGA
            else -> ALL
        }
    }
}
