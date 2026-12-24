package com.polemarxos.scanleaf

import android.app.Application
import com.polemarxos.scanleaf.data.Prefs
import com.polemarxos.scanleaf.scan.Langs
import com.polemarxos.scanleaf.scan.Pdfs

class ScanLeafApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Langs.init(this)
        Pdfs.init(this)
    }
}
