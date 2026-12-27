package org.pdfeditor.app

import org.pdfeditor.core.Box
import org.pdfeditor.core.Flatten
import org.pdfeditor.core.Overlay
import org.pdfeditor.core.Picture
import org.pdfeditor.core.Shape
import org.pdfeditor.core.ShapeKind
import org.pdfeditor.core.TextBox
import org.pdfeditor.core.TextLayout
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.util.WeakHashMap
import javax.imageio.ImageIO

/**
 * Draws overlays on screen the way [Flatten] writes them into the PDF: same text layout (from
 * pdf-core), same font files, same positions.
 */
object OverlayPainter {
    private val fonts = HashMap<String, Font>()
    private val pictures = WeakHashMap<ByteArray, BufferedImage?>()

    fun awtFont(file: File): Font = fonts.getOrPut(file.path) {
        try { Font.createFont(Font.TRUETYPE_FONT, file) } catch (e: Exception) { Font(Font.SANS_SERIF, Font.PLAIN, 1) }
    }

    fun image(bytes: ByteArray): BufferedImage? = pictures.getOrPut(bytes) {
        try { ImageIO.read(bytes.inputStream()) } catch (e: Exception) { null }
    }

    /** Draws [o] with the page's top-left corner at (ox, oy) and [z] screen pixels per point. */
    fun paint(g0: Graphics2D, o: Overlay, ox: Double, oy: Double, z: Double) {
        val g = g0.create() as Graphics2D
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.translate(ox, oy)
            g.scale(z, z)
            when (o) {
                is TextBox -> text(g, o)
                is Shape -> shape(g, o)
                is Picture -> picture(g, o)
            }
        } finally {
            g.dispose()
        }
    }

    private fun rect(b: Box) = Rectangle2D.Float(b.x, b.y, b.w, b.h)

    private fun text(g: Graphics2D, t: TextBox) {
        val st = t.style
        val b = t.box
        st.background?.let { g.color = Color(it); g.fill(rect(b)) }
        st.border?.let { g.color = Color(it); g.stroke = BasicStroke(0.75f); g.draw(rect(b)) }
        val lay = TextLayout.layout(t)
        val clip = g.clip
        g.clip(rect(b))
        g.font = awtFont(lay.face.file).deriveFont(lay.size)
        g.color = Color(st.color)
        for (line in lay.lines) {
            if (line.text.isEmpty()) continue
            g.drawString(line.text, b.x + line.x, b.y + line.baseline)
        }
        if (st.underline) {
            g.stroke = BasicStroke(maxOf(0.5f, lay.size / 16f))
            for (line in lay.lines) {
                if (line.text.isBlank()) continue
                val y = b.y + line.baseline + lay.size * 0.12f
                g.draw(Line2D.Float(b.x + line.x, y, b.x + line.x + line.width, y))
            }
        }
        g.clip = clip
    }

    private fun shape(g: Graphics2D, s: Shape) {
        if (s.opacity < 0.999f) g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, s.opacity)
        g.stroke = BasicStroke(s.width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.color = Color(s.color)
        val p = s.points
        when (s.kind) {
            ShapeKind.PEN, ShapeKind.HIGHLIGHT -> {
                if (p.size < 2) return
                val path = Path2D.Float()
                path.moveTo(p[0], p[1])
                if (p.size == 2) path.lineTo(p[0] + 0.01f, p[1])
                for (i in 1 until p.size / 2) path.lineTo(p[2 * i], p[2 * i + 1])
                g.draw(path)
            }
            ShapeKind.LINE, ShapeKind.ARROW -> {
                if (p.size < 4) return
                g.draw(Line2D.Float(p[0], p[1], p[2], p[3]))
                if (s.kind == ShapeKind.ARROW) {
                    val h = Flatten.arrowHead(p[0], p[1], p[2], p[3], s.width)
                    val head = Path2D.Float()
                    head.moveTo(p[2], p[3]); head.lineTo(h[0], h[1]); head.lineTo(h[2], h[3]); head.closePath()
                    g.fill(head)
                }
            }
            ShapeKind.RECT, ShapeKind.ELLIPSE, ShapeKind.WHITEOUT -> {
                val b = s.box
                val sh = if (s.kind == ShapeKind.ELLIPSE) Ellipse2D.Float(b.x, b.y, b.w, b.h) else rect(b)
                val fill = s.fill ?: if (s.kind == ShapeKind.WHITEOUT) 0xFFFFFF else null
                if (fill != null) { g.color = Color(fill); g.fill(sh) }
                if (s.kind != ShapeKind.WHITEOUT && s.width > 0) { g.color = Color(s.color); g.draw(sh) }
            }
        }
    }

    private fun picture(g: Graphics2D, p: Picture) {
        val img = image(p.bytes)
        if (img == null) {
            g.color = Color.LIGHT_GRAY; g.fill(rect(p.box)); return
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        val at = java.awt.geom.AffineTransform()
        at.translate(p.box.x.toDouble(), p.box.y.toDouble())
        at.scale(p.box.w.toDouble() / img.width, p.box.h.toDouble() / img.height)
        g.drawImage(img, at, null)
    }

    /** Frame for overlays not saved yet / selected / text that does not fit. */
    fun frame(g0: Graphics2D, o: Overlay, ox: Double, oy: Double, z: Double, selected: Boolean) {
        val g = g0.create() as Graphics2D
        val b = o.bounds
        val x = ox + b.x * z; val y = oy + b.y * z; val w = b.w * z; val h = b.h * z
        val overflow = o is TextBox && TextLayout.layout(o).overflow
        if (selected || overflow || o is TextBox) {
            g.stroke = BasicStroke(if (selected) 1.5f else 1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(5f, 4f), 0f)
            g.color = when {
                overflow -> Color(0xD50000)
                selected -> Color(0x1565C0)
                else -> Color(0x90A4AE)
            }
            g.draw(Rectangle2D.Double(x, y, w, h))
        }
        if (selected) {
            g.stroke = BasicStroke(1f)
            for ((hx, hy) in handles(o, ox, oy, z)) {
                g.color = Color.WHITE; g.fillRect(hx.toInt() - 4, hy.toInt() - 4, 8, 8)
                g.color = Color(0x1565C0); g.drawRect(hx.toInt() - 4, hy.toInt() - 4, 8, 8)
            }
        }
        g.dispose()
    }

    /** Box-like overlays can be resized from 8 handles; lines from their two ends; pen strokes not at all. */
    fun resizable(o: Overlay) = when (o) {
        is TextBox, is Picture -> true
        is Shape -> o.kind in setOf(ShapeKind.RECT, ShapeKind.ELLIPSE, ShapeKind.WHITEOUT, ShapeKind.LINE, ShapeKind.ARROW)
    }

    /** Handle places on screen. Box overlays: 0 = top-left, clockwise to 7 = left middle. Lines: 0 = start, 1 = end. */
    fun handles(o: Overlay, ox: Double, oy: Double, z: Double): List<Pair<Double, Double>> {
        if (!resizable(o)) return emptyList()
        if (o is Shape && (o.kind == ShapeKind.LINE || o.kind == ShapeKind.ARROW)) {
            val p = o.points
            return listOf(ox + p[0] * z to oy + p[1] * z, ox + p[2] * z to oy + p[3] * z)
        }
        val b = boxOf(o)
        val x1 = ox + b.x * z; val y1 = oy + b.y * z; val x2 = ox + b.right * z; val y2 = oy + b.bottom * z
        val mx = (x1 + x2) / 2; val my = (y1 + y2) / 2
        return listOf(x1 to y1, mx to y1, x2 to y1, x2 to my, x2 to y2, mx to y2, x1 to y2, x1 to my)
    }

    fun boxOf(o: Overlay): Box = when (o) {
        is TextBox -> o.box
        is Picture -> o.box
        is Shape -> o.box
    }
}
