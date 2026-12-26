<p align="center"><img src="docs/icon.png" width="128" alt="ScanLeaf icon"></p>

# ScanLeaf

Document scanner for Android. Point the camera at a page and get a clean PDF. Everything happens on the phone: no account, no ads, no uploads.

<p align="center">
  <img src="store/screenshots/1.png" width="200" alt="The camera has found a page on a crumpled blanket">
  <img src="store/screenshots/2.png" width="200" alt="The finished page: flat, clean, signed">
  <img src="store/screenshots/3.png" width="200" alt="An open book in the camera">
  <img src="store/screenshots/4.png" width="200" alt="The book as two straight pages">
</p>
<p align="center">
  <img src="store/screenshots/5.png" width="200" alt="Documents in folders">
  <img src="store/screenshots/6.png" width="200" alt="Search in the text of the pages">
  <img src="store/screenshots/7.png" width="200" alt="PDF tools">
</p>

## Features
- **Finds the page live**, also on a crumpled blanket or a patterned tablecloth. You press the button; automatic photo can be switched on
- **Straightens it** to its real shape, also curved lines near the fold of a book; move the corners by hand with a magnifier when needed
- **Removes shadows and reflections** from a single photo; clean colour, grey, and black and white looks
- **Several pages in one photo**: put them on the table with a little space between, each becomes its own page
- **ID card**: both sides on one A4 page, in real size
- **Book**: one photo becomes two pages, divided at the fold however you hold the phone
- **Comics and magazines**: panels and black boxes are not mistaken for pages, colours are kept
- **Reads the text** on the phone, in 30 languages including Greek: search your documents, copy text, make searchable PDFs
- **Signatures**: draw once, put on any page
- **Folders**, search that ignores accents, drag to change the order of pages
- **PDF, pictures or text**, in three qualities, with an optional password (AES-256)
- **PDF tools**: merge, split, add or remove a password, open a PDF to edit its pages
- **App lock** with fingerprint or the phone's PIN
- **Backup** of everything in one zip file
- Greek and English, light and dark theme
- Updates itself from GitHub Releases

## Good to know
- Text languages are downloaded once (Greek + English: 5.5 MB). Handwriting is not read.
- White paper on a white table and sheets that lie on top of each other are the hardest to find: tap the page you want.
- Words that a strong reflection burnt completely white cannot come back from one photo.
- Editing a PDF turns its pages into pictures. Merge, split and password keep the original pages.
- Saved files go to `Download/ScanLeaf`.

## Download
Get `ScanLeaf.apk` from the [latest release](https://github.com/polemarxos/Android-ScanLeaf/releases/latest). Needs Android 10 or newer.

## Build
```
./gradlew testDebugUnitTest assembleRelease
./gradlew testDebugUnitTest -Pscreenshots --tests '*LayoutCheck*'       # every screen → app/build/layout
./gradlew testDebugUnitTest -Pscreenshots --tests '*StoreScreenshots'   # store/screenshots
bash tools/device_tests.sh                                             # on a connected device or emulator
python3 tools/samples.py prepare <photos> <work>                       # page finding on real photos
python3 tools/make_comics.py <work> <comics>                           # made-up comics and books with known corners, then tools/score_comics.py
```
Kotlin + Jetpack Compose. The scanning engine (`core/`: page finding, straightening, shadow removal, PDF writing) is plain Kotlin and runs in ordinary tests. Camera by CameraX, page finding by a small [U²-Net](https://github.com/xuebinqin/U-2-Net) (Apache 2.0) on [ONNX Runtime](https://onnxruntime.ai), text reading by [Tesseract](https://github.com/tesseract-ocr/tesseract) through [Tesseract4Android](https://github.com/adaptech-cz/Tesseract4Android), PDF tools by [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android).
