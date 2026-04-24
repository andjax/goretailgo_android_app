package com.example.poentry

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

class WebAppInterface(
    private val context: Context,
    private val webView: WebView  // ← sirf yeh add hua constructor mein
) {

    // ── EXISTING: Share image (tumhara purana code — unchanged) ─────────
    @JavascriptInterface
    fun shareImage(base64: String, filename: String, caption: String) {
        try {
            val base64Image = if (base64.contains(",")) base64.split(",")[1] else base64
            val decodedBytes = Base64.decode(base64Image, Base64.DEFAULT)

            val file = File(
                context.cacheDir,
                filename.ifEmpty { "share_image_${System.currentTimeMillis()}.png" }
            )
            FileOutputStream(file).use { it.write(decodedBytes) }

            val uri = FileProvider.getUriForFile(
                context,
                context.packageName + ".provider",
                file
            )

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, caption)          // caption bhi jayega
                putExtra(Intent.EXTRA_SUBJECT, "Product Label")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            val chooser = Intent.createChooser(intent, "Share Label via...")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            (context as? android.app.Activity)?.runOnUiThread {
                context.startActivity(chooser)
            }

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // ── NEW: Save image to Pictures folder ──────────────────────────────
    @JavascriptInterface
    fun saveImage(base64: String, filename: String) {
        try {
            val base64Data = if (base64.contains(",")) base64.split(",")[1] else base64
            val decodedBytes = Base64.decode(base64Data, Base64.DEFAULT)

            val file = File(
                context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                filename.ifEmpty { "label_${System.currentTimeMillis()}.png" }
            )
            FileOutputStream(file).use { it.write(decodedBytes) }

            (context as? android.app.Activity)?.runOnUiThread {
                Toast.makeText(context, "✅ Image saved!", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            (context as? android.app.Activity)?.runOnUiThread {
                Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ── NEW: Print label via Android Print Manager ───────────────────────
    @JavascriptInterface
    fun printLabel(base64: String, title: String) {
        (context as? android.app.Activity)?.runOnUiThread {
            try {
                val base64Data = if (base64.contains(",")) base64.split(",")[1] else base64

                val printWebView = WebView(context)
                printWebView.settings.javaScriptEnabled = false

                val html = """
                    <!DOCTYPE html><html><head>
                    <style>
                      * { margin:0; padding:0; box-sizing:border-box; }
                      body { display:flex; justify-content:center; }
                      img { max-width:100%; height:auto; }
                      @page { margin: 4mm; }
                    </style></head><body>
                    <img src="data:image/png;base64,$base64Data"/>
                    </body></html>
                """.trimIndent()

                printWebView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                printWebView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
                        val jobName = title.ifEmpty { "Product Label" }
                        val printAdapter = view!!.createPrintDocumentAdapter(jobName)
                        printManager.print(
                            jobName,
                            printAdapter,
                            PrintAttributes.Builder().build()
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                Toast.makeText(context, "Print failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ── NEW: ZPL print via WiFi socket (Zebra printer) ───────────────────
    @JavascriptInterface
    fun printZPL(zplData: String, title: String) {
        Thread {
            try {
                val printerIp = "192.168.1.100"  // ← Enter Zebra printer IP Address
                val printerPort = 9100
                val socket = java.net.Socket(printerIp, printerPort)
                socket.getOutputStream().use { stream ->
                    stream.write(zplData.toByteArray(Charsets.UTF_8))
                    stream.flush()
                }
                socket.close()
                (context as? android.app.Activity)?.runOnUiThread {
                    Toast.makeText(context, "✅ Sent to Zebra printer!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                (context as? android.app.Activity)?.runOnUiThread {
                    Toast.makeText(context, "ZPL failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}