package com.polemarxos.scanleaf

import android.app.Application
import com.polemarxos.scanleaf.data.Prefs
import com.polemarxos.scanleaf.scan.Langs
import com.polemarxos.scanleaf.scan.Pdfs

class ScanLeafApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        com.polemarxos.scanleaf.core.PageNet.source = { assets.open("page.onnx").use { it.readBytes() } }
        // Named after the version: an update tries again.
        com.polemarxos.scanleaf.core.PageNet.guard = java.io.File(filesDir, "page-net-${BuildConfig.VERSION_CODE}")
        Langs.init(this)
        Pdfs.init(this)
    }
}
