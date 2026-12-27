package org.pdfeditor.core

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.odseditor.core.OdsDocument
import org.odseditor.core.OdtDocument
import org.odseditor.core.Value
import org.odseditor.core.convert.CellData
import org.odseditor.core.convert.DocFormat
import org.odseditor.core.convert.Formats
import org.odseditor.core.convert.OdfBuild
import org.odseditor.core.convert.ParaData
import org.odseditor.core.convert.RunData
import org.odseditor.core.convert.SheetData
import org.odseditor.core.convert.TextDocData
import org.odseditor.core.convert.WorkbookData
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** What a PDF can be turned into. [multi] = one file per page (name-1.png, name-2.png, ...). */
enum class ExportFormat(val ext: String, val label: String, val group: String, val multi: Boolean = false) {
    ODT_LAYOUT("odt", "OpenDocument text (.odt) — keeps the layout", "Text, looks like the PDF (LibreOffice)"),
    DOCX_LAYOUT("docx", "Word (.docx) — keeps the layout", "Text, looks like the PDF (LibreOffice)"),
    DOC_LAYOUT("doc", "Word 97–2003 (.doc) — keeps the layout", "Text, looks like the PDF (LibreOffice)"),
    RTF_LAYOUT("rtf", "Rich text (.rtf) — keeps the layout", "Text, looks like the PDF (LibreOffice)"),
    ODG("odg", "LibreOffice Draw (.odg) — closest to the PDF", "Text, looks like the PDF (LibreOffice)"),
    ODP("odp", "Presentation (.odp)", "Slides (LibreOffice)"),
    PPTX("pptx", "PowerPoint (.pptx)", "Slides (LibreOffice)"),
    ODT_FLOW("odt", "OpenDocument text (.odt) — flowing text", "Text only, easy to edit"),
    DOCX_FLOW("docx", "Word (.docx) — flowing text", "Text only, easy to edit"),
    DOC_FLOW("doc", "Word 97–2003 (.doc) — flowing text", "Text only, easy to edit"),
    MD("md", "Markdown (.md)", "Text only, easy to edit"),
    TXT("txt", "Plain text (.txt) — keeps the columns", "Text only, easy to edit"),
    ODS("ods", "OpenDocument spreadsheet (.ods)", "Tables (one sheet per page)"),
    XLSX("xlsx", "Excel (.xlsx)", "Tables (one sheet per page)"),
    XLS("xls", "Excel 97–2003 (.xls)", "Tables (one sheet per page)"),
    CSV("csv", "CSV (.csv, all pages in one table)", "Tables (one sheet per page)"),
    PNG("png", "PNG pictures (one per page)", "Pictures", true),
    JPG("jpg", "JPEG pictures (one per page)", "Pictures", true),
    TIFF("tif", "TIFF pictures (one per page)", "Pictures", true),
    SVG("svg", "SVG drawings (one per page)", "Drawings", true),
    EPS("eps", "EPS (one per page)", "Drawings", true),
    PS("ps", "PostScript (.ps)", "Drawings"),
    HTML("html", "Web page (.html)", "Web"),
}

class ConvertException(msg: String) : Exception(msg)

/**
 * Turning other files into PDF and PDF into other files, with LibreOffice (headless, its own
 * profile so it works while LibreOffice is open), poppler-utils and ods-core.
 */
object Convert {
    /** Opened by LibreOffice and written as PDF. */
    val officeExts = setOf(
        "odt", "ott", "ods", "ots", "odp", "otp", "odg", "otg", "fodt", "fods",
        "doc", "docx", "docm", "dot", "dotx", "rtf", "wpd", "xls", "xlsx", "xlsm", "xlt", "xltx",
        "ppt", "pptx", "pps", "ppsx", "csv", "tsv", "txt", "html", "htm", "xml", "wps", "wk1", "123",
        "pages", "numbers", "key", "abw", "vsd", "vsdx", "pub", "cdr", "emf", "wmf",
    )
    /** Opened by ods-core (LibreOffice does not read these, or reads them worse), then by LibreOffice. */
    val odsCoreExts = setOf("md", "markdown", "rst", "rest", "dbf", "dat")
    val imageExts = setOf("png", "jpg", "jpeg", "gif", "bmp", "tif", "tiff", "webp")

    val openableExts get() = setOf("pdf") + officeExts + odsCoreExts + imageExts

    var timeoutSeconds = 300L
    /** Longer limit while converting a big PDF (3 s a page); set by [fromPdf] for its own thread. */
    private val limit = ThreadLocal<Long?>()

    /** Seconds a conversion of a PDF of [pages] pages may take. */
    fun limitFor(pages: Int) = maxOf(timeoutSeconds, pages * 3L)

    private val cacheDir: File by lazy {
        File(System.getProperty("user.home"), ".cache/pdf_editor").apply { mkdirs() }
    }
    private val profileDir get() = File(cacheDir, "lo-profile")

    fun tempDir(): File = Files.createTempDirectory(cacheDir.toPath(), "conv").toFile()

    fun ext(f: File) = f.name.substringAfterLast('.', "").lowercase()

    // ------------------------------------------------------------------ to PDF

    /** [input] as PDF bytes. PDFs are returned as they are. */
    fun toPdf(input: File): ByteArray {
        val e = ext(input)
        return when {
            e == "pdf" -> input.readBytes()
            e in imageExts -> imagesToPdf(listOf(input))
            e in odsCoreExts -> {
                val opened = Formats.open(input.readBytes(), input.name)
                val dir = tempDir()
                try {
                    val base = input.nameWithoutExtension
                    val odf = if (opened.sheet != null) File(dir, "$base.ods").apply { writeBytes(opened.sheet!!.save(false)) }
                    else File(dir, "$base.odt").apply { writeBytes(opened.text!!.save(false)) }
                    office(odf, "pdf", null, dir).readBytes()
                } finally { dir.deleteRecursively() }
            }
            else -> {
                val dir = tempDir()
                try { office(input, "pdf", null, dir).readBytes() } finally { dir.deleteRecursively() }
            }
        }
    }

    /** Pictures, one per page, each as big as fits on a Letter page (turned sideways for wide pictures) with 1/2 inch margins. */
    fun imagesToPdf(files: List<File>): ByteArray {
        PDDocument().use { doc ->
            for (f in files) {
                val img = try {
                    PDImageXObject.createFromFileByContent(f, doc)
                } catch (e: Exception) {
                    // webp and others: through ImageIO / ImageMagick to PNG
                    val png = toPng(f)
                    PDImageXObject.createFromByteArray(doc, png, f.name)
                }
                val wide = img.width > img.height
                val size = if (wide) PDRectangle(PDRectangle.LETTER.height, PDRectangle.LETTER.width) else PDRectangle.LETTER
                val page = PDPage(size)
                doc.addPage(page)
                val margin = 36f
                val area = Box(margin, margin, size.width - 2 * margin, size.height - 2 * margin)
                val b = Picture.fitted(area, img.width, img.height)
                PDPageContentStream(doc, page).use { it.drawImage(img, b.x, b.y, b.w, b.h) }
            }
            return PdfSession.bytesOf(doc)
        }
    }

    private fun toPng(f: File): ByteArray {
        javax.imageio.ImageIO.read(f)?.let { img ->
            return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
        }
        val dir = tempDir()
        try {
            val out = File(dir, "p.png")
            run(listOf("convert", f.path + "[0]", out.path), dir)
            return out.readBytes()
        } finally { dir.deleteRecursively() }
    }

    // ------------------------------------------------------------------ from PDF

    /**
     * Writes [pdf] as [format] to [out]. For one-file-per-page formats [out] is the name of the
     * first page's file without the number: `plan.png` gives `plan-1.png`, `plan-2.png`, ...
     * Returns the files written.
     */
    fun fromPdf(pdf: File, format: ExportFormat, out: File, dpi: Int = 150): List<File> {
        val dir = tempDir()
        val pages = pageCount(pdf)
        limit.set(limitFor(pages))
        try {
            val base = out.nameWithoutExtension
            val outDir = out.absoluteFile.parentFile
            return when (format) {
                ExportFormat.ODT_LAYOUT -> listOf(place(office(pdf, "odt", "writer_pdf_import", dir), out))
                ExportFormat.DOCX_LAYOUT -> listOf(place(office(pdf, "docx:MS Word 2007 XML", "writer_pdf_import", dir), out))
                ExportFormat.DOC_LAYOUT -> listOf(place(office(pdf, "doc:MS Word 97", "writer_pdf_import", dir), out))
                ExportFormat.RTF_LAYOUT -> listOf(place(office(pdf, "rtf", "writer_pdf_import", dir), out))
                ExportFormat.ODG -> listOf(place(office(pdf, "odg", "draw_pdf_import", dir), out))
                ExportFormat.ODP -> listOf(place(office(pdf, "odp", "impress_pdf_import", dir), out))
                ExportFormat.PPTX -> listOf(place(office(pdf, "pptx:Impress MS PowerPoint 2007 XML", "impress_pdf_import", dir), out))
                ExportFormat.ODT_FLOW, ExportFormat.DOCX_FLOW, ExportFormat.DOC_FLOW, ExportFormat.MD -> {
                    val doc = OdtDocument.load(OdfBuild.odt(flowingText(pdftotext(pdf, layout = false))))
                    val f = when (format) {
                        ExportFormat.ODT_FLOW -> DocFormat.ODT
                        ExportFormat.DOCX_FLOW -> DocFormat.DOCX
                        ExportFormat.DOC_FLOW -> DocFormat.DOC
                        else -> DocFormat.MD
                    }
                    writeSafely(out, Formats.save(null, doc, f, null, markSaved = false).first)
                    listOf(out)
                }
                ExportFormat.TXT -> { writeSafely(out, pdftotext(pdf, layout = true).toByteArray()); listOf(out) }
                ExportFormat.ODS, ExportFormat.XLSX, ExportFormat.XLS, ExportFormat.CSV -> {
                    val pages = pdftotext(pdf, layout = true).split('\u000C').let { if (it.size > 1 && it.last().isBlank()) it.dropLast(1) else it }
                    if (format == ExportFormat.CSV) {
                        val rows = pages.flatMap { Tables.split(it) }
                        writeSafely(out, Tables.csv(rows).toByteArray())
                    } else {
                        val wb = WorkbookData()
                        pages.forEachIndexed { i, text -> wb.sheets.add(Tables.sheet("Page ${i + 1}", Tables.split(text))) }
                        val sheet = OdsDocument.load(OdfBuild.ods(wb))
                        val f = when (format) { ExportFormat.ODS -> DocFormat.ODS; ExportFormat.XLSX -> DocFormat.XLSX; else -> DocFormat.XLS }
                        writeSafely(out, Formats.save(sheet, null, f, null, markSaved = false).first)
                    }
                    listOf(out)
                }
                ExportFormat.PNG, ExportFormat.JPG, ExportFormat.TIFF -> {
                    val flag = when (format) { ExportFormat.PNG -> "-png"; ExportFormat.JPG -> "-jpeg"; else -> "-tiff" }
                    run(listOf("pdftoppm", flag, "-r", dpi.toString(), pdf.path, File(dir, "p").path), dir)
                    numbered(dir, outDir, base, format.ext)
                }
                ExportFormat.SVG, ExportFormat.EPS -> {
                    for (i in 1..pages) {
                        val f = File(dir, "p-$i.${format.ext}")
                        run(listOf("pdftocairo", "-${format.ext}", "-f", "$i", "-l", "$i", pdf.path, f.path), dir)
                    }
                    numbered(dir, outDir, base, format.ext)
                }
                ExportFormat.PS -> {
                    val f = File(dir, "p.ps")
                    run(listOf("pdftocairo", "-ps", pdf.path, f.path), dir)
                    listOf(place(f, out))
                }
                ExportFormat.HTML -> {
                    // -s: one page for the whole document; pictures go next to it as name-N_M.png
                    val f = File(dir, "$base.html")
                    run(listOf("pdftohtml", "-s", "-noframes", "-q", "-fmt", "png", pdf.path, f.path), dir)
                    val produced = dir.listFiles()!!.filter { it.isFile }
                    produced.map { p -> place(p, File(outDir, if (p.name == f.name) out.name else p.name)) }
                }
            }
        } finally {
            limit.remove()
            dir.deleteRecursively()
        }
    }

    fun pageCount(pdf: File): Int = PdfSession.loadFile(pdf).use { it.numberOfPages }

    /** Files made as p-1.x, p-01.x, ... moved to outDir as base-1.x, base-2.x, ... (one page: base.x). */
    private fun numbered(dir: File, outDir: File, base: String, ext: String): List<File> {
        val made = dir.listFiles()!!.filter { it.name.startsWith("p-") }
            .sortedBy { it.nameWithoutExtension.substringAfter("p-").toIntOrNull() ?: 0 }
        if (made.size == 1) return listOf(place(made[0], File(outDir, "$base.$ext")))
        return made.mapIndexed { i, f -> place(f, File(outDir, "$base-${i + 1}.$ext")) }
    }

    private fun place(made: File, out: File): File {
        writeSafely(out, made.readBytes())
        return out
    }

    // ------------------------------------------------------------------ tools

    /** Text of [pdf] from `pdftotext`; pages end with a form feed. [layout] keeps columns lined up. */
    fun pdftotext(pdf: File, layout: Boolean): String {
        val dir = tempDir()
        try {
            val out = File(dir, "t.txt")
            run(listOfNotNull("pdftotext", "-enc", "UTF-8", if (layout) "-layout" else null, pdf.path, out.path), dir)
            return out.readText()
        } finally { dir.deleteRecursively() }
    }

    /** `pdftotext` output (without -layout) as paragraphs: lines joined, words split by a hyphen at a line end joined again. */
    fun flowingText(text: String): TextDocData {
        val paras = ArrayList<ParaData>()
        for (page in text.split('\u000C')) {
            for (block in page.split(Regex("\\n\\s*\\n"))) {
                val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
                if (lines.isEmpty()) continue
                val b = StringBuilder()
                for (l in lines) {
                    if (b.isEmpty()) b.append(l)
                    else if (b.endsWith("-") && b.length > 1 && b[b.length - 2].isLetter() && l.first().isLowerCase()) {
                        b.setLength(b.length - 1); b.append(l)
                    } else b.append(' ').append(l)
                }
                paras.add(ParaData(listOf(RunData(b.toString()))))
            }
        }
        if (paras.isEmpty()) paras.add(ParaData(listOf(RunData(""))))
        return TextDocData(paras)
    }

    /**
     * Runs LibreOffice: converts [input] to [to] ("pdf", "docx:MS Word 2007 XML", ...) in [dir],
     * reading it with [inFilter] when given. Returns the file it wrote.
     */
    fun office(input: File, to: String, inFilter: String?, dir: File): File {
        val outDir = File(dir, "lo-out").apply { mkdirs() }
        val cmd = ArrayList<String>()
        cmd += listOf("soffice", "-env:UserInstallation=" + profileDir.toURI().toString(), "--headless", "--norestore", "--nologo")
        if (inFilter != null) cmd += "--infilter=$inFilter"
        cmd += listOf("--convert-to", to, "--outdir", outDir.path, input.absolutePath)
        synchronized(this) { run(cmd, dir) }
        val ext = to.substringBefore(':')
        return outDir.listFiles()?.firstOrNull { it.extension.equals(ext, true) }
            ?: throw ConvertException("LibreOffice could not turn ${input.name} into .$ext")
    }

    /** Runs a program; fails with its own message when it ends badly or takes too long. */
    fun run(cmd: List<String>, dir: File): String {
        val p = try {
            ProcessBuilder(cmd).directory(dir).redirectErrorStream(true).start()
        } catch (e: java.io.IOException) {
            throw ConvertException("${cmd[0]} is not installed (${missingPackage(cmd[0])})")
        }
        val out = StringBuilder()
        val reader = Thread { out.append(p.inputStream.bufferedReader().readText()) }.apply { isDaemon = true; start() }
        val seconds = limit.get() ?: timeoutSeconds
        if (!p.waitFor(seconds, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            throw ConvertException("${cmd[0]} took longer than ${seconds / 60} minutes and was stopped")
        }
        reader.join(2000)
        if (p.exitValue() != 0) throw ConvertException("${cmd[0]} failed: ${out.toString().trim().take(400)}")
        return out.toString()
    }

    fun missingPackage(prog: String) = when (prog) {
        "soffice" -> "sudo apt install libreoffice"
        "pdftotext", "pdftoppm", "pdftocairo", "pdftohtml" -> "sudo apt install poppler-utils"
        "convert" -> "sudo apt install imagemagick"
        else -> "not found"
    }
}

/** Splitting `pdftotext -layout` text into table cells. */
object Tables {
    /**
     * Rows of cells from text lined up in columns. Cells are separated by two or more spaces;
     * column places come from where cells start across the whole page, so a short row still
     * lands in the right columns.
     */
    fun split(page: String): List<List<String>> {
        val lines = page.lines().map { it.trimEnd() }
        // trim blank lines at both ends, keep inner blank lines as empty rows
        val first = lines.indexOfFirst { it.isNotBlank() }
        if (first < 0) return emptyList()
        val last = lines.indexOfLast { it.isNotBlank() }
        val body = lines.subList(first, last + 1)
        val fieldsPerLine = body.map { fields(it) }
        // column starts: cluster the start positions of all fields
        val starts = fieldsPerLine.flatMap { f -> f.map { it.first } }.sorted()
        val cols = ArrayList<Int>()
        for (s in starts) if (cols.isEmpty() || s - cols.last() > 2) cols.add(s)
        return fieldsPerLine.map { f ->
            if (f.isEmpty()) return@map emptyList<String>()
            val row = ArrayList<String>()
            for ((start, text) in f) {
                // the last column starting at or before this field (with a little slack)
                var c = cols.indexOfLast { it <= start + 2 }.coerceAtLeast(0)
                if (c < row.size) c = row.size // never two fields in one cell
                while (row.size < c) row.add("")
                row.add(text)
            }
            row
        }
    }

    /** (start column, text) of each field in [line]: pieces separated by 2+ spaces. */
    fun fields(line: String): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        val m = Regex("\\S+(?: \\S+)*").findAll(line)
        for (r in m) out.add(r.range.first to r.value)
        return out
    }

    fun sheet(name: String, rows: List<List<String>>): SheetData {
        val s = SheetData(name)
        rows.forEachIndexed { r, row -> row.forEachIndexed { c, t -> if (t.isNotEmpty()) s.put(r, c, CellData(value(t))) } }
        return s
    }

    /** A number when the text is one (1,234.50  -12  (45.00)  12%  $3.10), else text. */
    fun value(t: String): Value {
        val s = t.trim()
        val pct = s.endsWith("%")
        var n = s.removeSuffix("%").removePrefix("$").replace(",", "")
        var neg = false
        if (n.startsWith("(") && n.endsWith(")")) { neg = true; n = n.substring(1, n.length - 1) }
        if (n.startsWith("-$")) { neg = true; n = n.substring(2) }
        if (!Regex("[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?").matches(n)) return Value.Text(s)
        // leading zeros (codes like 0012) stay text
        if (n.length > 1 && n.startsWith("0") && !n.startsWith("0.")) return Value.Text(s)
        var v = n.toDoubleOrNull() ?: return Value.Text(s)
        if (neg) v = -v
        if (pct) return Value.Num(v / 100, org.odseditor.core.NumKind.PERCENT)
        return Value.Num(v)
    }

    fun csv(rows: List<List<String>>): String = buildString {
        for (row in rows) {
            append(row.joinToString(",") { c -> if (c.any { it == ',' || it == '"' || it == '\n' }) "\"" + c.replace("\"", "\"\"") + "\"" else c })
            append('\n')
        }
    }
}
