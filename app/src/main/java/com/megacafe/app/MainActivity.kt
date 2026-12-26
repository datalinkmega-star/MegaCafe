package com.megacafe.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var lastBackPressMs: Long = 0L

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = filePathCallback
            filePathCallback = null
            if (callback == null) return@registerForActivityResult
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val clipData = result.data?.clipData
                val uriData = result.data?.data
                val uris = when {
                    clipData != null -> Array(clipData.itemCount) { i -> clipData.getItemAt(i).uri }
                    uriData != null -> arrayOf(uriData)
                    else -> null
                }
                callback.onReceiveValue(uris)
            } else {
                callback.onReceiveValue(null)
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = Color.parseColor("#0A3B6E")
        window.navigationBarColor = Color.WHITE
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = true

        webView = WebView(this)
        webView.setBackgroundColor(Color.parseColor("#F1F5F9"))
        setContentView(webView)

        val s: WebSettings = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.allowFileAccess = true
        s.allowContentAccess = true
        s.defaultTextEncodingName = "UTF-8"
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.setSupportZoom(false)
        s.builtInZoomControls = false
        s.displayZoomControls = false
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.textZoom = 100

        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase() ?: ""
                if (scheme == "tel" || scheme == "mailto" || scheme == "whatsapp") {
                    return openExternalUri(uri)
                }
                val host = uri.host?.lowercase() ?: ""
                if (host == "wa.me" || host == "api.whatsapp.com" || host == "web.whatsapp.com") {
                    return openExternalUri(uri)
                }
                if (scheme == "file" || scheme == "about" || scheme == "data" || scheme == "blob") {
                    return false
                }
                return openExternalUri(uri)
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                return try {
                    val intent = fileChooserParams?.createIntent()
                        ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/json"
                        }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (e: Exception) {
                    filePathCallback = null
                    false
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript(
                    "(function(){ return (typeof window.handleAndroidBack === 'function') ? window.handleAndroidBack() : false; })()"
                ) { value ->
                    if (value == "true") {
                        return@evaluateJavascript
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastBackPressMs < 2000L) {
                        finish()
                    } else {
                        lastBackPressMs = now
                        Toast.makeText(
                            this@MainActivity,
                            "اضغط رجوع مرة أخرى للخروج",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        })

        if (savedInstanceState == null) {
            webView.loadUrl("file:///android_asset/index.html")
        } else {
            webView.restoreState(savedInstanceState)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    private fun openExternalUri(uri: Uri): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            true
        } catch (e: Exception) {
            Toast.makeText(this, "لا يوجد تطبيق مناسب لفتح هذا الرابط", Toast.LENGTH_SHORT).show()
            true
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(pkg, 0)
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun resolveWhatsAppPackage(preferredApp: String): String? {
        val hasBusiness = isPackageInstalled("com.whatsapp.w4b")
        val hasNormal = isPackageInstalled("com.whatsapp")
        return when (preferredApp) {
            "business" -> if (hasBusiness) "com.whatsapp.w4b" else if (hasNormal) "com.whatsapp" else null
            "whatsapp" -> if (hasNormal) "com.whatsapp" else if (hasBusiness) "com.whatsapp.w4b" else null
            else -> if (hasBusiness) "com.whatsapp.w4b" else if (hasNormal) "com.whatsapp" else null
        }
    }

    private fun sanitizeDigits(raw: String): String {
        return raw.filter { it in '0'..'9' }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "mega_cafe_file" }
    }

    private fun showToast(msg: String) {
        runOnUiThread {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun isAndroidApp(): Boolean = true

        @JavascriptInterface
        fun copyText(text: String): Boolean {
            return try {
                runOnUiThread {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("MEGA Cafe Invoice", text))
                }
                true
            } catch (e: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun openWhatsApp(phone: String, message: String, preferredApp: String): Boolean {
            val digits = sanitizeDigits(phone)
            val targetPkg = resolveWhatsAppPackage(preferredApp)
            val encoded = Uri.encode(message)
            val url = if (digits.length >= 10) {
                "https://api.whatsapp.com/send?phone=$digits&text=$encoded"
            } else {
                "https://api.whatsapp.com/send?text=$encoded"
            }
            runOnUiThread {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (targetPkg != null) setPackage(targetPkg)
                    }
                    startActivity(intent)
                } catch (e: Exception) {
                    try {
                        val fallbackUrl = if (digits.length >= 10) {
                            "https://wa.me/$digits?text=$encoded"
                        } else {
                            "https://wa.me/?text=$encoded"
                        }
                        val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(fallback)
                    } catch (ex: Exception) {
                        Toast.makeText(
                            this@MainActivity,
                            "تأكد من تثبيت واتساب على الهاتف",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
            return true
        }

        @JavascriptInterface
        fun shareImageToWhatsApp(
            base64Png: String,
            phone: String,
            caption: String,
            preferredApp: String
        ): Boolean {
            return try {
                val bytes = Base64.decode(base64Png, Base64.DEFAULT)
                val invoicesDir = File(cacheDir, "invoices")
                if (!invoicesDir.exists()) invoicesDir.mkdirs()

                val oldFiles = invoicesDir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
                oldFiles.drop(10).forEach { it.delete() }

                val outFile = File(invoicesDir, "invoice_${System.currentTimeMillis()}.png")
                FileOutputStream(outFile).use { fos -> fos.write(bytes) }

                val uri = FileProvider.getUriForFile(
                    this@MainActivity,
                    "${packageName}.fileprovider",
                    outFile
                )
                val digits = sanitizeDigits(phone)
                val targetPkg = resolveWhatsAppPackage(preferredApp)

                runOnUiThread {
                    try {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "image/png"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            if (caption.isNotEmpty()) {
                                putExtra(Intent.EXTRA_TEXT, caption)
                            }
                            if (digits.length >= 10) {
                                putExtra("jid", "$digits@s.whatsapp.net")
                            }
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            if (targetPkg != null) setPackage(targetPkg)
                        }
                        startActivity(sendIntent)
                    } catch (e: Exception) {
                        val chooserIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "image/png"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            if (caption.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, caption)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(
                            Intent.createChooser(chooserIntent, "مشاركة الفاتورة").apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    }
                }
                true
            } catch (e: Exception) {
                showToast("تعذر تجهيز صورة الفاتورة للمشاركة")
                false
            }
        }

        @JavascriptInterface
        fun saveFile(base64Data: String, fileName: String, mimeType: String): Boolean {
            return try {
                val safeName = sanitizeFileName(fileName)
                val bytes = Base64.decode(base64Data, Base64.DEFAULT)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, mimeType)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return false
                    resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } else {
                    @Suppress("DEPRECATION")
                    val downloadsDir =
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    if (!downloadsDir.exists()) downloadsDir.mkdirs()
                    val dest = File(downloadsDir, safeName)
                    FileOutputStream(dest).use { it.write(bytes) }
                }
                showToast("تم الحفظ في مجلد التنزيلات: $safeName")
                true
            } catch (e: Exception) {
                showToast("تعذر حفظ الملف على الهاتف")
                false
            }
        }

        @JavascriptInterface
        fun printPage() {
            runOnUiThread {
                try {
                    val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
                    val jobName = "MEGA_Cafe_${System.currentTimeMillis()}"
                    val adapter = webView.createPrintDocumentAdapter(jobName)
                    printManager.print(jobName, adapter, PrintAttributes.Builder().build())
                } catch (e: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "تعذر فتح خدمة الطباعة",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }
}