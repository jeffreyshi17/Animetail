package eu.kanade.tachiyomi.ui.reader.viewer.text

import org.jsoup.nodes.Entities

/**
 * Builds the page the text viewer shows a chapter in: the chapter's body, a footer that leads to
 * the next chapter, the reader's style and the script that reports and restores the position.
 */
object TextDocument {

    /**
     * Progress through a chapter is stored in the chapter's last page read as a fraction of
     * [PROGRESS_MAX], since a text chapter is a single page. The fraction counts the chapter's
     * blocks (paragraphs, headings, images) and the part of the top one scrolled past, rather than
     * pixels, so the position survives a different text size, screen or images that load late.
     */
    const val PROGRESS_MAX = 10_000

    /**
     * The name the script calls the viewer by.
     */
    const val BRIDGE = "AnimetailReader"

    fun build(body: String, footer: String, settings: TextSettings, colors: TextColors): String = buildString {
        append("<!DOCTYPE html><html><head>")
        append("<meta charset=\"utf-8\">")
        append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
        append("<style id=\"reader-style\">").append(css(settings, colors)).append("</style>")
        append("</head><body>")
        append("<div id=\"reader-content\">").append(body).append("</div>")
        append("<div id=\"reader-footer\">").append(footer).append("</div>")
        append("<script>").append(SCRIPT).append("</script>")
        append("</body></html>")
    }

    /**
     * The footer under the chapter: a button to the next chapter, or a note that there is none.
     */
    fun footer(nextChapterLabel: String?, endLabel: String): String {
        return if (nextChapterLabel != null) {
            "<button id=\"reader-next\" onclick=\"$BRIDGE.onNextChapter()\">${Entities.escape(
                nextChapterLabel,
            )}</button>"
        } else {
            "<p id=\"reader-end\">${Entities.escape(endLabel)}</p>"
        }
    }

    fun css(settings: TextSettings, colors: TextColors): String {
        val background = colors.background.toCssColor()
        val text = colors.text.toCssColor()
        val font = settings.font.css?.let { "font-family:$it;" }.orEmpty()
        return buildString {
            append("html,body{margin:0;background:$background;color:$text;}")
            append("body{padding:16px ${settings.margin}px 0;")
            append("font-size:${settings.size}%;line-height:${settings.lineHeight / 10.0};$font")
            append("text-align:${settings.alignment.css};")
            append("overflow-wrap:break-word;-webkit-text-size-adjust:none;}")
            append("a{color:$text;}")
            append("img,svg{max-width:100%;height:auto;}")
            append("img{display:block;margin:1em auto;}")
            append("h1,h2,h3,h4,h5,h6{text-align:center;line-height:1.3;}")
            append("table{max-width:100%;border-collapse:collapse;}")
            append("pre{white-space:pre-wrap;}")
            append("#reader-footer{padding:48px 0 calc(48px + env(safe-area-inset-bottom));text-align:center;}")
            append("#reader-next{font:inherit;color:$text;background:transparent;")
            append("border:1px solid $text;border-radius:24px;padding:12px 24px;}")
            append("#reader-end{opacity:0.6;}")
        }
    }

    private fun Int.toCssColor() = "#%06X".format(this and 0xFFFFFF)

    /**
     * Reports the position as the first block at the top of the screen, restores it, keeps it
     * through style changes, and turns pages for the volume keys and tap zones.
     */
    private val SCRIPT = """
        (function() {
            var bridge = window.$BRIDGE;
            var content = document.getElementById('reader-content');
            var blocks = Array.prototype.slice.call(content.querySelectorAll(
                'p,h1,h2,h3,h4,h5,h6,li,blockquote,pre,img,svg,figure,hr,table,dt,dd'));
            var loaded = false;
            var touched = false;
            var anchor = null;
            var reportTimer = null;

            function top(el) { return el.getBoundingClientRect().top + window.scrollY; }
            function maxScroll() { return document.documentElement.scrollHeight - window.innerHeight; }

            function firstVisible() {
                var lo = 0, hi = blocks.length - 1, found = blocks.length - 1;
                while (lo <= hi) {
                    var mid = (lo + hi) >> 1;
                    if (blocks[mid].getBoundingClientRect().bottom > 1) { found = mid; hi = mid - 1; } else { lo = mid + 1; }
                }
                return found;
            }

            function progress() {
                if (blocks.length === 0) {
                    var max = maxScroll();
                    return max <= 0 ? 0 : Math.round(window.scrollY / max * $PROGRESS_MAX);
                }
                // The block at the top, and how far it's scrolled past, so the position comes back
                // to the line rather than the start of a long paragraph
                var index = firstVisible();
                var rect = blocks[index].getBoundingClientRect();
                var within = rect.height > 0 ? Math.min(1, Math.max(0, -rect.top / rect.height)) : 0;
                return Math.floor((index + within) * $PROGRESS_MAX / blocks.length);
            }

            function atEnd() {
                return content.getBoundingClientRect().bottom <= window.innerHeight + 4;
            }

            function scrollToProgress(value) {
                if (blocks.length === 0) {
                    window.scrollTo(0, Math.max(0, maxScroll()) * value / $PROGRESS_MAX);
                    return;
                }
                var position = value * blocks.length / $PROGRESS_MAX;
                var index = Math.min(blocks.length - 1, Math.floor(position));
                var within = Math.min(1, position - index);
                if (index === 0 && within === 0) { window.scrollTo(0, 0); return; }
                window.scrollTo(0, top(blocks[index]) + within * blocks[index].getBoundingClientRect().height);
            }

            function report() {
                reportTimer = null;
                bridge.onProgress(progress(), (loaded || touched) && atEnd());
            }

            function scheduleReport() {
                if (reportTimer !== null) clearTimeout(reportTimer);
                reportTimer = setTimeout(report, 150);
            }

            // Images above the position load after it's restored and push the text down, so keep
            // going back to it until the reader scrolls themselves
            function holdAnchor() { if (anchor !== null && !touched) scrollToProgress(anchor); }
            document.addEventListener('load', holdAnchor, true);
            window.addEventListener('load', function() { loaded = true; holdAnchor(); scheduleReport(); });
            window.addEventListener('touchstart', function() { touched = true; anchor = null; }, { passive: true });
            window.addEventListener('scroll', scheduleReport, { passive: true });

            window.readerRestore = function(value) {
                anchor = value;
                scrollToProgress(value);
                scheduleReport();
            };

            window.readerSeek = function(value) {
                touched = true;
                anchor = null;
                scrollToProgress(value);
                scheduleReport();
            };

            window.readerSetStyle = function(css) {
                var position = progress();
                document.getElementById('reader-style').textContent = css;
                scrollToProgress(anchor !== null ? anchor : position);
                scheduleReport();
            };

            window.readerSetFooter = function(html) {
                document.getElementById('reader-footer').innerHTML = html;
            };

            window.readerPage = function(forward) {
                touched = true;
                anchor = null;
                var step = window.innerHeight * 0.9;
                if (forward) {
                    if (window.scrollY >= maxScroll() - 2) { bridge.onPastEnd(); return; }
                    window.scrollBy(0, step);
                } else {
                    if (window.scrollY <= 2) { bridge.onPastStart(); return; }
                    window.scrollBy(0, -step);
                }
            };
        })();
    """.trimIndent()
}
