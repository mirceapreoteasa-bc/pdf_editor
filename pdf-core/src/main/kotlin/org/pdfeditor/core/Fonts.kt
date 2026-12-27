package org.pdfeditor.core

import org.apache.fontbox.ttf.TTFParser
import org.apache.fontbox.ttf.TrueTypeFont
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * One TrueType font file with the measurements the layout needs. The same file is embedded in
 * the PDF (PDFBox `PDType0Font`) and drawn on screen (AWT `Font.createFont`), so what the
 * screen shows lines up with what is saved.
 */
class FontFace(val file: File) {
    private val ttf: TrueTypeFont = TTFParser().parse(file)
    private val cmap = ttf.getUnicodeCmapLookup(false)
    private val unitsPerEm = ttf.unitsPerEm.toFloat()
    private val widthCache = ConcurrentHashMap<Int, Float>()

    /** Height above the baseline and below it (positive), per 1 pt of font size. */
    val ascent: Float = (ttf.horizontalHeader?.ascender ?: 800).toFloat() / unitsPerEm
    val descent: Float = -(ttf.horizontalHeader?.descender ?: -200).toFloat() / unitsPerEm
    /** Line height per 1 pt of font size (ascent + descent + line gap). */
    val lineHeight: Float = ascent + descent + (ttf.horizontalHeader?.lineGap ?: 0).toFloat() / unitsPerEm

    fun has(cp: Int): Boolean = cmap.getGlyphId(cp) != 0

    /** Advance width of one character for a font size of 1 pt. */
    fun width(cp: Int): Float = widthCache.getOrPut(cp) {
        val gid = cmap.getGlyphId(cp)
        ttf.getAdvanceWidth(gid).toFloat() / unitsPerEm
    }

    fun width(s: String, size: Float): Float {
        var w = 0f
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            w += width(cp)
            i += Character.charCount(cp)
        }
        return w * size
    }

    /** [s] with the characters this font has no picture for replaced by '?'. */
    fun clean(s: String): String {
        val b = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            when {
                cp == '\t'.code -> b.append("    ")
                cp == '\n'.code -> b.append('\n')
                cp < 32 -> {}
                has(cp) -> b.appendCodePoint(cp)
                else -> b.append(if (has('?'.code)) '?' else ' ')
            }
            i += Character.charCount(cp)
        }
        return b.toString()
    }
}

/** A font family: the four files for regular, bold, italic and bold italic (missing ones fall back). */
class FontFamily(val name: String, private val files: Map<String, File>) {
    fun file(bold: Boolean, italic: Boolean): File {
        val want = when {
            bold && italic -> "bolditalic"
            bold -> "bold"
            italic -> "italic"
            else -> "regular"
        }
        return files[want] ?: files[if (bold) "bold" else "regular"] ?: files["regular"] ?: files.values.first()
    }

    /** True when the family really has this style (else the regular file stands in). */
    fun hasStyle(bold: Boolean, italic: Boolean): Boolean =
        files.containsKey(when { bold && italic -> "bolditalic"; bold -> "bold"; italic -> "italic"; else -> "regular" })
}

/**
 * The TrueType fonts installed on this computer (from `fc-list`), by family. Only `.ttf` files:
 * PDFBox 2 embeds those, not the CFF kind of `.otf`.
 */
object Fonts {
    /** Shown first in the font list; the Liberation ones look and measure like Arial, Times and Courier. */
    val preferred = listOf(
        "Liberation Sans", "Liberation Serif", "Liberation Mono", "Liberation Sans Narrow",
        "DejaVu Sans", "DejaVu Serif", "DejaVu Sans Mono", "Ubuntu", "Ubuntu Sans", "Noto Sans", "Noto Serif",
        "FreeSans", "FreeSerif", "FreeMono", "Open Sans", "Roboto",
    )
    const val DEFAULT = "Liberation Sans"

    private val faces = ConcurrentHashMap<String, FontFace>()

    val families: Map<String, FontFamily> by lazy { scan() }

    /** Family names: the preferred ones first, then the rest by name. */
    val names: List<String> by lazy {
        val all = families.keys
        preferred.filter { it in all } + all.filter { it !in preferred }.sorted()
    }

    fun family(name: String?): FontFamily =
        families[name] ?: families[DEFAULT] ?: families.values.firstOrNull()
        ?: throw IllegalStateException("No TrueType fonts found (fc-list). Install fonts-liberation2 or fonts-dejavu-core")

    fun face(family: String?, bold: Boolean, italic: Boolean): FontFace {
        val f = family(family).file(bold, italic)
        return faces.getOrPut(f.path) { FontFace(f) }
    }

    private fun scan(): Map<String, FontFamily> {
        val found = LinkedHashMap<String, MutableMap<String, File>>()
        val lines = try {
            val p = ProcessBuilder("fc-list", "--format", "%{family[0]}|%{style[0]}|%{file}\\n")
                .redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readLines()
            p.waitFor()
            out
        } catch (e: Exception) {
            emptyList()
        }
        for (line in lines) {
            val parts = line.split('|')
            if (parts.size < 3) continue
            val (family, style, path) = parts
            if (!path.lowercase().endsWith(".ttf")) continue
            val key = styleKey(style) ?: continue
            found.getOrPut(family.trim()) { HashMap() }.putIfAbsent(key, File(path))
        }
        // fallback when fc-list is missing: the usual Ubuntu locations
        if (found.isEmpty()) {
            val dir = File("/usr/share/fonts/truetype/liberation")
            dir.listFiles()?.forEach { f ->
                val m = Regex("Liberation(Sans|Serif|Mono)-(Regular|Bold|Italic|BoldItalic)\\.ttf").matchEntire(f.name) ?: return@forEach
                found.getOrPut("Liberation " + m.groupValues[1]) { HashMap() }[m.groupValues[2].lowercase()] = f
            }
        }
        return found.filterValues { it.containsKey("regular") }.mapValues { (k, v) -> FontFamily(k, v) }
    }

    private fun styleKey(style: String): String? = when (style.lowercase().replace(" ", "")) {
        "regular", "book", "roman", "normal" -> "regular"
        "bold" -> "bold"
        "italic", "oblique" -> "italic"
        "bolditalic", "boldoblique" -> "bolditalic"
        else -> null
    }
}
