package com.example.poentry

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)

        // Enable all required WebView settings
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = true
        webView.settings.allowContentAccess = true
        webView.settings.mediaPlaybackRequiresUserGesture = false

        webView.webViewClient = WebViewClient()
        webView.webChromeClient = WebChromeClient()

        // ── REGISTER JAVASCRIPT INTERFACE ──
        // This makes window.AndroidBridge available in HTML/JS
        webView.addJavascriptInterface(AndroidBridge(this, webView), "AndroidBridge")

        webView.loadUrl("file:///android_asset/po-entry-final.html")
        setContentView(webView)
    }

    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }
}

// ══════════════════════════════════════════════════════════════
// AndroidBridge — JS calls these functions via window.AndroidBridge
// ══════════════════════════════════════════════════════════════
class AndroidBridge(
    private val context: Context,
    private val webView: WebView
) {

    // ── PRINT LABEL ──────────────────────────────────────────
    // Called from JS: window.AndroidBridge.printLabel(base64DataUri, productName)
    // Opens Android system print dialog — user can print or save as PDF
    @JavascriptInterface
    fun printLabel(dataUri: String, productName: String) {
        webView.post {
            try {
                val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
                val jobName = "Label — $productName"

                // Create a print adapter from WebView content
                // We load the image into a temporary WebView for printing
                val printWebView = WebView(context)
                printWebView.settings.javaScriptEnabled = true

                val html = """
                    <!DOCTYPE html>
                    <html>
                    <head>
                    <style>
                        * { margin: 0; padding: 0; box-sizing: border-box; }
                        body { display: flex; justify-content: center; align-items: flex-start; }
                        img { max-width: 100%; height: auto; }
                        @page { margin: 4mm; }
                    </style>
                    </head>
                    <body>
                        <img src="$dataUri" />
                    </body>
                    </html>
                """.trimIndent()

                printWebView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        val printAdapter = printWebView.createPrintDocumentAdapter(jobName)
                        val attributes = PrintAttributes.Builder()
                            .setMediaSize(PrintAttributes.MediaSize.ISO_A6)
                            .setResolution(PrintAttributes.Resolution("pdf", "pdf", 300, 300))
                            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                            .build()
                        printManager.print(jobName, printAdapter, attributes)
                    }
                }
                printWebView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)

            } catch (e: Exception) {
                Toast.makeText(context, "Print error: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ── SAVE IMAGE ───────────────────────────────────────────
    // Called from JS: window.AndroidBridge.saveImage(base64String, mimeType, fileName)
    // Saves image to Downloads folder — shows notification when done
    @JavascriptInterface
    fun saveImage(base64: String, mimeType: String, fileName: String) {
        try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Android 10+ — use MediaStore (no permission needed)
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    webView.post {
                        Toast.makeText(context, "✓ Saved to Downloads: $fileName", Toast.LENGTH_LONG).show()
                    }
                }
            } else {
                // Android 9 and below — save to Downloads directory
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                downloadsDir.mkdirs()
                val file = File(downloadsDir, fileName)
                FileOutputStream(file).use { it.write(bytes) }
                webView.post {
                    Toast.makeText(context, "✓ Saved to Downloads: $fileName", Toast.LENGTH_LONG).show()
                }
            }
        } catch (e: Exception) {
            webView.post {
                Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ── SAVE PDF TO DEVICE ────────────────────────────────────
    // Called from JS: window.AndroidBridge.savePdfToDevice(base64, fileName)
    // Converts base64 image to PDF and saves to Downloads folder
    @JavascriptInterface
    fun savePdfToDevice(base64: String, fileName: String) {
        try {
            val bytes  = Base64.decode(base64, Base64.DEFAULT)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)

            // Build PDF from bitmap
            val pdf      = android.graphics.pdf.PdfDocument()
            val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(bitmap.width, bitmap.height, 1).create()
            val page     = pdf.startPage(pageInfo)
            page.canvas.drawBitmap(bitmap, 0f, 0f, null)
            pdf.finishPage(page)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Android 10+ — save via MediaStore
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { pdf.writeTo(it) }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
            } else {
                // Android 9 and below
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                downloadsDir.mkdirs()
                FileOutputStream(File(downloadsDir, fileName)).use { pdf.writeTo(it) }
            }
            pdf.close()

            webView.post {
                Toast.makeText(context, "✓ PDF saved: $fileName", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            webView.post {
                Toast.makeText(context, "PDF save failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ── ZPL PRINT via Zebra printer ──────────────────────────
    // Called from JS: window.AndroidBridge.printZPL(zplData, productName)
    // Uses saved IP from SharedPreferences — sends raw ZPL via TCP socket port 9100
    @JavascriptInterface
    fun printZPL(zplData: String, productName: String) {
        val printerIp = getZebraIp()
        if (printerIp.isEmpty()) {
            webView.post {
                Toast.makeText(context, "Zebra printer IP not configured. Set it in Settings.", Toast.LENGTH_LONG).show()
            }
            return
        }
        Thread {
            try {
                val socket = java.net.Socket()
                socket.connect(java.net.InetSocketAddress(printerIp, 9100), 5000)
                val stream = socket.getOutputStream()
                stream.write(zplData.toByteArray(Charsets.UTF_8))
                stream.flush()
                socket.close()
                webView.post {
                    Toast.makeText(context, "✓ Sent to Zebra printer ($printerIp)!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                webView.post {
                    Toast.makeText(context, "ZPL failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    // ── SAVE ZEBRA IP ─────────────────────────────────────────
    // Called from JS: window.AndroidBridge.saveZebraIp(ip)
    @JavascriptInterface
    fun saveZebraIp(ip: String) {
        val prefs = context.getSharedPreferences("ZebraSettings", Context.MODE_PRIVATE)
        prefs.edit().putString("printer_ip", ip.trim()).apply()
        webView.post {
            Toast.makeText(context, "✓ Printer IP saved: $ip", Toast.LENGTH_SHORT).show()
        }
    }

    // ── GET ZEBRA IP ──────────────────────────────────────────
    // Called from JS: window.AndroidBridge.getZebraIp()
    // Returns saved IP or empty string if not configured
    @JavascriptInterface
    fun getZebraIp(): String {
        val prefs = context.getSharedPreferences("ZebraSettings", Context.MODE_PRIVATE)
        return prefs.getString("printer_ip", "") ?: ""
    }

    // ── SHARE LABEL AS PDF ───────────────────────────────────
    // Called from JS: window.AndroidBridge.shareLabelAsPdf(base64, caption, fileName)
    // fileName is already formatted as partyname_productname_lineid.pdf from JS
    // Converts image to PDF, saves to cache, opens Android share sheet
    // Also injects a "Save to Device" option at top of chooser
    @JavascriptInterface
    fun shareLabelAsPdf(base64: String, caption: String, productName: String) {
        try {
            val bytes    = Base64.decode(base64, Base64.DEFAULT)
            val bitmap   = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            // Use productName directly as filename — JS already sends formatted name
            // e.g. "abc_traders_shirt_172.pdf"
            val pdfFileName = if (productName.endsWith(".pdf")) productName
            else productName.replace(Regex("[^a-zA-Z0-9._-]"), "_").lowercase() + ".pdf"
            val pdfFile = File(context.cacheDir, pdfFileName)

            // Build PDF from bitmap
            val pdf = android.graphics.pdf.PdfDocument()
            val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(
                bitmap.width, bitmap.height, 1
            ).create()
            val page = pdf.startPage(pageInfo)
            page.canvas.drawBitmap(bitmap, 0f, 0f, null)
            pdf.finishPage(page)
            FileOutputStream(pdfFile).use { pdf.writeTo(it) }
            pdf.close()

            // Get shareable URI via FileProvider
            val fileUri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                pdfFile
            )

            // Main share intent
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, fileUri)
                putExtra(Intent.EXTRA_TEXT, caption)
                putExtra(Intent.EXTRA_SUBJECT, pdfFileName.removeSuffix(".pdf").replace("_", " "))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            // "Save to Device" — extra intent shown at top of chooser
            // Uses ACTION_CREATE_DOCUMENT so user picks save location (Downloads, SD card etc.)
            val saveIntent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/pdf"
                putExtra(Intent.EXTRA_TITLE, pdfFileName)
            }

            val chooser = Intent.createChooser(shareIntent, "Share or Save PDF")
            // Inject Save to Device as an extra initial intent (shown prominently)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(saveIntent))
            }
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            // Store fileUri so we can copy bytes when user picks save location
            webView.post {
                context.startActivity(chooser)
            }

        } catch (e: Exception) {
            webView.post {
                Toast.makeText(context, "PDF share failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ── SHARE LABEL AS IMAGE ──────────────────────────────────
    // Called from JS: window.AndroidBridge.shareLabel(base64String, mimeType, caption, fileName)
    // fileName is already formatted as partyname_productname_lineid.png from JS
    // Opens Android native share sheet with "Save to Device" option at top
    @JavascriptInterface
    fun shareLabel(base64: String, mimeType: String, caption: String, fileName: String = "") {
        try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val ext   = if (mimeType.contains("jpeg") || mimeType.contains("jpg")) "jpg" else "png"
            // Use provided fileName if available, else fallback
            val imgFileName = if (fileName.isNotEmpty()) fileName
            else "label_share.$ext"

            // Save to app cache directory (no permission needed)
            val cacheFile = File(context.cacheDir, imgFileName)
            FileOutputStream(cacheFile).use { it.write(bytes) }

            // Get URI using FileProvider
            val fileUri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                cacheFile
            )

            // Main share intent with image
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, fileUri)
                putExtra(Intent.EXTRA_TEXT, caption)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            // "Save to Device" — extra intent shown at top of chooser
            val saveIntent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mimeType
                putExtra(Intent.EXTRA_TITLE, imgFileName)
            }

            val chooser = Intent.createChooser(shareIntent, "Share or Save Image")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(saveIntent))
            }
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)

        } catch (e: Exception) {
            webView.post {
                Toast.makeText(context, "Share failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
