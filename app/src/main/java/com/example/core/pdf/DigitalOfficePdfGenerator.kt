package com.example.core.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.data.local.LocalDigitalOfficeDocEntity
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GeneratedPdfResult(
  val file: File,
  val uri: Uri,
)

object DigitalOfficePdfGenerator {

  private fun drawRtlBlock(
    canvas: Canvas,
    text: String,
    paint: TextPaint,
    width: Int,
    xLeft: Float,
    yTop: Float,
    maxBottomY: Float = 770f,
    lineSpacingMultiplier: Float = 1.2f,
  ): Float {
    if (text.isBlank()) return yTop
    val layout =
      StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setTextDirection(TextDirectionHeuristics.RTL)
        .setLineSpacing(3f, lineSpacingMultiplier)
        .build()

    canvas.save()
    canvas.clipRect(xLeft, yTop, xLeft + width, maxBottomY)
    canvas.translate(xLeft, yTop)
    layout.draw(canvas)
    canvas.restore()
    return minOf(maxBottomY, yTop + layout.height)
  }

  fun generatePdf(
    context: Context,
    schoolName: String,
    doc: LocalDigitalOfficeDocEntity,
  ): GeneratedPdfResult {
    val pdfDir = File(context.filesDir, "pdfs").apply { if (!exists()) mkdirs() }
    val safeName = doc.id.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
    val file = File(pdfDir, "dso_${safeName}_v${doc.version}.pdf")

    val pdf = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4 72dpi
    val page = pdf.startPage(pageInfo)
    val canvas: Canvas = page.canvas

    val contentWidth = 515
    val marginX = 40f

    val headerPaint =
      Paint().apply {
        color = Color.rgb(15, 76, 92)
        style = Paint.Style.FILL
      }
    canvas.drawRect(0f, 0f, 595f, 112f, headerPaint)

    val headerTitlePaint =
      TextPaint().apply {
        color = Color.WHITE
        textSize = 18f
        isFakeBoldText = true
      }
    val headerSubPaint =
      TextPaint().apply {
        color = Color.rgb(220, 238, 244)
        textSize = 12f
      }
    var y = drawRtlBlock(canvas, schoolName, headerTitlePaint, contentWidth, marginX, 24f, maxBottomY = 68f)
    drawRtlBlock(
      canvas = canvas,
      text = "المكتب الرقمي — وثيقة رسمية تجريبية (${doc.schoolId})",
      paint = headerSubPaint,
      width = contentWidth,
      xLeft = marginX,
      yTop = maxOf(56f, y + 6f),
      maxBottomY = 104f,
    )

    val metaPaint =
      TextPaint().apply {
        color = Color.DKGRAY
        textSize = 11f
      }
    val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(doc.updatedAtMillis))
    val metaLines =
      buildString {
        appendLine("النوع: ${doc.docType}  |  العدد: ${doc.refNumber.ifBlank { doc.id }}")
        appendLine("الجهة: ${doc.counterparty.ifBlank { "-" }}  |  الحالة: ${doc.trackingStatus}")
        append("التصنيف: ${doc.category}  |  التاريخ: $dateStr  |  الإصدار: v${doc.version}")
      }
    y = drawRtlBlock(canvas, metaLines, metaPaint, contentWidth, marginX, 126f, maxBottomY = 215f)

    val linePaint =
      Paint().apply {
        color = Color.LTGRAY
        strokeWidth = 1.5f
      }
    y += 10f
    canvas.drawLine(marginX, y, marginX + contentWidth, y, linePaint)
    y += 14f

    val docTitlePaint =
      TextPaint().apply {
        color = Color.BLACK
        textSize = 16f
        isFakeBoldText = true
      }
    y = drawRtlBlock(canvas, doc.title, docTitlePaint, contentWidth, marginX, y, maxBottomY = 300f)

    val bodyPaint =
      TextPaint().apply {
        color = Color.rgb(30, 41, 59)
        textSize = 13f
      }
    drawRtlBlock(
      canvas = canvas,
      text = doc.body,
      paint = bodyPaint,
      width = contentWidth,
      xLeft = marginX,
      yTop = y + 14f,
      maxBottomY = 766f,
      lineSpacingMultiplier = 1.3f,
    )

    canvas.drawLine(marginX, 775f, marginX + contentWidth, 775f, linePaint)
    drawRtlBlock(
      canvas = canvas,
      text = "معرّف التتبع: ${doc.id} | تم التوليد محلياً داخل منصة المدرسة العراقية",
      paint = metaPaint,
      width = contentWidth,
      xLeft = marginX,
      yTop = 786f,
      maxBottomY = 828f,
    )

    pdf.finishPage(page)
    FileOutputStream(file).use { out -> pdf.writeTo(out) }
    pdf.close()

    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    return GeneratedPdfResult(file = file, uri = uri)
  }

  fun buildShareIntent(uri: Uri, title: String): Intent {
    return Intent(Intent.ACTION_SEND).apply {
      type = "application/pdf"
      putExtra(Intent.EXTRA_STREAM, uri)
      putExtra(Intent.EXTRA_SUBJECT, title)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
  }
}
