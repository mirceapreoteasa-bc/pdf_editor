package org.pdfeditor.app

import org.pdfeditor.core.Fit
import org.pdfeditor.core.Fonts
import org.pdfeditor.core.HAlign
import org.pdfeditor.core.Shape
import org.pdfeditor.core.ShapeKind
import org.pdfeditor.core.TextBox
import org.pdfeditor.core.TextLayout
import org.pdfeditor.core.TextStyle
import org.pdfeditor.core.VAlign
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import javax.swing.BorderFactory
import javax.swing.ButtonGroup
import javax.swing.JComboBox
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JSlider
import javax.swing.JSpinner
import javax.swing.JTextArea
import javax.swing.SpinnerNumberModel
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

/** How new drawings of one tool look. */
data class DrawStyle(val color: Int, val width: Float, val fill: Int? = null, val opacity: Float = 1f)

/**
 * The panel on the right: the text of the selected text box and its look, and the look of
 * drawings. Changes go to the selected box / drawing, and become the look of new ones.
 */
class StylePanel(private val onText: (String) -> Unit, private val onStyle: () -> Unit, private val onDraw: () -> Unit) : JPanel(BorderLayout()) {
    var textStyle = TextStyle(font = Prefs.font.takeIf { it in Fonts.names } ?: Fonts.DEFAULT, size = Prefs.fontSize)
        private set
    val drawStyles = mutableMapOf(
        ShapeKind.PEN to DrawStyle(0xD32F2F, 2f),
        ShapeKind.HIGHLIGHT to DrawStyle(0xFFEB3B, 12f, opacity = 0.4f),
        ShapeKind.LINE to DrawStyle(0xD32F2F, 2f),
        ShapeKind.ARROW to DrawStyle(0xD32F2F, 2f),
        ShapeKind.RECT to DrawStyle(0x1976D2, 2f),
        ShapeKind.ELLIPSE to DrawStyle(0x1976D2, 2f),
        ShapeKind.WHITEOUT to DrawStyle(0xFFFFFF, 0f, 0xFFFFFF),
    )
    /** Which drawing kind the Drawing part shows. */
    var drawKind = ShapeKind.PEN
        private set

    private var loading = false

    val text = JTextArea(6, 20).apply {
        lineWrap = true; wrapStyleWord = true
        font = Font(Font.SANS_SERIF, Font.PLAIN, 14)
        isEnabled = false
    }
    private val textTitle = JLabel("Text box")
    private val fontBox = JComboBox(Fonts.names.toTypedArray()).apply { prototypeDisplayValue = "Liberation Sans Narrow" }
    private val size = JSpinner(SpinnerNumberModel(12.0, 3.0, 400.0, 0.5))
    private val bold = Ui.Toggle("B")
    private val italic = Ui.Toggle("I")
    private val underline = Ui.Toggle("U")
    private val colorSw = Ui.Swatch(0)
    private val colorBtn = Ui.Button("Colour")
    private val aLeft = Ui.Toggle("Left"); private val aCenter = Ui.Toggle("Centre"); private val aRight = Ui.Toggle("Right")
    private val vTop = Ui.Toggle("Top"); private val vMid = Ui.Toggle("Middle"); private val vBottom = Ui.Toggle("Bottom")
    private val fit = JComboBox(Fit.entries.map { it.label }.toTypedArray()).apply { prototypeDisplayValue = "Wrap lines" }
    private val bgSw = Ui.Swatch(null); private val bgBtn = Ui.Button("Background")
    private val borderSw = Ui.Swatch(null); private val borderBtn = Ui.Button("Border")
    private val fitNote = JLabel(" ")

    private val drawTitle = JLabel("Drawing: Pen")
    private val lineSw = Ui.Swatch(0xD32F2F); private val lineBtn = Ui.Button("Line colour")
    private val width = JSpinner(SpinnerNumberModel(2.0, 0.0, 60.0, 0.5))
    private val fillSw = Ui.Swatch(null); private val fillBtn = Ui.Button("Fill")
    private val opacity = JSlider(10, 100, 100)

    init {
        preferredSize = Dimension(390, 100)
        minimumSize = Dimension(300, 100)
        border = BorderFactory.createMatteBorder(0, 1, 0, 0, Color.GRAY)
        val p = WidthPanel()
        p.border = BorderFactory.createEmptyBorder(8, 8, 8, 8)
        val c = GridBagConstraints().apply { gridx = 0; fill = GridBagConstraints.HORIZONTAL; weightx = 1.0; insets = Insets(3, 0, 3, 0) }
        fun row(comp: java.awt.Component) { c.gridy++; p.add(comp, c) }
        fun flow(vararg comps: java.awt.Component) = JPanel(FlowLayout(FlowLayout.LEFT, 4, 0)).apply { comps.forEach { add(it) } }
        fun labelled(label: String, comp: java.awt.Component) = JPanel(BorderLayout(6, 0)).apply {
            add(JLabel(label).apply { preferredSize = Dimension(78, 24) }, BorderLayout.WEST); add(comp, BorderLayout.CENTER)
        }
        c.gridy = -1
        textTitle.font = textTitle.font.deriveFont(Font.BOLD, 15f)
        row(textTitle)
        row(JLabel("<html>Draw a box with <b>Text</b>, then type here. Enter starts a new line.</html>"))
        row(JScrollPane(text).apply { preferredSize = Dimension(200, 130) })
        row(labelled("Font", fontBox))
        row(labelled("Size (pt)", size))
        row(flow(bold, italic, underline, colorSw, colorBtn))
        ButtonGroup().apply { add(aLeft); add(aCenter); add(aRight) }
        ButtonGroup().apply { add(vTop); add(vMid); add(vBottom) }
        row(labelled("Across", flow(aLeft, aCenter, aRight)))
        row(labelled("Up / down", flow(vTop, vMid, vBottom)))
        row(labelled("Fit", fit))
        row(flow(bgSw, bgBtn, borderSw, borderBtn))
        fitNote.foreground = Color(0xD50000)
        row(fitNote)
        c.insets = Insets(14, 0, 3, 0)
        drawTitle.font = drawTitle.font.deriveFont(Font.BOLD, 15f)
        row(drawTitle)
        c.insets = Insets(3, 0, 3, 0)
        row(flow(lineSw, lineBtn, fillSw, fillBtn))
        row(labelled("Width (pt)", width))
        row(labelled("See-through", opacity))
        c.weighty = 1.0
        row(JPanel())
        add(JScrollPane(p).apply { border = null; verticalScrollBar.unitIncrement = 16 }, BorderLayout.CENTER)

        bold.toolTipText = "Bold"; italic.toolTipText = "Italic"; underline.toolTipText = "Underline"
        bold.font = bold.font.deriveFont(Font.BOLD)
        italic.font = italic.font.deriveFont(Font.BOLD or Font.ITALIC)

        text.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = changed()
            override fun removeUpdate(e: DocumentEvent) = changed()
            override fun changedUpdate(e: DocumentEvent) = changed()
            fun changed() { if (!loading) onText(text.text) }
        })
        fontBox.addActionListener { style { it.copy(font = fontBox.selectedItem as String) } }
        size.addChangeListener { style { it.copy(size = (size.value as Number).toFloat()) } }
        bold.addActionListener { style { it.copy(bold = bold.isSelected) } }
        italic.addActionListener { style { it.copy(italic = italic.isSelected) } }
        underline.addActionListener { style { it.copy(underline = underline.isSelected) } }
        colorBtn.addActionListener { Ui.pickColor(colorBtn, null, textStyle.color) { col -> style { it.copy(color = col ?: 0) } } }
        aLeft.addActionListener { style { it.copy(align = HAlign.LEFT) } }
        aCenter.addActionListener { style { it.copy(align = HAlign.CENTER) } }
        aRight.addActionListener { style { it.copy(align = HAlign.RIGHT) } }
        vTop.addActionListener { style { it.copy(valign = VAlign.TOP) } }
        vMid.addActionListener { style { it.copy(valign = VAlign.MIDDLE) } }
        vBottom.addActionListener { style { it.copy(valign = VAlign.BOTTOM) } }
        fit.addActionListener { style { it.copy(fit = Fit.entries[fit.selectedIndex]) } }
        bgBtn.addActionListener { Ui.pickColor(bgBtn, "No background", textStyle.background) { col -> style { it.copy(background = col) } } }
        borderBtn.addActionListener { Ui.pickColor(borderBtn, "No border", textStyle.border) { col -> style { it.copy(border = col) } } }

        lineBtn.addActionListener { Ui.pickColor(lineBtn, null, current().color) { col -> draw { it.copy(color = col ?: 0) } } }
        fillBtn.addActionListener { Ui.pickColor(fillBtn, "No fill", current().fill) { col -> draw { it.copy(fill = col) } } }
        width.addChangeListener { draw { it.copy(width = (width.value as Number).toFloat()) } }
        opacity.addChangeListener { if (!opacity.valueIsAdjusting) draw { it.copy(opacity = opacity.value / 100f) } }
        showTextStyle(textStyle)
        showDraw(drawKind)
    }

    private fun current() = drawStyles.getValue(drawKind)

    private fun style(change: (TextStyle) -> TextStyle) {
        if (loading) return
        textStyle = change(textStyle)
        Prefs.font = textStyle.font
        Prefs.fontSize = textStyle.size
        showTextStyle(textStyle)
        onStyle()
    }

    private fun draw(change: (DrawStyle) -> DrawStyle) {
        if (loading) return
        drawStyles[drawKind] = change(current())
        showDraw(drawKind)
        onDraw()
    }

    /** Shows [box] (or nothing) in the text part. */
    fun showText(box: TextBox?) {
        loading = true
        try {
            text.isEnabled = box != null
            textTitle.text = if (box != null) "Text box (page ${box.page + 1})" else "Text box"
            if (box != null) {
                if (text.text != box.text) text.text = box.text
                textStyle = box.style
            } else text.text = ""
            showTextStyle(textStyle)
            fitNote.text = if (box != null && TextLayout.layout(box).overflow)
                "<html>The text does not fit: make the box bigger, use a smaller size, or choose Shrink.</html>" else " "
        } finally { loading = false }
    }

    private fun showTextStyle(s: TextStyle) {
        val was = loading
        loading = true
        try {
            fontBox.selectedItem = s.font
            size.value = s.size.toDouble()
            bold.isSelected = s.bold; italic.isSelected = s.italic; underline.isSelected = s.underline
            colorSw.color = s.color; colorSw.repaint()
            when (s.align) { HAlign.LEFT -> aLeft; HAlign.CENTER -> aCenter; HAlign.RIGHT -> aRight }.isSelected = true
            when (s.valign) { VAlign.TOP -> vTop; VAlign.MIDDLE -> vMid; VAlign.BOTTOM -> vBottom }.isSelected = true
            fit.selectedIndex = s.fit.ordinal
            bgSw.color = s.background; bgSw.repaint()
            borderSw.color = s.border; borderSw.repaint()
        } finally { loading = was }
    }

    /** Shows the look of drawing kind [k] (the selected drawing's, when [shape] is given). */
    fun showDraw(k: ShapeKind, shape: Shape? = null) {
        drawKind = k
        if (shape != null) drawStyles[k] = DrawStyle(shape.color, shape.width, shape.fill, shape.opacity)
        val d = current()
        loading = true
        try {
            drawTitle.text = "Drawing: " + when (k) {
                ShapeKind.PEN -> "Pen"; ShapeKind.HIGHLIGHT -> "Highlight"; ShapeKind.LINE -> "Line"; ShapeKind.ARROW -> "Arrow"
                ShapeKind.RECT -> "Rectangle"; ShapeKind.ELLIPSE -> "Ellipse"; ShapeKind.WHITEOUT -> "White-out"
            } + if (shape != null) " (selected)" else ""
            lineSw.color = d.color; lineSw.repaint()
            fillSw.color = d.fill; fillSw.repaint()
            width.value = d.width.toDouble()
            opacity.value = (d.opacity * 100).toInt().coerceIn(10, 100)
            val fillable = k == ShapeKind.RECT || k == ShapeKind.ELLIPSE || k == ShapeKind.WHITEOUT
            fillBtn.isEnabled = fillable
            lineBtn.isEnabled = k != ShapeKind.WHITEOUT
        } finally { loading = false }
    }

    fun focusText() {
        if (!text.isEnabled) return
        text.requestFocusInWindow()
        text.caretPosition = text.document.length
    }

    /** Puts [s] at the cursor in the text box being edited. */
    fun insertText(s: String) {
        if (!text.isEnabled) return
        text.replaceSelection(s)
    }
}

/** A panel as wide as the scroll pane it is in (no sideways scrolling). */
private class WidthPanel : JPanel(GridBagLayout()), javax.swing.Scrollable {
    override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
    override fun getScrollableUnitIncrement(r: java.awt.Rectangle, o: Int, d: Int) = 16
    override fun getScrollableBlockIncrement(r: java.awt.Rectangle, o: Int, d: Int) = r.height - 16
    override fun getScrollableTracksViewportWidth() = true
    override fun getScrollableTracksViewportHeight() = false
}
