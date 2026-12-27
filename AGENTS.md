# pdf_editor — agent notes

Linux desktop PDF editor (Ubuntu 24.04, landscape screens), Kotlin/JVM + Swing. A fork of
ods_editor (`~/projects/ODS_WRITTER_ANDR`, GitHub `mirceapreoteasa-bc/ods_editor`): its
`ods-core` module is copied in. The plan the user approved (2026-12-26) is `docs/PLAN.md`.
Scope set by the user: in-PDF editing is adding text (in a rectangle they drag), drawings and
pictures; heavy editing goes through Export → LibreOffice → back to PDF.

## Modules

- `ods-core` — copied from ods_editor 2026-12-26 (commit 5c9b8ec there), package `org.odseditor.core`.
  Changes: `MoreFormatsTest.realMarkdownFilesRoundTrip` also reads `docs/PLAN.md` and
  `docs/USER_GUIDE.md` here (so those Markdown files must round-trip byte for byte), and
  `docs/test-files/` was copied. Fixes to the format code should go to both projects.
- `pdf-core` — package `org.pdfeditor.core`, no windows. PDFBox 2.0.29 from the Ubuntu package
  `libpdfbox2-java` (`files("/usr/share/java/pdfbox2.jar", fontbox2, commons-logging)` in
  `pdf-core/build.gradle.kts`): nothing PDF-related comes from Maven.
  - `Overlay.kt`: `TextBox` / `Shape` / `Picture`, coordinates in points on the page **as shown**
    (crop box, after /Rotate), origin top-left, y down. `Box`, `TextStyle`, `Fit` (WRAP, SHRINK).
  - `Fonts.kt`: TrueType families from `fc-list` (only `.ttf`: PDFBox 2 cannot embed CFF `.otf`).
    `FontFace` measures with fontbox; characters the font lacks become `?` (`clean`).
  - `TextLayout.kt`: line breaking / shrinking / alignment. Used by both the screen
    (`OverlayPainter`, AWT font from the same file) and the PDF (`Flatten`), so they agree.
  - `Flatten.kt`: writes overlays into pages (append content stream, `PageSpace.matrix` maps
    shown coordinates to PDF space for rotation 0/90/180/270 and crop-box offsets). Fonts are
    embedded as subset `PDType0Font`.
  - `PdfSession.kt`: document read from bytes (never kept open on the file, so Save can
    overwrite it); overlays separate until `save()`, which writes `flattened()` bytes (first
    overwrite keeps `name.pdf.bak`) and reloads. Undo steps keep the overlay list, plus the
    whole document's bytes for page changes. Page changes remap overlay page numbers;
    rotating flattens that page's overlays first. Callers on the screen thread wrap doc
    changes in `synchronized(session)`: the render threads lock the same object.
  - `Convert.kt`: to PDF (LibreOffice headless with its own profile
    `~/.cache/pdf_editor/lo-profile`, so it works while LibreOffice is open; md/rst/dbf/dat via
    ods-core first; pictures via PDFBox). From PDF (`ExportFormat`): LibreOffice
    `writer_pdf_import` / `draw_pdf_import` / `impress_pdf_import`, `pdftotext` (flowing text via
    `flowingText`, tables via `Tables.split` on `-layout` output), `pdftoppm`, `pdftocairo`,
    `pdftohtml`. Calls are serialized (`synchronized`) and time out after 300 s.
  - `PageRanges.kt`: "1-3, 5" → 0-based pages.
- `app` — package `org.pdfeditor.app`, Swing, Metal look with ods_editor's button colours.
  - `MainWindow`: toolbar (row 1 file commands yellow/red; row 2 tools navy/violet), thumbnails,
    `PageView`, `StylePanel` on the right, status bar. Background work goes through `busy()`
    (SwingWorker, glass pane blocks clicks). File dialogs are `java.awt.FileDialog` (GTK).
  - `PageView`: pages stacked, rendered by PDFBox on one daemon thread at zoom × screen scale;
    tools as inner `Drag` classes (BoxDrag, StrokeDrag, MoveDrag, ResizeDrag). Typing and drags
    use `session.replace(..., merge = true)` after one `beginChange()` so one drag/typing run
    is one Undo step. An empty text box is removed when deselected.
  - No menu bar on purpose (house rule: every command looks like a button); pop-up lists are
    panels of `Ui.Button`s.

## Build & test

```
bash gradlew --offline test                       # all modules
bash gradlew --offline :pdf-core:test             # PDF + conversion tests (need LibreOffice, poppler)
PDFEDITOR_SHOTS=/tmp/shots bash gradlew :app:test # window test; keeps pictures of the window
bash gradlew :app:run --args="/path/file.pdf"
bash gradlew :app:installDist                     # app/build/install/pdf_editor/bin/pdf_editor
```

Real PDFs (never changed; copies go to REAL_OUT, only those with problems are kept):
`REAL_PDFS=list.txt REAL_OUT=dir [REAL_EXPORT=n] bash gradlew --offline :pdf-core:test --tests '*RealPdfsTest*'`
writes `report.tsv`. White-out does not remove the words under it, so `pdftotext` can mix them
with ours on the same line: the test looks only for its marker word.

`WindowTest` drives the real window with made-up mouse events (does not move the real mouse);
it needs `DISPLAY` and is skipped without it. Pictures of the window can be made without a
screen grab by painting `rootPane` into a `BufferedImage` (see `WindowTest.shot`).

Checking saved PDFs: `pdftotext -bbox out.pdf -` gives word boxes in shown-page points
(`PdfCoreTest.words`).

## House rules (from ods_editor / BAF_cap)

- Buttons: yellow with red border (file commands), navy with violet border and yellow text
  (editing). Open light blue, Save lime, Exit light red, Undo pink. Tool on = yellow with navy
  border. Dialog answers: Cancel / Discard / Delete red (`Ui.Kind.STOP`), OK / Save lime
  (`Ui.Kind.GO`).
- Every command looks like a button, also in pop-ups and dialogs.
- Plain wording in the UI and the docs. Ask before installing anything; prefer Ubuntu packages.
- Commit and push only when asked. GitHub: `mirceapreoteasa-bc/pdf_editor` (public).
- Local facts that must stay out of the public repo go in `AGENTS.local.md` (not in git).

## State (2026-12-26, first version)

- Done: open PDF / any document (converted), text boxes in a dragged rectangle (fonts, size,
  B/I/U, colour, alignment, wrap / shrink, background, border), pen, highlight, line, arrow,
  rectangle, ellipse, white-out, pictures, paste / Paste Special, undo / redo, save (+ .bak),
  Save As, pages (turn, move, delete, insert, extract), join PDFs, print, export to every
  `ExportFormat`, Convert files (batch), recent files, drag-and-drop.
- Tests: ods-core 102 (7 skipped without sample env vars), pdf-core 17, app 1 (window test).
- Tried by hand: the window opens a Markdown file as PDF and shows it; the window test's
  pictures look right. Not yet tried by the user: printing to a real printer, Paste from other
  apps, Join with real files, large scanned PDFs (speed / memory: documents are held in memory,
  `-Xmx2g`).
- Later (from the plan): filling existing form fields, OCR (tesseract is installed), opening
  password-locked PDFs, recovery copies, PDF annotations (comments), signatures, thumbnails
  showing unsaved overlays.

## Tried on real PDFs (2026-12-26, after v0.1.0)

400 PDFs from this PC's technical folders (forest knowledge, VRI, Sunshine Coast, BCIT, Toyota
manuals; 52 locked with an owner password, 66 with form fields, 22 scanned, 14 with turned
pages, up to 401 MB / 1 475 pages): every one opens, takes text and white-out on its first and last
page, saves and reads back with the same pages. Fixed on the way (in v0.1.1):
- Out of memory on the 401 MB textbook: `PdfSession` read whole files into memory (twice). Now
  `loadFile` (PDFBox mixed memory, scratch in the session's `workDir`), Undo copies of page
  changes are files (at most 3 GB together), Save streams to `.name.part`. The textbook opens in
  the window in under 10 s, ~1 GB.
- The window froze on it: the thumbnail list measured all 1 475 cells (each waiting for the
  render lock). Now one fixed cell height, page shapes read once; very tall pages drawn narrower.
- Big exports: LibreOffice's PDF import takes ~1 min per 100 pages, `pdftohtml` longer; the 300 s
  limit stopped them. Now the limit is 3 s a page (at least 300 s), and Export warns above 60 pages.
  Not yet tried again on the 746-page file.
- A web page saved as `.pdf` now gets a plain message instead of PDFBox's.

## Releases

- `v0.1.0` (2026-12-26, commit 1020b39): GitHub release with `pdf_editor-0.1.0.zip` (6.8 MB, from
  `bash gradlew :app:distZip` → `app/build/distributions/`; PDFBox jars included, needs Java 17+,
  LibreOffice, poppler-utils). Version is set in `app/build.gradle.kts` (`version = "0.1.0"`).
  Zip only, no installer.
- `v0.1.1` (2026-12-26): the real-PDF fixes (big files, thumbnails, export limits) and the first
  `.deb`: `bash packaging/build-deb.sh` → `release/pdf-editor_<version>_all.deb` (package name
  `pdf-editor`: Debian names allow no `_`). Architecture all, uses the system Java (the user chose
  this over a bundled runtime) and Ubuntu's PDFBox: only our jars + Kotlin go in
  `/usr/share/pdf_editor/lib`; `/usr/bin/pdf_editor` sets the class path (`PDF_EDITOR_HOME`
  overrides the folder, for trying an unpacked package). Depends: default-jre, libpdfbox2-java,
  libreoffice-writer/calc/impress/draw, poppler-utils, fontconfig, fonts-liberation(2).
  Release files: the .deb and `pdf_editor-<version>.zip` (`:app:distZip`). `release/` is not in git.
  Checked: contents, desktop-file-validate, the unpacked program opens a PDF.
- This PC (Ryzen 9): the 0.1.1 .deb is installed with apt (2026-12-26); the `install-desktop.sh` entry in
  `~/.local/share/applications` was removed so the installed one is used. pdf_editor is the default
  app for PDFs (`~/.config/mimeapps.list`; before it was Evince). To try code changes in the menu,
  either rebuild and reinstall the .deb or run `install-desktop.sh` again (its entry wins over the .deb's).
  The Ryzen 7 does not have it yet.
