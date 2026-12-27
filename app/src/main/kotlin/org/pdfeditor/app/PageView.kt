package org.pdfeditor.app

import org.apache.pdfbox.rendering.PDFRenderer
import org.pdfeditor.core.Box
import org.pdfeditor.core.Overlay
import org.pdfeditor.core.PdfSession
import org.pdfeditor.core.Picture
import org.pdfeditor.core.Shape
import org.pdfeditor.core.ShapeKind
import org.pdfeditor.core.TextBox
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Point
import java.awt.Rectangle
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.util.concurrent.Executors
import javax.swing.JComponent
import javax.swing.JViewport
import javax.swing.Scrollable
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class Tool(val label: String, val hint: String) {
    SELECT("Select", "Click a text box, drawing or picture to pick it; drag to move it, drag a corner to resize. Double-click a text box to type in it."),
    TEXT("Text", "Drag a rectangle where the text goes, then type in the Text box panel on the right."),
    PEN("Pen", "Hold the mouse button and draw."),
    HIGHLIGHT("Highlight", "Drag over the text to highlight it."),
    LINE("Line", "Drag from one end of the line to the other."),
    ARROW("Arrow", "Drag from the tail to the point of the arrow."),
    RECT("Rectangle", "Drag a rectangle."),
    ELLIPSE("Ellipse", "Drag the rectangle the ellipse fits in."),
    WHITEOUT("White-out", "Drag over what should be hidden: it is covered with white. Then use Text to write on it."),
    IMAGE("Picture", "Drag a rectangle where the picture goes (it keeps its shape), or click to put it at its own size."),
}

/** What the page view needs from the window around it. */
interface PageHost {
    fun selectionChanged(o: Overlay?)
    fun overlayCreated(o: Overlay)
    fun sessionChanged()
    /** The style for a new text box / drawing of [tool] on [page] inside [box] (null box for strokes). */
    fun newText(page: Int, box: Box): TextBox
    fun newShape(page: Int, tool: Tool, points: List<Float>): Shape
    fun newPicture(page: Int, area: Box?, x: Float, y: Float): Picture?
    fun editText()
    fun deleteSelected()
    fun currentPageChanged(page: Int)
}

/**
 * All pages one under the other, with the overlays on top. Pages are rendered by PDFBox on one
 * background thread; the screen shows a white page until its picture is ready.
 */
class PageView(private val host: PageHost) : JComponent(), Scrollable {
    var session: PdfSession? = null
        set(v) { field = v; images.clear(); renderer = null; selected = null; drag = null; relayout(); repaint() }
    var tool = Tool.SELECT
        set(v) { field = v; cursor = if (v == Tool.SELECT) Cursor.getDefaultCursor() else Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR) }
    /** Screen pixels per point. */
    var zoom = 1.25
        private set
    var selected: Overlay? = null
        private set

    private val gap = 18
    private var rects: List<Rectangle> = emptyList()
    private var laidOutFor = -1

    private class Rendered(val image: BufferedImage, val scale: Double, val pagesVersion: Int)
    private val images = HashMap<Int, Rendered>()
    private val pending = HashSet<Int>()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "render").apply { isDaemon = true } }
    private var renderer: Pair<org.apache.pdfbox.pdmodel.PDDocument, PDFRenderer>? = null
    private var deviceScale = 1.0
    private var lastCurrent = -1

    init {
        isOpaque = true
        background = Ui.PAGE_BG
        isFocusable = true
        val m = Mouse()
        addMouseListener(m)
        addMouseMotionListener(m)
        addMouseWheelListener(m)
        addKeyListener(Keys())
    }

    // ------------------------------------------------------------------ layout

    fun relayout() {
        val s = session
        if (s == null) { rects = emptyList(); preferredSize = Dimension(400, 400); revalidate(); return }
        val list = ArrayList<Rectangle>()
        var y = gap
        var maxW = 0
        synchronized(s) {
            for (i in 0 until s.pageCount) {
                val sp = s.space(i)
                val w = (sp.width * zoom).roundToInt(); val h = (sp.height * zoom).roundToInt()
                list.add(Rectangle(0, y, w, h))
                y += h + gap
                maxW = maxOf(maxW, w)
            }
        }
        rects = list
        laidOutFor = s.pagesVersion
        preferredSize = Dimension(maxW + 2 * gap, y)
        revalidate()
    }

    /** Pages are centred in the visible width. */
    private fun pageRect(i: Int): Rectangle {
        val r = rects[i]
        val w = maxOf(width, preferredSize.width)
        return Rectangle((w - r.width) / 2, r.y, r.width, r.height)
    }

    fun pagesChanged() {
        val s = session ?: return
        if (laidOutFor != s.pagesVersion) {
            images.clear()
            relayout()
        }
        if (selected != null && s.overlays.none { it === selected }) select(null)
        repaint()
    }

    fun setZoom(z: Double, keep: Point? = null) {
        val nz = z.coerceIn(0.1, 8.0)
        if (abs(nz - zoom) < 1e-6) return
        val vp = parent as? JViewport
        val anchor = keep ?: vp?.let { Point(it.viewPosition.x + it.width / 2, it.viewPosition.y + it.height / 2) }
        val before = anchor?.let { pageAt(it, true) }
        zoom = nz
        relayout()
        if (vp != null && before != null && anchor != null) {
            SwingUtilities.invokeLater {
                val r = pageRect(before.first)
                val px = r.x + before.second * zoom
                val py = r.y + before.third * zoom
                val offX = anchor.x - vp.viewPosition.x
                val offY = anchor.y - vp.viewPosition.y
                vp.viewPosition = Point(maxOf(0, (px - offX).toInt()), maxOf(0, (py - offY).toInt()))
            }
        }
        repaint()
    }

    fun fitWidth() {
        val s = session ?: return
        val vp = parent as? JViewport ?: return
        var maxW = 1f
        synchronized(s) { for (i in 0 until s.pageCount) maxW = maxOf(maxW, s.space(i).width) }
        setZoom(((vp.width - 2 * gap - 4).toDouble() / maxW).coerceAtLeast(0.1))
    }

    fun fitPage() {
        val s = session ?: return
        val vp = parent as? JViewport ?: return
        val sp = synchronized(s) { s.space(currentPage()) }
        setZoom(minOf((vp.width - 2 * gap).toDouble() / sp.width, (vp.height - 2 * gap).toDouble() / sp.height))
        goToPage(currentPage())
    }

    fun currentPage(): Int {
        val vp = parent as? JViewport ?: return 0
        if (rects.isEmpty()) return 0
        val mid = vp.viewPosition.y + vp.height / 3
        val i = rects.indexOfFirst { it.y + it.height + gap > mid }
        return if (i < 0) rects.size - 1 else i
    }

    fun goToPage(i: Int) {
        if (i !in rects.indices) return
        val vp = parent as? JViewport ?: return
        vp.viewPosition = Point(vp.viewPosition.x, maxOf(0, rects[i].y - gap / 2))
        repaint()
    }

    // ------------------------------------------------------------------ painting

    override fun paintComponent(g0: Graphics) {
        val g = g0 as Graphics2D
        deviceScale = g.transform.scaleX
        g.color = background
        g.fill(g.clipBounds ?: Rectangle(0, 0, width, height))
        val s = session ?: return
        if (laidOutFor != s.pagesVersion) relayout()
        val clip = g.clipBounds ?: Rectangle(0, 0, width, height)
        val visible = ArrayList<Int>()
        for (i in rects.indices) {
            val r = pageRect(i)
            if (!r.intersects(clip)) continue
            visible.add(i)
            g.color = Color(0, 0, 0, 70)
            g.fillRect(r.x + 3, r.y + 3, r.width, r.height)
            val img = images[i]
            if (img != null && img.pagesVersion == s.pagesVersion) {
                val old = g.renderingHints
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                g.drawImage(img.image, r.x, r.y, r.width, r.height, null)
                g.setRenderingHints(old)
            } else {
                g.color = Color.WHITE
                g.fill(r)
            }
            if (img == null || img.pagesVersion != s.pagesVersion || abs(img.scale - zoom * deviceScale) > 0.01) requestRender(i)
            for (o in s.on(i)) OverlayPainter.paint(g, o, r.x.toDouble(), r.y.toDouble(), zoom)
            for (o in s.on(i)) OverlayPainter.frame(g, o, r.x.toDouble(), r.y.toDouble(), zoom, o === selected)
            drag?.preview()?.let { p -> if (p.page == i) {
                OverlayPainter.paint(g, p, r.x.toDouble(), r.y.toDouble(), zoom)
                OverlayPainter.frame(g, p, r.x.toDouble(), r.y.toDouble(), zoom, false)
            } }
            drag?.band()?.let { (page, b) -> if (page == i) {
                g.color = Color(0x1565C0)
                g.stroke = BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(4f, 3f), 0f)
                g.draw(Rectangle2D.Double(r.x + b.x * zoom, r.y + b.y * zoom, b.w * zoom, b.h * zoom))
            } }
        }
        // forget pictures of pages far away
        if (images.size > 16) {
            val keep = (visible.minOrNull() ?: 0) - 4..(visible.maxOrNull() ?: 0) + 4
            images.keys.filter { it !in keep }.forEach { images.remove(it) }
        }
        val cur = currentPage()
        if (cur != lastCurrent) { lastCurrent = cur; host.currentPageChanged(cur) }
    }

    private fun requestRender(i: Int) {
        val s = session ?: return
        if (!pending.add(i)) return
        val scale = zoom * deviceScale
        val version = s.pagesVersion
        worker.submit {
            try {
                val img = synchronized(s) {
                    if (session !== s || s.pagesVersion != version || i >= s.pageCount) null
                    else {
                        val r = renderer?.takeIf { it.first === s.doc }?.second ?: PDFRenderer(s.doc).also { renderer = s.doc to it }
                        r.renderImage(i, scale.toFloat())
                    }
                }
                SwingUtilities.invokeLater {
                    pending.remove(i)
                    if (img != null && session === s && s.pagesVersion == version) {
                        images[i] = Rendered(img, scale, version)
                        repaint()
                    }
                }
            } catch (e: Throwable) {
                SwingUtilities.invokeLater { pending.remove(i) }
                System.err.println("Page ${i + 1} could not be drawn: $e")
            }
        }
    }

    // ------------------------------------------------------------------ selection

    fun select(o: Overlay?) {
        val old = selected
        if (old === o) return
        selected = o
        // an empty text box left behind is removed
        if (old is TextBox && old.text.isBlank() && old.style.background == null && old.style.border == null) {
            session?.let { s -> if (s.overlays.any { it === old }) { s.remove(old); host.sessionChanged() } }
        }
        host.selectionChanged(o)
        repaint()
    }

    /** The window changed the selected overlay (typing, style): show the new one as selected. */
    fun replaced(new: Overlay) { selected = new; repaint() }

    // ------------------------------------------------------------------ mouse

    /** (page, x, y) in points for a point on screen. [nearest] = the closest page when between pages. */
    private fun pageAt(p: Point, nearest: Boolean = false): Triple<Int, Float, Float>? {
        if (rects.isEmpty()) return null
        var best = -1
        for (i in rects.indices) {
            val r = pageRect(i)
            if (r.contains(p)) { best = i; break }
        }
        if (best < 0) {
            if (!nearest) return null
            best = rects.indices.minByOrNull { abs(pageRect(it).centerY - p.y) } ?: return null
        }
        val r = pageRect(best)
        return Triple(best, ((p.x - r.x) / zoom).toFloat(), ((p.y - r.y) / zoom).toFloat())
    }

    private fun onPage(page: Int, p: Point): Pair<Float, Float> {
        val r = pageRect(page)
        val s = session!!.space(page)
        val x = ((p.x - r.x) / zoom).toFloat().coerceIn(0f, s.width)
        val y = ((p.y - r.y) / zoom).toFloat().coerceIn(0f, s.height)
        return x to y
    }

    private abstract inner class Drag(val page: Int) {
        open fun preview(): Overlay? = null
        open fun band(): Pair<Int, Box>? = null
        abstract fun move(p: Point, e: MouseEvent)
        abstract fun end(p: Point, e: MouseEvent)
    }

    private var drag: Drag? = null

    /** Moves the selected overlay. */
    private inner class MoveDrag(page: Int, var current: Overlay, val sx: Float, val sy: Float) : Drag(page) {
        val start = current
        var started = false
        override fun move(p: Point, e: MouseEvent) {
            val s = session ?: return
            val (x, y) = onPage(page, p)
            val dx = x - sx; val dy = y - sy
            if (!started && hypot(dx * zoom, dy * zoom) < 3) return
            if (!started) { s.beginChange(); started = true }
            val n = start.moved(dx, dy)
            s.replace(current, n, merge = true)
            current = n
            selected = n
            host.sessionChanged()
            repaint()
        }
        override fun end(p: Point, e: MouseEvent) { if (started) host.selectionChanged(current) }
    }

    /** Resizes the selected overlay from handle [h]. */
    private inner class ResizeDrag(page: Int, var current: Overlay, val h: Int) : Drag(page) {
        val start = current
        var started = false
        override fun move(p: Point, e: MouseEvent) {
            val s = session ?: return
            val (x, y) = onPage(page, p)
            val n = resized(start, h, x, y, e.isShiftDown) ?: return
            if (!started) { s.beginChange(); started = true }
            s.replace(current, n, merge = true)
            current = n
            selected = n
            host.sessionChanged()
            repaint()
        }
        override fun end(p: Point, e: MouseEvent) { if (started) host.selectionChanged(current) }
    }

    private fun resized(o: Overlay, h: Int, x: Float, y: Float, shift: Boolean): Overlay? {
        if (o is Shape && (o.kind == ShapeKind.LINE || o.kind == ShapeKind.ARROW)) {
            val p = o.points.toMutableList()
            if (h == 0) { p[0] = x; p[1] = y } else { p[2] = x; p[3] = y }
            return o.copy(points = p)
        }
        val b = OverlayPainter.boxOf(o)
        var x1 = b.x; var y1 = b.y; var x2 = b.right; var y2 = b.bottom
        when (h) {
            0 -> { x1 = x; y1 = y }
            1 -> y1 = y
            2 -> { x2 = x; y1 = y }
            3 -> x2 = x
            4 -> { x2 = x; y2 = y }
            5 -> y2 = y
            6 -> { x1 = x; y2 = y }
            7 -> x1 = x
        }
        var nb = Box.corners(x1, y1, x2, y2)
        if (nb.w < 4 || nb.h < 4) return null
        // pictures keep their shape unless Shift is held
        if (o is Picture && !shift && h % 2 == 0) {
            val ratio = o.pixelH.toFloat() / o.pixelW
            val w = nb.w; val hh = w * ratio
            nb = if (h == 0 || h == 2) Box(nb.x, nb.bottom - hh, w, hh) else Box(nb.x, nb.y, w, hh)
        }
        return when (o) {
            is TextBox -> o.copy(box = nb)
            is Picture -> o.resized(nb)
            is Shape -> o.copy(points = listOf(nb.x, nb.y, nb.right, nb.bottom))
        }
    }

    /** Drags out a rectangle (text box, shape, picture). */
    private inner class BoxDrag(page: Int, val sx: Float, val sy: Float, val t: Tool) : Drag(page) {
        var ex = sx; var ey = sy
        val box get() = Box.corners(sx, sy, ex, ey)
        override fun preview(): Overlay? = when (t) {
            Tool.LINE, Tool.ARROW, Tool.RECT, Tool.ELLIPSE, Tool.WHITEOUT -> if (box.w + box.h > 1) host.newShape(page, t, listOf(sx, sy, ex, ey)) else null
            else -> null
        }
        override fun band(): Pair<Int, Box>? = if (t == Tool.TEXT || t == Tool.IMAGE) page to box else null
        override fun move(p: Point, e: MouseEvent) {
            val (x, y) = onPage(page, p)
            ex = x; ey = y
            repaint()
        }
        override fun end(p: Point, e: MouseEvent) {
            move(p, e)
            val s = session ?: return
            val small = box.w * zoom < 6 && box.h * zoom < 6
            val o: Overlay? = when (t) {
                Tool.TEXT -> {
                    val b = if (small) {
                        val sp = s.space(page)
                        Box(sx, sy, minOf(220f, sp.width - sx).coerceAtLeast(20f), minOf(40f, sp.height - sy).coerceAtLeast(14f))
                    } else box
                    host.newText(page, b)
                }
                Tool.IMAGE -> host.newPicture(page, if (small) null else box, sx, sy)
                else -> if (small && t != Tool.LINE && t != Tool.ARROW) null
                else if (small) null else host.newShape(page, t, listOf(sx, sy, ex, ey))
            }
            if (o != null) {
                s.add(o)
                host.sessionChanged()
                host.overlayCreated(o)
            }
            repaint()
        }
    }

    /** Freehand pen / highlighter. */
    private inner class StrokeDrag(page: Int, x: Float, y: Float, val t: Tool) : Drag(page) {
        val pts = arrayListOf(x, y)
        override fun preview() = host.newShape(page, t, pts.toList())
        override fun move(p: Point, e: MouseEvent) {
            val (x, y) = onPage(page, p)
            val lx = pts[pts.size - 2]; val ly = pts[pts.size - 1]
            if (hypot((x - lx) * zoom, (y - ly) * zoom) < 1.5) return
            pts.add(x); pts.add(y)
            repaint()
        }
        override fun end(p: Point, e: MouseEvent) {
            val s = session ?: return
            val o = host.newShape(page, t, simplify(pts))
            s.add(o)
            host.sessionChanged()
            host.overlayCreated(o)
            repaint()
        }
    }

    /** Drops points that add nothing (closer than 0.3 pt to the line through their neighbours). */
    private fun simplify(p: List<Float>): List<Float> {
        if (p.size <= 4) return p
        val out = arrayListOf(p[0], p[1])
        for (i in 1 until p.size / 2 - 1) {
            val ax = out[out.size - 2]; val ay = out[out.size - 1]
            val bx = p[2 * i]; val by = p[2 * i + 1]
            val cx = p[2 * i + 2]; val cy = p[2 * i + 3]
            val len = hypot(cx - ax, cy - ay)
            val d = if (len < 1e-3) hypot(bx - ax, by - ay) else abs((cx - ax) * (ay - by) - (ax - bx) * (cy - ay)) / len
            if (d > 0.3f) { out.add(bx); out.add(by) }
        }
        out.add(p[p.size - 2]); out.add(p[p.size - 1])
        return out
    }

    private fun handleAt(o: Overlay, p: Point): Int {
        val r = pageRect(o.page)
        val hs = OverlayPainter.handles(o, r.x.toDouble(), r.y.toDouble(), zoom)
        return hs.indexOfFirst { (hx, hy) -> abs(hx - p.x) <= 6 && abs(hy - p.y) <= 6 }
    }

    private inner class Mouse : MouseAdapter() {
        override fun mousePressed(e: MouseEvent) {
            requestFocusInWindow()
            if (!SwingUtilities.isLeftMouseButton(e)) return
            val s = session ?: return
            val sel = selected
            if (sel != null && tool == Tool.SELECT) {
                val h = handleAt(sel, e.point)
                if (h >= 0) { drag = ResizeDrag(sel.page, sel, h); return }
            }
            val (page, x, y) = pageAt(e.point) ?: run { select(null); return }
            when (tool) {
                Tool.SELECT -> {
                    val hit = s.hit(page, x, y, 4 / zoom.toFloat())
                    select(hit)
                    if (hit != null) {
                        if (e.clickCount >= 2 && hit is TextBox) { host.editText(); return }
                        drag = MoveDrag(page, hit, x, y)
                    }
                }
                Tool.TEXT -> {
                    val hit = s.on(page).lastOrNull { it is TextBox && it.bounds.contains(x, y) }
                    if (hit != null) {
                        select(hit)
                        if (e.clickCount >= 2) host.editText() else drag = MoveDrag(page, hit, x, y)
                    } else { select(null); drag = BoxDrag(page, x, y, tool) }
                }
                Tool.PEN, Tool.HIGHLIGHT -> { select(null); drag = StrokeDrag(page, x, y, tool) }
                else -> { select(null); drag = BoxDrag(page, x, y, tool) }
            }
        }

        override fun mouseDragged(e: MouseEvent) {
            drag?.move(e.point, e)
            scrollRectToVisible(Rectangle(e.x - 10, e.y - 10, 20, 20))
        }

        override fun mouseReleased(e: MouseEvent) {
            val d = drag ?: return
            drag = null
            d.end(e.point, e)
            repaint()
        }

        override fun mouseMoved(e: MouseEvent) {
            if (tool != Tool.SELECT) return
            val sel = selected
            if (sel != null && handleAt(sel, e.point) >= 0) { cursor = Cursor.getPredefinedCursor(Cursor.NE_RESIZE_CURSOR); return }
            val at = pageAt(e.point)
            val over = at != null && session?.hit(at.first, at.second, at.third, 4 / zoom.toFloat()) != null
            cursor = if (over) Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR) else Cursor.getDefaultCursor()
        }

        override fun mouseWheelMoved(e: MouseWheelEvent) {
            if (e.isControlDown) {
                setZoom(zoom * Math.pow(1.1, -e.preciseWheelRotation), e.point)
            } else {
                parent?.parent?.dispatchEvent(SwingUtilities.convertMouseEvent(this@PageView, e, parent.parent))
            }
        }
    }

    private inner class Keys : KeyAdapter() {
        override fun keyPressed(e: KeyEvent) {
            val s = session ?: return
            val sel = selected
            when (e.keyCode) {
                KeyEvent.VK_DELETE, KeyEvent.VK_BACK_SPACE -> if (sel != null) { host.deleteSelected(); e.consume() }
                KeyEvent.VK_ESCAPE -> { select(null); e.consume() }
                KeyEvent.VK_ENTER, KeyEvent.VK_F2 -> if (sel is TextBox) { host.editText(); e.consume() }
                KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN -> if (sel != null) {
                    val step = if (e.isShiftDown) 10f else 1f
                    val dx = when (e.keyCode) { KeyEvent.VK_LEFT -> -step; KeyEvent.VK_RIGHT -> step; else -> 0f }
                    val dy = when (e.keyCode) { KeyEvent.VK_UP -> -step; KeyEvent.VK_DOWN -> step; else -> 0f }
                    val n = sel.moved(dx, dy)
                    s.replace(sel, n)
                    selected = n
                    host.sessionChanged()
                    host.selectionChanged(n)
                    repaint()
                    e.consume()
                }
            }
        }
    }

    // ------------------------------------------------------------------ Scrollable

    override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
    override fun getScrollableUnitIncrement(r: Rectangle, o: Int, d: Int) = 40
    override fun getScrollableBlockIncrement(r: Rectangle, o: Int, d: Int) = if (o == javax.swing.SwingConstants.VERTICAL) r.height - 40 else r.width - 40
    override fun getScrollableTracksViewportWidth() = (parent as? JViewport)?.let { it.width > preferredSize.width } ?: false
    override fun getScrollableTracksViewportHeight() = (parent as? JViewport)?.let { it.height > preferredSize.height } ?: false
}
