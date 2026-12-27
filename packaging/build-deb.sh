#!/bin/bash
# Builds release/pdf-editor_<version>_all.deb (Ubuntu 24.04).
# Uses the system's Java and PDFBox (Ubuntu packages); only pdf_editor's own jars and Kotlin are inside.
# Install it with: sudo apt install ./release/pdf-editor_<version>_all.deb
set -e
cd "$(dirname "$0")/.."
VERSION=$(sed -n 's/^version = "\(.*\)"/\1/p' app/build.gradle.kts)
[ -n "$VERSION" ] || { echo "No version in app/build.gradle.kts"; exit 1; }
bash gradlew --offline -q :app:installDist

OUT=release
ROOT=$(mktemp -d)
trap 'rm -rf "$ROOT"' EXIT
LIB="$ROOT/usr/share/pdf_editor/lib"
mkdir -p "$LIB" "$ROOT/usr/bin" "$ROOT/usr/share/applications" "$ROOT/usr/share/doc/pdf-editor" "$ROOT/DEBIAN"

# own jars only: PDFBox, FontBox and commons-logging come from Ubuntu's libpdfbox2-java
for j in app/build/install/pdf_editor/lib/*.jar; do
    case "$(basename "$j")" in pdfbox2.jar|fontbox2.jar|commons-logging.jar) ;; *) cp "$j" "$LIB/" ;; esac
done

cat > "$ROOT/usr/bin/pdf_editor" <<'EOF'
#!/bin/sh
# pdf_editor: write text and draw on PDFs, join PDFs, convert documents to and from PDF
HOME_DIR="${PDF_EDITOR_HOME:-/usr/share/pdf_editor}"
CP="$HOME_DIR/lib/*:/usr/share/java/pdfbox2.jar:/usr/share/java/fontbox2.jar:/usr/share/java/commons-logging.jar"
exec java -Xmx2g -Dawt.useSystemAAFontSettings=on -Dsun.java2d.uiScale.enabled=true -cp "$CP" org.pdfeditor.app.MainKt "$@"
EOF
chmod 755 "$ROOT/usr/bin/pdf_editor"

# icon: navy square, white page, red PDF, yellow box (as the window icon)
for s in 64 256; do
    d="$ROOT/usr/share/icons/hicolor/${s}x${s}/apps"; mkdir -p "$d"
    k=$(echo "$s / 64" | bc -l)
    convert -size ${s}x${s} xc:none \
        -fill '#1A237E' -draw "roundrectangle 0,0 $((s-1)),$((s-1)) $((s*7/32)),$((s*7/32))" \
        -fill white -draw "rectangle $((s*14/64)),$((s*8/64)) $((s*50/64)),$((s*56/64))" \
        -fill '#D32F2F' -font DejaVu-Sans-Bold -pointsize $(printf %.0f $(echo "14*$k" | bc -l)) -annotate +$((s*17/64))+$((s*30/64)) 'PDF' \
        -fill none -stroke '#FFEB3B' -strokewidth $(printf %.0f $(echo "3*$k" | bc -l)) -draw "rectangle $((s*18/64)),$((s*36/64)) $((s*46/64)),$((s*50/64))" \
        "$d/pdf_editor.png"
done

cat > "$ROOT/usr/share/applications/pdf_editor.desktop" <<'EOF'
[Desktop Entry]
Type=Application
Name=pdf_editor
Comment=Write text and draw on PDFs, join PDFs, convert documents to and from PDF
Exec=pdf_editor %f
Icon=pdf_editor
Terminal=false
Categories=Office;Viewer;
StartupWMClass=org-pdfeditor-app-MainKt
MimeType=application/pdf;application/vnd.oasis.opendocument.text;application/vnd.oasis.opendocument.spreadsheet;application/vnd.openxmlformats-officedocument.wordprocessingml.document;application/msword;application/vnd.openxmlformats-officedocument.spreadsheetml.sheet;application/vnd.ms-excel;text/markdown;
EOF

cp README.md docs/USER_GUIDE.md "$ROOT/usr/share/doc/pdf-editor/"
{ echo "pdf_editor — https://github.com/mirceapreoteasa-bc/pdf_editor"; echo "License: MIT"; echo; cat LICENSE; } > "$ROOT/usr/share/doc/pdf-editor/copyright"

SIZE=$(du -sk "$ROOT/usr" | cut -f1)
cat > "$ROOT/DEBIAN/control" <<EOF
Package: pdf-editor
Version: $VERSION
Section: office
Priority: optional
Architecture: all
Installed-Size: $SIZE
Depends: default-jre (>= 2:1.17) | java17-runtime, libpdfbox2-java, libreoffice-writer, libreoffice-calc, libreoffice-impress, libreoffice-draw, poppler-utils, fontconfig, fonts-liberation2 | fonts-liberation
Recommends: imagemagick
Maintainer: mirceapreoteasa-bc <mirceapreoteasa-bc@users.noreply.github.com>
Homepage: https://github.com/mirceapreoteasa-bc/pdf_editor
Description: Write text and draw on PDFs, convert documents to and from PDF
 Desktop PDF editor: text in a rectangle you drag (fonts, size, styles,
 wrap or shrink to fit), drawing, pictures, Paste Special, page changes,
 joining PDFs and printing. Opens documents, spreadsheets, Markdown, dBase
 and pictures as PDF (through LibreOffice) and exports PDFs to Word,
 LibreOffice, Excel, pictures and more. A fork of ods_editor.
EOF

cat > "$ROOT/DEBIAN/postinst" <<'EOF'
#!/bin/sh
set -e
command -v update-desktop-database >/dev/null && update-desktop-database -q /usr/share/applications || true
command -v gtk-update-icon-cache >/dev/null && gtk-update-icon-cache -q /usr/share/icons/hicolor || true
EOF
cp "$ROOT/DEBIAN/postinst" "$ROOT/DEBIAN/postrm"
chmod 755 "$ROOT/DEBIAN/postinst" "$ROOT/DEBIAN/postrm"

chmod -R u+rwX,go+rX,go-w "$ROOT"
mkdir -p "$OUT"
DEB="$OUT/pdf-editor_${VERSION}_all.deb"
fakeroot dpkg-deb --build -Zxz "$ROOT" "$DEB" >/dev/null
echo "$DEB"
