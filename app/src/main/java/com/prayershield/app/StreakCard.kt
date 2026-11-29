package com.prayershield.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Renders the current streak into a picture and hands it to the share sheet.
 *
 * Everything is drawn on the device: no account, no upload, and the app still
 * holds no network permission. The image is written to the cache directory and
 * exposed to the chosen app through a private FileProvider grant.
 */
object StreakCard {

    private const val WIDTH = 1080
    private const val HEIGHT = 1350

    private val NAVY = 0xFF0E1B3D.toInt()
    private val NAVY_DEEP = 0xFF1B2A4E.toInt()
    private val IVORY = 0xFFF8F6F1.toInt()
    private val GOLD = 0xFFE3C88F.toInt()
    private val SAGE = 0xFF8FA596.toInt()
    private val MUTED = 0xFF9AA7C0.toInt()

    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)

    fun share(context: Context) {
        val streak = PrayerManager.getCurrentStreak(context)
        val file = File(File(context.cacheDir, "share").apply { mkdirs() }, "prayer-shield-streak.png")
        file.outputStream().use { render(context, streak).compress(Bitmap.CompressFormat.PNG, 100, it) }

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(
                Intent.EXTRA_TEXT,
                if (streak == 1) "A day of prayers, kept. #PrayerShield"
                else "$streak days of prayers, kept. #PrayerShield"
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "Share your streak")
        // LocalContext is an Activity, but stay safe if this is ever called from elsewhere.
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    private fun render(context: Context, streak: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val center = WIDTH / 2f

        canvas.drawRect(
            0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
            Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, HEIGHT.toFloat(), NAVY, NAVY_DEEP, Shader.TileMode.CLAMP)
            }
        )

        val name = PrayerManager.getUserName(context).trim().ifBlank { "Prayer Shield" }
        val today = SimpleDateFormat("EEEE, d MMMM", Locale.US).format(Date())

        canvas.text("PRAYER SHIELD", center, 124f, 30f, GOLD, medium)
        if (name != "Prayer Shield") canvas.text(name, center, 248f, 62f, IVORY, bold)

        canvas.text(streak.toString(), center, 592f, 300f, IVORY, bold)
        canvas.text("DAY STREAK", center, 672f, 38f, GOLD, medium)

        // One bead per prayer, matching the widgets: filled = prayed, hollow = still due.
        val beadPaint = Paint().apply { isAntiAlias = true }
        val gap = 118f
        val firstX = center - gap * 2
        PrayerManager.PRAYERS.forEachIndexed { index, prayer ->
            val x = firstX + gap * index
            if (PrayerManager.isPrayed(context, prayer)) {
                beadPaint.style = Paint.Style.FILL
                beadPaint.color = SAGE
                canvas.drawCircle(x, 806f, 27f, beadPaint)
            } else {
                beadPaint.style = Paint.Style.STROKE
                beadPaint.strokeWidth = 3f
                beadPaint.color = GOLD
                canvas.drawCircle(x, 806f, 27f, beadPaint)
            }
            canvas.text(prayer, x, 878f, 24f, MUTED, regular)
        }

        canvas.drawLine(
            150f, 966f, WIDTH - 150f, 966f,
            Paint().apply {
                isAntiAlias = true
                color = GOLD
                alpha = 70
                strokeWidth = 2f
            }
        )

        canvas.text(today, center, 1046f, 30f, MUTED, regular)
        canvas.text("Every prayer, marked on time", center, 1102f, 30f, MUTED, regular)

        return bitmap
    }

    private fun Canvas.text(
        value: String,
        x: Float,
        baseline: Float,
        size: Float,
        color: Int,
        typeface: Typeface
    ) {
        drawText(
            value, x, baseline,
            Paint().apply {
                isAntiAlias = true
                textSize = size
                this.color = color
                this.typeface = typeface
                textAlign = Paint.Align.CENTER
            }
        )
    }
}
