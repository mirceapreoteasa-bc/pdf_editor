package org.pdfeditor.app

import java.io.File
import javax.swing.SwingUtilities
import javax.swing.UIManager

fun main(args: Array<String>) {
    // PDFBox logs a lot of harmless font notes
    System.setProperty("org.apache.commons.logging.Log", "org.apache.commons.logging.impl.NoOpLog")
    SwingUtilities.invokeLater {
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName())
            UIManager.put("swing.boldMetal", false)
        } catch (_: Exception) {}
        val w = MainWindow()
        w.isVisible = true
        args.firstOrNull()?.let { w.openFile(File(it).absoluteFile) }
    }
}
