# pdf_editor — plan (first version)

A Linux desktop app (Ubuntu 24.04, landscape screen) for opening PDFs, writing text on them,
drawing over them, and turning documents into PDFs and PDFs back into documents.
A fork of ods_editor: same Kotlin file code, same button colours and wording rules.

## Language and toolkit

- **Kotlin on the JVM**, built with Gradle (the same Gradle 8.9 and Kotlin 2.0.20 already
  cached on this PC for ods_editor). This lets the app use `ods-core` from ods_editor as it is,
  with its tests.
- **Swing** for the windows (comes with the JDK, nothing to install).
- **Apache PDFBox 2** for showing, changing, merging and printing PDFs: Ubuntu package
  `libpdfbox2-java` (3 MB, brings `libfontbox2-java` and `libcommons-logging-java`).
  Installed 2026-12-26 with the user's OK. The build reads the jars from
  `/usr/share/java`, so the other desktop needs the same package.

Already installed and used: LibreOffice 24.2 (`soffice`), poppler-utils (`pdftoppm`,
`pdftotext`, `pdftocairo`, `pdftohtml`), ImageMagick, Ghostscript, tesseract, CUPS (`lp`).
Nothing else needs installing.

## Conversions: which tool does what

| From → to | Tool |
|---|---|
| odt, ods, odp, doc, docx, xls, xlsx, ppt, pptx, rtf, csv, html, txt → PDF | LibreOffice headless (`soffice --convert-to pdf`) |
| md, rst, dbf, dat → PDF | ods-core turns them into odt / ods, then LibreOffice → PDF |
| png, jpg, tiff, bmp, gif → PDF | PDFBox (one picture per page, page sized to the picture or to Letter/A4) |
| PDF → odt, doc, docx, rtf **(keep layout)** | LibreOffice's PDF import (`writer_pdf_import`): looks like the PDF, text sits in boxes |
| PDF → odt, doc, docx, txt, md **(flowing text)** | `pdftotext`, then ods-core writes the document: plain paragraphs, easy to edit, layout lost |
| PDF → ods, xlsx, xls, csv | `pdftotext -layout` (or word positions from `pdftotext -bbox`) split into columns, then ods-core writes the spreadsheet. Works for tables made of text; scanned pages need OCR (later) |
| PDF → png, jpg, tiff | `pdftoppm` (one file per page, choose dpi) |
| PDF → svg, eps, ps | `pdftocairo` |
| PDF → html | `pdftohtml` |

## What comes from ods_editor

- The whole `ods-core` module (copied in, package names kept): odt / ods editing, the xlsx,
  xls, docx, doc, txt, md, rst, dbf, dat readers and writers, and their tests. So every format
  ods_editor opens can be turned into a PDF, and PDFs can be written out in each of them.
- House rules: yellow buttons with red border for file commands, navy with violet border and
  yellow text for editing commands; every command looks like a button; plain wording;
  commits and pushes only when asked.
- Not taken: the Android `app` module (Android only). The odt / ods editing screens are not
  rebuilt here; heavy editing is done by converting to odt / docx, editing in LibreOffice (or
  ods_editor), and exporting back to PDF.

## First version: what it does

1. **Open** a PDF: pages shown one under the other, zoom (buttons, Ctrl+wheel), page
   thumbnails on the left, Go to page. Recent files list.
2. **Text box**: press **Text**, drag a rectangle on the page (like rectangle select in QGIS
   or 3d_viewer), type in the box that appears. Font (the 14 PDF standard fonts plus the
   system's DejaVu / Liberation fonts for accents and other letters), size, bold, italic,
   underline, colour, alignment (left / centre / right), and how it fits: wrap inside the box,
   or shrink the size until it fits. The box can be moved, resized, edited or deleted until
   the file is saved; at Save it is written into the page.
3. **Draw** over the page: freehand pen, straight line, rectangle, highlighter (see-through
   colour), line width and colour.
4. **Insert image**: pick a picture file, drag a rectangle; it fits inside, keeping its shape.
5. **Paste Special**: paste from the clipboard as plain text (into a drawn box) or as a
   picture.
6. **Undo / Redo** for the above.
7. **Save** (writes the same file, keeping a `.bak` copy of the original the first time) and
   **Save As**.
8. **Pages**: merge several PDFs into one (pick files, change their order), add another PDF's
   pages, delete, rotate, move pages, extract pages to a new PDF.
9. **Print** through the normal Linux print dialog (CUPS).
10. **Convert**: **Export** menu (PDF → every format in the table above) and **Open / Import**
    of any document (turned into PDF first, then shown). A **Convert files** window converts
    a list of files in one go.
11. Asks before closing or opening another file when there are unsaved changes.

Later (not in the first version): filling existing PDF form fields, OCR of scanned pages
(tesseract is already installed), passwords, recovery copies like ods_editor, comments /
notes as PDF annotations, signing.

## Layout of the code

```
pdf_editor/
  ods-core/        copied from ods_editor (format code + tests)
  pdf-core/        PDF work without windows: open, overlays (text, drawing, picture),
                   flatten into pages, merge, page ops, conversions (calls soffice / poppler)
  app/             Swing windows
  docs/            user guide, this plan, notes
  AGENTS.md        notes for later sessions
```

Tests: JUnit 5 for `ods-core` (copied) and `pdf-core` (text fits its box, saved PDF has the
text where it was drawn — checked with `pdftotext -bbox`, merge page counts, each conversion
gives a file LibreOffice / poppler can read).

Run: `bash gradlew :app:run`, and a `pdf_editor` launcher script plus a `.desktop` file so it
shows up in the Ubuntu app menu and in "Open with".
