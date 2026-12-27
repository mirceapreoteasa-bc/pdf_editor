package org.pdfeditor.core

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import org.apache.pdfbox.util.Matrix
import java.io.File
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * The page as it is shown: [width] x [height] points after its crop box and rotation.
 * [matrix] turns shown coordinates (origin bottom-left, y up) into the page's own PDF coordinates.
 */
class PageSpace(page: PDPage) {
    val rotation: Int = ((page.rotation % 360) + 360) % 360
    private val crop = page.cropBox
    val width: Float = if (rotation == 90 || rotation == 270) crop.height else crop.width
    val height: Float = if (rotation == 90 || rotation == 270) crop.width else crop.height

    val matrix: Matrix get() {
        val llx = crop.lowerLeftX; val lly = crop.lowerLeftY
        val cw = crop.width; val ch = crop.height
        return when (rotation) {
            90 -> Matrix(0f, 1f, -1f, 0f, llx + cw, lly)
            180 -> Matrix(-1f, 0f, 0f, -1f, llx + cw, lly + ch)
            270 -> Matrix(0f, -1f, 1f, 0f, llx, lly + ch)
            else -> Matrix(1f, 0f, 0f, 1f, llx, lly)
        }
    }
}

/** Writes overlays into the pages of a document for good. */
object Flatten {

    fun apply(doc: PDDocument, overlays: List<Overlay>) {
        val fonts = HashMap<String, PDType0Font>()
        for ((pageNo, list) in overlays.groupBy { it.page }) {
            if (pageNo < 0 || pageNo >= doc.numberOfPages) continue
            val page = doc.getPage(pageNo)
            val space = PageSpace(page)
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                cs.transform(space.matrix)
                for (o in list) {
                    cs.saveGraphicsState()
                    when (o) {
                        is TextBox -> text(doc, cs, o, space.height, fonts)
                        is Shape -> shape(cs, o, space.height)
                        is Picture -> picture(doc, cs, o, space.height)
                    }
                    cs.restoreGraphicsState()
                }
            }
        }
    }

    private fun color(c: Rgb) = floatArrayOf(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f)

    private fun PDPageContentStream.fillColor(c: Rgb) { val f = color(c); setNonStrokingColor(f[0], f[1], f[2]) }
    private fun PDPageContentStream.strokeColor(c: Rgb) { val f = color(c); setStrokingColor(f[0], f[1], f[2]) }

    private fun PDPageContentStream.alpha(a: Float) {
        if (a >= 0.999f) return
        val gs = PDExtendedGraphicsState()
        gs.strokingAlphaConstant = a
        gs.nonStrokingAlphaConstant = a
        setGraphicsStateParameters(gs)
    }

    private fun text(doc: PDDocument, cs: PDPageContentStream, t: TextBox, h: Float, fonts: HashMap<String, PDType0Font>) {
        val b = t.box
        val st = t.style
        val top = h - b.y
        if (st.background != null) {
            cs.fillColor(st.background)
            cs.addRect(b.x, top - b.h, b.w, b.h)
            cs.fill()
        }
        if (st.border != null) {
            cs.strokeColor(st.border)
            cs.setLineWidth(0.75f)
            cs.addRect(b.x, top - b.h, b.w, b.h)
            cs.stroke()
        }
        val lay = TextLayout.layout(t)
        if (lay.lines.isEmpty()) return
        // keep the text inside its box
        cs.addRect(b.x, top - b.h, b.w, b.h)
        cs.clip()
        val file: File = lay.face.file
        val font = fonts.getOrPut(file.path) { file.inputStream().use { PDType0Font.load(doc, it, true) } }
        cs.fillColor(st.color)
        for (line in lay.lines) {
            if (line.text.isEmpty()) continue
            cs.beginText()
            cs.setFont(font, lay.size)
            cs.newLineAtOffset(b.x + line.x, top - line.baseline)
            cs.showText(line.text)
            cs.endText()
        }
        if (st.underline) {
            cs.strokeColor(st.color)
            cs.setLineWidth(maxOf(0.5f, lay.size / 16f))
            for (line in lay.lines) {
                if (line.text.isBlank()) continue
                val y = top - line.baseline - lay.size * 0.12f
                cs.moveTo(b.x + line.x, y)
                cs.lineTo(b.x + line.x + line.width, y)
                cs.stroke()
            }
        }
    }

    private fun shape(cs: PDPageContentStream, s: Shape, h: Float) {
        cs.alpha(s.opacity)
        cs.setLineWidth(s.width)
        cs.setLineCapStyle(1) // round
        cs.setLineJoinStyle(1)
        cs.strokeColor(s.color)
        val p = s.points
        when (s.kind) {
            ShapeKind.PEN, ShapeKind.HIGHLIGHT -> {
                if (p.size < 2) return
                cs.moveTo(p[0], h - p[1])
                if (p.size == 2) cs.lineTo(p[0] + 0.01f, h - p[1])
                for (i in 1 until p.size / 2) cs.lineTo(p[2 * i], h - p[2 * i + 1])
                cs.stroke()
            }
            ShapeKind.LINE, ShapeKind.ARROW -> {
                if (p.size < 4) return
                cs.moveTo(p[0], h - p[1]); cs.lineTo(p[2], h - p[3]); cs.stroke()
                if (s.kind == ShapeKind.ARROW) {
                    val head = arrowHead(p[0], p[1], p[2], p[3], s.width)
                    cs.fillColor(s.color)
                    cs.moveTo(p[2], h - p[3])
                    cs.lineTo(head[0], h - head[1])
                    cs.lineTo(head[2], h - head[3])
                    cs.closePath()
                    cs.fill()
                }
            }
            ShapeKind.RECT, ShapeKind.WHITEOUT -> {
                val b = s.box
                cs.addRect(b.x, h - b.bottom, b.w, b.h)
                fillOrStroke(cs, s)
            }
            ShapeKind.ELLIPSE -> {
                val b = s.box
                ellipse(cs, b.x + b.w / 2, h - (b.y + b.h / 2), b.w / 2, b.h / 2)
                fillOrStroke(cs, s)
            }
        }
    }

    private fun fillOrStroke(cs: PDPageContentStream, s: Shape) {
        val fill = s.fill ?: if (s.kind == ShapeKind.WHITEOUT) 0xFFFFFF else null
        val stroke = s.kind != ShapeKind.WHITEOUT && s.width > 0
        if (fill != null) cs.fillColor(fill)
        when {
            fill != null && stroke -> cs.fillAndStroke()
            fill != null -> cs.fill()
            else -> cs.stroke()
        }
    }

    /** The two back corners of an arrow head at (x2, y2), in shown (y down) coordinates. */
    fun arrowHead(x1: Float, y1: Float, x2: Float, y2: Float, width: Float): FloatArray {
        val len = maxOf(8f, width * 4f)
        val a = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
        val spread = Math.toRadians(25.0)
        return floatArrayOf(
            (x2 - len * cos(a - spread)).toFloat(), (y2 - len * sin(a - spread)).toFloat(),
            (x2 - len * cos(a + spread)).toFloat(), (y2 - len * sin(a + spread)).toFloat(),
        )
    }

    private fun ellipse(cs: PDPageContentStream, cx: Float, cy: Float, rx: Float, ry: Float) {
        val k = 0.5522848f
        cs.moveTo(cx + rx, cy)
        cs.curveTo(cx + rx, cy + k * ry, cx + k * rx, cy + ry, cx, cy + ry)
        cs.curveTo(cx - k * rx, cy + ry, cx - rx, cy + k * ry, cx - rx, cy)
        cs.curveTo(cx - rx, cy - k * ry, cx - k * rx, cy - ry, cx, cy - ry)
        cs.curveTo(cx + k * rx, cy - ry, cx + rx, cy - k * ry, cx + rx, cy)
        cs.closePath()
    }

    private fun picture(doc: PDDocument, cs: PDPageContentStream, p: Picture, h: Float) {
        val img = PDImageXObject.createFromByteArray(doc, p.bytes, "picture")
        cs.drawImage(img, p.box.x, h - p.box.bottom, p.box.w, p.box.h)
    }
}
