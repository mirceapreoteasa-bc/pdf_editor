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
        quiet = true
        model.clear()
        if (s != null) for (i in 0 until s.pageCount) model.addElement(i)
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
            val s = session
            val ratio = s?.let { synchronized(it) { if (value < it.pageCount) it.space(value).let { sp -> sp.height / sp.width } else 1.3f } } ?: 1.3f
            val pic = object : JComponent() {
                override fun paintComponent(g: Graphics) {
                    val h = (w * ratio).toInt()
                    val x = (width - w) / 2
                    g.color = Color.WHITE; g.fillRect(x, 4, w, h)
                    if (img != null) g.drawImage(img, x, 4, w, h, null)
                    g.color = if (sel) Color(0xD50000) else Color.GRAY
                    g.drawRect(x, 4, w - 1, h - 1)
                    if (sel) g.drawRect(x - 1, 3, w + 1, h + 1)
                }
            }
            pic.preferredSize = Dimension(w + 20, (w * ratio).toInt() + 8)
            return JPanel(BorderLayout()).apply {
                isOpaque = true
                background = if (sel) Color(0xFFF59D) else list.background
                add(pic, BorderLayout.CENTER)
                add(JLabel("${value + 1}", SwingConstants.CENTER), BorderLayout.SOUTH)
            }
        }
    }
}
