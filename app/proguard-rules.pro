# The text reader is called from native code.
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
# PDFBox finds its security handlers by name; the JPEG 2000 reader is an optional extra.
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
# The network runner is called from native code.
-keep class ai.onnxruntime.** { *; }
