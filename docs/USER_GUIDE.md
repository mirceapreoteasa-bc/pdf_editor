# pdf_editor user guide

How to use pdf_editor on Ubuntu: opening files, writing text on a PDF, drawing, pages,
saving, exporting to other formats, and what to do when something goes wrong.

**Contents:**
[Start it](#start-it) ·
[The window](#the-window) ·
[Opening files](#opening-files) ·
[Writing text on a PDF](#writing-text-on-a-pdf) ·
[Drawing and pictures](#drawing-and-pictures) ·
[Paste and Paste Special](#paste-and-paste-special) ·
[Pages](#pages) ·
[Saving](#saving) ·
[Export to other formats](#export-to-other-formats) ·
[Join PDFs, convert many files, print](#join-pdfs-convert-many-files-print) ·
[Big changes: edit in LibreOffice](#big-changes-edit-in-libreoffice) ·
[Keys](#keys) ·
[When something goes wrong](#when-something-goes-wrong)

## Start it

Installed from the `.deb` (from the GitHub releases page:
`sudo apt install ./pdf-editor_0.1.1_all.deb`): start **pdf_editor** from the app menu, or
right-click a PDF → **Open with** → pdf_editor. In a terminal: `pdf_editor some.pdf`.
To make it open PDFs by double-click: right-click a PDF → Properties → Open With → pdf_editor →
Set as default.

From the project folder (without installing):

```bash
bash gradlew :app:run
```

or build it once and start the program directly (a file name opens that file):

```bash
bash gradlew :app:installDist
app/build/install/pdf_editor/bin/pdf_editor some.pdf
```

`./install-desktop.sh` builds it and adds **pdf_editor** to the Ubuntu app menu and to
**Open with** in the file manager. To take it out again, delete
`~/.local/share/applications/pdf_editor.desktop`. That entry wins over the one the `.deb`
installs: delete it to use the installed program instead of the project's build.

Needs: Java 17 or newer, `libpdfbox2-java`, LibreOffice and `poppler-utils` (all Ubuntu
packages).

## The window

- **First row** (yellow, red border): file commands. Open, Save, Save As, Export, Print, Join
  PDFs, Convert files, Pages, zoom, Go to page, Help, Exit.
- **Second row** (navy, yellow letters): tools. Select, Text, Pen, Highlight, Line, Arrow,
  Rectangle, Ellipse, White-out, Picture; then Insert picture, Paste Special, Delete, Undo, Redo.
  The tool that is on is yellow with a navy border.
- **Left**: small pictures of the pages. Click one to go there; right-click it for the page
  commands.
- **Middle**: the pages, one under the other. Ctrl + mouse wheel zooms.
- **Right**: the **Text box** panel (the text of the selected box and how it looks) and the
  **Drawing** panel (colour, width, fill, see-through).
- **Bottom line**: what to do next, then the page, the zoom and the file name. A `*` means
  there are changes that are not saved yet.

## Opening files

Press **Open** → **Open a file…**, or pick one of the last 15 files under it. You can also
drop a file on the window.

Besides PDFs, it opens documents and turns them into a PDF first:

| Kind | Files |
|---|---|
| Text documents | `.odt`, `.docx`, `.doc`, `.rtf`, `.txt`, `.md` (Markdown), `.rst` (reStructuredText), `.html` |
| Spreadsheets | `.ods`, `.xlsx`, `.xls`, `.csv`, `.dbf` (dBase, also the table of a Shapefile) |
| Slides and drawings | `.odp`, `.pptx`, `.ppt`, `.odg` |
| Pictures | `.png`, `.jpg`, `.gif`, `.bmp`, `.tif`, `.webp` (one page each, on Letter paper) |
| Other | `.dat` (BAF_cap data files) |

LibreOffice does the turning (it runs hidden, with its own settings, so it works while
LibreOffice is open). Markdown, reStructuredText, dBase and `.dat` files go through the same
reader as ods_editor first. The original file is never changed: **Save** asks for the name of
the new PDF.

## Writing text on a PDF

For PDFs without fillable fields (most scanned or printed forms):

1. Press **Text**.
2. Drag a rectangle on the page where the text goes, like rectangle select in QGIS. A click
   without dragging makes a box 220 × 40 points.
3. Type in the **Text box** panel on the right. The page shows the text as it will be saved.
   Enter starts a new line.

How it looks (for the selected box, and for the next boxes):

- **Font**: every TrueType font on the computer. Liberation Sans / Serif / Mono look and
  measure like Arial, Times New Roman and Courier New. DejaVu has the most letters.
  Letters the font has no picture for are saved as `?`.
- **Size**, **B** (bold), **I** (italic), **U** (underline), **Colour**.
- **Across**: left, centre, right. **Up / down**: top, middle, bottom of the box.
- **Fit**: **Wrap lines** keeps the size and breaks lines at the box's width. **Shrink to fit
  the box** also makes the letters smaller until all the text fits (down to 3 pt).
- **Background**: fills the box (white hides what is printed under it). **Border**: a line
  around the box.

When the text does not fit, the box gets a red dashed frame and the panel says so: make the
box bigger, the size smaller, or choose Shrink.

To change a box later: press **Select**, click it (drag it to move, drag a corner or side
handle to resize, arrow keys move it 1 point, Shift + arrow 10 points). Double-click it, or
press Enter, to type in it. **Delete** (or the Delete key) removes it.

Text boxes stay editable until the file is saved. Saving writes them into the page for good.

## Drawing and pictures

- **Pen**: draw freehand. **Highlight**: a wide see-through yellow marker.
- **Line**, **Arrow**: drag from one end to the other.
- **Rectangle**, **Ellipse**: drag the box. **Fill** colours the inside.
- **White-out**: drag over what should disappear; it is covered with white. Then write on it
  with **Text**. It only covers: the words underneath are still in the file, and searching
  or copying text from the PDF still finds them. Do not use it to hide private information.
- **Picture** / **Insert picture…**: pick a picture file, then drag the rectangle it goes in
  (it keeps its shape), or click to put it at its own size. Shift while resizing a picture
  lets it change shape.

The **Drawing** panel sets the line colour, width, fill and how see-through it is, for the
selected drawing and the next ones of that kind.

## Paste and Paste Special

- **Ctrl+V** (with the page, not a text field, in use): a picture on the clipboard is placed
  with the Picture tool; text goes into the next text box you draw; a copied PDF file adds
  its pages after the current page.
- **Paste Special** (Ctrl+Shift+V) asks how:
  - **Unformatted text**: as it was copied.
  - **Text without line breaks**: joins the lines (handy for text copied out of a PDF, which
    comes with a break at the end of every line).
  - **Picture**: the clipboard picture.
  - **Pages of a PDF / document file**: copied files from the file manager; documents are
    turned into PDF first.

While typing in a text box, Paste Special puts the text at the cursor.

## Pages

**Pages ▾** (or right-click a page on the left):

- Turn a page right or left, or all pages right.
- Move a page up, down, or to a given place.
- Insert a PDF, or any document (turned into PDF), after a page.
- Save some pages as a new PDF (for example `1-3, 8`; the order you type is the order saved).
- Delete a page, or a list of pages.

Undo brings back deleted, moved or turned pages. Turning a page writes the text boxes on it
into the page first (they can no longer be moved after that).

## Saving

- **Save** writes the file it came from. The first time a file is overwritten, the file as
  it was is kept next to it as `name.pdf.bak`. Later saves keep that first backup.
- **Save As** writes a new file and goes on with that one.
- Text boxes, drawings and pictures are written into the pages when saving.
- Opening another file or closing the window asks first when there are unsaved changes.

## Export to other formats

**Export** (Ctrl+E) asks what to make, then where:

| Choice | What you get |
|---|---|
| Text, looks like the PDF (`.odt`, `.docx`, `.doc`, `.rtf`) | LibreOffice's PDF import: each line of text in its own box, placed like in the PDF. Good to look at and to fix small things. |
| LibreOffice Draw (`.odg`) | The closest copy of the PDF, editable in LibreOffice Draw. |
| Slides (`.odp`, `.pptx`) | One slide per page. |
| Text only (`.odt`, `.docx`, `.doc`, `.md`) | Plain paragraphs, easy to edit; the layout is lost. |
| Plain text (`.txt`) | Keeps the columns lined up with spaces. |
| Tables (`.ods`, `.xlsx`, `.xls`) | One sheet per page. Text in columns is split into cells; numbers (also `1,234.50`, `(12)`, `45%`) become numbers. |
| CSV | All pages in one table. |
| Pictures (`.png`, `.jpg`, `.tif`) | One file per page: `name-1.png`, `name-2.png`, … Choose the dots per inch (150 is fine for screens, 300 for printing). |
| Drawings (`.svg`, `.eps`, `.ps`) | Vector copies, one file per page for SVG and EPS. |
| Web page (`.html`) | One page, with its pictures next to it. |

Unsaved text boxes and drawings are part of what is exported.

Big PDFs: the "looks like the PDF", slides and web page exports take about a minute or more for
every 100 pages (the app asks first above 60 pages). To go faster, save only the pages you need
as a new PDF (Pages ▾) and export that.

Scanned PDFs are pictures of pages: they have no text to export (reading the text out of the
pictures is planned for later).

## Join PDFs, convert many files, print

- **Join PDFs**: add PDFs (or drop them on the list), put them in order, tick **Start with the
  open PDF** to include the one on screen with its unsaved changes, press **Join**, then name
  the new file. It can open the result.
- **Convert files**: a list of files all turned into PDF, or PDFs all turned into one of the
  export formats. Each new file goes next to its original; existing files are never
  overwritten (a number is added to the name).
- **Print** (Ctrl+P): the usual printer dialog. Unsaved text and drawings are printed too.

## Big changes: edit in LibreOffice

pdf_editor writes on top of a PDF; it does not change the words already in it. To change a
lot of the existing text:

1. **Export** as `.odt` or `.docx` (looks like the PDF) or `.odg` (LibreOffice Draw).
2. Edit it in LibreOffice (or ods_editor on the phone).
3. **Open** the edited file in pdf_editor: it becomes a PDF again. Or use LibreOffice's own
   File → Export as PDF.

## Keys

| Key | Does |
|---|---|
| Ctrl+O / Ctrl+S / Ctrl+Shift+S | Open / Save / Save As |
| Ctrl+E / Ctrl+P | Export / Print |
| Ctrl+Z / Ctrl+Y (or Ctrl+Shift+Z) | Undo / Redo |
| Ctrl+V / Ctrl+Shift+V | Paste / Paste Special |
| Ctrl + wheel, Ctrl+plus, Ctrl+minus, Ctrl+0 | Zoom, Fit width |
| Page Up / Page Down, Ctrl+G | Previous / next page, Go to page |
| Delete, arrows, Enter | Delete, move, type in the selected box |
| Esc | Back to Select |
| F1 | Help |

## When something goes wrong

- **"soffice is not installed"**: `sudo apt install libreoffice`.
- **"pdftotext / pdftoppm is not installed"**: `sudo apt install poppler-utils`.
- **The program does not start, missing PDFBox**: `sudo apt install libpdfbox2-java`.
- **A conversion takes very long**: it is stopped after 5 minutes, or 3 seconds a page for big
  PDFs.
- **"This PDF is locked with a password"**: locked PDFs are not supported yet. PDFs that only
  forbid changes (no password needed to open) open fine and are saved without the lock.
- **The saved file looks wrong**: the original is in `name.pdf.bak` next to it.
