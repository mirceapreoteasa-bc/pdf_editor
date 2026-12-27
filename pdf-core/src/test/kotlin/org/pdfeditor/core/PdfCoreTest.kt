package org.pdfeditor.core

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PdfCoreTest {
    @TempDir lateinit var tmp: File

    /** A PDF of [n] blank Letter pages, the first turned by [rotation]. */
    private fun blank(n: Int, name: String = "blank.pdf", rotation: Int = 0): File {
        val f = File(tmp, name)
        PDDocument().use { d ->
            repeat(n) { d.addPage(PDPage(PDRectangle.LETTER)) }
            d.getPage(0).rotation = rotation
            d.save(f)
        }
        return f
    }

    /** Words with their boxes from `pdftotext -bbox` (in shown page coordinates, y down). */
    private fun words(pdf: File): List<Pair<String, FloatArray>> {
        val out = File(tmp, "bbox.html")
        Convert.run(listOf("pdftotext", "-bbox", pdf.path, out.path), tmp)
        val re = Regex("""<word xMin="([\d.]+)" yMin="([\d.]+)" xMax="([\d.]+)" yMax="([\d.]+)">([^<]*)</word>""")
        return re.findAll(out.readText()).map { m ->
            m.groupValues[5] to floatArrayOf(m.groupValues[1].toFloat(), m.groupValues[2].toFloat(), m.groupValues[3].toFloat(), m.groupValues[4].toFloat())
        }.toList()
    }

    private fun pageText(pdf: File, page: Int): String {
        val out = File(tmp, "p.txt")
        Convert.run(listOf("pdftotext", "-f", "$page", "-l", "$page", pdf.path, out.path), tmp)
        return out.readText().trim()
    }

    // ------------------------------------------------------------------ layout

    @Test
    fun fontsAreFound() {
        assertTrue(Fonts.names.isNotEmpty())
        val f = Fonts.face(Fonts.DEFAULT, false, false)
        assertTrue(f.width("Hello", 12f) > 20f)
        assertTrue(f.ascent > 0.5f && f.descent > 0.1f)
    }

    @Test
    fun wrapKeepsLinesInsideTheWidth() {
        val face = Fonts.face(Fonts.DEFAULT, false, false)
        val lines = TextLayout.wrap("The quick brown fox jumps over the lazy dog again and again", face, 12f, 100f)
        assertTrue(lines.size > 2)
        lines.forEach { assertTrue(face.width(it, 12f) <= 100.01f, it) }
        assertEquals("The quick brown fox jumps over the lazy dog again and again", lines.joinToString(" "))
        // a word wider than the box is cut
        val long = TextLayout.wrap("Supercalifragilisticexpialidocious", face, 12f, 50f)
        assertTrue(long.size > 1)
        assertEquals("Supercalifragilisticexpialidocious", long.joinToString(""))
        // line breaks typed by the user stay, also empty lines
        assertEquals(listOf("a", "", "b"), TextLayout.wrap("a\n\nb", face, 12f, 100f))
    }

    @Test
    fun shrinkMakesTheTextFit() {
        val text = "This sentence is too long for a small box at this size."
        val wrap = TextLayout.layout(TextBox(0, Box(0f, 0f, 120f, 30f), text, TextStyle(size = 14f)))
        assertTrue(wrap.overflow)
        assertEquals(14f, wrap.size)
        val shrink = TextLayout.layout(TextBox(0, Box(0f, 0f, 120f, 30f), text, TextStyle(size = 14f, fit = Fit.SHRINK)))
        assertFalse(shrink.overflow)
        assertTrue(shrink.size < 14f)
        assertEquals(text, shrink.lines.joinToString(" ") { it.text })
    }

    @Test
    fun alignmentPlacesLines() {
        val box = Box(0f, 0f, 200f, 100f)
        val r = TextLayout.layout(TextBox(0, box, "Hi", TextStyle(align = HAlign.RIGHT, valign = VAlign.BOTTOM)))
        val l = r.lines.single()
        assertEquals(200f - TextLayout.PAD, l.x + l.width, 0.01f)
        assertTrue(l.baseline > 80f)
        val c = TextLayout.layout(TextBox(0, box, "Hi", TextStyle(align = HAlign.CENTER))).lines.single()
        assertEquals(100f, c.x + c.width / 2, 0.01f)
    }

    // ------------------------------------------------------------------ writing into pages

    @Test
    fun textGoesWhereTheBoxWasDrawn() {
        val s = PdfSession.open(blank(1))
        s.add(TextBox(0, Box(100f, 200f, 300f, 40f), "Hello there", TextStyle(size = 14f)))
        val out = File(tmp, "out.pdf")
        s.save(out)
        val w = words(out)
        val hello = w.first { it.first == "Hello" }.second
        assertEquals(100f + TextLayout.PAD, hello[0], 1.5f)
        assertTrue(hello[1] >= 199f && hello[3] <= 240f, "inside the box: ${hello.toList()}")
        assertEquals("Hello there", pageText(out, 1))
    }

    @Test
    fun textOnARotatedPageGoesWhereItWasDrawn() {
        for (rot in listOf(90, 180, 270)) {
            val s = PdfSession.open(blank(1, "r$rot.pdf", rot))
            val sp = s.space(0)
            if (rot != 180) assertEquals(PDRectangle.LETTER.height, sp.width)
            s.add(TextBox(0, Box(50f, 60f, 300f, 40f), "Turned page", TextStyle()))
            val out = File(tmp, "rot$rot.pdf")
            s.save(out)
            val turned = words(out).first { it.first == "Turned" }.second
            assertEquals(50f + TextLayout.PAD, turned[0], 1.5f, "rotation $rot")
            assertTrue(turned[1] >= 59f && turned[3] <= 100f, "rotation $rot: ${turned.toList()}")
        }
    }

    @Test
    fun accentsAndOtherLettersAreSaved() {
        val s = PdfSession.open(blank(1))
        s.add(TextBox(0, Box(50f, 50f, 400f, 40f), "Brașov café Ünter", TextStyle(font = "DejaVu Sans")))
        val out = File(tmp, "acc.pdf")
        s.save(out)
        assertEquals("Brașov café Ünter", pageText(out, 1))
    }

    @Test
    fun drawingsAndPicturesAreWritten() {
        val s = PdfSession.open(blank(1))
        s.add(Shape(0, ShapeKind.PEN, listOf(10f, 10f, 50f, 60f, 90f, 20f), 0xFF0000, 3f))
        s.add(Shape.ofBox(0, ShapeKind.WHITEOUT, Box(100f, 100f, 50f, 20f), 0, 0f))
        s.add(Shape.ofBox(0, ShapeKind.ELLIPSE, Box(200f, 100f, 50f, 20f), 0x0000FF, 2f, opacity = 0.5f))
        s.add(Shape(0, ShapeKind.ARROW, listOf(300f, 300f, 400f, 350f), 0x00AA00, 2f))
        val img = java.awt.image.BufferedImage(20, 10, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val png = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
        s.add(Picture(0, Box(300f, 400f, 100f, 50f), png, 20, 10))
        val out = File(tmp, "draw.pdf")
        s.save(out)
        PdfSession.load(out.readBytes()).use { d ->
            val content = String(d.getPage(0).contentStreams.asSequence().flatMap { it.toByteArray().asSequence() }.toList().toByteArray(), Charsets.ISO_8859_1)
            assertTrue(content.contains(" c") || content.contains(" c\n"), "ellipse curves")
            assertTrue(content.contains("Do"), "picture drawn")
            assertTrue(d.getPage(0).resources.xObjectNames.count() >= 1)
        }
    }

    // ------------------------------------------------------------------ session

    @Test
    fun saveKeepsABackupAndUndoWorks() {
        val f = blank(1, "keep.pdf")
        val before = f.readBytes()
        val s = PdfSession.open(f)
        val t = TextBox(0, Box(10f, 10f, 100f, 30f), "one")
        s.add(t)
        assertTrue(s.changed)
        s.replace(t, t.copy(text = "two"))
        assertEquals("two", (s.overlays.single() as TextBox).text)
        s.undo()
        assertEquals("one", (s.overlays.single() as TextBox).text)
        s.redo()
        assertEquals("two", (s.overlays.single() as TextBox).text)
        s.undo(); s.undo()
        assertTrue(s.overlays.isEmpty())
        assertFalse(s.changed)
        s.redo(); s.redo()
        s.save()
        assertFalse(s.changed)
        assertTrue(s.overlays.isEmpty())
        assertTrue(File(f.path + ".bak").readBytes().contentEquals(before))
        assertEquals("two", pageText(f, 1))
        // a second save does not replace the backup of the original
        s.add(TextBox(0, Box(10f, 100f, 100f, 30f), "three"))
        s.save()
        assertTrue(File(f.path + ".bak").readBytes().contentEquals(before))
    }

    @Test
    fun pageChangesCarryOverlaysAlong() {
        val s = PdfSession.open(blank(4, "four.pdf"))
        s.add(TextBox(1, Box(10f, 10f, 100f, 30f), "page two"))
        s.add(TextBox(3, Box(10f, 10f, 100f, 30f), "page four"))
        s.deletePages(listOf(0))
        assertEquals(3, s.pageCount)
        assertEquals(listOf(0, 2), s.overlays.map { it.page })
        s.movePage(2, 0)
        assertEquals(listOf(1, 0), s.overlays.map { it.page })
        s.undo()
        assertEquals(listOf(0, 2), s.overlays.map { it.page })
        s.undo()
        assertEquals(4, s.pageCount)
        assertEquals(listOf(1, 3), s.overlays.map { it.page })
        s.redo()
        assertEquals(3, s.pageCount)
        assertThrows<IllegalArgumentException> { s.deletePages(listOf(0, 1, 2)) }
        s.rotatePages(listOf(0), 90)
        assertEquals(90, s.doc.getPage(0).rotation)
        assertEquals(listOf(2), s.overlays.map { it.page }) // the one on page 1 was written into it
        val out = File(tmp, "pages.pdf")
        s.save(out)
        assertEquals("page two", pageText(out, 1))
        assertEquals("page four", pageText(out, 3))
    }

    @Test
    fun insertExtractAndMerge() {
        val a = blank(2, "a.pdf")
        val b = blank(3, "b.pdf")
        val s = PdfSession.open(a)
        s.add(TextBox(1, Box(10f, 10f, 100f, 30f), "last of a"))
        s.insertPdf(b, after = 0)
        assertEquals(5, s.pageCount)
        assertEquals(4, s.overlays.single().page)
        val ex = File(tmp, "ex.pdf")
        s.extractPages(listOf(4, 0), ex)
        assertEquals(2, Convert.pageCount(ex))
        assertEquals("last of a", pageText(ex, 1))
        val m = File(tmp, "m.pdf")
        PdfSession.merge(listOf(a, b, a), m)
        assertEquals(7, Convert.pageCount(m))
    }

    // ------------------------------------------------------------------ tables

    @Test
    fun layoutTextSplitsIntoColumns() {
        val page = """
            Stand    Species     Volume m3
            A1       Fd          1,234.50
            A2       Cw            (12)
            B7                     45%
        """.trimIndent()
        val rows = Tables.split(page)
        assertEquals(listOf("Stand", "Species", "Volume m3"), rows[0])
        assertEquals(listOf("A1", "Fd", "1,234.50"), rows[1])
        assertEquals(listOf("B7", "", "45%"), rows[3])
        assertEquals(1234.5, (Tables.value("1,234.50") as org.odseditor.core.Value.Num).v)
        assertEquals(-12.0, (Tables.value("(12)") as org.odseditor.core.Value.Num).v)
        assertEquals(0.45, (Tables.value("45%") as org.odseditor.core.Value.Num).v, 1e-9)
        assertTrue(Tables.value("0012") is org.odseditor.core.Value.Text)
        assertEquals("a,\"b,c\"\n", Tables.csv(listOf(listOf("a", "b,c"))))
    }

    @Test
    fun flowingTextJoinsLines() {
        val d = Convert.flowingText("First line of a para-\ngraph goes on\nhere.\n\nSecond one.\n\u000CThird on page two.\n")
        val texts = d.blocks.map { (it as org.odseditor.core.convert.ParaData).text }
        assertEquals(listOf("First line of a paragraph goes on here.", "Second one.", "Third on page two."), texts)
    }
}
