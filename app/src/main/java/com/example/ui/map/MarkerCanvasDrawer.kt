package com.example.ui.map

import android.content.Context
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.exifinterface.media.ExifInterface
import java.io.File

internal object MarkerCanvasDrawer {

    fun createHomeMarkerDrawable(context: Context): Drawable {
        val density = context.resources.displayMetrics.density
        val bubblePx = (34 * density).toInt()
        val stemW = (7 * density).toInt()
        val stemH = (8 * density).toInt()
        val shadowRadius = 3f * density
        val shadowDy = 1.5f * density
        val shadowPad = (shadowRadius + shadowDy).toInt() + 2

        val bmpW = bubblePx + shadowPad * 2
        val bottomPad = (2 * density).toInt()
        val bmpH = shadowPad + bubblePx + stemH + bottomPad
        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val homeColor = Color.parseColor("#10B981")
        val cx = bmpW / 2f
        val bubbleTop = shadowPad.toFloat()
        val bubbleBottom = bubbleTop + bubblePx
        val bubbleCy = bubbleTop + bubblePx / 2f
        val bubbleR = bubblePx / 2f
        val stemTipY = bubbleBottom + stemH

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            alpha = 40
            maskFilter = BlurMaskFilter(shadowRadius, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawCircle(cx + 1f, bubbleCy + shadowDy + 1f, bubbleR - density, shadowPaint)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, bubbleCy, bubbleR - density, fillPaint)

        val ringWidth = 2.2f * density
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = homeColor
            style = Paint.Style.STROKE
            strokeWidth = ringWidth
        }
        canvas.drawCircle(cx, bubbleCy, bubbleR - ringWidth / 2f - density * 0.5f, ringPaint)

        val stemPath = Path().apply {
            moveTo(cx - stemW / 2f, bubbleBottom - density * 1.5f)
            lineTo(cx + stemW / 2f, bubbleBottom - density * 1.5f)
            lineTo(cx, stemTipY)
            close()
        }
        canvas.drawPath(stemPath, fillPaint)
        val stemBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = homeColor
            style = Paint.Style.STROKE
            strokeWidth = ringWidth * 0.85f
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(stemPath, stemBorderPaint)

        val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = 15f * density
        }
        val fm = emojiPaint.fontMetrics
        val textY = bubbleCy - (fm.ascent + fm.descent) / 2f
        canvas.drawText("🏠", cx, textY, emojiPaint)

        return BitmapDrawable(context.resources, bitmap)
    }

    fun createZoneIcon(context: Context, iconName: String): Drawable {
        val density = context.resources.displayMetrics.density
        val sizePx = (28 * density).toInt()
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        paint.color = Color.parseColor("#10B981")
        paint.style = Paint.Style.FILL
        canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, paint)

        paint.color = Color.WHITE
        canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f - 1.8f * density, paint)

        val emoji = when (iconName.lowercase()) {
            "home" -> "🏠"
            "school" -> "🏫"
            "gym" -> "💪"
            "work" -> "💼"
            "shop" -> "🛒"
            else -> "📍"
        }

        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 13f * density
        val fm = paint.fontMetrics
        val textY = (sizePx / 2f) - (fm.ascent + fm.descent) / 2f
        canvas.drawText(emoji, sizePx / 2f, textY, paint)

        return BitmapDrawable(context.resources, bitmap)
    }

    fun drawTimePill(canvas: Canvas, cx: Float, bubbleTop: Float, density: Float, text: String, isOffline: Boolean) {
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isOffline) Color.parseColor("#991B1B") else Color.parseColor("#121215")
            style = Paint.Style.FILL
            alpha = 235
        }
        val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isOffline) Color.parseColor("#FECACA") else Color.parseColor("#38BDF8")
            textSize = 6.8f * density
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val textWidth = pillTextPaint.measureText(text)
        val pillW = textWidth + 10f * density
        val pillH = 12.5f * density
        val pillLeft = cx - pillW / 2f
        val pillTop = maxOf(1f * density, bubbleTop - pillH - 2.5f * density)
        val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
        canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillPaint)
        val pfm = pillTextPaint.fontMetrics
        val pillTextY = pillTop + pillH / 2f - (pfm.ascent + pfm.descent) / 2f
        canvas.drawText(text, cx, pillTextY, pillTextPaint)
    }

    fun drawLocationDurationPill(canvas: Canvas, cx: Float, stemTipY: Float, density: Float, text: String, isOffline: Boolean) {
        val locPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when {
                isOffline -> Color.parseColor("#1C1917")
                text.startsWith("👣") -> Color.parseColor("#064E3B")
                text.startsWith("🚗") -> Color.parseColor("#78350F")
                text.startsWith("🚲") -> Color.parseColor("#0C4A6E")
                text.startsWith("🚆") -> Color.parseColor("#134E4A")
                else -> Color.parseColor("#121215")
            }
            style = Paint.Style.FILL
            alpha = 235
        }
        val locTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when {
                isOffline -> Color.parseColor("#A8A29E")
                text.startsWith("👣") -> Color.parseColor("#6EE7B7")
                text.startsWith("🚗") -> Color.parseColor("#FDE68A")
                text.startsWith("🚲") -> Color.parseColor("#7DD3FC")
                text.startsWith("🚆") -> Color.parseColor("#5EEAD4")
                else -> Color.parseColor("#E4E4E7")
            }
            textSize = 6.8f * density
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val textWidth = locTextPaint.measureText(text)
        val pillW = textWidth + 10f * density
        val pillH = 12.5f * density
        val pillLeft = cx - pillW / 2f
        val pillTop = stemTipY + 1.5f * density
        val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
        canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, locPillPaint)
        val pfm = locTextPaint.fontMetrics
        val pillTextY = pillTop + pillH / 2f - (pfm.ascent + pfm.descent) / 2f
        canvas.drawText(text, cx, pillTextY, locTextPaint)
    }

    fun drawStem(
        canvas: Canvas, cx: Float, bubbleBottom: Float, stemTipX: Float, stemTipY: Float,
        stemW: Int, ringWidth: Float, parsedColor: Int, density: Float, isOffline: Boolean
    ) {
        val stemPath = Path().apply {
            val stemBaseHalf = stemW / 2f
            moveTo(cx - stemBaseHalf, bubbleBottom - density * 1.5f)
            lineTo(cx + stemBaseHalf, bubbleBottom - density * 1.5f)
            lineTo(stemTipX, stemTipY)
            close()
        }
        val stemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            alpha = if (isOffline) 105 else 255
        }
        canvas.drawPath(stemPath, stemPaint)
        val stemBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = parsedColor
            style = Paint.Style.STROKE
            strokeWidth = ringWidth * 0.85f
            strokeJoin = Paint.Join.ROUND
            alpha = if (isOffline) 105 else 255
        }
        canvas.drawPath(stemPath, stemBorderPaint)
    }

    fun drawPhoto(
        canvas: Canvas, photoPath: String, cx: Float, bubbleCy: Float,
        bubbleR: Float, ringWidth: Float, density: Float, isOffline: Boolean
    ): Boolean {
        return try {
            val file = File(photoPath)
            if (file.exists()) {
                val clipR = bubbleR - ringWidth - density * 0.5f
                val clipSize = (clipR * 2).toInt().coerceAtLeast(1)
                val photoBmp = loadUprightMarkerBitmap(photoPath, clipSize)
                if (photoBmp != null) {
                    val scaledBmp = Bitmap.createScaledBitmap(photoBmp, clipSize, clipSize, true)
                    val shader = BitmapShader(scaledBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.shader = shader
                        alpha = if (isOffline) 105 else 255
                    }
                    canvas.save()
                    canvas.translate(cx - clipR, bubbleCy - clipR)
                    canvas.drawCircle(clipR, clipR, clipR, shaderPaint)
                    canvas.restore()
                    if (scaledBmp != photoBmp) photoBmp.recycle()
                    true
                } else false
            } else false
        } catch (_: Exception) {
            false
        }
    }

    fun drawBatteryBadge(
        canvas: Canvas, cx: Float, bubbleCy: Float, bubbleR: Float,
        batteryPercentage: Int, isCharging: Boolean, density: Float
    ) {
        val badgeRadius = 5.8f * density
        val bx = cx - bubbleR * 0.66f
        val by = bubbleCy + bubbleR * 0.66f
        val battColor = when {
            isCharging -> Color.parseColor("#10B981")
            batteryPercentage <= 20 -> Color.parseColor("#EF4444")
            batteryPercentage <= 50 -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#10B981")
        }
        val battBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#121215")
            style = Paint.Style.FILL
            alpha = 235
        }
        canvas.drawCircle(bx, by, badgeRadius, battBg)
        val battBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = battColor
            style = Paint.Style.STROKE
            strokeWidth = 1.0f * density
        }
        canvas.drawCircle(bx, by, badgeRadius, battBorder)
        val battText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = battColor
            textSize = 5.0f * density
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val label = if (isCharging) "⚡" else "${batteryPercentage}%"
        val bfm = battText.fontMetrics
        val battTextY = by - (bfm.ascent + bfm.descent) / 2f
        canvas.drawText(label, bx, battTextY, battText)
    }

    fun drawActivityBadge(
        canvas: Canvas,
        cx: Float,
        bubbleCy: Float,
        bubbleR: Float,
        emoji: String,
        density: Float
    ) {
        val badgeRadius = 6.5f * density
        val ax = cx + bubbleR * 0.70f
        val ay = bubbleCy - bubbleR * 0.70f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#121215")
            style = Paint.Style.FILL
            alpha = 240
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when (emoji) {
                "👣" -> Color.parseColor("#10B981")
                "🚗" -> Color.parseColor("#F59E0B")
                "🚲" -> Color.parseColor("#06B6D4")
                "🚆" -> Color.parseColor("#14B8A6")
                else -> Color.WHITE
            }
            style = Paint.Style.STROKE
            strokeWidth = 1.4f * density
        }
        canvas.drawCircle(ax, ay, badgeRadius, bgPaint)
        canvas.drawCircle(ax, ay, badgeRadius, borderPaint)

        val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 7f * density
            textAlign = Paint.Align.CENTER
        }
        val efm = emojiPaint.fontMetrics
        val textY = ay - (efm.ascent + efm.descent) / 2f
        canvas.drawText(emoji, ax, textY, emojiPaint)
    }

    private fun loadUprightMarkerBitmap(photoPath: String, targetSize: Int): Bitmap? {
        return try {
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(photoPath, boundsOptions)
            var inSample = 1
            while (boundsOptions.outWidth / inSample / 2 >= targetSize &&
                boundsOptions.outHeight / inSample / 2 >= targetSize
            ) {
                inSample *= 2
            }
            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = inSample }
            val rawBmp = BitmapFactory.decodeFile(photoPath, decodeOptions) ?: return null

            val exif = ExifInterface(photoPath)
            val rotationDegrees = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (rotationDegrees != 0f) {
                val matrix = Matrix().apply { postRotate(rotationDegrees) }
                val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, true)
                rawBmp.recycle()
                rotated
            } else rawBmp
        } catch (_: Exception) {
            null
        }
    }
}
