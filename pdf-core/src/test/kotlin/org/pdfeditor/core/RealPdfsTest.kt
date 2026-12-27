package org.pdfeditor.core

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Real PDFs from this computer. Never changes them: saved copies go to REAL_OUT.
 *
 *   REAL_PDFS=list.txt REAL_OUT=dir bash gradlew :pdf-core:test --tests '*RealPdfsTest*'
 *
 * list.txt: one PDF path per line. For each: open, put a text box and a white-out on the first
 * and last page, save, open the saved copy, check the page count and that the text is on those
 * pages. REAL_EXPORT=n also exports the first n files to every format. Writes report.tsv to REAL_OUT.
 */
class RealPdfsTest {
    private fun words(pdf: File, page: Int): String {
        val out = File.createTempFile("pdfeditor", ".txt")
        try {
            Convert.run(listOf("pdftotext", "-f", "$page", "-l", "$page", pdf.path, out.path), out.parentFile)
            return out.readText()
        } finally { out.delete() }
    }

    @Test
    fun realPdfs() {
        val list = System.getenv("REAL_PDFS")?.let { File(it) }
        assumeTrue(list != null && list.isFile)
        val out = File(System.getenv("REAL_OUT") ?: "/tmp/real-pdfs").apply { mkdirs() }
        val exportCount = System.getenv("REAL_EXPORT")?.toIntOrNull() ?: 0
        val report = File(out, "report.tsv").bufferedWriter()
        report.write("result\tseconds\tpages\tMB\tnote\tfile\n")
        var n = 0
        for (path in list!!.readLines().filter { it.isNotBlank() }) {
            val f = File(path)
            n++
            val t0 = System.nanoTime()
            var pages = -1
            val (result, note) = try {
                val s = PdfSession.open(f)
                try {
                    pages = s.pageCount
                    val last = pages - 1
                    for (p in setOf(0, last)) {
                        val sp = s.space(p)
                        s.add(Shape.ofBox(p, ShapeKind.WHITEOUT, Box(36f, 36f, 200f, 30f), 0, 0f))
                        s.add(TextBox(p, Box(40f, 40f, minOf(300f, sp.width - 50f), 24f), "PDFEDITORTEST page ${p + 1}", TextStyle(size = 11f, fit = Fit.SHRINK)))
                    }
                    val copy = File(out, "%04d.pdf".format(n))
                    s.save(copy, keepBackup = false)
                    val back = PdfSession.load(copy.readBytes()).use { it.numberOfPages }
                    val problems = ArrayList<String>()
                    if (back != pages) problems += "pages $pages -> $back"
                    // the page's own words on the same line can come between ours: look for the marker only
                    for (p in setOf(0, last)) if (!words(copy, p + 1).contains("PDFEDITORTEST")) problems += "text missing on page ${p + 1}"
                    if (n <= exportCount) {
                        for (fmt in ExportFormat.entries) {
                            val e0 = System.nanoTime()
                            try {
                                val made = Convert.fromPdf(copy, fmt, File(out, "%04d-%s.%s".format(n, fmt.name, fmt.ext)), dpi = 72)
                                if (made.isEmpty() || made.any { it.length() == 0L }) problems += "${fmt.name}: empty"
                            } catch (e: Exception) { problems += "${fmt.name}: ${e.message?.take(120)}" }
                            val secs = (System.nanoTime() - e0) / 1e9
                            if (secs > 60) problems += "${fmt.name}: %.0f s".format(secs)
                        }
                    }
                    if (problems.isEmpty()) "ok" to "" else "PROBLEM" to problems.joinToString("; ")
                } finally { s.close() }
            } catch (e: Throwable) {
                "ERROR" to (e.javaClass.simpleName + ": " + (e.message ?: "").take(200)).replace('\n', ' ').replace('\t', ' ')
            }
            val secs = (System.nanoTime() - t0) / 1e9
            report.write("%s\t%.1f\t%d\t%.1f\t%s\t%s\n".format(result, secs, pages, f.length() / 1e6, note, path))
            report.flush()
            // keep the disk small: only the files with problems stay
            if (result == "ok") File(out, "%04d.pdf".format(n)).delete()
        }
        report.close()
    }
}
