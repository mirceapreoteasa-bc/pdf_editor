package org.pdfeditor.app

import org.apache.pdfbox.printing.PDFPageable
import org.pdfeditor.core.Box
import org.pdfeditor.core.Convert
import org.pdfeditor.core.ExportFormat
import org.pdfeditor.core.Overlay
import org.pdfeditor.core.PageRanges
import org.pdfeditor.core.PdfSession
import org.pdfeditor.core.Picture
import org.pdfeditor.core.Shape
import org.pdfeditor.core.ShapeKind
import org.pdfeditor.core.TextBox
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.image.BufferedImage
import java.awt.print.PrinterJob
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import javax.swing.BorderFactory
import javax.swing.ButtonGroup
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JSplitPane
import javax.swing.SwingUtilities
import javax.swing.SwingWorker
import javax.swing.WindowConstants
import javax.swing.text.JTextComponent

class MainWindow : JFrame("pdf_editor"), PageHost {
    internal var session: PdfSession? = null
        private set
    /** The file a PDF made from another kind of file came from (for the Save As name). */
    private var importedFrom: File? = null

    internal val view = PageView(this)
    private val scroll = JScrollPane(view)
    private val thumbs = Thumbnails({ view.goToPage(it) }, { i, c, x, y -> pagesMenu(c, i, x, y) })
    internal val style = StylePanel({ typed(it) }, { styleChanged() }, { drawChanged() })
    internal val status = JLabel(" ")
    private val where = JLabel(" ")
    private var typing = false

    /** A picture waiting to be placed with the Picture tool. */
    private var pendingPicture: Pair<ByteArray, Dimension>? = null
    /** Text waiting to go into the next text box drawn (from Paste). */
    private var pendingText: String? = null

    private val toolButtons = LinkedHashMap<Tool, Ui.Toggle>()
    private lateinit var undoBtn: Ui.Button
    private lateinit var redoBtn: Ui.Button
    private val needDoc = ArrayList<JComponent>()

    init {
        defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
        addWindowListener(object : WindowAdapter() { override fun windowClosing(e: WindowEvent) = exit() })
        iconImage = appIcon()
        layout = BorderLayout()
        add(toolbar(), BorderLayout.NORTH)

        scroll.verticalScrollBar.unitIncrement = 40
        scroll.horizontalScrollBar.unitIncrement = 40
        scroll.border = null
        scroll.viewport.background = Ui.PAGE_BG
        scroll.viewport.addChangeListener { thumbs.current(view.currentPage()) }
        val thumbScroll = JScrollPane(thumbs).apply { preferredSize = Dimension(175, 100); border = null; verticalScrollBar.unitIncrement = 30 }
        val center = JSplitPane(JSplitPane.HORIZONTAL_SPLIT, thumbScroll, scroll).apply { dividerSize = 6; border = null; isContinuousLayout = true }
        val all = JSplitPane(JSplitPane.HORIZONTAL_SPLIT, center, style).apply { dividerSize = 6; border = null; resizeWeight = 1.0; isContinuousLayout = true }
        add(all, BorderLayout.CENTER)

        val bar = JPanel(BorderLayout())
        bar.background = Ui.STATUS_BG
        bar.border = BorderFactory.createEmptyBorder(4, 10, 4, 10)
        status.foreground = Color.WHITE; where.foreground = Ui.YELLOW
        status.font = status.font.deriveFont(13f); where.font = where.font.deriveFont(Font.BOLD, 13f)
        bar.add(status, BorderLayout.CENTER); bar.add(where, BorderLayout.EAST)
        add(bar, BorderLayout.SOUTH)

        transferHandler = DropFiles { files -> files.firstOrNull()?.let { if (confirmDiscard()) openFile(it) } }
        keys()
        setTool(Tool.SELECT)
        refresh()
        val screen = Toolkit.getDefaultToolkit().screenSize
        size = Dimension(minOf(1700, screen.width - 60), minOf(1050, screen.height - 80))
        setLocationRelativeTo(null)
        status.text = "Open a PDF (or any document: it is turned into a PDF first)."
    }

    private fun appIcon(): BufferedImage {
        val img = BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Ui.NAVY; g.fillRoundRect(0, 0, 64, 64, 14, 14)
        g.color = Color.WHITE; g.fillRect(14, 8, 36, 48)
        g.color = Ui.RED; g.font = Font(Font.SANS_SERIF, Font.BOLD, 14); g.drawString("PDF", 17, 30)
        g.color = Ui.YELLOW; g.stroke = java.awt.BasicStroke(3f); g.drawRect(18, 36, 28, 14)
        g.dispose()
        return img
    }

    // ------------------------------------------------------------------ toolbar

    private fun toolbar(): JComponent {
        val box = JPanel(BorderLayout())
        box.border = BorderFactory.createEmptyBorder(4, 6, 4, 6)
        val r1 = JPanel(FlowLayout(FlowLayout.LEFT, 5, 3))
        val r2 = JPanel(FlowLayout(FlowLayout.LEFT, 5, 3))
        lateinit var openBtn: Ui.Button
        openBtn = Ui.Button("Open", Ui.Kind.OPEN) { openMenu(openBtn) }
        r1.add(openBtn)
        r1.add(doc(Ui.Button("Save", Ui.Kind.SAVE) { save() }))
        r1.add(doc(Ui.Button("Save As", Ui.Kind.FILE) { saveAs() }))
        r1.add(doc(Ui.Button("Export", Ui.Kind.FILE) { export() }))
        r1.add(doc(Ui.Button("Print", Ui.Kind.FILE) { print() }))
        r1.add(Ui.Button("Join PDFs", Ui.Kind.FILE) { merge() })
        r1.add(Ui.Button("Convert files", Ui.Kind.FILE) { convertFilesDialog(this) })
        lateinit var pagesBtn: Ui.Button
        pagesBtn = Ui.Button("Pages ▾", Ui.Kind.FILE) { pagesMenu(pagesBtn, view.currentPage(), 0, pagesBtn.height) }
        r1.add(doc(pagesBtn))
        r1.add(JLabel("   "))
        r1.add(doc(Ui.Button("−") { view.setZoom(view.zoom / 1.2) }.apply { toolTipText = "Zoom out (Ctrl+minus)" }))
        r1.add(doc(Ui.Button("+") { view.setZoom(view.zoom * 1.2) }.apply { toolTipText = "Zoom in (Ctrl+plus)" }))
        r1.add(doc(Ui.Button("Fit width") { view.fitWidth() }))
        r1.add(doc(Ui.Button("Whole page") { view.fitPage() }))
        r1.add(doc(Ui.Button("Go to page") { goToPage() }))
        r1.add(JLabel("   "))
        r1.add(Ui.Button("Help", Ui.Kind.FILE) { help() })
        r1.add(Ui.Button("Exit", Ui.Kind.EXIT) { exit() })

        val group = ButtonGroup()
        for (t in Tool.entries) {
            val b = Ui.Toggle(t.label)
            b.toolTipText = t.hint
            b.addActionListener {
                if (t == Tool.IMAGE && pendingPicture == null) { insertPicture(); return@addActionListener }
                setTool(t)
            }
            group.add(b); toolButtons[t] = b; r2.add(doc(b))
        }
        r2.add(JLabel("  "))
        r2.add(doc(Ui.Button("Insert picture…") { insertPicture() }))
        r2.add(doc(Ui.Button("Paste Special") { pasteSpecial() }))
        r2.add(doc(Ui.Button("Delete", Ui.Kind.STOP) { deleteSelected() }.apply { toolTipText = "Delete the selected text box, drawing or picture (Delete key)" }))
        undoBtn = Ui.Button("Undo", Ui.Kind.UNDO) { undo() }
        redoBtn = Ui.Button("Redo", Ui.Kind.UNDO) { redo() }
        r2.add(undoBtn); r2.add(redoBtn)
        box.add(r1, BorderLayout.NORTH)
        box.add(r2, BorderLayout.SOUTH)
        return box
    }

    private fun <T : JComponent> doc(c: T): T { needDoc.add(c); return c }

    internal fun setTool(t: Tool) {
        view.tool = t
        toolButtons[t]?.isSelected = true
        when (t) {
            Tool.PEN -> style.showDraw(ShapeKind.PEN)
            Tool.HIGHLIGHT -> style.showDraw(ShapeKind.HIGHLIGHT)
            Tool.LINE -> style.showDraw(ShapeKind.LINE)
            Tool.ARROW -> style.showDraw(ShapeKind.ARROW)
            Tool.RECT -> style.showDraw(ShapeKind.RECT)
            Tool.ELLIPSE -> style.showDraw(ShapeKind.ELLIPSE)
            Tool.WHITEOUT -> style.showDraw(ShapeKind.WHITEOUT)
            else -> {}
        }
        if (t != Tool.IMAGE) pendingPicture = null
        if (t != Tool.TEXT) pendingText = null
        status.text = t.hint
        view.requestFocusInWindow()
    }

    private fun keys() {
        val r = rootPane
        Ui.key(r, "ctrl O", "open") { open() }
        Ui.key(r, "ctrl S", "save") { if (session != null) save() }
        Ui.key(r, "ctrl shift S", "saveAs") { if (session != null) saveAs() }
        Ui.key(r, "ctrl P", "print") { if (session != null) print() }
        Ui.key(r, "ctrl E", "export") { if (session != null) export() }
        Ui.key(r, "ctrl Z", "undo") { undo() }
        Ui.key(r, "ctrl Y", "redo") { redo() }
        Ui.key(r, "ctrl shift Z", "redo2") { redo() }
        Ui.key(r, "ctrl V", "paste") { if (focusOwner !is JTextComponent) paste() }
        Ui.key(r, "ctrl shift V", "pasteSpecial") { pasteSpecial() }
        Ui.key(r, "ctrl EQUALS", "zoomIn") { view.setZoom(view.zoom * 1.2) }
        Ui.key(r, "ctrl PLUS", "zoomIn2") { view.setZoom(view.zoom * 1.2) }
        Ui.key(r, "ctrl ADD", "zoomIn3") { view.setZoom(view.zoom * 1.2) }
        Ui.key(r, "ctrl MINUS", "zoomOut") { view.setZoom(view.zoom / 1.2) }
        Ui.key(r, "ctrl SUBTRACT", "zoomOut2") { view.setZoom(view.zoom / 1.2) }
        Ui.key(r, "ctrl 0", "fit") { view.fitWidth() }
        Ui.key(r, "ctrl G", "goto") { goToPage() }
        Ui.key(r, "ctrl Q", "quit") { exit() }
        Ui.key(r, "F1", "help") { help() }
        Ui.key(r, "ESCAPE", "escape") { if (view.tool != Tool.SELECT) setTool(Tool.SELECT) else view.select(null) }
        Ui.key(r, "PAGE_DOWN", "nextPage") { if (focusOwner !is JTextComponent) view.goToPage(view.currentPage() + 1) }
        Ui.key(r, "PAGE_UP", "prevPage") { if (focusOwner !is JTextComponent) view.goToPage(view.currentPage() - 1) }
    }

    // ------------------------------------------------------------------ state shown

    private fun refresh() {
        val s = session
        needDoc.forEach { it.isEnabled = s != null }
        undoBtn.isEnabled = s?.canUndo == true
        redoBtn.isEnabled = s?.canRedo == true
        title = if (s == null) "pdf_editor" else "${if (s.changed) "*" else ""}${s.title} — pdf_editor"
        where.text = if (s == null) " " else
            "Page ${view.currentPage() + 1} / ${s.pageCount}   ·   ${(view.zoom * 100 / 1.333).toInt()}%   ·   ${s.title}${if (s.changed) " *" else ""}"
        thumbs.show(s)
    }

    override fun currentPageChanged(page: Int) { thumbs.current(page); refresh() }

    override fun sessionChanged() {
        view.pagesChanged()
        refresh()
    }

    override fun selectionChanged(o: Overlay?) {
        typing = false
        style.showText(o as? TextBox)
        if (o is Shape) style.showDraw(o.kind, o)
        refresh()
    }

    override fun overlayCreated(o: Overlay) {
        when (o) {
            is TextBox -> { view.select(o); editText() }
            is Picture -> { setTool(Tool.SELECT); view.select(o) }
            else -> {}
        }
    }

    override fun editText() {
        if (view.selected is TextBox) style.focusText()
    }

    // ------------------------------------------------------------------ new overlays

    override fun newText(page: Int, box: Box): TextBox {
        val t = TextBox(page, box, pendingText ?: "", style.textStyle)
        pendingText = null
        return t
    }

    override fun newShape(page: Int, tool: Tool, points: List<Float>): Shape {
        val kind = when (tool) {
            Tool.PEN -> ShapeKind.PEN; Tool.HIGHLIGHT -> ShapeKind.HIGHLIGHT; Tool.LINE -> ShapeKind.LINE
            Tool.ARROW -> ShapeKind.ARROW; Tool.RECT -> ShapeKind.RECT; Tool.ELLIPSE -> ShapeKind.ELLIPSE
            else -> ShapeKind.WHITEOUT
        }
        val d = style.drawStyles.getValue(kind)
        return Shape(page, kind, points, d.color, d.width, d.fill, d.opacity)
    }

    override fun newPicture(page: Int, area: Box?, x: Float, y: Float): Picture? {
        val (bytes, size) = pendingPicture ?: return null
        val s = session ?: return null
        val sp = s.space(page)
        val box = if (area != null) Picture.fitted(area, size.width, size.height) else {
            // its own size at 96 dots per inch, made smaller when it does not fit the page
            var w = size.width * 72f / 96f; var h = size.height * 72f / 96f
            val k = minOf(1f, (sp.width - x) / w, (sp.height - y) / h)
            w *= k; h *= k
            Box(x, y, w, h)
        }
        pendingPicture = null
        return Picture(page, box, bytes, size.width, size.height)
    }

    // ------------------------------------------------------------------ editing

    private fun typed(text: String) {
        val s = session ?: return
        val t = view.selected as? TextBox ?: return
        val n = t.copy(text = text)
        s.replace(t, n, merge = typing)
        typing = true
        view.replaced(n)
        style.showText(n)
        refresh()
    }

    private fun styleChanged() {
        val s = session ?: return
        val t = view.selected as? TextBox ?: return
        val n = t.copy(style = style.textStyle)
        s.replace(t, n)
        typing = false
        view.replaced(n)
        style.showText(n)
        refresh()
    }

    private fun drawChanged() {
        val s = session ?: return
        val sh = view.selected as? Shape ?: return
        if (sh.kind != style.drawKind) return
        val d = style.drawStyles.getValue(sh.kind)
        val n = sh.copy(color = d.color, width = d.width, fill = d.fill, opacity = d.opacity)
        s.replace(sh, n)
        view.replaced(n)
        refresh()
    }

    override fun deleteSelected() {
        val s = session ?: return
        val o = view.selected ?: return
        view.select(null)
        s.remove(o)
        sessionChanged()
    }

    private fun undo() {
        val s = session ?: return
        if (!s.canUndo) return
        view.select(null)
        synchronized(s) { s.undo() }
        typing = false
        sessionChanged()
    }

    private fun redo() {
        val s = session ?: return
        if (!s.canRedo) return
        view.select(null)
        synchronized(s) { s.redo() }
        sessionChanged()
    }

    // ------------------------------------------------------------------ pictures and paste

    private fun pngOf(img: java.awt.Image): Pair<ByteArray, Dimension> {
        val w = img.getWidth(null); val h = img.getHeight(null)
        val b = if (img is BufferedImage) img else BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { it.createGraphics().apply { drawImage(img, 0, 0, null); dispose() } }
        val out = ByteArrayOutputStream()
        ImageIO.write(b, "png", out)
        return out.toByteArray() to Dimension(w, h)
    }

    /** A picture file as bytes PDFBox can embed (PNG / JPEG as they are, others turned into PNG). */
    private fun pictureOf(f: File): Pair<ByteArray, Dimension>? {
        val bytes = f.readBytes()
        val img = try { ImageIO.read(bytes.inputStream()) } catch (e: Exception) { null } ?: return null
        val e = f.extension.lowercase()
        return if (e == "png" || e == "jpg" || e == "jpeg") bytes to Dimension(img.width, img.height) else pngOf(img)
    }

    private fun armPicture(p: Pair<ByteArray, Dimension>) {
        pendingPicture = p
        view.select(null)
        view.tool = Tool.IMAGE
        toolButtons[Tool.IMAGE]?.isSelected = true
        status.text = "Picture ${p.second.width} × ${p.second.height}: " + Tool.IMAGE.hint
        view.requestFocusInWindow()
    }

    private fun armText(t: String) {
        pendingText = t
        view.select(null)
        view.tool = Tool.TEXT
        toolButtons[Tool.TEXT]?.isSelected = true
        status.text = "Pasted text: drag a rectangle where it goes."
        view.requestFocusInWindow()
    }

    private fun insertPicture() {
        if (session == null) return
        val f = Files.open(this, "Insert picture", setOf("png", "jpg", "jpeg", "gif", "bmp", "tif", "tiff", "webp")).firstOrNull() ?: run {
            if (pendingPicture == null) setTool(Tool.SELECT); return
        }
        val p = pictureOf(f) ?: run { Ui.error(this, "${f.name} could not be read as a picture."); setTool(Tool.SELECT); return }
        armPicture(p)
    }

    private val clipboard get() = Toolkit.getDefaultToolkit().systemClipboard

    private fun paste() {
        if (session == null) return
        val c = clipboard
        try {
            when {
                c.isDataFlavorAvailable(DataFlavor.imageFlavor) -> armPicture(pngOf(c.getData(DataFlavor.imageFlavor) as java.awt.Image))
                c.isDataFlavorAvailable(DataFlavor.javaFileListFlavor) -> pasteFiles(c.getData(DataFlavor.javaFileListFlavor) as List<*>)
                c.isDataFlavorAvailable(DataFlavor.stringFlavor) -> armText(c.getData(DataFlavor.stringFlavor) as String)
                else -> status.text = "Nothing to paste."
            }
        } catch (e: Exception) { Ui.error(this, "Paste failed: ${e.message}") }
    }

    private fun pasteFiles(list: List<*>) {
        val f = list.filterIsInstance<File>().firstOrNull() ?: return
        if (Convert.ext(f) == "pdf") { insertPdf(f); return }
        pictureOf(f)?.let { armPicture(it) } ?: Ui.error(this, "${f.name}: only pictures and PDFs can be pasted.")
    }

    /** Paste Special: choose how the clipboard comes in. */
    private fun pasteSpecial() {
        if (session == null) return
        val c = clipboard
        val choices = ArrayList<Pair<String, () -> Unit>>()
        val editing = focusOwner === style.text && style.text.isEnabled
        try {
            if (c.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                val t = c.getData(DataFlavor.stringFlavor) as String
                val oneLine = t.replace(Regex("-\\r?\\n(?=\\p{Ll})"), "").replace(Regex("\\s*\\r?\\n\\s*"), " ").trim()
                if (editing) {
                    choices += "Unformatted text, at the cursor" to { style.insertText(t) }
                    choices += "Text without line breaks, at the cursor" to { style.insertText(oneLine) }
                } else {
                    choices += "Unformatted text (in a new text box)" to { armText(t) }
                    choices += "Text without line breaks (joins lines copied from a PDF)" to { armText(oneLine) }
                }
            }
            if (c.isDataFlavorAvailable(DataFlavor.imageFlavor))
                choices += "Picture" to { armPicture(pngOf(c.getData(DataFlavor.imageFlavor) as java.awt.Image)) }
            if (c.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
                val files = (c.getData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>()
                files.firstOrNull { Convert.ext(it) == "pdf" }?.let { f -> choices += "Pages of ${f.name}, after this page" to { insertPdf(f) } }
                files.firstOrNull { it.extension.lowercase() in Convert.imageExts }?.let { f -> choices += "Picture from ${f.name}" to { pictureOf(f)?.let { armPicture(it) } } }
                files.firstOrNull { Convert.ext(it) in Convert.officeExts + Convert.odsCoreExts }?.let { f ->
                    choices += "Pages of ${f.name} (turned into PDF), after this page" to { insertConverted(f) }
                }
            }
        } catch (e: Exception) { Ui.error(this, "The clipboard could not be read: ${e.message}"); return }
        if (choices.isEmpty()) { Ui.info(this, "Paste Special", "The clipboard holds nothing that can be pasted here."); return }
        val i = Ui.ask(this, "Paste Special", "Paste the clipboard as:", choices.map { it.first } + "Cancel")
        if (i in choices.indices) choices[i].second()
    }

    // ------------------------------------------------------------------ files

    private fun openMenu(anchor: JComponent) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items += "Open a file…" to { open() }
        for (f in Prefs.recent) items += f.name to { if (confirmDiscard()) openFile(f) }
        Ui.popup(anchor, items, Ui.Kind.FILE)
    }

    private fun open() {
        if (!confirmDiscard()) return
        val f = Files.open(this, "Open a PDF or a document", Convert.openableExts).firstOrNull() ?: return
        openFile(f)
    }

    fun openFile(f: File) {
        if (!f.isFile) { Ui.error(this, "${f.path} was not found."); return }
        // a PDF may have a few bytes before %PDF-; look in the first 1 KB
        val head = f.inputStream().use { String(it.readNBytes(1024), Charsets.ISO_8859_1) }
        val isPdf = head.contains("%PDF-")
        if (!isPdf && Convert.ext(f) == "pdf") {
            val kind = if (head.trimStart().startsWith("<", true)) "a web page (HTML)" else "some other kind of file"
            Ui.error(this, "${f.name} is named .pdf but it is not a PDF inside: it is $kind.")
            return
        }
        busy(if (isPdf) "Opening ${f.name}…" else "Turning ${f.name} into a PDF (LibreOffice)…", {
            if (isPdf) PdfSession.open(f) else PdfSession.fromBytes(Convert.toPdf(f), f.nameWithoutExtension + ".pdf (from ${f.name})")
        }) { s ->
            show(s, if (isPdf) null else f)
            Prefs.addRecent(f)
            status.text = if (isPdf) "Opened ${f.path}" else "Made a PDF from ${f.name}. Save keeps it as a new .pdf file; the ${f.extension} file is not changed."
        }
    }

    private fun show(s: PdfSession, from: File?) {
        val old = session
        session = s
        importedFrom = from
        view.session = s
        style.showText(null)
        old?.close()
        refresh()
        SwingUtilities.invokeLater {
            view.fitWidth()
            SwingUtilities.invokeLater { scroll.viewport.viewPosition = java.awt.Point(0, 0); view.requestFocusInWindow() }
        }
    }

    private fun save() {
        val s = session ?: return
        if (s.file == null) { saveAs(); return }
        writeTo(s.file!!)
    }

    private fun saveAs() {
        val s = session ?: return
        val suggested = s.file ?: importedFrom?.let { File(it.parentFile, it.nameWithoutExtension + ".pdf") } ?: File(Prefs.lastDir, "document.pdf")
        val f = Files.save(this, "Save the PDF as", suggested, "pdf") ?: return
        writeTo(f)
    }

    internal fun writeTo(f: File) {
        val s = session ?: return
        view.select(null)
        busy("Saving ${f.name}…", { synchronized(s) { s.save(f) } }) {
            importedFrom = null
            Prefs.addRecent(f)
            sessionChanged()
            status.text = "Saved ${f.path}" + if (File(f.path + ".bak").exists()) "   (the file as it was first is kept as ${f.name}.bak)" else ""
        }
    }

    /** The PDF with the unsaved text and drawings, in a temporary file. */
    private fun flattenedTemp(s: PdfSession): File {
        val dir = Convert.tempDir()
        val f = File(dir, (s.file?.nameWithoutExtension ?: s.title.substringBefore(".pdf")) + ".pdf")
        synchronized(s) { s.flattenedTo(f) }
        return f
    }

    private fun export() {
        val s = session ?: return
        val (fmt, dpi) = chooseExport(this) ?: return
        val slow = fmt.name.endsWith("_LAYOUT") || fmt in setOf(ExportFormat.ODG, ExportFormat.ODP, ExportFormat.PPTX, ExportFormat.HTML)
        if (slow && s.pageCount > 60) {
            val mins = maxOf(1, s.pageCount / 100)
            if (Ui.ask(this, "Export", "LibreOffice / poppler take about a minute or more for every 100 pages of this kind of export, so ${s.pageCount} pages may take ${mins}+ minutes. Tip: Pages ▾ → Save some pages as a new PDF, and export that.",
                    listOf("Export", "Cancel")) != 0) return
        }
        val base = s.file ?: importedFrom ?: File(Prefs.lastDir, "document.pdf")
        val out = Files.save(this, "Export as ${fmt.label}", File(base.parentFile, base.nameWithoutExtension + "." + fmt.ext), fmt.ext) ?: return
        busy("Exporting ${out.name}…", {
            val tmp = flattenedTemp(s)
            try { Convert.fromPdf(tmp, fmt, out, dpi) } finally { tmp.parentFile.deleteRecursively() }
        }) { made ->
            val names = if (made.size <= 4) made.joinToString("\n") { it.name } else "${made.first().name} … ${made.last().name} (${made.size} files)"
            when (Ui.ask(this, "Exported", "Written in ${out.parentFile}:\n$names", listOf("Open it", "Open folder", "OK"))) {
                0 -> xdgOpen(made.first())
                1 -> xdgOpen(out.parentFile)
            }
        }
    }

    private fun xdgOpen(f: File) {
        try { ProcessBuilder("xdg-open", f.path).start() } catch (e: Exception) { Ui.error(this, "Could not open ${f.name}: ${e.message}") }
    }

    private fun print() {
        val s = session ?: return
        busy("Getting ready to print…", {
            val tmp = flattenedTemp(s)
            PdfSession.loadFile(tmp).also { tmp.delete(); tmp.parentFile.delete() } // Linux: the document keeps reading it
        }) { doc ->
            val job = PrinterJob.getPrinterJob()
            job.jobName = s.file?.name ?: s.title
            job.setPageable(PDFPageable(doc))
            if (job.printDialog()) {
                busy("Printing…", { job.print(); doc.close() }) { status.text = "Sent to the printer." }
            } else doc.close()
        }
    }

    private fun merge() {
        val s = session
        val (files, withOpen) = chooseMerge(this, s != null, s?.title) ?: return
        val first = files.firstOrNull() ?: s?.file
        val out = Files.save(this, "Save the joined PDF as", File(first?.parentFile ?: Prefs.lastDir, "joined.pdf"), "pdf") ?: return
        if (s != null && out.absoluteFile == s.file?.absoluteFile && s.changed) {
            Ui.error(this, "The joined PDF cannot replace the open file while it has unsaved changes. Choose another name."); return
        }
        busy("Joining ${files.size + if (withOpen) 1 else 0} PDFs…", {
            val tmp = if (withOpen && s != null) flattenedTemp(s) else null
            try { PdfSession.merge(listOfNotNull(tmp) + files, out) } finally { tmp?.parentFile?.deleteRecursively() }
        }) {
            if (Ui.ask(this, "Joined", "Written: ${out.path}\n${Convert.pageCount(out)} pages.", listOf("Open it", "OK")) == 0 && confirmDiscard()) openFile(out)
        }
    }

    // ------------------------------------------------------------------ pages

    private fun pagesMenu(anchor: JComponent, page: Int, x: Int, y: Int) {
        val s = session ?: return
        val n = page + 1
        val items = listOf<Pair<String, () -> Unit>>(
            "Turn page $n right (clockwise)" to { pages { s.rotatePages(listOf(page), 90) } },
            "Turn page $n left" to { pages { s.rotatePages(listOf(page), -90) } },
            "Turn all pages right" to { pages { s.rotatePages((0 until s.pageCount).toList(), 90) } },
            "Move page $n up" to { pages { s.movePage(page, page - 1) }; view.goToPage(page - 1) },
            "Move page $n down" to { pages { s.movePage(page, page + 1) }; view.goToPage(page + 1) },
            "Move page $n to…" to { askText(this, "Move page", "Move page $n to place (1 – ${s.pageCount}):")?.toIntOrNull()?.let { to -> pages { s.movePage(page, to - 1) } } },
            "Insert a PDF after page $n…" to { Files.open(this, "Insert pages from", setOf("pdf")).firstOrNull()?.let { insertPdf(it, page) } },
            "Insert a document after page $n (turned into PDF)…" to { Files.open(this, "Insert pages from", Convert.openableExts).firstOrNull()?.let { insertConverted(it, page) } },
            "Save some pages as a new PDF…" to { extractPages() },
            "Delete page $n" to { if (Ui.ask(this, "Delete page", "Delete page $n? (Undo brings it back.)", listOf("Delete", "Cancel")) == 0) pages { s.deletePages(listOf(page)) } },
            "Delete pages…" to { deletePages() },
        )
        val menu = javax.swing.JPopupMenu()
        val p = JPanel(java.awt.GridLayout(0, 1, 0, 3)).apply { border = BorderFactory.createEmptyBorder(4, 4, 4, 4) }
        for ((label, act) in items) p.add(Ui.Button(label, if (label.startsWith("Delete")) Ui.Kind.STOP else Ui.Kind.EDIT) { menu.isVisible = false; act() }
            .apply { horizontalAlignment = javax.swing.SwingConstants.LEFT })
        menu.add(p)
        menu.show(anchor, x, y)
    }

    private fun pages(change: () -> Unit) {
        val s = session ?: return
        view.select(null)
        try { synchronized(s) { change() } } catch (e: Exception) { Ui.error(this, e.message ?: e.toString()) }
        sessionChanged()
    }

    private fun insertPdf(f: File, after: Int = view.currentPage()) {
        val s = session ?: return
        busy("Adding the pages of ${f.name}…", { synchronized(s) { s.insertPdf(f, after) } }) { sessionChanged(); view.goToPage(after + 1) }
    }

    private fun insertConverted(f: File, after: Int = view.currentPage()) {
        val s = session ?: return
        busy("Turning ${f.name} into a PDF…", {
            val dir = Convert.tempDir()
            try {
                val pdf = File(dir, f.nameWithoutExtension + ".pdf").apply { writeBytes(Convert.toPdf(f)) }
                synchronized(s) { s.insertPdf(pdf, after) }
            } finally { dir.deleteRecursively() }
        }) { sessionChanged(); view.goToPage(after + 1) }
    }

    private fun deletePages() {
        val s = session ?: return
        val t = askText(this, "Delete pages", "Pages to delete, for example <b>2, 5-7</b> (Undo brings them back):") ?: return
        try {
            val list = PageRanges.parse(t, s.pageCount)
            pages { s.deletePages(list) }
        } catch (e: Exception) { Ui.error(this, e.message ?: "Not a page list") }
    }

    private fun extractPages() {
        val s = session ?: return
        val t = askText(this, "Save pages as a new PDF", "Pages to keep, in this order, for example <b>1-3, 8</b>:", "${view.currentPage() + 1}") ?: return
        val list = try { PageRanges.parse(t, s.pageCount) } catch (e: Exception) { Ui.error(this, e.message ?: "Not a page list"); return }
        val base = s.file ?: importedFrom ?: File(Prefs.lastDir, "document.pdf")
        val out = Files.save(this, "Save the pages as", File(base.parentFile, base.nameWithoutExtension + " pages.pdf"), "pdf") ?: return
        busy("Saving pages…", { synchronized(s) { s.extractPages(list, out) } }) { status.text = "Saved ${list.size} pages to ${out.path}" }
    }

    private fun goToPage() {
        val s = session ?: return
        val t = askText(this, "Go to page", "Page (1 – ${s.pageCount}):") ?: return
        t.trim().toIntOrNull()?.let { view.goToPage(it - 1) }
    }

    // ------------------------------------------------------------------ closing

    /** True when it is fine to drop the open document (saved, or the user said so). */
    private fun confirmDiscard(): Boolean {
        val s = session ?: return true
        if (!s.changed) return true
        return when (Ui.ask(this, "Unsaved changes", "Save the changes to ${s.title}?", listOf("Save", "Don't save", "Cancel"))) {
            0 -> {
                val f = s.file ?: Files.save(this, "Save the PDF as", importedFrom?.let { File(it.parentFile, it.nameWithoutExtension + ".pdf") } ?: File(Prefs.lastDir, "document.pdf"), "pdf") ?: return false
                try { synchronized(s) { s.save(f) }; true } catch (e: Exception) { Ui.error(this, "Saving failed: ${e.message}"); false }
            }
            1 -> true
            else -> false
        }
    }

    private fun exit() {
        if (!confirmDiscard()) return
        session?.let { s -> try { synchronized(s) { s.close() } } catch (_: Exception) {} }
        dispose()
        System.exit(0)
    }

    private fun help() {
        Ui.info(this, "pdf_editor", """
            Open a PDF, or any document (Word, LibreOffice, Excel, text, Markdown, dBase, pictures): it is turned into a PDF.
            Text: drag a rectangle on the page, then type on the right. Choose the font, size, colour, and Wrap or Shrink to fit.
            Select: move a box by dragging it, resize it from its corners, Delete removes it. Double-click a text box to type in it.
            White-out covers what is printed; write on it with Text.
            Save writes the text and drawings into the PDF (the first time, the original is kept as name.pdf.bak).
            Export makes Word, LibreOffice, Excel, pictures and more from the PDF. To change a lot, export to .odt or .docx, edit it in LibreOffice, and open it here again.
            Keys: Ctrl+O open, Ctrl+S save, Ctrl+Shift+S save as, Ctrl+P print, Ctrl+Z / Ctrl+Y undo / redo, Ctrl+V paste, Ctrl+Shift+V paste special, Ctrl+wheel zoom, Esc back to Select.
            The user guide is docs/USER_GUIDE.md in the program's folder.
        """.trimIndent())
    }

    // ------------------------------------------------------------------ background work

    /** Runs [work] off the screen thread with a wait cursor, then [done] on it; errors are shown. */
    private fun <T> busy(message: String, work: () -> T, done: (T) -> Unit) {
        status.text = message
        glassPane.cursor = Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR)
        glassPane.addMouseListener(object : java.awt.event.MouseAdapter() {})
        glassPane.isVisible = true
        object : SwingWorker<T, Unit>() {
            override fun doInBackground(): T = work()
            override fun done() {
                glassPane.isVisible = false
                glassPane.mouseListeners.forEach { glassPane.removeMouseListener(it) }
                try {
                    done(get())
                } catch (e: java.util.concurrent.ExecutionException) {
                    val c = e.cause ?: e
                    status.text = "Failed: ${c.message}"
                    Ui.error(this@MainWindow, explain(c))
                } catch (e: Exception) {
                    Ui.error(this@MainWindow, explain(e))
                }
                refresh()
            }
        }.execute()
    }

    private fun explain(e: Throwable): String = when (e) {
        is org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException -> "This PDF is locked with a password. Opening locked PDFs is not supported yet."
        is java.io.IOException -> "The file could not be read or written: ${e.message}"
        else -> e.message ?: e.toString()
    }
}
