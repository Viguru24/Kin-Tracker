package com.example.ui

import android.content.Context
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import com.example.ui.map.MarkerCanvasDrawer
import kotlin.math.ceil

/**
 * High-performance map marker renderer with LRU Bitmap caching,
 * orientation correction, photo shaders, and dynamic status badges.
 */
object MapMarkerRenderer {

    private val markerDrawableCache = LruCache<String, Drawable>(100)

    private data class MarkerGeometry(
        val density: Float,
        val bubblePx: Int,
        val bubbleR: Float,
        val stemW: Int,
        val stemH: Int,
        val topBadgePad: Int,
        val timePillHeight: Int,
        val timePillMargin: Int,
        val bmpW: Int,
        val bmpH: Int,
        val cx: Float,
        val bubbleTop: Float,
        val bubbleBottom: Float,
        val bubbleCy: Float,
        val stemTipY: Float,
        val anchorV: Float
    )

    private fun computeMarkerGeometry(
        context: Context,
        isSelected: Boolean,
        relativeTime: String,
        locationDuration: String,
        batteryPercentage: Int,
        weatherEmoji: String,
        showStem: Boolean
    ): MarkerGeometry {
        val density = context.resources.displayMetrics.density
        val bubbleDp = if (isSelected) 48 else 40
        val bubblePx = (bubbleDp * density).toInt()
        val bubbleR = bubblePx / 2f
        val stemW = if (showStem) (6 * density).toInt() else 0
        val stemH = if (showStem) (5 * density).toInt() else 0
        val shadowRadius = 2.5f * density
        val shadowDy = 1.2f * density
        val shadowPad = (shadowRadius + shadowDy).toInt() + 2

        val hasBatteryBadge = batteryPercentage in 0..100
        val hasActivityBadge = locationDuration.startsWith("👣") ||
            locationDuration.startsWith("🚗") ||
            locationDuration.startsWith("🚲") ||
            locationDuration.startsWith("🚆") ||
            weatherEmoji == "👣" || weatherEmoji == "🚗" || weatherEmoji == "🚲" || weatherEmoji == "🚆"

        val battOverhang = if (hasBatteryBadge) {
            ceil(maxOf(0f, 5.8f * density + 1.1f * density - bubbleR * 0.34f).toDouble()).toInt()
        } else 0
        val actOverhang = if (hasActivityBadge) {
            ceil(maxOf(0f, 6.5f * density + 1.4f * density - bubbleR * 0.30f).toDouble()).toInt()
        } else 0

        val sidePad = maxOf(shadowPad, battOverhang, actOverhang)
        val topBadgePad = maxOf(shadowPad, actOverhang)

        val timePillHeight = if (relativeTime.isNotEmpty()) ceil(12.5f * density).toInt() else 0
        val timePillMargin = if (relativeTime.isNotEmpty()) ceil(2.0f * density).toInt() else 0
        val locPillHeight = if (locationDuration.isNotEmpty()) ceil(12.5f * density).toInt() else 0
        val locPillMargin = if (locationDuration.isNotEmpty()) ceil(2.0f * density).toInt() else 0
        val bottomPad = (2 * density).toInt()

        val hasAnyPill = relativeTime.isNotEmpty() || locationDuration.isNotEmpty()
        val rawTopSpace = topBadgePad + timePillHeight + timePillMargin
        val rawBottomSpace = stemH + locPillHeight + locPillMargin + bottomPad
        val effectiveTopSpace = if (!showStem && hasAnyPill) maxOf(rawTopSpace, rawBottomSpace) else rawTopSpace
        val effectiveBottomSpace = if (!showStem && hasAnyPill) maxOf(rawTopSpace, rawBottomSpace) else rawBottomSpace

        val maxPillWidth = maxOf(
            measurePillWidthPx(relativeTime, density),
            measurePillWidthPx(locationDuration, density)
        )
        val bmpW = maxOf(bubblePx + sidePad * 2, maxPillWidth + (4 * density).toInt())
        val bmpH = effectiveTopSpace + bubblePx + effectiveBottomSpace
        val cx = bmpW / 2f
        val bubbleTop = effectiveTopSpace.toFloat()
        val bubbleBottom = bubbleTop + bubblePx
        val bubbleCy = bubbleTop + bubblePx / 2f
        val stemTipY = bubbleBottom + stemH
        val anchorV = if (showStem) (stemTipY / bmpH.toFloat()) else (bubbleCy / bmpH.toFloat())

        return MarkerGeometry(
            density = density,
            bubblePx = bubblePx,
            bubbleR = bubbleR,
            stemW = stemW,
            stemH = stemH,
            topBadgePad = topBadgePad,
            timePillHeight = timePillHeight,
            timePillMargin = timePillMargin,
            bmpW = bmpW,
            bmpH = bmpH,
            cx = cx,
            bubbleTop = bubbleTop,
            bubbleBottom = bubbleBottom,
            bubbleCy = bubbleCy,
            stemTipY = stemTipY,
            anchorV = anchorV.coerceIn(0f, 1f)
        )
    }

    fun getMarkerAnchorV(
        context: Context,
        isSelected: Boolean,
        relativeTime: String = "",
        locationDuration: String = "",
        batteryPercentage: Int = -1,
        weatherEmoji: String = "",
        showStem: Boolean = true
    ): Float = computeMarkerGeometry(
        context = context,
        isSelected = isSelected,
        relativeTime = relativeTime,
        locationDuration = locationDuration,
        batteryPercentage = batteryPercentage,
        weatherEmoji = weatherEmoji,
        showStem = showStem
    ).anchorV

    fun getOrCreateClusterAnchorDot(context: Context): Drawable {
        val cacheKey = "CLUSTER_ANCHOR_DOT"
        markerDrawableCache.get(cacheKey)?.let { return it }
        val density = context.resources.displayMetrics.density
        val sizePx = (11 * density).toInt().coerceAtLeast(6)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val c = sizePx / 2f
        val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawCircle(c, c, c, whitePaint)
        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#10B981")
            style = Paint.Style.FILL
        }
        canvas.drawCircle(c, c, (c - 1.8f * density).coerceAtLeast(1f), corePaint)
        return BitmapDrawable(context.resources, bitmap).also { markerDrawableCache.put(cacheKey, it) }
    }

    fun getOrCreateMarkerDrawable(
        context: Context,
        colorHex: String,
        emoji: String,
        isSelected: Boolean,
        photoPath: String = "",
        weatherEmoji: String = "",
        isOffline: Boolean = false,
        relativeTime: String = "",
        locationDuration: String = "",
        batteryPercentage: Int = -1,
        isCharging: Boolean = false,
        animFrame: Int = 0,
        showStem: Boolean = true
    ): Drawable {
        val cacheKey = "$colorHex|$emoji|$isSelected|$photoPath|$weatherEmoji|$isOffline|$relativeTime|$locationDuration|$batteryPercentage|$isCharging|$animFrame|$showStem"
        markerDrawableCache.get(cacheKey)?.let { return it }

        val drawable = createColoredMarkerDrawable(
            context = context,
            colorHex = colorHex,
            emoji = emoji,
            isSelected = isSelected,
            photoPath = photoPath,
            weatherEmoji = weatherEmoji,
            isOffline = isOffline,
            relativeTime = relativeTime,
            locationDuration = locationDuration,
            batteryPercentage = batteryPercentage,
            isCharging = isCharging,
            showStem = showStem
        )
        markerDrawableCache.put(cacheKey, drawable)
        return drawable
    }

    fun getOrCreateHomeMarkerDrawable(context: Context): Drawable {
        val cacheKey = "HOME_MARKER"
        markerDrawableCache.get(cacheKey)?.let { return it }
        return MarkerCanvasDrawer.createHomeMarkerDrawable(context).also { markerDrawableCache.put(cacheKey, it) }
    }

    fun getOrCreateZoneIcon(context: Context, name: String, iconName: String): Drawable {
        val cacheKey = "ZONE_$name|$iconName"
        markerDrawableCache.get(cacheKey)?.let { return it }
        return MarkerCanvasDrawer.createZoneIcon(context, iconName).also { markerDrawableCache.put(cacheKey, it) }
    }

    private fun measurePillWidthPx(text: String, density: Float): Int {
        if (text.isEmpty()) return 0
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 6.8f * density
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        return ceil((paint.measureText(text) + 10f * density).toDouble()).toInt()
    }

    private fun createColoredMarkerDrawable(
        context: Context,
        colorHex: String,
        emoji: String,
        isSelected: Boolean,
        photoPath: String,
        weatherEmoji: String,
        isOffline: Boolean,
        relativeTime: String,
        locationDuration: String,
        batteryPercentage: Int,
        isCharging: Boolean,
        showStem: Boolean = true
    ): Drawable {
        val geom = computeMarkerGeometry(
            context = context,
            isSelected = isSelected,
            relativeTime = relativeTime,
            locationDuration = locationDuration,
            batteryPercentage = batteryPercentage,
            weatherEmoji = weatherEmoji,
            showStem = showStem
        )
        val density = geom.density
        val bubbleR = geom.bubbleR
        val shadowRadius = 2.5f * density
        val shadowDy = 1.2f * density

        val hasBatteryBadge = batteryPercentage in 0..100
        val activityEmojiToDraw = when {
            locationDuration.startsWith("👣") || weatherEmoji == "👣" -> "👣"
            locationDuration.startsWith("🚗") || weatherEmoji == "🚗" -> "🚗"
            locationDuration.startsWith("🚲") || weatherEmoji == "🚲" -> "🚲"
            locationDuration.startsWith("🚆") || weatherEmoji == "🚆" -> "🚆"
            else -> ""
        }

        val bitmap = Bitmap.createBitmap(geom.bmpW, geom.bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val parsedColor = try {
            Color.parseColor(colorHex)
        } catch (_: Exception) {
            Color.parseColor("#38BDF8")
        }

        val cx = geom.cx
        val bubbleTop = geom.bubbleTop
        val bubbleBottom = geom.bubbleBottom
        val bubbleCy = geom.bubbleCy
        val stemTipY = geom.stemTipY

        if (relativeTime.isNotEmpty()) {
            MarkerCanvasDrawer.drawTimePill(canvas, cx, bubbleTop, density, relativeTime, isOffline)
        }
        if (locationDuration.isNotEmpty()) {
            MarkerCanvasDrawer.drawLocationDurationPill(canvas, cx, stemTipY, density, locationDuration, isOffline)
        }

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            alpha = if (isOffline) 16 else 40
            maskFilter = BlurMaskFilter(shadowRadius, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawCircle(cx + 1f, bubbleCy + shadowDy + 1f, bubbleR - density, shadowPaint)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            alpha = if (isOffline) 105 else 255
        }
        canvas.drawCircle(cx, bubbleCy, bubbleR - density, fillPaint)

        if (isSelected) {
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = parsedColor
                alpha = if (isOffline) 28 else 55
                style = Paint.Style.STROKE
                strokeWidth = 3.0f * density
            }
            canvas.drawCircle(cx, bubbleCy, bubbleR - 0.5f * density, glowPaint)
        }

        val ringWidth = if (isSelected) 2.5f * density else 1.8f * density
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = parsedColor
            style = Paint.Style.STROKE
            strokeWidth = ringWidth
            alpha = if (isOffline) 105 else 255
        }
        canvas.drawCircle(cx, bubbleCy, bubbleR - ringWidth / 2f - density * 0.5f, ringPaint)

        if (showStem && geom.stemH > 0) {
            MarkerCanvasDrawer.drawStem(canvas, cx, bubbleBottom, cx, stemTipY, geom.stemW, ringWidth, parsedColor, density, isOffline)
        }

        val drawnPhoto = if (photoPath.isNotEmpty()) {
            MarkerCanvasDrawer.drawPhoto(canvas, photoPath, cx, bubbleCy, bubbleR, ringWidth, density, isOffline)
        } else false

        if (!drawnPhoto) {
            val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                textSize = (if (isSelected) 16.5f else 12.5f) * density
                typeface = Typeface.DEFAULT
                alpha = if (isOffline) 105 else 255
            }
            val fm = emojiPaint.fontMetrics
            val textY = bubbleCy - (fm.ascent + fm.descent) / 2f
            canvas.drawText(emoji, cx, textY, emojiPaint)
        }

        if (hasBatteryBadge) {
            MarkerCanvasDrawer.drawBatteryBadge(canvas, cx, bubbleCy, bubbleR, batteryPercentage, isCharging, density)
        }
        if (activityEmojiToDraw.isNotEmpty()) {
            MarkerCanvasDrawer.drawActivityBadge(canvas, cx, bubbleCy, bubbleR, activityEmojiToDraw, density)
        }

        return BitmapDrawable(context.resources, bitmap)
    }
}
