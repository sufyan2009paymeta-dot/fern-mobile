package com.sufyan.fern

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewAssetLoader
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class MainActivity : AppCompatActivity() {

    companion object {
        const val MODE_MOBILE = "mobile"
        const val MODE_DESKTOP = "desktop"
        private const val REQ_PICK_FILE = 4001
        private const val REQ_PICK_BACKUP = 4002
        private const val ASSET_HOST = "appassets.androidplatform.net"
        private const val MOBILE_URL = "https://$ASSET_HOST/assets/mobile/index.html"
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var webView: WebView
    private lateinit var assetLoader: WebViewAssetLoader
    private var mode: String = MODE_MOBILE
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingBackupImport = false
    private val googleAuth by lazy { GoogleAuth(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("fern", MODE_PRIVATE)
        mode = prefs.getString("mode", MODE_DESKTOP) ?: MODE_DESKTOP

        assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this)
        val root = FrameLayout(this)
        root.addView(
            webView,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        setContentView(root)

        configureWebView()
        applyBars()
        loadCurrentMode()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })
    }

    private fun isDark(): Boolean {
        val theme = prefs.getString("theme", "system") ?: "system"
        return when (theme) {
            "dark" -> true
            "light" -> false
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
    }

    private fun applyBars() {
        val dark = isDark()
        val bg = if (dark) Color.parseColor("#14161A") else Color.parseColor("#F7F8F7")
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val flags = window.decorView.systemUiVisibility
        window.decorView.systemUiVisibility = if (dark) {
            flags and android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        } else {
            flags or android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
        webView.setBackgroundColor(bg)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)

        webView.addJavascriptInterface(NativeBridge(), "FernNative")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url
                if (url.host == ASSET_HOST) return assetLoader.shouldInterceptRequest(url)
                if (mode == MODE_DESKTOP && request.isForMainFrame && request.method == "GET") {
                    return rewriteMainDocument(url)
                }
                return null
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url
                if (url.host == ASSET_HOST || url.host == "fern.atabits.com") return false
                return openExternally(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (mode == MODE_DESKTOP) {
                    injectDesktopHelpers()
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    startActivityForResult(params.createIntent(), REQ_PICK_FILE)
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    false
                }
            }
        }
    }

    private fun loadCurrentMode() {
        if (mode == MODE_DESKTOP) {
            webView.loadUrl(BuildConfig.FERN_WEB_URL)
        } else {
            webView.loadUrl(MOBILE_URL)
        }
    }

    fun setMode(newMode: String) {
        if (newMode == mode) return
        mode = newMode
        prefs.edit().putString("mode", newMode).apply()
        loadCurrentMode()
    }

    fun currentMode(): String = mode

    private fun handleBack() {
        if (mode == MODE_MOBILE) {
            webView.evaluateJavascript(
                "(function(){ if (window.fernBack && window.fernBack()) return '1'; return '0'; })()"
            ) { result ->
                if (result == null || !result.contains("1")) finish()
            }
        } else {
            if (webView.canGoBack()) webView.goBack() else setMode(MODE_MOBILE)
        }
    }

    private fun openExternally(url: Uri): Boolean {
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, url))
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * The hosted Fern app is a fixed desktop layout (icon rail + 230px sidebar + list + detail)
     * drawn on a canvas, so it lays itself out at whatever CSS width the window reports.
     * We hand it a wider layout viewport and let the WebView scale that down to the phone,
     * which is the only way to make the whole desktop UI reachable on a small screen.
     */
    private fun rewriteMainDocument(url: Uri): WebResourceResponse? {
        val fitWidth = prefs.getInt("fit_width", 1280)
        return try {
            val conn = URL(url.toString()).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", "text/html")
            conn.setRequestProperty("User-Agent", webView.settings.userAgentString ?: "Mozilla/5.0")
            if (conn.responseCode !in 200..299) return null
            val html = conn.inputStream.bufferedReader().use { it.readText() }
            val patched = html.replace(
                Regex("<meta\\s+name=\"viewport\"[^>]*>", RegexOption.IGNORE_CASE),
                "<meta name=\"viewport\" content=\"width=$fitWidth, minimum-scale=0.1, maximum-scale=5.0, user-scalable=yes\">"
            )
            WebResourceResponse(
                "text/html",
                "utf-8",
                200,
                "OK",
                mapOf("Cache-Control" to "no-store"),
                patched.byteInputStream()
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun injectDesktopHelpers() {
        val js = """
        (function(){
          if (window.__fernDesktopHelpers) return;
          window.__fernDesktopHelpers = true;

          // Save blob downloads (Fern "Generate Backup" produces a .db blob).
          var blobs = {};
          var origCreate = URL.createObjectURL;
          URL.createObjectURL = function(b){ var u = origCreate.call(URL, b); try { blobs[u] = b; } catch(e){} return u; };

          function pushDownload(anchor){
            try {
              var href = anchor && anchor.href ? String(anchor.href) : '';
              if (!href || href.indexOf('blob:') !== 0) return;
              var blob = blobs[href];
              if (!blob) return;
              var name = anchor.getAttribute('download') || 'fern-backup.db';
              var reader = new FileReader();
              reader.onload = function(){
                var dataUrl = String(reader.result || '');
                var comma = dataUrl.indexOf(',');
                if (comma < 0) return;
                window.FernNative.saveBase64(name, dataUrl.substring(comma + 1), blob.type || 'application/octet-stream');
              };
              reader.readAsDataURL(blob);
            } catch (e) {}
          }

          var origClick = HTMLAnchorElement.prototype.click;
          HTMLAnchorElement.prototype.click = function(){
            pushDownload(this);
            return origClick.apply(this, arguments);
          };

          document.addEventListener('click', function(ev){
            var el = ev.target;
            while (el && el.tagName !== 'A') el = el.parentElement;
            if (el) pushDownload(el);
          }, true);

          // Small floating menu so the wrapper is usable on top of the canvas UI.
          var pill = document.createElement('div');
          pill.style.cssText = 'position:fixed;right:1.6vw;bottom:1.6vw;z-index:2147483647;';
          var btn = document.createElement('button');
          btn.textContent = '☰';
          btn.style.cssText = 'width:11vw;height:11vw;min-width:44px;min-height:44px;border-radius:50%;border:none;background:rgba(22,132,84,0.94);color:#fff;font-size:4.6vw;line-height:1;box-shadow:0 0.4vw 1.4vw rgba(0,0,0,0.35);';
          btn.addEventListener('click', function(){ window.FernNative.openMenu(); });
          pill.appendChild(btn);
          document.body.appendChild(pill);
        })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    // ---------- Google sign-in ----------

    fun clientId(): String {
        val stored = prefs.getString("google_client_id", "") ?: ""
        return if (stored.isNotBlank()) stored else BuildConfig.GOOGLE_WEB_CLIENT_ID
    }

    fun setClientId(value: String) {
        prefs.edit().putString("google_client_id", value.trim()).apply()
    }

    fun signingSha1(): String {
        return try {
            val info = packageManager.getPackageInfo(
                packageName,
                android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
            )
            val signatures = info.signingInfo?.apkContentsSigners ?: return ""
            val digest = MessageDigest.getInstance("SHA-1")
            val bytes = digest.digest(signatures[0].toByteArray())
            bytes.joinToString(":") { String.format("%02X", it) }
        } catch (e: Exception) {
            ""
        }
    }

    fun startGoogleSignIn(onResult: (JSONObject?) -> Unit) {
        val id = clientId()
        if (id.isBlank()) {
            showGoogleSetupDialog()
            onResult(null)
            return
        }
        lifecycleScope.launch {
            val result = googleAuth.signIn(id)
            if (result == null) {
                showGoogleSetupDialog()
            }
            onResult(result)
        }
    }

    fun showGoogleSetupDialog() {
        val sha1 = signingSha1()
        val message = buildString {
            append("Google sign-in needs a one-time OAuth client in Google Cloud Console.\n\n")
            append("1. console.cloud.google.com → APIs & Services → Credentials\n")
            append("2. Create credentials → OAuth client ID → Android\n")
            append("3. Package name: ").append(packageName).append("\n")
            append("4. SHA-1: ").append(if (sha1.isBlank()) "(unknown)" else sha1).append("\n")
            append("5. Create a second client of type \"Web application\" and paste its client ID below.\n\n")
            append("The app then signs in with one tap, no rebuild needed.")
        }
        val input = EditText(this)
        input.hint = "xxxxx.apps.googleusercontent.com"
        input.setText(clientId())
        val dialog = AlertDialog.Builder(this)
            .setTitle("Set up Google sign-in")
            .setMessage(message)
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                setClientId(input.text.toString())
                Toast.makeText(this, "Client ID saved. Tap Sign in with Google again.", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancel", null)
        dialog.show()
    }

    fun openMenu() {
        val items = if (mode == MODE_MOBILE) {
            arrayOf("Open the full Fern web app", "Google account", "Fit width", "Reload")
        } else {
            arrayOf("Phone layout (optional)", "Google account", "Fit width", "Reload")
        }
        AlertDialog.Builder(this)
            .setTitle("Fern")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        if (mode == MODE_MOBILE) {
                            setMode(MODE_DESKTOP)
                        } else {
                            setMode(MODE_MOBILE)
                        }
                    }
                    1 -> startGoogleSignIn { }
                    2 -> chooseFitWidth()
                    3 -> webView.reload()
                }
            }
            .show()
    }

    private fun chooseFitWidth() {
        val options = arrayOf("1024 px (bigger text)", "1280 px (default)", "1440 px (whole desktop)")
        val values = intArrayOf(1024, 1280, 1440)
        val current = prefs.getInt("fit_width", 1280)
        val checked = values.indexOfFirst { it == current }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Layout width")
            .setSingleChoiceItems(options, checked) { dialog, which ->
                setFitWidth(values[which])
                dialog.dismiss()
                if (mode != MODE_DESKTOP) setMode(MODE_DESKTOP) else webView.reload()
            }
            .show()
    }

    // ---------- files ----------

    fun saveBytes(name: String, bytes: ByteArray, mime: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    contentResolver.update(uri, values, null, null)
                    toast("Saved to Downloads: $name")
                    return
                }
            }
            val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
            val file = File(dir, name)
            file.writeBytes(bytes)
            toast("Saved: ${file.absolutePath}")
        } catch (e: Exception) {
            toast("Could not save file: ${e.message}")
        }
    }

    fun pickBackupFile() {
        pendingBackupImport = true
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            startActivityForResult(Intent.createChooser(intent, "Choose a Fern backup"), REQ_PICK_BACKUP)
        } catch (e: Exception) {
            pendingBackupImport = false
            toast("No file picker available")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_FILE) {
            val callback = fileCallback
            fileCallback = null
            if (callback == null) return
            val uri = data?.data
            callback.onReceiveValue(if (resultCode == Activity.RESULT_OK && uri != null) arrayOf(uri) else null)
            return
        }
        if (requestCode == REQ_PICK_BACKUP) {
            pendingBackupImport = false
            val uri = data?.data
            if (resultCode != Activity.RESULT_OK || uri == null) return
            try {
                val json = FernBackup.read(this, uri)
                val payload = json.toString()
                runOnUiThread {
                    webView.evaluateJavascript(
                        "window.fernImported && window.fernImported(${JSONObject.quote(payload)});",
                        null
                    )
                }
            } catch (e: Exception) {
                toast("Could not read that backup: ${e.message}")
            }
        }
    }

    fun toast(message: String) {
        runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    fun setThemePreference(value: String) {
        prefs.edit().putString("theme", value).apply()
        applyBars()
    }

    fun setFitWidth(width: Int) {
        prefs.edit().putInt("fit_width", width.coerceIn(360, 1920)).apply()
    }

    // ---------- JS bridge ----------

    inner class NativeBridge {
        @JavascriptInterface
        fun appInfo(): String {
            val obj = JSONObject()
            obj.put("mode", mode)
            obj.put("packageName", packageName)
            obj.put("version", BuildConfig.VERSION_NAME)
            obj.put("sha1", signingSha1())
            obj.put("clientIdConfigured", clientId().isNotBlank())
            obj.put("fitWidth", prefs.getInt("fit_width", 1280))
            obj.put("theme", prefs.getString("theme", "system"))
            obj.put("platform", "android")
            return obj.toString()
        }

        @JavascriptInterface
        fun account(): String {
            return prefs.getString("google_account", "") ?: ""
        }

        @JavascriptInterface
        fun signIn() {
            runOnUiThread {
                startGoogleSignIn { result ->
                    if (result != null) {
                        prefs.edit().putString("google_account", result.toString()).apply()
                        webView.evaluateJavascript(
                            "window.fernOnAccount && window.fernOnAccount(${JSONObject.quote(result.toString())});",
                            null
                        )
                    }
                }
            }
        }

        @JavascriptInterface
        fun signOut() {
            prefs.edit().remove("google_account").apply()
            runOnUiThread {
                webView.evaluateJavascript("window.fernOnAccount && window.fernOnAccount(null);", null)
            }
        }

        @JavascriptInterface
        fun googleSetup() {
            runOnUiThread { showGoogleSetupDialog() }
        }

        @JavascriptInterface
        fun setClientId(value: String) {
            setClientId(value)
        }

        @JavascriptInterface
        fun importBackup() {
            runOnUiThread { pickBackupFile() }
        }

        @JavascriptInterface
        fun saveBackup(name: String, json: String) {
            saveBytes(name, json.toByteArray(Charsets.UTF_8), "application/json")
        }

        @JavascriptInterface
        fun saveBase64(name: String, base64: String, mime: String) {
            try {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                saveBytes(name, bytes, mime)
            } catch (e: Exception) {
                toast("Could not save file")
            }
        }

        @JavascriptInterface
        fun openMenu() {
            runOnUiThread { this@MainActivity.openMenu() }
        }

        @JavascriptInterface
        fun setMode(value: String) {
            runOnUiThread { setMode(if (value == MODE_DESKTOP) MODE_DESKTOP else MODE_MOBILE) }
        }

        @JavascriptInterface
        fun setTheme(value: String) {
            setThemePreference(value)
        }

        @JavascriptInterface
        fun setFitWidth(width: Int) {
            setFitWidth(width)
        }

        @JavascriptInterface
        fun toast(message: String) {
            toast(message)
        }

        @JavascriptInterface
        fun openUrl(url: String) {
            runOnUiThread { openExternally(Uri.parse(url)) }
        }
    }
}
