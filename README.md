<p align="center"><img src="docs/icon.png" width="128" alt="ScanLeaf icon"></p>

# ScanLeaf

Document scanner for Android. Point the camera at a page and get a clean PDF. Everything happens on the phone: no account, no ads, no uploads.

<p align="center">
  <img src="store/screenshots/1.png" width="200">
  <img src="store/screenshots/2.png" width="200">
  <img src="store/screenshots/3.png" width="200">
  <img src="store/screenshots/4.png" width="200">
</p>

## Features
- **Finds the page live** and takes the photo by itself when it is steady
- **Straightens it** to its real shape; move the corners by hand with a magnifier when needed
- **Removes shadows**; clean colour, grey, and black and white looks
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
- Book pages are split and straightened, but the curve near the fold is not flattened.
- Editing a PDF turns its pages into pictures. Merge, split and password keep the original pages.
- Saved files go to `Download/ScanLeaf`.

## Download
Get `ScanLeaf.apk` from [Releases](https://github.com/polemarxos/Android-ScanLeaf/releases). Needs Android 10 or newer.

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
