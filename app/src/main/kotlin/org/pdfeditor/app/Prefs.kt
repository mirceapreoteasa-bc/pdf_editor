package org.pdfeditor.app

import java.io.File
import java.util.prefs.Preferences

/** Settings kept between runs (~/.java/.userPrefs/org/pdfeditor/app). */
object Prefs {
    private val p: Preferences = Preferences.userNodeForPackage(Prefs::class.java)
    private const val MAX_RECENT = 15

    var lastDir: File
        get() = File(p.get("lastDir", System.getProperty("user.home"))).takeIf { it.isDirectory } ?: File(System.getProperty("user.home"))
        set(v) = p.put("lastDir", v.path)

    val recent: List<File>
        get() = p.get("recent", "").split('\n').filter { it.isNotBlank() }.map { File(it) }.filter { it.isFile }

    fun addRecent(f: File) {
        val list = (listOf(f.absoluteFile) + recent.filter { it.absoluteFile != f.absoluteFile }).take(MAX_RECENT)
        p.put("recent", list.joinToString("\n") { it.path })
    }

    var exportFormat: String
        get() = p.get("exportFormat", "DOCX_LAYOUT")
        set(v) = p.put("exportFormat", v)

    var dpi: Int
        get() = p.getInt("dpi", 150)
        set(v) = p.putInt("dpi", v)

    var font: String
        get() = p.get("font", org.pdfeditor.core.Fonts.DEFAULT)
        set(v) = p.put("font", v)

    var fontSize: Float
        get() = p.getFloat("fontSize", 12f)
        set(v) = p.putFloat("fontSize", v)
}
