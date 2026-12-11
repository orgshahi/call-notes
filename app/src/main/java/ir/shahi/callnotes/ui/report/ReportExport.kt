package ir.shahi.callnotes.ui.report

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import ir.shahi.callnotes.R
import java.io.File
import java.io.OutputStream

/** Text, PDF and Markdown outputs of a report, shared through Android or saved with the file picker. */
object ReportExport {

    fun copy(context: Context, text: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("گزارش", text))
        Toast.makeText(context, "متن گزارش کپی شد", Toast.LENGTH_SHORT).show()
    }

    fun shareText(context: Context, text: String, subject: String, chooserTitle: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, text)
        start(context, Intent.createChooser(send, chooserTitle))
    }

    /**
     * «ارسال برای Claude». With the Claude app installed, the report goes straight to it (no share
     * menu, so it cannot land in Chrome's search by mistake). Without it, the Markdown is copied and
     * claude.ai opens in the browser to paste it into a new chat.
     */
    fun shareMarkdown(context: Context, markdown: String, fileName: String) {
        val claudeApp = runCatching { context.packageManager.getPackageInfo(CLAUDE_PACKAGE, 0) }.isSuccess
        if (claudeApp) {
            val send = if (markdown.length <= MAX_SHARE_CHARS) {
                Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, fileName.removeSuffix(".md"))
                    .putExtra(Intent.EXTRA_TEXT, markdown)
            } else {
                // Very long reports go as a file.
                val file = writeCache(context, fileName) { it.write(markdown.toByteArray()) }
                Intent(Intent.ACTION_SEND).setType("text/markdown")
                    .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(context, "${context.packageName}.files", file))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (runCatching { context.startActivity(send.setPackage(CLAUDE_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("گزارش", markdown))
        val opened = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CLAUDE_WEB)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        Toast.makeText(
            context,
            if (opened) "گزارش کپی شد؛ در گفتگوی تازهٔ Claude بچسبانید" else "گزارش کپی شد",
            Toast.LENGTH_LONG,
        ).show()
    }

    private const val CLAUDE_PACKAGE = "com.anthropic.claude"
    private const val CLAUDE_WEB = "https://claude.ai/new"

    fun sharePdf(context: Context, text: String, fileName: String) {
        val file = writeCache(context, fileName) { writePdf(context, text, it) }
        shareFile(context, file, "application/pdf", "اشتراک PDF گزارش")
    }

    fun save(context: Context, uri: Uri, write: (OutputStream) -> Unit) {
        val ok = runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use(write) }.isSuccess
        Toast.makeText(context, if (ok) "فایل ذخیره شد" else "ذخیرهٔ فایل ممکن نشد", Toast.LENGTH_SHORT).show()
    }

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 40

    /** A4 pages, right-to-left, in the app's Vazirmatn font. */
    fun writePdf(context: Context, text: String, out: OutputStream) {
        val layout = layout(context, text)
        val doc = PdfDocument()
        try {
            pages(layout).forEachIndexed { i, lines ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, i + 1).create())
                drawPage(page.canvas, layout, lines)
                doc.finishPage(page)
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    fun layout(context: Context, text: String): StaticLayout {
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11f
            typeface = ResourcesCompat.getFont(context, R.font.vazirmatn_regular)
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, PAGE_WIDTH - 2 * MARGIN)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
            .setLineSpacing(3f, 1f)
            .build()
    }

    /** Line ranges that fit on one page each. */
    fun pages(layout: StaticLayout): List<IntRange> = buildList {
        val usable = PAGE_HEIGHT - 2 * MARGIN
        var line = 0
        while (line < layout.lineCount) {
            val top = layout.getLineTop(line)
            var last = line
            while (last + 1 < layout.lineCount && layout.getLineBottom(last + 1) - top <= usable) last++
            add(line..last)
            line = last + 1
        }
    }

    /** Draws [lines] of [layout] on a page-sized canvas (595 × 842 points). */
    fun drawPage(canvas: Canvas, layout: StaticLayout, lines: IntRange) {
        val top = layout.getLineTop(lines.first)
        canvas.save()
        canvas.translate(MARGIN.toFloat(), (MARGIN - top).toFloat())
        canvas.clipRect(0, top, PAGE_WIDTH - 2 * MARGIN, layout.getLineBottom(lines.last))
        layout.draw(canvas)
        canvas.restore()
    }

    private fun writeCache(context: Context, name: String, write: (OutputStream) -> Unit): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // only the latest export is kept
        return File(dir, name).also { f -> f.outputStream().use(write) }
    }

    private fun shareFile(context: Context, file: File, mime: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun start(context: Context, intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "برنامه‌ای برای اشتراک پیدا نشد", Toast.LENGTH_SHORT).show()
        }
    }

    private const val MAX_SHARE_CHARS = 90_000
}
