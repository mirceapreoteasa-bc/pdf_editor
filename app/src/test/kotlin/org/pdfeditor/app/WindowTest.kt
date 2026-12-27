package org.pdfeditor.app

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.pdfeditor.core.Convert
import org.pdfeditor.core.Shape
import org.pdfeditor.core.TextBox
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities

/**
 * Drives the real window with made-up mouse events (the real mouse is not moved).
 * Needs a screen: skipped when there is none. PDFEDITOR_SHOTS=dir keeps pictures of the window.
 */
class WindowTest {
    @TempDir lateinit var tmp: File

    private fun onEdt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)
    private fun <T> edt(block: () -> T): T { var r: T? = null; SwingUtilities.invokeAndWait { r = block() }; @Suppress("UNCHECKED_CAST") return r as T }

    private fun waitFor(what: String, seconds: Int = 60, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (System.currentTimeMillis() < end) {
            if (edt(cond)) return
            Thread.sleep(100)
        }
        throw AssertionError("Waited too long for: $what")
    }

    private fun mouse(w: MainWindow, id: Int, p: Point, clicks: Int = 1) = onEdt {
        val v = w.view
        val mods = if (id == MouseEvent.MOUSE_RELEASED) 0 else InputEvent.BUTTON1_DOWN_MASK
        v.dispatchEvent(MouseEvent(v, id, System.currentTimeMillis(), mods, p.x, p.y, clicks, false, MouseEvent.BUTTON1))
    }

    private fun drag(w: MainWindow, a: Point, b: Point) {
        mouse(w, MouseEvent.MOUSE_PRESSED, a)
        for (i in 1..10) mouse(w, MouseEvent.MOUSE_DRAGGED, Point(a.x + (b.x - a.x) * i / 10, a.y + (b.y - a.y) * i / 10))
        mouse(w, MouseEvent.MOUSE_RELEASED, b)
    }

    /** Screen point in the view for (x, y) points on page 0. */
    private fun at(w: MainWindow, x: Float, y: Float): Point = edt {
        val v = w.view
        val pageW = w.session!!.space(0).width * v.zoom
        val left = (maxOf(v.width, v.preferredSize.width) - pageW) / 2
        Point((left + x * v.zoom).toInt(), (18 + y * v.zoom).toInt())
    }

    private fun shot(w: MainWindow, name: String) {
        val dir = System.getenv("PDFEDITOR_SHOTS")?.let { File(it) } ?: return
        dir.mkdirs()
        val img = edt {
            val r = w.rootPane
            BufferedImage(r.width, r.height, BufferedImage.TYPE_INT_RGB).also { val g = it.createGraphics(); r.paint(g); g.dispose() }
        }
        ImageIO.write(img, "png", File(dir, "$name.png"))
    }

    @Test
    fun drawTextBoxTypeAndSave() {
        assumeTrue(!GraphicsEnvironment.isHeadless() && System.getenv("DISPLAY") != null)
        val pdf = File(tmp, "form.pdf")
        PDDocument().use { d -> repeat(2) { d.addPage(PDPage(PDRectangle.LETTER)) }; d.save(pdf) }

        val w = edt { MainWindow().apply { isVisible = true } }
        try {
            onEdt { w.openFile(pdf) }
            waitFor("the PDF to open") { w.session != null && w.view.width > 0 }
            Thread.sleep(800) // fit width and the first render
            onEdt { w.setTool(Tool.TEXT) }
            drag(w, at(w, 100f, 100f), at(w, 400f, 160f))
            val box = edt { w.view.selected as TextBox }
            assertEquals(100f, box.box.x, 1.5f)
            assertEquals(300f, box.box.w, 1.5f)
            assertTrue(edt { w.style.text.isFocusOwner || w.style.text.isEnabled })
            onEdt { w.style.text.text = "Block 12 – Fd 120 m³" }
            val typed = edt { w.view.selected as TextBox }
            assertEquals("Block 12 – Fd 120 m³", typed.text)
            assertEquals(1, edt { w.session!!.overlays.size })
            shot(w, "1-text-box")

            // a pen stroke and a rectangle
            onEdt { w.setTool(Tool.PEN) }
            drag(w, at(w, 100f, 300f), at(w, 300f, 360f))
            onEdt { w.setTool(Tool.RECT) }
            drag(w, at(w, 320f, 300f), at(w, 450f, 380f))
            assertEquals(3, edt { w.session!!.overlays.size })
            assertTrue(edt { w.session!!.overlays.filterIsInstance<Shape>().size } == 2)

            // select the text box again and move it 50 pt down
            onEdt { w.setTool(Tool.SELECT) }
            drag(w, at(w, 200f, 130f), at(w, 200f, 180f))
            val moved = edt { w.session!!.overlays.filterIsInstance<TextBox>().single() }
            assertEquals(150f, moved.box.y, 2f)
            shot(w, "2-drawings")

            // undo the move, redo it
            onEdt { w.rootPane.actionMap.get("undo").actionPerformed(null) }
            assertEquals(100f, edt { w.session!!.overlays.filterIsInstance<TextBox>().single().box.y }, 2f)
            onEdt { w.rootPane.actionMap.get("redo").actionPerformed(null) }
            assertEquals(150f, edt { w.session!!.overlays.filterIsInstance<TextBox>().single().box.y }, 2f)

            val out = File(tmp, "filled.pdf")
            onEdt { w.writeTo(out) }
            waitFor("saving") { w.session?.changed == false && w.status.text.startsWith("Saved") }
            assertFalse(edt { w.session!!.changed })
            val text = Convert.pdftotext(out, layout = false)
            assertTrue(text.contains("Block 12 – Fd 120 m³"), text)
            shot(w, "3-saved")
        } finally {
            onEdt { w.dispose() }
        }
    }
}
