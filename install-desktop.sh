#!/bin/bash
# Builds pdf_editor and adds it to the Ubuntu app menu (and to "Open with" for PDFs and documents).
# Only touches ~/.local/share/applications/pdf_editor.desktop. Remove that file to take it out again.
set -e
cd "$(dirname "$0")"
bash gradlew --offline :app:installDist -q
BIN="$PWD/app/build/install/pdf_editor/bin/pdf_editor"
mkdir -p ~/.local/share/applications
cat > ~/.local/share/applications/pdf_editor.desktop <<DESK
[Desktop Entry]
Type=Application
Name=pdf_editor
Comment=Write text and draw on PDFs, join PDFs, convert documents to and from PDF
Exec="$BIN" %f
Icon=application-pdf
Terminal=false
Categories=Office;Viewer;
StartupWMClass=org-pdfeditor-app-MainKt
MimeType=application/pdf;application/vnd.oasis.opendocument.text;application/vnd.oasis.opendocument.spreadsheet;application/vnd.openxmlformats-officedocument.wordprocessingml.document;application/msword;application/vnd.openxmlformats-officedocument.spreadsheetml.sheet;application/vnd.ms-excel;text/markdown;
DESK
update-desktop-database ~/.local/share/applications 2>/dev/null || true
echo "Added: ~/.local/share/applications/pdf_editor.desktop (runs $BIN)"
