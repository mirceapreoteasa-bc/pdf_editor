package org.pdfeditor.app

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.Font
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GridLayout
import java.awt.RenderingHints
import java.awt.event.ActionEvent
import java.awt.event.KeyEvent
import javax.swing.AbstractAction
import javax.swing.AbstractButton
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JPopupMenu
import javax.swing.JToggleButton
import javax.swing.KeyStroke
import javax.swing.SwingUtilities
import javax.swing.border.Border

/**
 * Button looks from ods_editor (BAF_cap house rules): yellow with a red border for file
 * commands, navy with a violet border and yellow letters for editing commands. Every command,
 * also in pop-up lists and dialogs, looks like a button.
 */
object Ui {
    val YELLOW = Color(0xFFEB3B)
    val RED = Color(0xD32F2F)
    val NAVY = Color(0x1A237E)
    val VIOLET = Color(0x8E24AA)
    val LIME = Color(0xC6FF00)
    val DARK_RED = Color(0xB71C1C)
    val PAGE_BG = Color(0x5A6268)
    val STATUS_BG = Color(0x263238)

    enum class Kind(val fill: Color, val border: Color, val text: Color) {
        FILE(Color(0xFFEB3B), Color(0xD32F2F), Color.BLACK),
        EDIT(Color(0x1A237E), Color(0x8E24AA), Color(0xFFEB3B)),
        OPEN(Color(0x90CAF9), Color(0x1565C0), Color.BLACK),
        SAVE(Color(0xB2FF59), Color(0x0D2B6B), Color.BLACK),
        EXIT(Color(0xFF8A80), Color(0xB71C1C), Color.BLACK),
        UNDO(Color(0xF8BBD0), Color(0x8B0000), Color.BLACK),
        /** a tool that is switched on */
        ACTIVE(Color(0xFFEB3B), Color(0x1A237E), Color(0x1A237E)),
        /** Cancel / Discard / Delete */
        STOP(Color(0xB71C1C), Color(0x1E88E5), Color(0xFFEB3B)),
        /** OK / Save / Done */
        GO(Color(0xC6FF00), Color(0x1A237E), Color(0x1A237E)),
    }

    fun kindFor(label: String): Kind = when (label) {
        "Cancel", "Discard", "Delete", "Don't save", "Remove", "Close" -> Kind.STOP
        "OK", "Save", "Done", "Join", "Convert", "Export", "Print", "Insert", "Go" -> Kind.GO
        else -> Kind.EDIT
    }

    val buttonFont = Font(Font.SANS_SERIF, Font.BOLD, 13)

    class StyledBorder(var kind: Kind, private val thick: Int = 2) : Border {
        override fun paintBorder(c: Component, g: Graphics, x: Int, y: Int, w: Int, h: Int) {
            val g2 = g as Graphics2D
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.color = kind.border
            g2.stroke = BasicStroke(thick.toFloat())
            g2.drawRoundRect(x + thick / 2, y + thick / 2, w - thick, h - thick, 10, 10)
        }
        override fun getBorderInsets(c: Component) = java.awt.Insets(4 + thick, 8 + thick, 4 + thick, 8 + thick)
        override fun isBorderOpaque() = false
    }

    /** Paints a button with rounded corners in its kind's colours. */
    private class Painted(private val b: AbstractButton) {
        fun paint(g: Graphics, kind: Kind) {
            val g2 = g.create() as Graphics2D
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            var fill = kind.fill
            if (!b.isEnabled) fill = Color(0xB0BEC5)
            else if (b.model.isPressed) fill = fill.darker()
            else if (b.model.isRollover) fill = brighter(fill)
            g2.color = fill
            g2.fillRoundRect(1, 1, b.width - 2, b.height - 2, 10, 10)
            g2.dispose()
        }
        private fun brighter(c: Color): Color {
            val f = 0.18f
            return Color((c.red + (255 - c.red) * f).toInt(), (c.green + (255 - c.green) * f).toInt(), (c.blue + (255 - c.blue) * f).toInt())
        }
    }

    open class Button(text: String, var kind: Kind = kindFor(text), action: (() -> Unit)? = null) : JButton(text) {
        private val painter = Painted(this)
        init {
            setup(this, kind)
            if (action != null) addActionListener { action() }
        }
        fun restyle(k: Kind) { kind = k; (border as? StyledBorder)?.kind = k; foreground = k.text; repaint() }
        override fun paintComponent(g: Graphics) { painter.paint(g, kind); super.paintComponent(g) }
    }

    /** A tool button: [kind] when off, [Kind.ACTIVE] (yellow, navy border) when on. */
    class Toggle(text: String, private val off: Kind = Kind.EDIT) : JToggleButton(text) {
        private val painter = Painted(this)
        init {
            setup(this, off)
            addItemListener { restyle() }
        }
        private fun restyle() {
            val k = if (isSelected) Kind.ACTIVE else off
            (border as? StyledBorder)?.kind = k
            foreground = k.text
            repaint()
        }
        override fun paintComponent(g: Graphics) { painter.paint(g, if (isSelected) Kind.ACTIVE else off); super.paintComponent(g) }
    }

    private fun setup(b: AbstractButton, kind: Kind) {
        b.font = buttonFont
        b.foreground = kind.text
        b.isContentAreaFilled = false
        b.isFocusPainted = false
        b.isOpaque = false
        b.isRolloverEnabled = true
        b.border = StyledBorder(kind)
        b.cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
    }

    /** A pop-up list of command buttons under [anchor]. */
    fun popup(anchor: JComponent, items: List<Pair<String, () -> Unit>>, kind: Kind = Kind.EDIT) {
        val menu = JPopupMenu()
        menu.border = BorderFactory.createLineBorder(Color.DARK_GRAY)
        val panel = JPanel(GridLayout(0, 1, 0, 3))
        panel.border = BorderFactory.createEmptyBorder(4, 4, 4, 4)
        for ((label, act) in items) {
            val k = if (label.startsWith("Delete") || label.startsWith("Remove")) Kind.STOP else kind
            panel.add(Button(label, k) { menu.isVisible = false; act() }.apply { horizontalAlignment = javax.swing.SwingConstants.LEFT })
        }
        menu.add(panel)
        menu.show(anchor, 0, anchor.height)
    }

    /** A dialog asking [question] with one button per answer; returns the index picked, or -1 when closed. */
    fun ask(parent: Component?, title: String, question: String, answers: List<String>): Int {
        val owner = parent?.let { SwingUtilities.getWindowAncestor(it) }
        val d = JDialog(owner, title, java.awt.Dialog.ModalityType.APPLICATION_MODAL)
        var picked = -1
        val p = JPanel(java.awt.BorderLayout(10, 14))
        p.border = BorderFactory.createEmptyBorder(16, 18, 14, 18)
        val msg = JLabel("<html><div style='width:420px'>" + esc(question).replace("\n", "<br>") + "</div></html>")
        msg.font = msg.font.deriveFont(14f)
        p.add(msg, java.awt.BorderLayout.CENTER)
        val row = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0))
        answers.forEachIndexed { i, a -> row.add(Button(a) { picked = i; d.dispose() }) }
        p.add(row, java.awt.BorderLayout.SOUTH)
        d.contentPane = p
        escapeCloses(d)
        d.pack()
        d.setLocationRelativeTo(owner)
        d.isVisible = true
        return picked
    }

    fun info(parent: Component?, title: String, text: String) { ask(parent, title, text, listOf("OK")) }
    fun error(parent: Component?, text: String) { ask(parent, "Problem", text, listOf("OK")) }

    fun escapeCloses(d: JDialog) {
        d.rootPane.registerKeyboardAction({ d.dispose() }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW)
    }

    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun key(c: JComponent, stroke: String, name: String, act: () -> Unit) {
        c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(stroke), name)
        c.actionMap.put(name, object : AbstractAction() { override fun actionPerformed(e: ActionEvent?) = act() })
    }

    val PALETTE = listOf(
        0x000000, 0x424242, 0x808080, 0xC0C0C0, 0xFFFFFF,
        0xD32F2F, 0xFF5722, 0xFF9800, 0xFFEB3B, 0xFFF59D,
        0x2E7D32, 0x66BB6A, 0xC8E6C9, 0x00897B, 0x80DEEA,
        0x1A237E, 0x1976D2, 0x90CAF9, 0x8E24AA, 0xF8BBD0,
    )

    /** Colour swatches in a pop-up; [none] adds a button that gives null. More… opens the full chooser. */
    fun pickColor(anchor: JComponent, none: String?, current: Int?, onPick: (Int?) -> Unit) {
        val menu = JPopupMenu()
        val p = JPanel(java.awt.BorderLayout(4, 4))
        p.border = BorderFactory.createEmptyBorder(6, 6, 6, 6)
        val grid = JPanel(GridLayout(4, 5, 4, 4))
        for (c in PALETTE) {
            val sw = object : JButton() {
                override fun paintComponent(g: Graphics) {
                    g.color = Color(c); g.fillRect(0, 0, width, height)
                    g.color = if (c == current) Color.RED else Color.GRAY
                    (g as Graphics2D).stroke = BasicStroke(if (c == current) 3f else 1f)
                    g.drawRect(1, 1, width - 3, height - 3)
                }
            }
            sw.preferredSize = Dimension(30, 30)
            sw.toolTipText = String.format("#%06X", c)
            sw.addActionListener { menu.isVisible = false; onPick(c) }
            grid.add(sw)
        }
        p.add(grid, java.awt.BorderLayout.CENTER)
        val row = JPanel(GridLayout(0, 1, 0, 3))
        if (none != null) row.add(Button(none, Kind.FILE) { menu.isVisible = false; onPick(null) })
        row.add(Button("More colours…") {
            menu.isVisible = false
            javax.swing.JColorChooser.showDialog(anchor, "Colour", Color(current ?: 0))?.let { onPick(it.rgb and 0xFFFFFF) }
        })
        p.add(row, java.awt.BorderLayout.SOUTH)
        menu.add(p)
        menu.show(anchor, 0, anchor.height)
    }

    /** A small square showing a colour (or a red cross for none). */
    class Swatch(var color: Int?) : JComponent() {
        init { preferredSize = Dimension(18, 18) }
        override fun paintComponent(g: Graphics) {
            val c = color
            if (c == null) {
                g.color = Color.WHITE; g.fillRect(0, 0, width - 1, height - 1)
                g.color = Color.RED; g.drawLine(0, height - 1, width - 1, 0)
            } else { g.color = Color(c); g.fillRect(0, 0, width - 1, height - 1) }
            g.color = Color.DARK_GRAY; g.drawRect(0, 0, width - 1, height - 1)
        }
    }
}
