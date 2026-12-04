package tachiyomi.source.local.entries.manga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import com.hippo.unifile.UniFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.UnmeteredSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import logcat.LogPriority
import mihon.core.archive.archiveReader
import mihon.core.archive.epubReader
import mihon.core.archive.openFileDescriptor
import nl.adaptivity.xmlutil.core.AndroidXmlReader
import nl.adaptivity.xmlutil.serialization.XML
import org.jsoup.Jsoup
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.storage.extension
import tachiyomi.core.common.storage.nameWithoutExtension
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.core.metadata.comicinfo.ComicInfo
import tachiyomi.core.metadata.comicinfo.copyFromComicInfo
import tachiyomi.core.metadata.comicinfo.getComicInfo
import tachiyomi.core.metadata.tachiyomi.ChapterDetails
import tachiyomi.core.metadata.tachiyomi.MangaDetails
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.items.chapter.service.ChapterRecognition
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.source.local.filter.manga.MangaOrderBy
import tachiyomi.source.local.image.manga.LocalMangaCoverManager
import tachiyomi.source.local.io.ArchiveManga
import tachiyomi.source.local.io.Format
import tachiyomi.source.local.io.manga.LocalMangaSourceFileSystem
import tachiyomi.source.local.io.novel.EpubTextContent
import tachiyomi.source.local.io.novel.Fb2Book
import tachiyomi.source.local.io.novel.LocalChapterPath
import tachiyomi.source.local.io.novel.LocalTextContent
import tachiyomi.source.local.io.novel.NovelHtml
import tachiyomi.source.local.io.novel.StaticTextContent
import tachiyomi.source.local.io.novel.TextBook
import tachiyomi.source.local.metadata.fillMetadata
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import eu.kanade.tachiyomi.animesource.model.Credit as SourceCredit

@Inject
@SingleIn(AppScope::class)
class LocalMangaSource(
    private val context: Context,
    private val fileSystem: LocalMangaSourceFileSystem,
    private val coverManager: LocalMangaCoverManager,
    private val xml: XML,
    private val json: Json,
) : CatalogueSource, UnmeteredSource {

    @Suppress("PrivatePropertyName")
    private val PopularFilters = FilterList(MangaOrderBy.Popular(context))

    @Suppress("PrivatePropertyName")
    private val LatestFilters = FilterList(MangaOrderBy.Latest(context))

    override val name: String = context.stringResource(AYMR.strings.local_manga_source)

    override val id: Long = ID

    override val lang: String = "other"

    override fun toString() = name

    override val supportsLatest: Boolean = true

    // Browse related
    override suspend fun getPopularManga(page: Int) = getSearchManga(page, "", PopularFilters)

    override suspend fun getLatestUpdates(page: Int) = getSearchManga(page, "", LatestFilters)

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage = withIOContext {
        val lastModifiedLimit = if (filters === LatestFilters) {
            System.currentTimeMillis() - LATEST_THRESHOLD
        } else {
            0L
        }

        var mangaDirs = fileSystem.getFilesInBaseDirectory()
            // Filter out files that are hidden and is not a folder
            .filter { it.isDirectory && !it.name.orEmpty().startsWith('.') }
            .distinctBy { it.name }
            .filter {
                if (lastModifiedLimit == 0L && query.isBlank()) {
                    true
                } else if (lastModifiedLimit == 0L) {
                    it.name.orEmpty().contains(query, ignoreCase = true)
                } else {
                    it.lastModified() >= lastModifiedLimit
                }
            }

        filters.forEach { filter ->
            when (filter) {
                is MangaOrderBy.Popular -> {
                    mangaDirs = if (filter.state!!.ascending) {
                        mangaDirs.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name.orEmpty() })
                    } else {
                        mangaDirs.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.name.orEmpty() })
                    }
                }

                is MangaOrderBy.Latest -> {
                    mangaDirs = if (filter.state!!.ascending) {
                        mangaDirs.sortedBy(UniFile::lastModified)
                    } else {
                        mangaDirs.sortedByDescending(UniFile::lastModified)
                    }
                }

                else -> {
                    /* Do nothing */
                }
            }
        }

        val mangas = mangaDirs
            .map { mangaDir ->
                async {
                    SManga.create().apply {
                        title = mangaDir.name.orEmpty()
                        url = mangaDir.name.orEmpty()

                        // Try to find the cover
                        coverManager.find(mangaDir.name.orEmpty())?.let {
                            thumbnail_url = it.uri.toString()
                        }
                    }
                }
            }
            .awaitAll()

        MangasPage(mangas, false)
    }

    // SY -->
    fun updateMangaInfo(manga: SManga) {
        val directory = fileSystem.getFilesInBaseDirectory().map { File(it.filePath, manga.url) }.find {
            it.exists()
        } ?: return
        val existingFileName = directory.listFiles()?.find { it.extension == "json" }?.name
        val file = File(directory, existingFileName ?: "info.json")
        file.outputStream().use {
            json.encodeToStream(manga.toJson(), it)
        }
    }

    private fun SManga.toJson(): MangaDetails {
        return MangaDetails(
            title = title,
            author = author,
            artist = artist,
            description = description,
            genre = genre?.split(", "),
            status = status,
            cast = cast?.map {
                SourceCredit(name = it.name, role = it.role, character = it.character, image_url = it.image_url)
            },
        )
    }
    // SY <--

    // Manga details related
    override suspend fun getMangaDetails(manga: SManga): SManga = withIOContext {
        coverManager.find(manga.url)?.let {
            manga.thumbnail_url = it.uri.toString()
        }

        // Augment manga details based on metadata files
        try {
            val mangaDir = fileSystem.getMangaDirectory(manga.url) ?: error("${manga.url} is not a valid directory")
            val mangaDirFiles = mangaDir.listFiles().orEmpty()

            val comicInfoFile = mangaDirFiles
                .firstOrNull { it.name == COMIC_INFO_FILE }
            val noXmlFile = mangaDirFiles
                .firstOrNull { it.name == ".noxml" }
            val legacyJsonDetailsFile = mangaDirFiles
                .firstOrNull { it.extension == "json" && it.nameWithoutExtension == "details" }

            when {
                // Top level ComicInfo.xml
                comicInfoFile != null -> {
                    noXmlFile?.delete()
                    setMangaDetailsFromComicInfoFile(comicInfoFile.openInputStream(), manga)
                }

                // Old custom JSON format
                // TODO: remove support for this entirely after a while
                legacyJsonDetailsFile != null -> {
                    json.decodeFromStream<MangaDetails>(legacyJsonDetailsFile.openInputStream()).run {
                        title?.let { manga.title = it }
                        author?.let { manga.author = it }
                        artist?.let { manga.artist = it }
                        description?.let { manga.description = it }
                        genre?.let { manga.genre = it.joinToString() }
                        status?.let { manga.status = it }
                        cast?.let { coreCastList ->
                            manga.cast =
                                coreCastList.map { core ->
                                    SourceCredit(
                                        name = core.name,
                                        role = core.role,
                                        character = core.character,
                                        image_url = core.image_url,
                                    )
                                }
                        }
                    }
                    // Replace with ComicInfo.xml file
                    val comicInfo = manga.getComicInfo()
                    mangaDir
                        .createFile(COMIC_INFO_FILE)
                        ?.openOutputStream()
                        ?.use {
                            val comicInfoString = xml.encodeToString(ComicInfo.serializer(), comicInfo)
                            it.write(comicInfoString.toByteArray())
                            legacyJsonDetailsFile.delete()
                        }
                }

                // Copy ComicInfo.xml from chapter archive to top level if found
                noXmlFile == null -> {
                    val chapterArchives = mangaDirFiles.filter(ArchiveManga::isSupported)

                    val copiedFile = copyComicInfoFileFromArchive(chapterArchives, mangaDir)
                    if (copiedFile != null) {
                        setMangaDetailsFromComicInfoFile(copiedFile.openInputStream(), manga)
                    } else {
                        // Avoid re-scanning
                        runCatching { mangaDir.createFile(".noxml") }
                    }
                }
            }
        } catch (e: Throwable) {
            logcat(
                LogPriority.ERROR,
                e,
            ) { "Error setting manga details from local metadata for ${manga.title}" }
        }

        return@withIOContext manga
    }

    private fun copyComicInfoFileFromArchive(chapterArchives: List<UniFile>, folder: UniFile): UniFile? {
        for (chapter in chapterArchives) {
            chapter.archiveReader(context).use { reader ->
                reader.getInputStream(COMIC_INFO_FILE)?.use { stream ->
                    return copyComicInfoFile(stream, folder)
                }
            }
        }
        return null
    }

    private fun copyComicInfoFile(comicInfoFileStream: InputStream, folder: UniFile): UniFile? {
        return folder.createFile(COMIC_INFO_FILE)?.apply {
            openOutputStream().use { outputStream ->
                comicInfoFileStream.use { it.copyTo(outputStream) }
            }
        }
    }

    private fun parseComicInfo(stream: InputStream): ComicInfo {
        return AndroidXmlReader(stream, StandardCharsets.UTF_8.name()).use {
            xml.decodeFromReader<ComicInfo>(it)
        }
    }

    private fun setMangaDetailsFromComicInfoFile(stream: InputStream, manga: SManga) {
        manga.copyFromComicInfo(parseComicInfo(stream))
    }

    private fun setChapterDetailsFromComicInfoFile(stream: InputStream, chapter: SChapter) {
        val comicInfo = parseComicInfo(stream)

        comicInfo.title?.let { chapter.name = it.value }
        comicInfo.number?.value?.toFloatOrNull()?.let { chapter.chapter_number = it }
        comicInfo.translator?.let { chapter.scanlator = it.value }

        // only bother with partial dates if the year is not null, abandon date parsing otherwise
        val year = comicInfo.year?.value?.takeIf { it > 0 }?.toString()?.padStart(4, '0') ?: return
        val month = (comicInfo.month?.value?.coerceIn(1, 12) ?: 1).toString().padStart(2, '0')
        val day = (comicInfo.day?.value?.coerceIn(1, 31) ?: 1).toString().padStart(2, '0')

        val dateInstant = try {
            LocalDate.parse("$year-$month-$day").atStartOfDayIn(TimeZone.currentSystemDefault())
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            null
        }
        dateInstant?.let { chapter.date_upload = it.toEpochMilliseconds() }
    }

    // Chapters
    override suspend fun getChapterList(manga: SManga): List<SChapter> = withIOContext {
        val mangaDirFiles = fileSystem.getFilesInMangaDirectory(manga.url)
        val chaptersData = mangaDirFiles
            .firstOrNull {
                it.extension == "json" && it.nameWithoutExtension == "chapters"
            }?.let { file ->
                runCatching {
                    json.decodeFromStream<List<ChapterDetails>>(file.openInputStream())
                }.getOrNull()
            }

        val chapterFiles = chapterFiles(mangaDirFiles)

        // Text books split into a chapter per table of contents entry or heading
        val books = chapterFiles.mapNotNull { file ->
            readTextBook(file, manga)?.let { file to it }
        }
        val bookFiles = books.map { it.first }.toSet()

        val fileChapters = chapterFiles
            .filterNot { it in bookFiles }
            .map { chapterFile ->
                SChapter.create().apply {
                    url = "${manga.url}/${chapterFile.name}"
                    name = if (chapterFile.isDirectory) {
                        chapterFile.name
                    } else {
                        chapterFile.nameWithoutExtension
                    }.orEmpty()
                    date_upload = chapterFile.lastModified()

                    val chapterNumber = ChapterRecognition
                        .parseChapterNumber(manga.title, this.name, this.chapter_number.toDouble())
                        .toFloat()
                    chapter_number = chapterNumber

                    val format = Format.valueOf(chapterFile)
                    if (format is Format.Epub) {
                        format.file.epubReader(context).use { epub ->
                            epub.fillMetadata(manga, this)
                        }
                    }

                    // Overwrite data from chapters.json file
                    chaptersData?.also { dataList ->
                        dataList.firstOrNull { it.chapter_number.equalsTo(chapterNumber) }?.also { data ->
                            data.name?.also { name = it }
                            data.date_upload?.also { date_upload = parseDate(it) }
                            scanlator = data.scanlator
                        }
                    }
                }
            }

        // Numbered in reading order across the books, so sorting by number keeps that order
        var textChapterNumber = 0
        val textChapters = books
            .sortedWith { (f1, _), (f2, _) ->
                val n1 = ChapterRecognition.parseChapterNumber(manga.title, f1.nameWithoutExtension.orEmpty())
                val n2 = ChapterRecognition.parseChapterNumber(manga.title, f2.nameWithoutExtension.orEmpty())
                val c = n1.compareTo(n2)
                if (c == 0) f1.name.orEmpty().compareToCaseInsensitiveNaturalOrder(f2.name.orEmpty()) else c
            }
            .flatMap { (file, book) ->
                book.chapterTitles.mapIndexed { index, title ->
                    SChapter.create().apply {
                        url = LocalChapterPath(manga.url, file.name.orEmpty(), index).url
                        name = if (books.size > 1) "${file.nameWithoutExtension} - $title" else title
                        date_upload = book.dateUpload ?: file.lastModified()
                        scanlator = book.scanlator
                        chapter_number = (++textChapterNumber).toFloat()
                    }
                }
            }

        val chapters = (fileChapters + textChapters)
            .sortedWith { c1, c2 ->
                val c = c2.chapter_number.compareTo(c1.chapter_number)
                if (c == 0) c2.name.compareToCaseInsensitiveNaturalOrder(c1.name) else c
            }

        // Copy the cover from the first chapter found if not available
        if (manga.thumbnail_url.isNullOrBlank()) {
            chapters.lastOrNull()?.let { chapter ->
                updateCover(chapter, manga)
            }
        }

        chapters
    }

    /**
     * A local book file that splits into text chapters.
     */
    private class TextBookChapters(
        val chapterTitles: List<String>,
        val scanlator: String? = null,
        val dateUpload: Long? = null,
    )

    /**
     * Reads the chapter titles of a text book file (text EPUB, TXT, FB2), filling [manga]'s details from the
     * book's metadata. Returns null for files that aren't split into text chapters.
     */
    private fun readTextBook(file: UniFile, manga: SManga): TextBookChapters? {
        return try {
            when (Format.valueOf(file)) {
                is Format.Epub -> file.epubReader(context).use { epub ->
                    if (!epub.isTextBook()) return null
                    val metadata = SChapter.create().apply { date_upload = 0L }
                    epub.fillMetadata(manga, metadata)
                    TextBookChapters(
                        chapterTitles = epub.getChapters().map { it.title },
                        scanlator = metadata.scanlator,
                        dateUpload = metadata.date_upload.takeIf { it > 0L },
                    )
                }

                is Format.Text -> TextBookChapters(
                    // Chapter names lose the entry's title, which a file name usually is
                    TextBook.split(TextBook.decode(file.readBytes())).map {
                        it.title ?: context.stringResource(TLMR.strings.local_text_front_matter)
                    },
                )

                is Format.Fb2 -> {
                    val book = file.openInputStream().use { Fb2Book.parse(it) }
                    book.authors.takeIf { it.isNotEmpty() }?.let { manga.author = it.joinToString() }
                    book.annotation?.let { manga.description = it }
                    TextBookChapters(
                        book.chapters.mapIndexed { index, chapter -> chapter.title ?: "${index + 1}" },
                    )
                }

                else -> null
            }
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e) { "Error reading text book ${file.name}" }
            null
        }
    }

    private fun UniFile.readBytes(): ByteArray = openInputStream().use { it.readBytes() }

    /**
     * Returns the text content of [chapter], or null when it isn't a text chapter: comic EPUBs, archives,
     * directories and PDFs are read as images.
     */
    fun getTextContent(chapter: SChapter): LocalTextContent? {
        val (file, path) = resolveChapterFile(chapter)
        return when (Format.valueOf(file)) {
            is Format.Epub -> {
                val index = path.index ?: return null
                val reader = file.epubReader(context)
                if (index !in reader.getChapters().indices) {
                    reader.close()
                    throw Exception(context.stringResource(MR.strings.chapter_not_found))
                }
                EpubTextContent(reader, index)
            }

            is Format.Text -> {
                val chapters = TextBook.split(TextBook.decode(file.readBytes()))
                val textChapter = chapters.getOrNull(path.index ?: 0)
                    ?: throw Exception(context.stringResource(MR.strings.chapter_not_found))
                StaticTextContent(NovelHtml.sanitize(textChapter.html))
            }

            is Format.Fb2 -> {
                val book = file.openInputStream().use { Fb2Book.parse(it) }
                val textChapter = book.chapters.getOrNull(path.index ?: 0)
                    ?: throw Exception(context.stringResource(MR.strings.chapter_not_found))
                StaticTextContent(NovelHtml.sanitize(textChapter.html))
            }

            is Format.Html -> {
                val document = file.openInputStream().use { Jsoup.parse(it, null, "") }
                val directory = fileSystem.getMangaDirectory(path.entryDir)
                StaticTextContent(NovelHtml.sanitize(document.body().html())) { resource ->
                    directory?.findRelativeFile(resource)?.openInputStream()
                }
            }

            else -> null
        }
    }

    /**
     * Finds the file a decoded relative [path] names under this directory, never leaving it.
     */
    private fun UniFile.findRelativeFile(path: String): UniFile? {
        val parts = path.split('/', '\\').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) return null
        return parts.fold(this as UniFile?) { dir, part -> dir?.findFile(part) }?.takeIf { it.isFile }
    }

    private val novelCache = ConcurrentHashMap<String, Pair<List<Triple<String, Long, Long>>, Boolean>>()

    /**
     * Whether the entry at [mangaUrl] is a novel: all its chapter files are text books (TXT, HTML, FB2 or text
     * EPUB), and it has at least one.
     */
    suspend fun isNovel(mangaUrl: String): Boolean = withIOContext {
        val files = chapterFiles(fileSystem.getFilesInMangaDirectory(mangaUrl))
        val key = files.map { Triple(it.name.orEmpty(), it.lastModified(), it.length()) }.sortedBy { it.first }
        novelCache[mangaUrl]?.takeIf { it.first == key }?.let { return@withIOContext it.second }

        val isNovel = files.isNotEmpty() && files.all(::isTextFile)
        novelCache[mangaUrl] = key to isNovel
        isNovel
    }

    /**
     * The files of an entry's folder that are chapters. Folders next to HTML books hold the books'
     * images rather than pages of their own.
     */
    private fun chapterFiles(files: List<UniFile>): List<UniFile> {
        val supported = files
            .filterNot { it.name.orEmpty().startsWith('.') }
            .filter(Format::isSupported)
        val hasHtmlBooks = supported.any { Format.valueOf(it) is Format.Html }
        return if (hasHtmlBooks) supported.filterNot { it.isDirectory } else supported
    }

    private fun isTextFile(file: UniFile): Boolean {
        return when (Format.valueOf(file)) {
            is Format.Text, is Format.Html, is Format.Fb2 -> true
            is Format.Epub -> runCatching { file.epubReader(context).use { it.isTextBook() } }.getOrDefault(false)
            else -> false
        }
    }

    private fun parseDate(isoDate: String): Long {
        return SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault()).parse(isoDate)?.time ?: 0L
    }

    private fun Float.equalsTo(other: Float): Boolean {
        return abs(this - other) < 0.0001
    }

    // Filters
    override fun getFilterList() = FilterList(MangaOrderBy.Popular(context))

    // Unused stuff
    override suspend fun getPageList(chapter: SChapter): List<Page> = throw UnsupportedOperationException(
        "Unused",
    )

    fun getFormat(chapter: SChapter): Format {
        try {
            return Format.valueOf(resolveChapterFile(chapter).first)
        } catch (e: Format.UnknownFormatException) {
            throw Exception(context.stringResource(MR.strings.local_invalid_format))
        } catch (e: Exception) {
            throw e
        }
    }

    /**
     * Returns the file a chapter is read from, and where in it the chapter is.
     */
    private fun resolveChapterFile(chapter: SChapter): Pair<UniFile, LocalChapterPath> {
        val mangaDirName = chapter.url.substringBefore('/')
        val mangaDir = fileSystem.getBaseDirectory()?.findFile(mangaDirName)
        val path = mangaDir?.let { dir -> LocalChapterPath.parse(chapter.url) { dir.findFile(it) != null } }
        val file = path?.let { mangaDir.findFile(it.fileName) }
            ?: throw Exception(context.stringResource(MR.strings.chapter_not_found))
        return file to path
    }

    private fun updateCover(chapter: SChapter, manga: SManga): UniFile? {
        return try {
            when (val format = getFormat(chapter)) {
                is Format.Directory -> {
                    val entry = format.file.listFiles()
                        ?.sortedWith { f1, f2 ->
                            f1.name.orEmpty().compareToCaseInsensitiveNaturalOrder(
                                f2.name.orEmpty(),
                            )
                        }
                        ?.find {
                            !it.isDirectory && ImageUtil.isImage(it.name) { it.openInputStream() }
                        }

                    entry?.let { coverManager.update(manga, it.openInputStream()) }
                }

                is Format.Archive -> {
                    format.file.archiveReader(context).use { reader ->
                        val entry = reader.useEntries { entries ->
                            entries
                                .sortedWith { f1, f2 -> f1.name.compareToCaseInsensitiveNaturalOrder(f2.name) }
                                .find { it.isFile && ImageUtil.isImage(it.name) { reader.getInputStream(it.name)!! } }
                        }

                        entry?.let { coverManager.update(manga, reader.getInputStream(it.name)!!) }
                    }
                }

                is Format.Epub -> {
                    format.file.epubReader(context).use { epub ->
                        val entry = if (epub.isTextBook()) {
                            epub.getCoverImage()
                        } else {
                            epub.getImagesFromPages().firstOrNull()
                        }

                        entry?.let { coverManager.update(manga, epub.getInputStream(it)!!) }
                    }
                }

                is Format.Fb2 -> {
                    val cover = format.file.openInputStream().use { Fb2Book.parse(it) }.cover
                    cover?.let { coverManager.update(manga, it.inputStream()) }
                }

                is Format.Pdf -> {
                    renderPdfCover(format.file)?.let { coverManager.update(manga, it.inputStream()) }
                }

                is Format.Text, is Format.Html -> null
            }
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e) { "Error updating cover for ${manga.title}" }
            null
        }
    }

    private fun renderPdfCover(file: UniFile): ByteArray? {
        return file.openFileDescriptor(context, "r").use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                if (renderer.pageCount == 0) return null
                renderer.openPage(0).use { page ->
                    val width = PDF_COVER_WIDTH
                    val height = width * page.height / page.width.coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    ByteArrayOutputStream().use { output ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
                        bitmap.recycle()
                        output.toByteArray()
                    }
                }
            }
        }
    }

    companion object {
        const val ID = 0L
        private const val PDF_COVER_WIDTH = 600
        const val HELP_URL = "https://aniyomi.org/help/guides/local-manga/"

        private val LATEST_THRESHOLD = TimeUnit.MILLISECONDS.convert(7, TimeUnit.DAYS)
    }
}

fun Manga.isLocal(): Boolean = source == LocalMangaSource.ID

fun MangaSource.isLocal(): Boolean = id == LocalMangaSource.ID
