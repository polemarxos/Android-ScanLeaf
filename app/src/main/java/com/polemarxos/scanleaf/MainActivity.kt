package com.polemarxos.scanleaf

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import com.polemarxos.scanleaf.data.Prefs
import com.polemarxos.scanleaf.ui.App
import com.polemarxos.scanleaf.ui.AppVM
import com.polemarxos.scanleaf.ui.Host
import com.polemarxos.scanleaf.ui.ScanTheme
import com.polemarxos.scanleaf.ui.Screen
import com.polemarxos.scanleaf.ui.UpdateState
import com.polemarxos.scanleaf.ui.UpdateUi
import com.polemarxos.scanleaf.update.Updater
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

class MainActivity : AppCompatActivity(), Host {
    private val vm: AppVM by viewModels()
    private var prompting = false

    private val images = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { vm.importImages(it) }
    private val pdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { vm.addToolFiles(listOf(it)) } }
    private val pdfs = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addToolFiles(it) }
    private val backupTo = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u -> u?.let { vm.backup(it) } }
    private val backupFrom = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { vm.restore(it) } }

    override fun onCreate(state: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(state)
        vm.text = { id, a -> getString(id, *a) }
        UpdateUi.onDownload = ::downloadUpdate
        if (Prefs.value.lock && leftAt == 0L) vm.locked = true
        setContent {
            val s by Prefs.flow.collectAsState()
            LaunchedEffect(s.lock) { if (s.lock) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            // The camera picture stays still while the phone turns.
            LaunchedEffect(vm.top) { requestedOrientation = if (vm.top == Screen.Camera) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
            ScanTheme(s.theme, s.dynamicColor) { App(vm, this) }
        }
        if (state == null) handle(intent)
        autoUpdateCheck()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    override fun onStart() {
        super.onStart()
        if (Prefs.value.lock && leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 60_000) vm.locked = true
    }

    override fun onResume() { super.onResume(); if (vm.locked && !prompting) unlock() }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) leftAt = SystemClock.elapsedRealtime() }

    private fun handle(i: Intent) {
        fun one(): Uri? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
        val uris: List<Uri> = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(one())
            Intent.ACTION_SEND_MULTIPLE -> (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()
            Intent.ACTION_VIEW -> listOfNotNull(i.data)
            ACTION_SCAN -> { vm.home(); vm.startCamera(null); return }
            else -> return
        }.filter { it.scheme == "content" }
        if (uris.isEmpty()) return
        vm.home()
        if ((i.type ?: contentResolver.getType(uris[0])) == "application/pdf") vm.importPdf(uris[0]) else vm.importImages(uris, null)
    }

    // ---------- choosing and sending ----------

    private fun safely(f: () -> Unit) = try { f() } catch (e: android.content.ActivityNotFoundException) { vm.say(R.string.err_no_app) }

    override fun pickImages() = safely { images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    override fun pickPdf(many: Boolean) = safely { if (many) pdfs.launch(arrayOf("application/pdf")) else pdf.launch(arrayOf("application/pdf")) }

    override fun share(files: List<File>, mime: String) {
        val uris = ArrayList(files.map { FileProvider.getUriForFile(this, "$packageName.files", it) })
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        send.type = mime
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        safely { startActivity(Intent.createChooser(send, null)) }
    }

    override fun shareText(text: String) = safely { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }

    override fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ScanLeaf", text))
        if (Build.VERSION.SDK_INT < 33) vm.say(R.string.copied)
    }

    override fun openSettings() = safely { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
    override fun saveBackup() = safely { backupTo.launch("ScanLeaf ${LocalDate.now()}.zip") }
    override fun openBackup() = safely { backupFrom.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }

    // ---------- lock ----------

    private fun canLock() = BiometricManager.from(this).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)

    private fun prompt(done: () -> Unit) {
        prompting = true
        val p = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { prompting = false; done() }
            override fun onAuthenticationError(code: Int, text: CharSequence) { prompting = false }
        })
        p.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(getString(R.string.app_name)).setSubtitle(getString(R.string.unlock_with)).setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build())
    }

    override fun setLock(on: Boolean) {
        if (canLock() != BiometricManager.BIOMETRIC_SUCCESS) { if (on) vm.say(R.string.no_screen_lock) else Prefs.update { it.copy(lock = false) }; return }
        // Also asked when turning it off, or anyone with the open phone could.
        prompt { Prefs.update { it.copy(lock = on) } }
    }

    override fun unlock() {
        // The phone's own lock was removed: there is nothing left to ask for.
        if (canLock() == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) { Prefs.update { it.copy(lock = false) }; vm.locked = false; vm.say(R.string.lock_gone); return }
        prompt { vm.locked = false; leftAt = SystemClock.elapsedRealtime() }
    }

    // ---------- language and updates ----------

    override fun language() = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore(',').substringBefore('-')
    override fun setLanguage(tag: String) = AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))

    private fun autoUpdateCheck() {
        val s = Prefs.value
        if (!s.autoUpdate || System.currentTimeMillis() - s.lastUpdateCheck < 12 * 3600_000L) return
        lifecycleScope.launch {
            val r = runCatching { Updater.check() }.onSuccess { Prefs.update { it.copy(lastUpdateCheck = System.currentTimeMillis()) } }.getOrNull()
            if (r != null) UpdateUi.state = UpdateState.Available(r)
        }
    }

    override fun checkUpdates() {
        UpdateUi.state = UpdateState.Checking
        lifecycleScope.launch {
            UpdateUi.state = try { Updater.check()?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate } catch (e: Exception) { UpdateState.Failed(e.message ?: e.javaClass.simpleName) }
        }
    }

    private fun downloadUpdate(r: Updater.Release) {
        if (!Updater.canInstall(this)) { safely { startActivity(Updater.allowInstallIntent(this)) }; return }
        lifecycleScope.launch {
            try {
                val f = Updater.download(this@MainActivity, r) { UpdateUi.state = UpdateState.Downloading(it) }
                UpdateUi.state = null
                Updater.install(this@MainActivity, f)
            } catch (e: Exception) { UpdateUi.state = UpdateState.Failed(e.message ?: e.javaClass.simpleName) }
        }
    }

    companion object {
        const val ACTION_SCAN = "com.polemarxos.scanleaf.SCAN"
        /** When the app was last left; 0 = it has just started. */
        private var leftAt = 0L
    }
}
