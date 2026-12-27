package org.pdfeditor.app

import org.apache.pdfbox.rendering.PDFRenderer
import org.pdfeditor.core.PdfSession
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.Graphics
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.util.concurrent.Executors
import javax.swing.DefaultListModel
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.ListCellRenderer
import javax.swing.ListSelectionModel
import javax.swing.SwingConstants
import javax.swing.SwingUtilities

/** Small pictures of the pages on the left; a click goes to the page, a right click shows the Pages commands. */
class Thumbnails(private val onPick: (Int) -> Unit, private val onMenu: (Int, JComponent, Int, Int) -> Unit) : JList<Int>() {
    private val model = DefaultListModel<Int>()
    private val images = HashMap<Int, BufferedImage>()
    private val pending = HashSet<Int>()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "thumbs").apply { isDaemon = true } }
    private var session: PdfSession? = null
    private var version = -1
    private var quiet = false
    private val w = 130
    /** Height / width of each page, read once when the document is shown. */
    private var ratios = FloatArray(0)
    /** Very tall pages (long maps) are drawn narrower so a cell is at most this tall for its width. */
    private val MAX_RATIO = 1.8f

    init {
        setModel(model)
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        background = Color(0xECEFF1)
        cellRenderer = Cell()
        fixedCellWidth = w + 24
        addListSelectionListener { if (!it.valueIsAdjusting && !quiet && selectedIndex >= 0) onPick(selectedIndex) }
        addMouseListener(object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                if (!SwingUtilities.isRightMouseButton(e)) return
                val i = locationToIndex(e.point)
                if (i >= 0) { selectedIndex = i; onMenu(i, this@Thumbnails, e.x, e.y) }
            }
        })
    }

    fun show(s: PdfSession?) {
        if (s === session && s?.pagesVersion == version) return
        session = s
        version = s?.pagesVersion ?: -1
        images.clear()
        ratios = if (s == null) FloatArray(0) else synchronized(s) { FloatArray(s.pageCount) { s.space(it).let { sp -> sp.height / sp.width } } }
        // one height for all cells (the tallest page), so the list never has to draw every cell to measure it
        fixedCellHeight = (w * (ratios.maxOrNull() ?: 1.3f).coerceAtMost(MAX_RATIO)).toInt() + 30
        quiet = true
        model.clear()
        if (s != null) model.addAll((0 until s.pageCount).toList())
        quiet = false
        repaint()
    }

    fun current(i: Int) {
        if (i == selectedIndex || i !in 0 until model.size) return
        quiet = true
        selectedIndex = i
        ensureIndexIsVisible(i)
        quiet = false
    }

    private fun image(i: Int): BufferedImage? {
        images[i]?.let { return it }
        val s = session ?: return null
        if (pending.add(i)) {
            val v = s.pagesVersion
            worker.submit {
                val img = try {
                    synchronized(s) {
                        if (s.pagesVersion != v || i >= s.pageCount) null
                        else {
                            val sp = s.space(i)
                            PDFRenderer(s.doc).renderImage(i, w / sp.width)
                        }
                    }
                } catch (e: Throwable) { null }
                SwingUtilities.invokeLater {
                    pending.remove(i)
                    if (img != null && s === session && s.pagesVersion == v) { images[i] = img; repaint() }
                }
            }
        }
        return null
    }

    private inner class Cell : ListCellRenderer<Int> {
        override fun getListCellRendererComponent(list: JList<out Int>, value: Int, index: Int, sel: Boolean, focus: Boolean): Component {
            val img = image(value)
            val ratio = ratios.getOrElse(value) { 1.3f }
            val pic = object : JComponent() {
                override fun paintComponent(g: Graphics) {
                    // fit the page into w x (w * MAX_RATIO)
                    val pw = if (ratio > MAX_RATIO) (w * MAX_RATIO / ratio).toInt() else w
                    val h = (pw * ratio).toInt()
                    val x = (width - pw) / 2
                    g.color = Color.WHITE; g.fillRect(x, 4, pw, h)
                    if (img != null) g.drawImage(img, x, 4, pw, h, null)
                    g.color = if (sel) Color(0xD50000) else Color.GRAY
                    g.drawRect(x, 4, pw - 1, h - 1)
                    if (sel) g.drawRect(x - 1, 3, pw + 1, h + 1)
                }
            }
            pic.preferredSize = Dimension(w + 20, (w * minOf(ratio, MAX_RATIO)).toInt() + 8)
            return JPanel(BorderLayout()).apply {
                isOpaque = true
                background = if (sel) Color(0xFFF59D) else list.background
                add(pic, BorderLayout.CENTER)
                add(JLabel("${value + 1}", SwingConstants.CENTER), BorderLayout.SOUTH)
            }
        }
    }
}
