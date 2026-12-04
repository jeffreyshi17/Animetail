package eu.kanade.domain.entries.manga.interactor

import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.source.NovelSourceCompat
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.source.local.entries.manga.LocalMangaSource
import tachiyomi.source.local.entries.manga.isLocal

/**
 * Whether a manga entry is a novel: an entry of a novel source, or a local entry whose files are
 * text books.
 */
@Inject
class IsNovel(
    private val sourceManager: MangaSourceManager,
    private val localSource: LocalMangaSource,
) {
    suspend fun await(manga: Manga): Boolean {
        if (manga.isLocal()) return localSource.isNovel(manga.url)
        return NovelSourceCompat.isNovelSource(sourceManager.getOrStub(manga.source))
    }
}
