package org.pdfeditor.core

import org.apache.pdfbox.io.MemoryUsageSetting
import org.apache.pdfbox.multipdf.PDFMergerUtility
import org.apache.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * An open PDF: the document (pages can be deleted, moved, rotated, added), the overlays drawn
 * on it, Undo / Redo, and saving.
 *
 * The document is read from bytes, never kept open on the file, so Save can overwrite the
 * file it came from. Overlays are written into the pages only in the saved copy ([flattened]);
 * after a save the document is read again from what was written.
 */
class PdfSession private constructor(bytes: ByteArray, file: File?, val title: String) {
    var doc: PDDocument = load(bytes); private set
    /** The file Save writes to; null for a document that has none yet (made from another kind of file). */
    var file: File? = file; private set
    var overlays: List<Overlay> = emptyList(); private set
    var changed = false; private set
    /** Bumped on every change, so views know to draw again. */
    var version = 0; private set
    /** Bumped when the pages themselves changed (the screen must render them again). */
    var pagesVersion = 0; private set

    private class Step(val overlays: List<Overlay>, val docBytes: ByteArray?, val changed: Boolean)
    private val undo = ArrayDeque<Step>()
    private val redo = ArrayDeque<Step>()

    val pageCount get() = doc.numberOfPages
    fun space(page: Int) = PageSpace(doc.getPage(page))
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    companion object {
        const val UNDO_STEPS = 50

        fun open(file: File): PdfSession = PdfSession(file.readBytes(), file, file.name)
        /** A PDF with no file yet (Save asks where). */
        fun fromBytes(bytes: ByteArray, title: String): PdfSession = PdfSession(bytes, null, title)

        fun load(bytes: ByteArray): PDDocument {
            val d = PDDocument.load(bytes, "", null, null, MemoryUsageSetting.setupMainMemoryOnly())
            if (d.isEncrypted) {
                // opened with an empty user password: drop the protection so changes can be saved
                d.isAllSecurityToBeRemoved = true
            }
            return d
        }

        fun bytesOf(d: PDDocument): ByteArray = ByteArrayOutputStream().also { d.save(it) }.toByteArray()

        /** Joins [files] into one PDF, in that order, and writes it to [out]. */
        fun merge(files: List<File>, out: File) {
            require(files.isNotEmpty()) { "No files to join" }
            val m = PDFMergerUtility()
            val tmp = File(out.parentFile, ".${out.name}.part")
            m.destinationFileName = tmp.path
            files.forEach { m.addSource(it) }
            m.mergeDocuments(MemoryUsageSetting.setupMainMemoryOnly())
            Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    // ---------------------------------------------------------------- overlays

    private fun step(docToo: Boolean) {
        undo.addLast(Step(overlays, if (docToo) bytesOf(doc) else null, changed))
        while (undo.size > UNDO_STEPS) undo.removeFirst()
        redo.clear()
    }

    private fun done(pages: Boolean = false) {
        changed = true
        version++
        if (pages) pagesVersion++
    }

    fun add(o: Overlay) { step(false); overlays = overlays + o; done() }

    /** Puts [new] in the place of [old]. [merge] = true while typing / dragging: no new Undo step. */
    fun replace(old: Overlay, new: Overlay, merge: Boolean = false) {
        val i = overlays.indexOfFirst { it === old }
        if (i < 0) return
        if (!merge) step(false)
        overlays = overlays.toMutableList().also { it[i] = new }
        done()
    }

    fun remove(o: Overlay) {
        if (overlays.none { it === o }) return
        step(false); overlays = overlays.filter { it !== o }; done()
    }

    /** An Undo step now, for a change that follows with merge = true (a drag or typing). */
    fun beginChange() = step(false)

    /** Overlays on [page], last drawn last. */
    fun on(page: Int) = overlays.filter { it.page == page }

    /** The top overlay at (x, y) on [page], or null. */
    fun hit(page: Int, x: Float, y: Float, slack: Float = 3f): Overlay? =
        on(page).lastOrNull { it.bounds.contains(x, y, slack) }

    // ---------------------------------------------------------------- undo

    fun undo() {
        val s = undo.removeLastOrNull() ?: return
        redo.addLast(Step(overlays, if (s.docBytes != null) bytesOf(doc) else null, changed))
        restore(s)
    }

    fun redo() {
        val s = redo.removeLastOrNull() ?: return
        undo.addLast(Step(overlays, if (s.docBytes != null) bytesOf(doc) else null, changed))
        restore(s)
    }

    private fun restore(s: Step) {
        overlays = s.overlays
        if (s.docBytes != null) { replaceDoc(load(s.docBytes)); pagesVersion++ }
        changed = s.changed || undo.isNotEmpty()
        version++
    }

    private fun replaceDoc(d: PDDocument) {
        val old = doc
        doc = d
        old.close()
    }

    // ---------------------------------------------------------------- pages

    /** Deletes the pages in [pages] (0-based). Overlays on them go too; the rest follow their page. */
    fun deletePages(pages: Collection<Int>) {
        val del = pages.filter { it in 0 until pageCount }.toSortedSet()
        require(del.size < pageCount) { "A PDF must keep at least one page" }
        if (del.isEmpty()) return
        step(true)
        for (p in del.reversed()) doc.removePage(p)
        overlays = overlays.filter { it.page !in del }.map { o -> o.onPage(o.page - del.count { it < o.page }) }
        done(true)
    }

    /** Turns the pages by [degrees] (90 = clockwise). Overlays on them are written into the page first. */
    fun rotatePages(pages: Collection<Int>, degrees: Int) {
        val set = pages.filter { it in 0 until pageCount }.toSet()
        if (set.isEmpty()) return
        step(true)
        val on = overlays.filter { it.page in set }
        if (on.isNotEmpty()) {
            Flatten.apply(doc, on)
            overlays = overlays.filter { it.page !in set }
        }
        for (p in set) {
            val page = doc.getPage(p)
            page.rotation = (((page.rotation + degrees) % 360) + 360) % 360
        }
        done(true)
    }

    /** Moves page [from] to place [to] (both 0-based, [to] counted after the move). */
    fun movePage(from: Int, to: Int) {
        if (from == to || from !in 0 until pageCount || to !in 0 until pageCount) return
        step(true)
        val pages = doc.pages
        val page = doc.getPage(from)
        pages.remove(page)
        if (to >= pages.count) pages.add(page) else pages.insertBefore(page, pages.get(to))
        overlays = overlays.map { o ->
            val p = o.page
            val np = when {
                p == from -> to
                from < to && p in (from + 1)..to -> p - 1
                from > to && p in to until from -> p + 1
                else -> p
            }
            if (np == p) o else o.onPage(np)
        }
        done(true)
    }

    /** Puts every page of [other] after page [after] (-1 = at the start, pageCount - 1 = at the end). */
    fun insertPdf(other: File, after: Int = pageCount - 1) {
        step(true)
        val src = load(other.readBytes())
        try {
            val n = src.numberOfPages
            // importing through a merged copy keeps fonts and pictures of the other file
            val tail = (after + 1 until pageCount).toList()
            val imported = ArrayList<org.apache.pdfbox.pdmodel.PDPage>()
            for (i in 0 until n) imported.add(doc.importPage(src.getPage(i)))
            // importPage adds at the end: move them into place
            if (tail.isNotEmpty()) {
                val pages = doc.pages
                val before = doc.getPage(after + 1)
                for (pg in imported) { pages.remove(pg); pages.insertBefore(pg, before) }
            }
            overlays = overlays.map { o -> if (o.page > after) o.onPage(o.page + n) else o }
            // the pages refer to the other document's objects: save and read back to own them
            val bytes = bytesOf(doc)
            replaceDoc(load(bytes))
        } finally {
            src.close()
        }
        done(true)
    }

    /** Writes the pages in [pages] (0-based, in that order) with their overlays to a new PDF [out]. */
    fun extractPages(pages: List<Int>, out: File) {
        val copy = load(flattened())
        try {
            val keep = pages.filter { it in 0 until copy.numberOfPages }
            require(keep.isNotEmpty()) { "No pages chosen" }
            val res = PDDocument()
            try {
                for (p in keep) res.importPage(copy.getPage(p))
                val bytes = bytesOf(res)
                writeSafely(out, bytes)
            } finally { res.close() }
        } finally { copy.close() }
    }

    // ---------------------------------------------------------------- save

    /** The document with every overlay written into its pages, as PDF bytes. The open document is not changed. */
    fun flattened(): ByteArray {
        if (overlays.isEmpty()) return bytesOf(doc)
        val copy = load(bytesOf(doc))
        try {
            Flatten.apply(copy, overlays)
            return bytesOf(copy)
        } finally {
            copy.close()
        }
    }

    /**
     * Writes to [target] (default: the file it came from). The first time a file is overwritten,
     * the original is kept next to it as `name.pdf.bak`. Afterwards the overlays are part of the pages.
     */
    fun save(target: File? = null, keepBackup: Boolean = true) {
        val out = target ?: file ?: throw IllegalStateException("No file yet: use Save As")
        val bytes = flattened()
        if (keepBackup && out.isFile) {
            val bak = File(out.path + ".bak")
            if (!bak.exists()) Files.copy(out.toPath(), bak.toPath())
        }
        writeSafely(out, bytes)
        replaceDoc(load(bytes))
        file = out
        overlays = emptyList()
        undo.clear(); redo.clear()
        changed = false
        version++; pagesVersion++
    }

    fun close() = doc.close()
}

/** Writes [bytes] to a temporary file next to [out], then puts it in place, so a failed write leaves the old file whole. */
fun writeSafely(out: File, bytes: ByteArray) {
    val dir = out.absoluteFile.parentFile
    val tmp = File(dir, ".${out.name}.part")
    tmp.writeBytes(bytes)
    Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}
