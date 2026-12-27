package org.pdfeditor.app

import org.pdfeditor.core.Convert
import org.pdfeditor.core.ExportFormat
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dialog
import java.awt.FileDialog
import java.awt.FlowLayout
import java.awt.Font
import java.awt.Frame
import java.awt.GridLayout
import java.io.File
import javax.swing.BorderFactory
import javax.swing.BoxLayout
import javax.swing.ButtonGroup
import javax.swing.DefaultListModel
import javax.swing.JCheckBox
import javax.swing.JComboBox
import javax.swing.JDialog
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JRadioButton
import javax.swing.JScrollPane
import javax.swing.JSpinner
import javax.swing.JTextArea
import javax.swing.SpinnerNumberModel
import javax.swing.SwingUtilities

/** The system (GTK) file dialogs. */
object Files {
    private fun frame(c: Component?): Frame? = (c?.let { SwingUtilities.getWindowAncestor(it) } as? Frame)

    fun open(parent: Component?, title: String, exts: Set<String>?, multiple: Boolean = false): List<File> {
        val d = FileDialog(frame(parent), title, FileDialog.LOAD)
        d.directory = Prefs.lastDir.path
        if (exts != null) d.setFilenameFilter { _, name -> name.substringAfterLast('.', "").lowercase() in exts }
        d.isMultipleMode = multiple
        d.isVisible = true
        val files = d.files.toList()
        files.firstOrNull()?.parentFile?.let { Prefs.lastDir = it }
        return files
    }

    /** Asks where to save; adds [ext] when the name has none. */
    fun save(parent: Component?, title: String, suggested: File, ext: String): File? {
        val d = FileDialog(frame(parent), title, FileDialog.SAVE)
        d.directory = (suggested.parentFile ?: Prefs.lastDir).path
        d.file = suggested.name
        d.isVisible = true
        val name = d.file ?: return null
        var f = File(d.directory, name)
        if (f.extension.isEmpty()) f = File(f.path + "." + ext)
        f.parentFile?.let { Prefs.lastDir = it }
        return f
    }
}

private fun modal(parent: Component?, title: String): JDialog {
    val owner = parent?.let { SwingUtilities.getWindowAncestor(it) }
    return JDialog(owner, title, Dialog.ModalityType.APPLICATION_MODAL).also { Ui.escapeCloses(it) }
}

private fun buttons(vararg b: Ui.Button) = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0)).apply { b.forEach { add(it) } }

/** Export: which kind of file to make from the PDF. Returns the format and the dpi for pictures, or null. */
fun chooseExport(parent: Component?): Pair<ExportFormat, Int>? {
    val d = modal(parent, "Export the PDF as")
    val root = JPanel(BorderLayout(10, 10))
    root.border = BorderFactory.createEmptyBorder(12, 14, 12, 14)
    val cols = JPanel(GridLayout(1, 2, 18, 0))
    val left = JPanel(); left.layout = BoxLayout(left, BoxLayout.Y_AXIS)
    val right = JPanel(); right.layout = BoxLayout(right, BoxLayout.Y_AXIS)
    val group = ButtonGroup()
    val radios = LinkedHashMap<ExportFormat, JRadioButton>()
    val groups = ExportFormat.entries.groupBy { it.group }
    var col = left
    var count = 0
    for ((g, list) in groups) {
        if (count >= 11 && col === left) col = right
        col.add(JLabel(g).apply { font = font.deriveFont(Font.BOLD); border = BorderFactory.createEmptyBorder(8, 0, 2, 0) })
        for (f in list) {
            val r = JRadioButton(f.label)
            group.add(r); radios[f] = r; col.add(r)
            count++
        }
    }
    val saved = ExportFormat.entries.firstOrNull { it.name == Prefs.exportFormat } ?: ExportFormat.DOCX_LAYOUT
    radios[saved]?.isSelected = true
    cols.add(left); cols.add(right)
    root.add(cols, BorderLayout.CENTER)
    val dpi = JSpinner(SpinnerNumberModel(Prefs.dpi, 36, 1200, 25))
    val south = JPanel(BorderLayout())
    south.add(JPanel(FlowLayout(FlowLayout.LEFT)).apply {
        add(JLabel("Pictures: dots per inch")); add(dpi)
        add(JLabel("   <html><i>\"Keeps the layout\" puts text in boxes like the PDF; \"flowing text\" is easier to edit.</i></html>"))
    }, BorderLayout.NORTH)
    var result: Pair<ExportFormat, Int>? = null
    south.add(buttons(
        Ui.Button("Cancel") { d.dispose() },
        Ui.Button("Export") {
            val f = radios.entries.first { it.value.isSelected }.key
            Prefs.exportFormat = f.name
            Prefs.dpi = (dpi.value as Number).toInt()
            result = f to Prefs.dpi
            d.dispose()
        },
    ), BorderLayout.SOUTH)
    root.add(south, BorderLayout.SOUTH)
    d.contentPane = root
    d.pack(); d.setLocationRelativeTo(parent); d.isVisible = true
    return result
}

/** A list of files with Add / Up / Down / Remove. */
private class FileList(parent: Component?, private val exts: Set<String>?, private val what: String) : JPanel(BorderLayout(8, 0)) {
    val model = DefaultListModel<File>()
    val list = JList(model)
    init {
        list.cellRenderer = javax.swing.DefaultListCellRenderer().let { base ->
            javax.swing.ListCellRenderer<File> { l, v, i, sel, foc -> base.getListCellRendererComponent(l, "${i + 1}.  ${v.name}    (${v.parent})", i, sel, foc) }
        }
        add(JScrollPane(list).apply { preferredSize = java.awt.Dimension(620, 260) }, BorderLayout.CENTER)
        val side = JPanel(GridLayout(0, 1, 0, 6))
        side.add(Ui.Button("Add files…") { Files.open(this, "Add $what", exts, true).forEach { model.addElement(it) } })
        side.add(Ui.Button("Move up") { move(-1) })
        side.add(Ui.Button("Move down") { move(1) })
        side.add(Ui.Button("Remove", Ui.Kind.STOP) { list.selectedIndices.reversed().forEach { model.remove(it) } })
        add(JPanel(BorderLayout()).apply { add(side, BorderLayout.NORTH) }, BorderLayout.EAST)
        transferHandler = DropFiles { files -> files.forEach { model.addElement(it) } }
        list.transferHandler = transferHandler
    }
    private fun move(dir: Int) {
        val i = list.selectedIndex
        val j = i + dir
        if (i < 0 || j !in 0 until model.size) return
        val f = model.remove(i); model.add(j, f); list.selectedIndex = j
    }
    val files get() = (0 until model.size).map { model[it] }
}

/** Accepts files dropped from the file manager. */
class DropFiles(private val onFiles: (List<File>) -> Unit) : javax.swing.TransferHandler() {
    override fun canImport(s: TransferSupport) = s.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)
    override fun importData(s: TransferSupport): Boolean {
        if (!canImport(s)) return false
        @Suppress("UNCHECKED_CAST")
        val files = s.transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<File>
        onFiles(files)
        return true
    }
}

/** Merge: which PDFs to join, in which order. Returns the files and whether the open PDF goes first, or null. */
fun chooseMerge(parent: Component?, hasOpen: Boolean, openName: String?): Pair<List<File>, Boolean>? {
    val d = modal(parent, "Join PDFs into one")
    val root = JPanel(BorderLayout(10, 10))
    root.border = BorderFactory.createEmptyBorder(12, 14, 12, 14)
    root.add(JLabel("<html>Add the PDFs to join (or drop them here), put them in order, then press <b>Join</b>. You choose the name of the new file next.</html>"), BorderLayout.NORTH)
    val list = FileList(d, setOf("pdf"), "PDFs")
    root.add(list, BorderLayout.CENTER)
    val withOpen = JCheckBox("Start with the open PDF" + (openName?.let { " ($it, with its unsaved changes)" } ?: ""), hasOpen)
    withOpen.isEnabled = hasOpen
    var result: Pair<List<File>, Boolean>? = null
    root.add(JPanel(BorderLayout()).apply {
        add(withOpen, BorderLayout.NORTH)
        add(buttons(Ui.Button("Cancel") { d.dispose() }, Ui.Button("Join") {
            val n = list.files.size + if (withOpen.isSelected) 1 else 0
            if (n < 2) { Ui.info(d, "Join PDFs", "Choose at least two PDFs (the open one counts when ticked)."); return@Button }
            result = list.files to withOpen.isSelected
            d.dispose()
        }), BorderLayout.SOUTH)
    }, BorderLayout.SOUTH)
    d.contentPane = root
    d.pack(); d.setLocationRelativeTo(parent); d.isVisible = true
    return result
}

/** Convert files: many files to PDF, or many PDFs to another format, each next to its original. */
fun convertFilesDialog(parent: Component?) {
    val d = modal(parent, "Convert files")
    val root = JPanel(BorderLayout(10, 10))
    root.border = BorderFactory.createEmptyBorder(12, 14, 12, 14)
    root.add(JLabel("<html>Each file is converted and the new file is put next to it, with the same name. Files that exist are not overwritten: a number is added.</html>"), BorderLayout.NORTH)
    val list = FileList(d, null, "files")
    val center = JPanel(BorderLayout(0, 8))
    center.add(list, BorderLayout.CENTER)
    val targets = listOf("PDF (from documents, spreadsheets, pictures, Markdown, dBase…)") + ExportFormat.entries.map { "From PDF: " + it.label }
    val target = JComboBox(targets.toTypedArray())
    val log = JTextArea(8, 60).apply { isEditable = false }
    center.add(JPanel(BorderLayout(0, 6)).apply {
        add(JPanel(FlowLayout(FlowLayout.LEFT)).apply { add(JLabel("Make:")); add(target) }, BorderLayout.NORTH)
        add(JScrollPane(log), BorderLayout.CENTER)
    }, BorderLayout.SOUTH)
    root.add(center, BorderLayout.CENTER)
    val go = Ui.Button("Convert")
    go.addActionListener {
        val files = list.files
        if (files.isEmpty()) return@addActionListener
        val idx = target.selectedIndex
        go.isEnabled = false
        log.text = ""
        Thread {
            for (f in files) {
                val msg = try {
                    if (idx == 0) {
                        val out = freeName(File(f.parentFile, f.nameWithoutExtension + ".pdf"))
                        if (Convert.ext(f) == "pdf") "${f.name}: already a PDF"
                        else { org.pdfeditor.core.writeSafely(out, Convert.toPdf(f)); "${f.name} → ${out.name}" }
                    } else {
                        val fmt = ExportFormat.entries[idx - 1]
                        if (Convert.ext(f) != "pdf") "${f.name}: not a PDF, left out"
                        else {
                            val out = freeName(File(f.parentFile, f.nameWithoutExtension + "." + fmt.ext))
                            val made = Convert.fromPdf(f, fmt, out, Prefs.dpi)
                            "${f.name} → " + made.joinToString(", ") { it.name }
                        }
                    }
                } catch (e: Exception) { "${f.name}: FAILED — ${e.message}" }
                SwingUtilities.invokeLater { log.append(msg + "\n") }
            }
            SwingUtilities.invokeLater { log.append("Done.\n"); go.isEnabled = true }
        }.apply { isDaemon = true }.start()
    }
    root.add(buttons(Ui.Button("Close") { d.dispose() }, go), BorderLayout.SOUTH)
    d.contentPane = root
    d.pack(); d.setLocationRelativeTo(parent); d.isVisible = true
}

/** [f], or f (2), f (3)… when it exists. */
fun freeName(f: File): File {
    if (!f.exists()) return f
    var n = 2
    while (true) {
        val c = File(f.parentFile, "${f.nameWithoutExtension} ($n).${f.extension}")
        if (!c.exists()) return c
        n++
    }
}

/** Asks for a line of text; null when cancelled. */
fun askText(parent: Component?, title: String, question: String, initial: String = ""): String? {
    val d = modal(parent, title)
    val root = JPanel(BorderLayout(8, 10))
    root.border = BorderFactory.createEmptyBorder(12, 14, 12, 14)
    root.add(JLabel("<html>" + question + "</html>"), BorderLayout.NORTH)
    val field = javax.swing.JTextField(initial, 24)
    field.font = field.font.deriveFont(15f)
    root.add(field, BorderLayout.CENTER)
    var result: String? = null
    val ok = Ui.Button("OK") { result = field.text; d.dispose() }
    root.add(buttons(Ui.Button("Cancel") { d.dispose() }, ok), BorderLayout.SOUTH)
    d.rootPane.defaultButton = ok
    d.contentPane = root
    d.pack(); d.setLocationRelativeTo(parent)
    field.selectAll()
    d.isVisible = true
    return result
}
