# pdf_editor

A desktop app for Ubuntu for working with PDFs: write text on them in a box you draw, draw
over them, add pictures, join PDFs, change pages, print, and turn documents into PDFs and
PDFs back into documents, spreadsheets and pictures.

It is a fork of [ods_editor](https://github.com/mirceapreoteasa-bc/ods_editor) (the Android
editor for `.ods` / `.odt`): the same file code (`ods-core`), the same button colours and
wording. Heavy editing is done by exporting the PDF to `.odt` / `.docx`, editing it in
LibreOffice, and opening it here again; in the PDF itself pdf_editor adds text, drawings and
pictures.

**How to use it:** see the [user guide](docs/USER_GUIDE.md).

## What it does

- **Text on PDFs without form fields**: drag a rectangle on the page, type. Any TrueType font
  on the computer, size, bold, italic, underline, colour, left / centre / right, top / middle /
  bottom, wrap lines or shrink the text to fit the box, background (white hides what is
  under it) and border. Boxes can be moved, resized and changed until saved.
- **Drawing**: pen, highlighter, line, arrow, rectangle, ellipse, white-out; colour, width,
  fill, see-through.
- **Pictures**: insert a picture file or paste one, fitted into a rectangle you drag.
- **Paste Special**: unformatted text, text without line breaks, picture, pages of a copied file.
- **Pages**: turn, move, delete, insert another PDF or document, save some pages as a new PDF.
- **Join PDFs**, **Print**, **Undo / Redo**, **Save** (keeps the original as `.bak` the first
  time) and **Save As**.
- **Open almost anything as a PDF**: odt, ods, odp, odg, doc, docx, rtf, xls, xlsx, ppt, pptx,
  csv, txt, html, md, rst, dbf, dat, png, jpg, gif, bmp, tif, webp.
- **Export a PDF** to odt / docx / doc / rtf (keeping the layout or as flowing text), odg,
  odp, pptx, md, txt, ods / xlsx / xls / csv (tables split into cells, one sheet per page),
  png / jpg / tif (one per page), svg, eps, ps, html.
- **Convert files**: many files at once, to PDF or from PDF.

## Install (Ubuntu 24.04)

Download `pdf-editor_<version>_all.deb` from the
[latest release](https://github.com/mirceapreoteasa-bc/pdf_editor/releases/latest), then:

```bash
sudo apt install ./pdf-editor_0.1.1_all.deb
```

apt also installs what it needs (Java, PDFBox, LibreOffice, poppler-utils) when missing.
It appears in the app menu as **pdf_editor**. Remove it with `sudo apt remove pdf-editor`.

## Build and run

Ubuntu 24.04 packages:

```bash
sudo apt install openjdk-21-jdk libpdfbox2-java libreoffice poppler-utils
```

```bash
bash gradlew :app:run                 # start it
bash gradlew test                     # all tests (ods-core, pdf-core, app)
./install-desktop.sh                  # put this build in the app menu and in "Open with"
bash packaging/build-deb.sh           # release/pdf-editor_<version>_all.deb
```

The window test (`app` module) needs a screen; it is skipped without one.

## How it is built

- **`ods-core`**: copied from ods_editor, unchanged apart from test paths: reading and writing
  `.ods`, `.odt`, `.xlsx`, `.xls`, `.docx`, `.doc`, `.txt`, `.md`, `.rst`, `.dbf`, `.dat`.
- **`pdf-core`**: the PDF work without windows. `PdfSession` (open document, overlays, undo,
  pages, save), `TextLayout` (where each line of a text box goes), `Flatten` (writes overlays
  into the pages with PDFBox), `Convert` (LibreOffice, poppler-utils, ods-core), `Fonts`.
- **`app`**: the Swing window.
- Apache PDFBox 2 comes from the Ubuntu package (`/usr/share/java/pdfbox2.jar`), not from the
  internet.

## License

MIT, as ods_editor. See [LICENSE](LICENSE).
