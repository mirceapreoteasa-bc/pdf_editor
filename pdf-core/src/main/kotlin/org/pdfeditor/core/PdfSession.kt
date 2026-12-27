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
 * The document is read from a file and only the parts in use are kept in memory, so PDFs of
 * hundreds of MB open. Save writes a new file next to the target and moves it into place;
 * on Linux the document still reading the old file keeps doing so until it is read again
 * from the new one. Overlays are written into the pages only in the saved copy ([flattenedTo]).
 * Copies for Undo of page changes, and scratch space, are files in [workDir].
 */
class PdfSession private constructor(source: File, file: File?, val title: String) {
    /** Temporary files of this session (Undo copies, scratch); deleted by [close]. */
    val workDir: File = newWorkDir()
    var doc: PDDocument = loadFile(source, workDir); private set
    /** The file Save writes to; null for a document that has none yet (made from another kind of file). */
    var file: File? = file; private set
    var overlays: List<Overlay> = emptyList(); private set
    var changed = false; private set
    /** Bumped on every change, so views know to draw again. */
    var version = 0; private set
    /** Bumped when the pages themselves changed (the screen must render them again). */
    var pagesVersion = 0; private set

    private class Step(val overlays: List<Overlay>, val docFile: File?, val changed: Boolean)
    private val undo = ArrayDeque<Step>()
    private val redo = ArrayDeque<Step>()
    private var tempCount = 0

    val pageCount get() = doc.numberOfPages
    fun space(page: Int) = PageSpace(doc.getPage(page))
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    companion object {
        const val UNDO_STEPS = 50
        /** Undo copies of the whole document may use this much disk together; older steps are dropped. */
        const val UNDO_DISK = 3_000_000_000L
        /** Parts of a document kept in memory before PDFBox uses scratch files. */
        private const val MEMORY = 200L * 1024 * 1024

        private val cacheDir: File get() = File(System.getProperty("user.home"), ".cache/pdf_editor").apply { mkdirs() }

        private fun newWorkDir(): File {
            // left over by a run that did not close properly
            cacheDir.listFiles { f -> (f.name.startsWith("session") || f.name.startsWith("conv")) && f.lastModified() < System.currentTimeMillis() - 86_400_000 }
                ?.forEach { it.deleteRecursively() }
            return Files.createTempDirectory(cacheDir.toPath(), "session").toFile()
        }

        fun open(file: File): PdfSession = PdfSession(file, file, file.name)

        /** A PDF with no file yet (Save asks where). */
        fun fromBytes(bytes: ByteArray, title: String): PdfSession {
            val tmp = File.createTempFile("new", ".pdf", cacheDir)
            tmp.writeBytes(bytes)
            try {
                return PdfSession(tmp, null, title)
            } finally {
                tmp.delete() // Linux: the open document keeps reading it
            }
        }

        private fun prepare(d: PDDocument): PDDocument {
            // opened with an empty user password: drop the protection so changes can be saved
            if (d.isEncrypted) d.isAllSecurityToBeRemoved = true
            return d
        }

        fun load(bytes: ByteArray): PDDocument =
            prepare(PDDocument.load(bytes, "", null, null, MemoryUsageSetting.setupMainMemoryOnly()))

        /** Reads [f] keeping only the parts in use in memory; scratch space goes to [tmpDir]. */
        fun loadFile(f: File, tmpDir: File? = null): PDDocument {
            val mem = MemoryUsageSetting.setupMixed(MEMORY)
            if (tmpDir != null) mem.setTempDir(tmpDir)
            return prepare(PDDocument.load(f, "", null, null, mem))
        }

        fun bytesOf(d: PDDocument): ByteArray = ByteArrayOutputStream().also { d.save(it) }.toByteArray()

        /** Joins [files] into one PDF, in that order, and writes it to [out]. */
        fun merge(files: List<File>, out: File) {
            require(files.isNotEmpty()) { "No files to join" }
            val m = PDFMergerUtility()
            val tmp = File(out.absoluteFile.parentFile, ".${out.name}.part")
            m.destinationFileName = tmp.path
            files.forEach { m.addSource(it) }
            m.mergeDocuments(MemoryUsageSetting.setupMixed(MEMORY))
            Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun tempFile(name: String = "copy") = File(workDir, "${name}-${++tempCount}.pdf")

    /** The document as it is now, in a new file of [workDir]. */
    private fun snapshot(): File = tempFile("undo").also { doc.save(it) }

    // ---------------------------------------------------------------- overlays

    private fun step(docToo: Boolean) {
        undo.addLast(Step(overlays, if (docToo) snapshot() else null, changed))
        trim()
        clearRedo()
    }

    private fun trim() {
        while (undo.size > UNDO_STEPS) undo.removeFirst().docFile?.delete()
        while (undo.size > 1 && undo.sumOf { it.docFile?.length() ?: 0L } > UNDO_DISK) undo.removeFirst().docFile?.delete()
    }

    private fun clearRedo() {
        redo.forEach { it.docFile?.delete() }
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
        redo.addLast(Step(overlays, if (s.docFile != null) snapshot() else null, changed))
        restore(s)
    }

    fun redo() {
        val s = redo.removeLastOrNull() ?: return
        undo.addLast(Step(overlays, if (s.docFile != null) snapshot() else null, changed))
        restore(s)
    }

    private fun restore(s: Step) {
        overlays = s.overlays
        if (s.docFile != null) {
            replaceDoc(loadFile(s.docFile, workDir))
            s.docFile.delete() // Linux: the document keeps reading it
            pagesVersion++
        }
        changed = s.changed || undo.isNotEmpty()
        version++
    }

    private fun replaceDoc(d: PDDocument) {
        val old = doc
        doc = d
        old.close()
    }

    /** Writes the document out and reads it back: afterwards it owns everything it uses (fonts just added, imported pages). */
    private fun reread() {
        val f = tempFile("reread")
        doc.save(f)
        replaceDoc(loadFile(f, workDir))
        f.delete()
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
            reread() // embeds the fonts now, so later saves do not embed them twice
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
        val src = loadFile(other, workDir)
        try {
            val n = src.numberOfPages
            val hasTail = after + 1 < pageCount
            val before = if (hasTail) doc.getPage(after + 1) else null
            val imported = ArrayList<org.apache.pdfbox.pdmodel.PDPage>()
            for (i in 0 until n) imported.add(doc.importPage(src.getPage(i)))
            // importPage adds at the end: move them into place
            if (before != null) {
                val pages = doc.pages
                for (pg in imported) { pages.remove(pg); pages.insertBefore(pg, before) }
            }
            overlays = overlays.map { o -> if (o.page > after) o.onPage(o.page + n) else o }
            // the pages still refer to the other document: write and read back to own them
            reread()
        } finally {
            src.close()
        }
        done(true)
    }

    /** Writes the pages in [pages] (0-based, in that order) with their overlays to a new PDF [out]. */
    fun extractPages(pages: List<Int>, out: File) {
        val keep = pages.filter { it in 0 until pageCount }
        require(keep.isNotEmpty()) { "No pages chosen" }
        val flat = tempFile("flat")
        flattenedTo(flat)
        try {
            loadFile(flat, workDir).use { copy ->
                PDDocument(MemoryUsageSetting.setupMixed(MEMORY).setTempDir(workDir)).use { res ->
                    for (p in keep) res.importPage(copy.getPage(p))
                    val part = File(out.absoluteFile.parentFile, ".${out.name}.part")
                    res.save(part)
                    Files.move(part.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
        } finally { flat.delete() }
    }

    // ---------------------------------------------------------------- save

    /** Writes the document with every overlay in its pages to [out]. The open document is not changed. */
    fun flattenedTo(out: File) {
        if (overlays.isEmpty()) { doc.save(out); return }
        val tmp = tempFile("flat")
        try {
            doc.save(tmp)
            loadFile(tmp, workDir).use { copy ->
                Flatten.apply(copy, overlays)
                copy.save(out)
            }
        } finally { tmp.delete() }
    }

    /** The document with every overlay in its pages, as PDF bytes (small documents and tests). */
    fun flattened(): ByteArray {
        val f = tempFile("flat")
        try { flattenedTo(f); return f.readBytes() } finally { f.delete() }
    }

    /**
     * Writes to [target] (default: the file it came from). The first time a file is overwritten,
     * the original is kept next to it as `name.pdf.bak`. Afterwards the overlays are part of the pages.
     */
    fun save(target: File? = null, keepBackup: Boolean = true) {
        val out = (target ?: file ?: throw IllegalStateException("No file yet: use Save As")).absoluteFile
        val part = File(out.parentFile, ".${out.name}.part")
        try {
            flattenedTo(part)
        } catch (e: Exception) {
            part.delete(); throw e
        }
        if (keepBackup && out.isFile) {
            val bak = File(out.path + ".bak")
            if (!bak.exists()) Files.copy(out.toPath(), bak.toPath())
        }
        Files.move(part.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        replaceDoc(loadFile(out, workDir))
        file = out
        overlays = emptyList()
        undo.forEach { it.docFile?.delete() }
        undo.clear(); clearRedo()
        changed = false
        version++; pagesVersion++
    }

    fun close() {
        doc.close()
        workDir.deleteRecursively()
    }
}

/** Writes [bytes] to a temporary file next to [out], then puts it in place, so a failed write leaves the old file whole. */
fun writeSafely(out: File, bytes: ByteArray) {
    val dir = out.absoluteFile.parentFile
    val tmp = File(dir, ".${out.name}.part")
    tmp.writeBytes(bytes)
    Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}
