package org.pdfeditor.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.odseditor.core.convert.Formats
import java.io.File

/** Conversions with LibreOffice and poppler (both must be installed). */
class ConvertFilesTest {
    @TempDir lateinit var tmp: File

    private fun textOf(pdf: File): String = Convert.pdftotext(pdf, layout = false)

    /** A two-page PDF made by LibreOffice from plain text, with a small table on page 2. */
    private fun samplePdf(): File {
        val txt = File(tmp, "sample.txt")
        txt.writeText("Cutting permit report\n\nThe block was cruised in May.\n\u000CStand    Species    Volume\nA1       Fd         120.5\nA2       Cw         88\n")
        val pdf = File(tmp, "sample.pdf")
        pdf.writeBytes(Convert.toPdf(txt))
        return pdf
    }

    @Test
    fun officeAndOdsCoreFilesBecomePdf() {
        val pdf = samplePdf()
        assertTrue(textOf(pdf).contains("Cutting permit report"))
        val md = File(tmp, "notes.md").apply { writeText("# Title\n\nSome **bold** text.\n\n- one\n- two\n") }
        val mdPdf = File(tmp, "notes.pdf").apply { writeBytes(Convert.toPdf(md)) }
        val t = textOf(mdPdf)
        assertTrue(t.contains("Title") && t.contains("bold") && !t.contains("**"), t)
        val ods = File("../docs/test-files/formulas.ods")
        if (ods.isFile) assertTrue(Convert.toPdf(ods).size > 1000)
    }

    @Test
    fun picturesBecomePdf() {
        val img = java.awt.image.BufferedImage(300, 100, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val f = File(tmp, "wide.png"); javax.imageio.ImageIO.write(img, "png", f)
        val pdf = File(tmp, "img.pdf").apply { writeBytes(Convert.imagesToPdf(listOf(f, f))) }
        PdfSession.load(pdf.readBytes()).use { d ->
            assertEquals(2, d.numberOfPages)
            assertTrue(d.getPage(0).mediaBox.width > d.getPage(0).mediaBox.height) // turned sideways
        }
    }

    @Test
    fun pdfBecomesEveryFormat() {
        val pdf = samplePdf()
        for (f in ExportFormat.entries) {
            val out = File(tmp, "out-${f.name}.${f.ext}")
            val made = Convert.fromPdf(pdf, f, out, dpi = 50)
            assertTrue(made.isNotEmpty(), f.name)
            made.forEach { assertTrue(it.isFile && it.length() > 0, "${f.name}: ${it.name}") }
            if (f.multi) assertEquals(2, made.size, f.name)
        }
        // flowing text keeps the words; Word file reads back through ods-core
        val docx = File(tmp, "out-DOCX_FLOW.docx")
        val opened = Formats.open(docx.readBytes(), docx.name)
        val words = org.odseditor.core.convert.Extract.text(opened.text!!).blocks
            .joinToString(" ") { (it as? org.odseditor.core.convert.ParaData)?.text ?: "" }
        assertTrue(words.contains("The block was cruised in May."), words)
        // the table page became cells with numbers
        val xlsx = File(tmp, "out-XLSX.xlsx")
        val sheet = Formats.open(xlsx.readBytes(), xlsx.name).sheet!!
        assertEquals(2, sheet.sheets.size)
        val wb = org.odseditor.core.convert.Extract.workbook(sheet)
        val p2 = wb.sheets[1]
        assertEquals(org.odseditor.core.Value.Text("Species"), p2.get(0, 1)?.value)
        assertEquals(org.odseditor.core.Value.Num(120.5), p2.get(1, 2)?.value)
        // the layout-keeping Word file opens in LibreOffice and still has the words
        val back = File(tmp, "back.pdf").apply { writeBytes(Convert.toPdf(File(tmp, "out-DOCX_LAYOUT.docx"))) }
        assertTrue(textOf(back).contains("cruised"))
    }
}
