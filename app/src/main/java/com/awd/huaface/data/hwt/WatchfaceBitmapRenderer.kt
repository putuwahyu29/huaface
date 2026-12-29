package com.awd.huaface.data.hwt

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.awd.huaface.data.model.DialStyle
import com.awd.huaface.data.model.DigitFontStyle
import com.awd.huaface.data.model.HandStyle
import com.awd.huaface.data.model.HwtMetadata
import com.awd.huaface.data.model.ScreenShape
import com.awd.huaface.data.model.WatchComplication
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.WatchfaceDesign
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders:
 * 1. High-resolution `preview/cover.jpg` and `preview/icon_small.jpg` adapting to Round / Square / Band screens.
 * 2. Real compiled Huawei Watch Theme v2 binary (`com.huawei.watchface`) with ARGB8888+RLE sprites
 *    (thumbnail, clean background, live clock digits/colon, rotating hands, and dynamic widget digits).
 */
object WatchfaceBitmapRenderer {

    fun renderPreviewJpeg(
        design: WatchfaceDesign,
        metadata: HwtMetadata,
        model: WatchModel,
        sizePx: Int = model.resolutionPx,
        quality: Int = 92
    ): ByteArray {
        val scale = sizePx.toFloat() / maxOf(model.widthPx, model.heightPx).toFloat()
        val w = (model.widthPx * scale).roundToInt().coerceAtLeast(64)
        val h = (model.heightPx * scale).roundToInt().coerceAtLeast(64)
        val bitmap = renderFullPreviewBitmap(design, metadata, model, w, h)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    /** Backwards-compatible square preview renderer. */
    fun renderBitmap(
        design: WatchfaceDesign,
        metadata: HwtMetadata,
        sizePx: Int = 466
    ): Bitmap = renderFullPreviewBitmap(design, metadata, WatchModel.GT_5_PRO, sizePx, sizePx)

    /**
     * Compiles a real Huawei v2 `com.huawei.watchface` binary containing live dynamic time & complication layers.
     */
    fun compileWatchfaceBinary(
        design: WatchfaceDesign,
        metadata: HwtMetadata,
        model: WatchModel
    ): ByteArray {
        val w = model.widthPx
        val h = model.heightPx
        val cx = w / 2
        val cy = h / 2
        val minDim = min(w, h)
        val accent = design.accentColorHex.toInt()
        val secondary = design.secondaryColorHex.toInt()
        val textColor = design.textColorHex.toInt()
        val complicationColor = design.complicationColorHex.toInt()
        val isBand = model.screenShape == ScreenShape.BAND_CAPSULE
        val isRound = model.screenShape == ScreenShape.ROUND

        // Slot 0 ("001"): picker thumbnail (~56% of watch resolution)
        val thumbW = (w * 0.56f).roundToInt().coerceAtLeast(64)
        val thumbH = (h * 0.56f).roundToInt().coerceAtLeast(64)
        val thumbBmp = renderFullPreviewBitmap(design, metadata, model, thumbW, thumbH)
        val thumbImg = bitmapToRgba(thumbBmp)
        thumbBmp.recycle()

        val builder = HwtBinaryCompiler.FaceBuilder(
            titleEn = metadata.title.ifBlank { "HuaFace" },
            titleCn = metadata.titleCn.ifBlank { metadata.title.ifBlank { "HuaFace" } },
            thumbnail = thumbImg
        )

        // Slot 1 ("002"): clean full-screen background (no static time/hands baked in!)
        val bgBmp = renderBackgroundLayerBitmap(design, metadata, model, w, h)
        val bgRef = builder.addImage(bitmapToRgba(bgBmp))
        bgBmp.recycle()

        builder.addElement(HwtBinaryCompiler.LABEL_BACKGROUND, previewRef = "") {
            singleImage(bgRef, 0, 0, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
        }

        // Dynamic TIME element
        val showDigital = design.dialStyle == DialStyle.DIGITAL_MINIMAL ||
            design.dialStyle == DialStyle.HYBRID_SPORT ||
            isBand
        val showAnalog = !isBand && (
            design.dialStyle == DialStyle.ANALOG_CLASSIC ||
                design.dialStyle == DialStyle.CHRONO_TACTICAL ||
                design.dialStyle == DialStyle.HYBRID_SPORT
            )

        // Pre-compute widget slots so both time and complications share exact non-overlapping bounds
        val supportedComps = buildList {
            if (WatchComplication.DATE in design.enabledComplications) add(WatchComplication.DATE to HwtBinaryCompiler.VAL_DATE)
            if (WatchComplication.STEPS in design.enabledComplications) add(WatchComplication.STEPS to HwtBinaryCompiler.VAL_STEPS)
            if (WatchComplication.HEART_RATE in design.enabledComplications) add(WatchComplication.HEART_RATE to HwtBinaryCompiler.VAL_HEART_RATE)
            if (WatchComplication.BATTERY in design.enabledComplications) add(WatchComplication.BATTERY to HwtBinaryCompiler.VAL_POWER)
            // Cuaca = suhu live (value_type 4 terverifikasi). CALORIES sengaja TIDAK dipetakan:
            // value_type kalori belum terverifikasi, jangan mengarang angka.
            if (WatchComplication.WEATHER in design.enabledComplications) add(WatchComplication.WEATHER to HwtBinaryCompiler.VAL_TEMPERATURE)
        }
        val hasDate = supportedComps.any { it.first == WatchComplication.DATE }
        val otherEntries = supportedComps.filterNot { it.first == WatchComplication.DATE }
        val slotSpecs = computeComplicationSlots(
            w = w,
            h = h,
            shape = model.screenShape,
            hasTitle = design.showTitle && metadata.title.isNotBlank(),
            hasDate = hasDate,
            widgetCount = otherEntries.size
        )

        builder.addElement(HwtBinaryCompiler.LABEL_TIME) {
            if (showDigital) {
                val scale = design.timeScale.coerceIn(0.7f, 1.35f)
                val shiftY = (h * design.timeOffsetY.coerceIn(-0.35f, 0.35f)).roundToInt()

                if (isBand) {
                    val topSafe = slotSpecs.timeTopSafe
                    val bottomSafe = slotSpecs.timeBottomSafe
                    val availH = (bottomSafe - topSafe).coerceAtLeast(60)
                    val digitGap = (h * 0.022f).roundToInt().coerceIn(6, 12)
                    val maxDigitH = ((availH - digitGap) / 2).coerceAtLeast(24)
                    val desiredDigitH = (w * 0.42f * scale).roundToInt().coerceAtLeast(28)
                    val digitH = min(desiredDigitH, maxDigitH)
                    val digitW = (digitH * 0.60f).roundToInt().coerceAtLeast(18)

                    val totalTimeH = digitH * 2 + digitGap
                    val centerStart = topSafe + (availH - totalTimeH) / 2
                    val visualOffset = (h * 0.03f).roundToInt()
                    val hourY = (centerStart + visualOffset + shiftY).coerceIn(topSafe, (bottomSafe - totalTimeH).coerceAtLeast(topSafe))
                    val minY = hourY + digitH + digitGap

                    val hourRefs = (0..9).map { d -> builder.addImage(renderDigitSprite(d.toString(), digitW, digitH, textColor, design.digitFontStyle, design.customFontFileName)) }
                    val minRefs = (0..9).map { d -> builder.addImage(renderDigitSprite(d.toString(), digitW, digitH, accent, design.digitFontStyle, design.customFontFileName)) }
                    combinedDigits(hourRefs, cx, hourY, HwtBinaryCompiler.ALIGN_CENTER, HwtBinaryCompiler.VAL_HOUR, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
                    combinedDigits(minRefs, cx, minY, HwtBinaryCompiler.ALIGN_CENTER, HwtBinaryCompiler.VAL_MINUTE, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
                    combinedDigits(hourRefs, cx, hourY, HwtBinaryCompiler.ALIGN_CENTER, HwtBinaryCompiler.VAL_HOUR, HwtBinaryCompiler.AMBIENT_ONLY)
                    combinedDigits(minRefs, cx, minY, HwtBinaryCompiler.ALIGN_CENTER, HwtBinaryCompiler.VAL_MINUTE, HwtBinaryCompiler.AMBIENT_ONLY)
                } else {
                    val timeSize = (when {
                        design.dialStyle == DialStyle.HYBRID_SPORT -> minDim * 0.17f
                        else -> minDim * 0.23f
                    } * scale).roundToInt().coerceAtLeast(20)

                    val digitW = (timeSize * 0.62f).roundToInt().coerceAtLeast(14)
                    val digitH = (timeSize * 1.12f).roundToInt().coerceAtLeast(22)
                    val digitRefs = (0..9).map { d -> builder.addImage(renderDigitSprite(d.toString(), digitW, digitH, textColor, design.digitFontStyle, design.customFontFileName)) }
                    val colonW = (digitW * 0.36f).roundToInt().coerceAtLeast(8)
                    val colonRef = builder.addImage(renderColonSprite(colonW, digitH, accent))
                    val timeY = (cy - digitH / 2 - if (isRound && design.dialStyle == DialStyle.HYBRID_SPORT) 4 else 0) + shiftY
                    val clampedTimeY = timeY.coerceIn(10, h - digitH - 10)
                    val colonX = cx - colonW / 2
                    val hourX = colonX - 4
                    val minX = colonX + colonW + 4

                    // Normal display
                    combinedDigits(digitRefs, hourX, clampedTimeY, HwtBinaryCompiler.ALIGN_RIGHT, HwtBinaryCompiler.VAL_HOUR, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
                    singleImage(colonRef, colonX, clampedTimeY, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
                    combinedDigits(digitRefs, minX, clampedTimeY, HwtBinaryCompiler.ALIGN_LEFT, HwtBinaryCompiler.VAL_MINUTE, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)

                    // AOD display
                    combinedDigits(digitRefs, hourX, clampedTimeY, HwtBinaryCompiler.ALIGN_RIGHT, HwtBinaryCompiler.VAL_HOUR, HwtBinaryCompiler.AMBIENT_ONLY)
                    singleImage(colonRef, colonX, clampedTimeY, HwtBinaryCompiler.AMBIENT_ONLY)
                    combinedDigits(digitRefs, minX, clampedTimeY, HwtBinaryCompiler.ALIGN_LEFT, HwtBinaryCompiler.VAL_MINUTE, HwtBinaryCompiler.AMBIENT_ONLY)
                }
            }

            if (showAnalog) {
                val radius = minDim / 2f
                val hourLen = (radius * if (design.dialStyle == DialStyle.HYBRID_SPORT) 0.44f else 0.49f).roundToInt()
                val hourWidth = (minDim * if (design.dialStyle == DialStyle.HYBRID_SPORT) 0.026f else 0.032f).roundToInt().coerceAtLeast(6)
                val hourTail = (radius * 0.08f).roundToInt()
                val hourImg = renderHandSprite(hourWidth, hourLen, hourTail, textColor, secondary, design.handStyle)
                val hourRef = builder.addImage(hourImg)
                val hPivotX = hourImg.width / 2
                val hPivotY = hourLen

                val minLen = (radius * if (design.dialStyle == DialStyle.HYBRID_SPORT) 0.66f else 0.72f).roundToInt()
                val minWidth = (minDim * if (design.dialStyle == DialStyle.HYBRID_SPORT) 0.018f else 0.022f).roundToInt().coerceAtLeast(4)
                val minTail = (radius * 0.10f).roundToInt()
                val minImg = renderHandSprite(minWidth, minLen, minTail, accent, textColor, design.handStyle)
                val minRef = builder.addImage(minImg)
                val mPivotX = minImg.width / 2
                val mPivotY = minLen

                hand(hourRef, cx - hPivotX, cy - hPivotY, hourImg.width, hourImg.height, hPivotX, hPivotY, HwtBinaryCompiler.VAL_HOUR_RATIO, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
                hand(minRef, cx - mPivotX, cy - mPivotY, minImg.width, minImg.height, mPivotX, mPivotY, HwtBinaryCompiler.VAL_MINUTE_RATIO, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
                hand(hourRef, cx - hPivotX, cy - hPivotY, hourImg.width, hourImg.height, hPivotX, hPivotY, HwtBinaryCompiler.VAL_HOUR_RATIO, HwtBinaryCompiler.AMBIENT_ONLY)
                hand(minRef, cx - mPivotX, cy - mPivotY, minImg.width, minImg.height, mPivotX, mPivotY, HwtBinaryCompiler.VAL_MINUTE_RATIO, HwtBinaryCompiler.AMBIENT_ONLY)

                // Detik menyapu (smoothSecondHand) tidak mengubah binary: face nyata
                // (DialSwap/Theme Studio) hanya memakai hand_res value_type 154 tanpa
                // field smooth; firmware GT/Band me-render 1 fps dan AOD tanpa detik.
                if (design.showSecondHand) {
                    val secLen = (radius * 0.77f).roundToInt()
                    val secWidth = (minDim * 0.010f).roundToInt().coerceAtLeast(3)
                    val secTail = (radius * 0.15f).roundToInt()
                    val secImg = renderHandSprite(secWidth, secLen, secTail, secondary, secondary, HandStyle.MINIMAL)
                    val secRef = builder.addImage(secImg)
                    hand(secRef, cx - secImg.width / 2, cy - secLen, secImg.width, secImg.height, secImg.width / 2, secLen, HwtBinaryCompiler.VAL_SECOND_RATIO, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
                }
            }
        }

        // Dynamic DATE & WIDGET elements using slot-sized digit sprites
        if (supportedComps.isNotEmpty()) {
            val digitCache = HashMap<Int, List<String>>()
            fun getDigitRefs(targetH: Int): List<String> {
                val safeH = targetH.coerceIn(13, 34)
                return digitCache.getOrPut(safeH) {
                    val safeW = (safeH * 0.62f).roundToInt().coerceAtLeast(9)
                    (0..9).map { d -> builder.addImage(renderDigitSprite(d.toString(), safeW, safeH, complicationColor, design.digitFontStyle, design.customFontFileName)) }
                }
            }

            val dateEntry = supportedComps.firstOrNull { it.first == WatchComplication.DATE }
            val dateSlot = slotSpecs.dateSlot
            if (dateEntry != null && dateSlot != null) {
                val dateDigitH = (dateSlot.halfH * 1.12f).roundToInt()
                val refs = getDigitRefs(dateDigitH)
                val dateDigitY = if (isBand) {
                    dateSlot.cy
                } else {
                    (dateSlot.cy - dateSlot.halfH * 0.80f).roundToInt()
                }
                builder.addElement(HwtBinaryCompiler.LABEL_DATE) {
                    combinedDigits(
                        digitRefs = refs,
                        x = dateSlot.cx,
                        y = dateDigitY,
                        align = HwtBinaryCompiler.ALIGN_CENTER,
                        valueType = dateEntry.second,
                        ambientMode = HwtBinaryCompiler.AMBIENT_NORMAL_ONLY
                    )
                }
            }

            val widgetItems = otherEntries.mapIndexedNotNull { i, pair ->
                slotSpecs.widgetSlots.getOrNull(i)?.let { slot -> Triple(slot, pair.first, pair.second) }
            }
            if (widgetItems.isNotEmpty()) {
                builder.addElement(HwtBinaryCompiler.LABEL_WIDGET) {
                    for ((slot, comp, valueType) in widgetItems) {
                        val dataType = when (comp) {
                            WatchComplication.STEPS -> HwtBinaryCompiler.WIDGET_DATA_STEPS
                            WatchComplication.HEART_RATE -> HwtBinaryCompiler.WIDGET_DATA_HEART_RATE
                            WatchComplication.BATTERY -> HwtBinaryCompiler.WIDGET_DATA_POWER
                            // Cuaca: data_type container belum terverifikasi. Dipakai container
                            // generik 0 (bukan tanpa container) karena firmware GT/Fit/Band
                            // mewajibkan layer widget di dalam Container; value_type suhu (4)
                            // yang menentukan data live-nya. BELUM teruji di jam fisik.
                            else -> HwtBinaryCompiler.WIDGET_DATA_UNKNOWN
                        }
                        val wDigitH = (slot.halfH * 0.96f).roundToInt()
                        val refs = getDigitRefs(wDigitH)
                        // Band firmware aligns Combined_Res closer to vertical center inside Container.
                        val digitY = if (isBand) {
                            (slot.cy - slot.halfH * 0.22f).roundToInt()
                        } else {
                            (slot.cy - slot.halfH * 0.82f).roundToInt()
                        }
                        // Huawei firmware requires every widget layer inside a Container with data_type.
                        container(
                            dataType = dataType,
                            rectX = (slot.cx - slot.halfW).coerceAtLeast(0),
                            rectY = (slot.cy - slot.halfH).coerceAtLeast(0),
                            rectW = slot.halfW * 2,
                            rectH = slot.halfH * 2
                        ) {
                            combinedDigits(
                                digitRefs = refs,
                                x = slot.cx,
                                y = digitY,
                                align = HwtBinaryCompiler.ALIGN_CENTER,
                                valueType = valueType,
                                ambientMode = HwtBinaryCompiler.AMBIENT_NORMAL_ONLY
                            )
                        }
                    }
                }
            }
        }

        val compiled = builder.compile()
        val report = HwtBinaryCompiler.verifyContainer(compiled)
        check(report.ok) { "Compiled watchface failed verification: ${report.problems.joinToString("; ")}" }
        return compiled
    }

    data class SlotBox(val cx: Int, val cy: Int, val halfW: Int, val halfH: Int)

    data class ScreenLayoutSlots(
        val titleY: Float,
        val dateSlot: SlotBox?,
        val widgetSlots: List<SlotBox>,
        val timeTopSafe: Int,
        val timeBottomSafe: Int
    )

    fun computeComplicationSlots(
        w: Int,
        h: Int,
        shape: ScreenShape,
        hasTitle: Boolean,
        hasDate: Boolean,
        widgetCount: Int
    ): ScreenLayoutSlots {
        val cx = w / 2
        val cy = h / 2
        val minDim = min(w, h)
        return when (shape) {
            ScreenShape.BAND_CAPSULE -> {
                val titleY = h * 0.082f
                val dateBox = if (hasDate) {
                    val dateCy = (h * (if (hasTitle) 0.155f else 0.118f)).roundToInt()
                    SlotBox(cx, dateCy, (w * 0.24f).roundToInt(), (h * 0.042f).roundToInt())
                } else null
                val timeTopSafe = when {
                    dateBox != null -> dateBox.cy + dateBox.halfH + (h * 0.048f).roundToInt()
                    hasTitle -> (titleY + h * 0.045f).roundToInt()
                    else -> (h * 0.09f).roundToInt()
                }
                val widgets = when {
                    widgetCount <= 0 -> emptyList()
                    widgetCount == 1 -> listOf(
                        SlotBox(cx, (h * 0.855f).roundToInt(), (w * 0.37f).roundToInt(), (h * 0.062f).roundToInt())
                    )
                    widgetCount == 2 -> listOf(
                        SlotBox((w * 0.28f).roundToInt(), (h * 0.852f).roundToInt(), (w * 0.205f).roundToInt(), (h * 0.058f).roundToInt()),
                        SlotBox((w * 0.72f).roundToInt(), (h * 0.852f).roundToInt(), (w * 0.205f).roundToInt(), (h * 0.058f).roundToInt())
                    )
                    widgetCount == 3 -> listOf(
                        SlotBox((w * 0.28f).roundToInt(), (h * 0.785f).roundToInt(), (w * 0.205f).roundToInt(), (h * 0.052f).roundToInt()),
                        SlotBox((w * 0.72f).roundToInt(), (h * 0.785f).roundToInt(), (w * 0.205f).roundToInt(), (h * 0.052f).roundToInt()),
                        SlotBox(cx, (h * 0.902f).roundToInt(), (w * 0.34f).roundToInt(), (h * 0.048f).roundToInt())
                    )
                    else -> listOf(
                        SlotBox((w * 0.28f).roundToInt(), (h * 0.765f).roundToInt(), (w * 0.205f).roundToInt(), (h * 0.046f).roundToInt()),
                        SlotBox((w * 0.72f).roundToInt(), (h * 0.765f).roundToInt(), (w * 0.205f).roundToInt(), (h * 0.046f).roundToInt()),
                        SlotBox((w * 0.28f).roundToInt(), (h * 0.885f).roundToInt(), (w * 0.205f).roundToInt(), (h * 0.046f).roundToInt()),
                        SlotBox((w * 0.72f).roundToInt(), (h * 0.885f).roundToInt(), (w * 0.205f).roundToInt(), (h * 0.046f).roundToInt())
                    )
                }
                val timeBottomSafe = if (widgets.isNotEmpty()) {
                    widgets.minOf { it.cy - it.halfH } - (h * 0.024f).roundToInt()
                } else {
                    (h * 0.91f).roundToInt()
                }
                ScreenLayoutSlots(titleY, dateBox, widgets, timeTopSafe, timeBottomSafe)
            }
            ScreenShape.ROUNDED_SQUARE -> {
                val hw = (minDim * 0.15f).roundToInt()
                val hh = (minDim * 0.064f).roundToInt()
                val dateBox = if (hasDate) SlotBox(cx, (h * 0.22f).roundToInt(), hw, hh) else null
                val hh4 = (minDim * 0.055f).roundToInt()
                val widgets = if (widgetCount >= 4) listOf(
                    SlotBox((w * 0.28f).roundToInt(), (h * 0.74f).roundToInt(), hw, hh4),
                    SlotBox((w * 0.72f).roundToInt(), (h * 0.74f).roundToInt(), hw, hh4),
                    SlotBox((w * 0.28f).roundToInt(), (h * 0.88f).roundToInt(), hw, hh4),
                    SlotBox((w * 0.72f).roundToInt(), (h * 0.88f).roundToInt(), hw, hh4)
                ) else listOf(
                    SlotBox((w * 0.28f).roundToInt(), (h * 0.77f).roundToInt(), hw, hh),
                    SlotBox((w * 0.72f).roundToInt(), (h * 0.77f).roundToInt(), hw, hh),
                    SlotBox(cx, (h * 0.89f).roundToInt(), hw, hh)
                ).take(widgetCount)
                ScreenLayoutSlots(h * 0.11f, dateBox, widgets, (h * 0.28f).roundToInt(), (h * 0.70f).roundToInt())
            }
            ScreenShape.ROUND -> {
                val r = minDim / 2f
                val hw = (minDim * 0.145f).roundToInt()
                val hh = (minDim * 0.064f).roundToInt()
                val dateBox = if (hasDate) SlotBox(cx, (cy - r * 0.34f).roundToInt(), hw, hh) else null
                val widgets = if (widgetCount >= 4) listOf(
                    SlotBox((cx - r * 0.34f).roundToInt(), (cy + r * 0.28f).roundToInt(), hw, hh),
                    SlotBox((cx + r * 0.34f).roundToInt(), (cy + r * 0.28f).roundToInt(), hw, hh),
                    SlotBox((cx - r * 0.34f).roundToInt(), (cy + r * 0.58f).roundToInt(), hw, hh),
                    SlotBox((cx + r * 0.34f).roundToInt(), (cy + r * 0.58f).roundToInt(), hw, hh)
                ) else listOf(
                    SlotBox((cx - r * 0.34f).roundToInt(), (cy + r * 0.32f).roundToInt(), hw, hh),
                    SlotBox((cx + r * 0.34f).roundToInt(), (cy + r * 0.32f).roundToInt(), hw, hh),
                    SlotBox(cx, (cy + r * 0.58f).roundToInt(), hw, hh)
                ).take(widgetCount)
                ScreenLayoutSlots(cy - r * 0.56f, dateBox, widgets, (cy - r * 0.24f).roundToInt(), (cy + r * 0.24f).roundToInt())
            }
        }
    }

    private fun renderBackgroundLayerBitmap(
        design: WatchfaceDesign,
        metadata: HwtMetadata,
        model: WatchModel,
        w: Int,
        h: Int
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = w / 2f
        val cy = h / 2f
        val minDim = min(w, h).toFloat()
        val radius = minDim / 2f

        clipToScreenShape(canvas, w, h, model.screenShape)

        var drewPhoto = false
        val bgPath = design.customBackgroundPath
        if (!bgPath.isNullOrBlank() && File(bgPath).exists()) {
            val decoded = decodeFileSampled(bgPath, maxOf(w, h) * 2)
            if (decoded != null) {
                try {
                    val dst = photoDestRect(decoded.width, decoded.height, w.toFloat(), h.toFloat(), design)
                    canvas.drawBitmap(decoded, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    drewPhoto = true
                } finally {
                    decoded.recycle()
                }
            }
        }

        if (!drewPhoto) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    design.backgroundPreset.startColorHex.toInt(),
                    design.backgroundPreset.endColorHex.toInt(),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
        }

        val alphaVignette = (design.vignetteStrength.coerceIn(0f, 0.9f) * 230).toInt()
        val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, maxOf(w, h) * 0.56f,
                intArrayOf(
                    Color.argb(if (drewPhoto) (alphaVignette * 0.35f).toInt() else 10, 0, 0, 0),
                    Color.argb(alphaVignette, 5, 8, 13)
                ),
                floatArrayOf(0.42f, 1.0f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vignettePaint)

        val accent = design.accentColorHex.toInt()
        val textColor = design.textColorHex.toInt()

        // Outer ring / frame
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = minDim * if (model.screenShape == ScreenShape.BAND_CAPSULE) 0.008f else 0.012f
            color = accent
            alpha = if (model.screenShape == ScreenShape.BAND_CAPSULE) 125 else 190
        }
        when (model.screenShape) {
            ScreenShape.ROUND -> canvas.drawCircle(cx, cy, radius - minDim * 0.028f, ringPaint)
            ScreenShape.ROUNDED_SQUARE -> {
                val pad = minDim * 0.025f
                val corner = minDim * 0.18f
                canvas.drawRoundRect(RectF(pad, pad, w - pad, h - pad), corner, corner, ringPaint)
            }
            ScreenShape.BAND_CAPSULE -> {
                val pad = minDim * 0.025f
                val corner = minDim * 0.16f
                canvas.drawRoundRect(RectF(pad, pad, w - pad, h - pad), corner, corner, ringPaint)
            }
        }

        // Ticks for round watches
        if (design.showTicks && model.screenShape == ScreenShape.ROUND) {
            val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
            for (i in 0 until 60) {
                val angle = (i * 6.0 - 90.0) * PI / 180.0
                val isHour = i % 5 == 0
                val innerR = radius * if (isHour) 0.80f else 0.87f
                val outerR = radius * 0.92f
                tickPaint.color = if (isHour) textColor else accent
                tickPaint.alpha = if (isHour) 230 else 110
                tickPaint.strokeWidth = minDim * if (isHour) 0.010f else 0.0045f
                canvas.drawLine(
                    (cx + cos(angle) * innerR).toFloat(),
                    (cy + sin(angle) * innerR).toFloat(),
                    (cx + cos(angle) * outerR).toFloat(),
                    (cy + sin(angle) * outerR).toFloat(),
                    tickPaint
                )
            }
        }

        // Chrono subdials decoration (no hands baked in)
        if (design.dialStyle == DialStyle.CHRONO_TACTICAL && model.screenShape == ScreenShape.ROUND) {
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = minDim * 0.008f
                color = accent
                alpha = 130
            }
            canvas.drawCircle(cx - radius * 0.34f, cy, radius * 0.16f, subPaint)
            canvas.drawCircle(cx + radius * 0.34f, cy, radius * 0.16f, subPaint)
        }

        val supported = buildList {
            if (WatchComplication.DATE in design.enabledComplications) add(WatchComplication.DATE)
            if (WatchComplication.STEPS in design.enabledComplications) add(WatchComplication.STEPS)
            if (WatchComplication.HEART_RATE in design.enabledComplications) add(WatchComplication.HEART_RATE)
            if (WatchComplication.BATTERY in design.enabledComplications) add(WatchComplication.BATTERY)
            if (WatchComplication.WEATHER in design.enabledComplications) add(WatchComplication.WEATHER)
            // CALORIES tidak ditampilkan: value_type belum terverifikasi (jangan tampil seolah live).
        }
        val hasDate = WatchComplication.DATE in supported
        val otherComps = supported.filterNot { it == WatchComplication.DATE }
        val slotSpecs = computeComplicationSlots(
            w = w,
            h = h,
            shape = model.screenShape,
            hasTitle = design.showTitle && metadata.title.isNotBlank(),
            hasDate = hasDate,
            widgetCount = otherComps.size
        )

        // Title header label
        if (design.showTitle && metadata.title.isNotBlank()) {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textColor
                alpha = 180
                textSize = minDim * if (model.screenShape == ScreenShape.BAND_CAPSULE) 0.056f else 0.033f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                letterSpacing = 0.06f
            }
            canvas.drawText(metadata.title.take(18).uppercase(), cx, slotSpecs.titleY, titlePaint)
        }

        // Complication background pills + static labels (live numbers drawn dynamically inside Container!)
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(128, 12, 18, 28) }
        fun drawSlotBg(slot: SlotBox, comp: WatchComplication) {
            val hw = slot.halfW.toFloat()
            val hh = slot.halfH.toFloat()
            if (design.showComplicationPills) {
                canvas.drawRoundRect(RectF(slot.cx - hw, slot.cy - hh, slot.cx + hw, slot.cy + hh), hh * 0.65f, hh * 0.65f, pillPaint)
            }
            if (!(model.screenShape == ScreenShape.BAND_CAPSULE && comp == WatchComplication.DATE)) {
                val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accent
                    textSize = (hh * 0.42f).coerceIn(7f, 13f)
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                canvas.drawText(comp.label.take(7).uppercase(), slot.cx.toFloat(), slot.cy + hh * 0.60f, lblPaint)
            }
        }
        if (hasDate && slotSpecs.dateSlot != null) {
            drawSlotBg(slotSpecs.dateSlot, WatchComplication.DATE)
        }
        otherComps.forEachIndexed { idx, comp ->
            slotSpecs.widgetSlots.getOrNull(idx)?.let { slot -> drawSlotBg(slot, comp) }
        }

        return bitmap
    }

    private fun renderFullPreviewBitmap(
        design: WatchfaceDesign,
        metadata: HwtMetadata,
        model: WatchModel,
        w: Int,
        h: Int
    ): Bitmap {
        val bitmap = renderBackgroundLayerBitmap(design, metadata, model, w, h)
        val canvas = Canvas(bitmap)
        val cx = w / 2f
        val cy = h / 2f
        val minDim = min(w, h).toFloat()
        val radius = minDim / 2f
        val accent = design.accentColorHex.toInt()
        val secondary = design.secondaryColorHex.toInt()
        val textColor = design.textColorHex.toInt()
        val complicationColor = design.complicationColorHex.toInt()
        val isBand = model.screenShape == ScreenShape.BAND_CAPSULE
        val scale = design.timeScale.coerceIn(0.7f, 1.35f)
        val shiftY = h * design.timeOffsetY.coerceIn(-0.35f, 0.35f)

        val supported = buildList {
            if (WatchComplication.DATE in design.enabledComplications) add(WatchComplication.DATE)
            if (WatchComplication.STEPS in design.enabledComplications) add(WatchComplication.STEPS)
            if (WatchComplication.HEART_RATE in design.enabledComplications) add(WatchComplication.HEART_RATE)
            if (WatchComplication.BATTERY in design.enabledComplications) add(WatchComplication.BATTERY)
            if (WatchComplication.WEATHER in design.enabledComplications) add(WatchComplication.WEATHER)
            // CALORIES tidak ditampilkan: value_type belum terverifikasi (jangan tampil seolah live).
        }
        val hasDate = WatchComplication.DATE in supported
        val otherComps = supported.filterNot { it == WatchComplication.DATE }
        val slotSpecs = computeComplicationSlots(
            w = w,
            h = h,
            shape = model.screenShape,
            hasTitle = design.showTitle && metadata.title.isNotBlank(),
            hasDate = hasDate,
            widgetCount = otherComps.size
        )

        when {
            isBand -> {
                val topSafe = slotSpecs.timeTopSafe.toFloat()
                val bottomSafe = slotSpecs.timeBottomSafe.toFloat()
                val availH = (bottomSafe - topSafe).coerceAtLeast(60f)
                val digitGap = (h * 0.022f).coerceIn(6f, 12f)
                val maxDigitH = ((availH - digitGap) / 2f).coerceAtLeast(24f)
                val desiredDigitH = (w * 0.42f * scale).coerceAtLeast(28f)
                val digitH = min(desiredDigitH, maxDigitH)
                val totalTimeH = digitH * 2f + digitGap
                val centerStart = topSafe + (availH - totalTimeH) / 2f
                val hourTop = (centerStart + shiftY).coerceIn(topSafe, (bottomSafe - totalTimeH).coerceAtLeast(topSafe))
                val minTop = hourTop + digitH + digitGap

                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textAlign = Paint.Align.CENTER
                    textSize = digitH * 0.88f
                    color = textColor
                    applyDigitStyle(this, design.digitFontStyle, design.customFontFileName)
                }
                val fm = tp.fontMetrics
                canvas.drawText("10", cx, hourTop + (digitH - fm.ascent - fm.descent) / 2f, tp)
                tp.color = accent
                canvas.drawText("08", cx, minTop + (digitH - fm.ascent - fm.descent) / 2f, tp)
            }
            design.dialStyle == DialStyle.DIGITAL_MINIMAL || design.dialStyle == DialStyle.HYBRID_SPORT -> {
                val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = textColor
                    textSize = minDim * 0.21f * scale
                    textAlign = Paint.Align.CENTER
                    applyDigitStyle(this, design.digitFontStyle, design.customFontFileName)
                }
                canvas.drawText("10:08", cx, cy + minDim * 0.045f + shiftY, timePaint)
                if (design.dialStyle == DialStyle.HYBRID_SPORT) {
                    drawHand(canvas, cx, cy, -55.0, radius * 0.44f, minDim * 0.022f, textColor, design.handStyle)
                    drawHand(canvas, cx, cy, 48.0, radius * 0.65f, minDim * 0.015f, accent, design.handStyle)
                    if (design.showSecondHand) {
                        drawHand(canvas, cx, cy, 215.0, radius * 0.72f, minDim * 0.007f, secondary, HandStyle.MINIMAL)
                    }
                }
            }
            else -> {
                drawHand(canvas, cx, cy, -56.0, radius * 0.48f, minDim * 0.028f, textColor, design.handStyle)
                drawHand(canvas, cx, cy, 48.0, radius * 0.70f, minDim * 0.018f, accent, design.handStyle)
                if (design.showSecondHand) {
                    drawHand(canvas, cx, cy, 216.0, radius * 0.76f, minDim * 0.007f, secondary, HandStyle.MINIMAL)
                }
                canvas.drawCircle(cx, cy, minDim * 0.026f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = secondary })
            }
        }

        // Sample complication numbers matching exact binary Container positions
        fun drawSlotValue(slot: SlotBox, comp: WatchComplication) {
            val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = complicationColor
                textSize = (slot.halfH * 0.88f).coerceIn(11f, 24f)
                textAlign = Paint.Align.CENTER
                applyDigitStyle(this, design.digitFontStyle, design.customFontFileName)
            }
            canvas.drawText(comp.sampleValue, slot.cx.toFloat(), slot.cy - slot.halfH * 0.06f, valPaint)
        }
        if (hasDate && slotSpecs.dateSlot != null) {
            drawSlotValue(slotSpecs.dateSlot, WatchComplication.DATE)
        }
        otherComps.forEachIndexed { idx, comp ->
            slotSpecs.widgetSlots.getOrNull(idx)?.let { slot -> drawSlotValue(slot, comp) }
        }

        return bitmap
    }

    private fun clipToScreenShape(canvas: Canvas, w: Int, h: Int, shape: ScreenShape) {
        val path = Path()
        when (shape) {
            ScreenShape.ROUND -> path.addCircle(w / 2f, h / 2f, min(w, h) / 2f, Path.Direction.CW)
            ScreenShape.ROUNDED_SQUARE -> path.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), min(w, h) * 0.19f, min(w, h) * 0.19f, Path.Direction.CW)
            ScreenShape.BAND_CAPSULE -> path.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), min(w, h) * 0.17f, min(w, h) * 0.17f, Path.Direction.CW)
        }
        canvas.clipPath(path)
    }

    /** Typeface + skala horizontal per gaya font angka; dipakai sprite .hwt & preview agar konsisten. */
    internal fun applyDigitStyle(
        paint: Paint,
        style: DigitFontStyle,
        customFontFileName: String? = null
    ) {
        // Font kustom impor pengguna menggantikan gaya font sistem sepenuhnya.
        val customTypeface = CustomFontStore.typefaceFor(customFontFileName)
        if (customTypeface != null) {
            paint.typeface = customTypeface
            paint.textScaleX = 1.0f
            paint.isFakeBoldText = false
            return
        }
        paint.typeface = when (style) {
            DigitFontStyle.MODERN -> Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            DigitFontStyle.ROUNDED -> Typeface.create("sans-serif-rounded", Typeface.BOLD)
                ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            DigitFontStyle.MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            DigitFontStyle.SERIF -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            DigitFontStyle.CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
                ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            DigitFontStyle.LIGHT -> Typeface.create("sans-serif-light", Typeface.NORMAL)
                ?: Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        paint.textScaleX = when (style) {
            DigitFontStyle.CONDENSED -> 0.82f
            DigitFontStyle.MONO -> 0.95f
            DigitFontStyle.ROUNDED -> 1.02f
            else -> 1.0f
        }
        paint.isFakeBoldText = false
    }

    /**
     * Rect tujuan foto latar: center-crop memenuhi layar, lalu zoom 1-3x dan geser
     * -0.5..0.5 (fraksi ukuran layar), di-clamp agar tepi layar tidak pernah kosong.
     * Rumus sama dipakai WatchfacePreviewCanvas.
     */
    internal fun photoDestRect(
        imgW: Int, imgH: Int, screenW: Float, screenH: Float, design: WatchfaceDesign
    ): RectF {
        val zoom = design.photoZoom.coerceIn(1f, 3f)
        val base = maxOf(screenW / imgW.coerceAtLeast(1), screenH / imgH.coerceAtLeast(1))
        val dw = imgW * base * zoom
        val dh = imgH * base * zoom
        val maxOffX = ((dw - screenW) / 2f).coerceAtLeast(0f)
        val maxOffY = ((dh - screenH) / 2f).coerceAtLeast(0f)
        val offX = (design.photoOffsetX.coerceIn(-0.5f, 0.5f) * screenW).coerceIn(-maxOffX, maxOffX)
        val offY = (design.photoOffsetY.coerceIn(-0.5f, 0.5f) * screenH).coerceIn(-maxOffY, maxOffY)
        val cx = screenW / 2f + offX
        val cy = screenH / 2f + offY
        return RectF(cx - dw / 2f, cy - dh / 2f, cx + dw / 2f, cy + dh / 2f)
    }

    private fun renderDigitSprite(
        text: String, w: Int, h: Int, color: Int,
        style: DigitFontStyle = DigitFontStyle.MODERN,
        customFontFileName: String? = null
    ): HwtBinaryCompiler.RgbaImage {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = h * 0.86f
            textAlign = Paint.Align.CENTER
            applyDigitStyle(this, style, customFontFileName)
        }
        val fm = paint.fontMetrics
        val baseline = (h - fm.ascent - fm.descent) / 2f
        canvas.drawText(text, w / 2f, baseline, paint)
        val img = bitmapToRgba(bmp)
        bmp.recycle()
        return img
    }

    private fun renderColonSprite(w: Int, h: Int, color: Int): HwtBinaryCompiler.RgbaImage {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val r = (min(w, h) * 0.28f).coerceAtLeast(3f)
        canvas.drawCircle(w / 2f, h * 0.34f, r, paint)
        canvas.drawCircle(w / 2f, h * 0.66f, r, paint)
        val img = bitmapToRgba(bmp)
        bmp.recycle()
        return img
    }

    private fun renderHandSprite(
        handWidth: Int,
        lengthAbovePivot: Int,
        tailBelowPivot: Int,
        bodyColor: Int,
        hubColor: Int,
        style: HandStyle = HandStyle.CLASSIC
    ): HwtBinaryCompiler.RgbaImage {
        val widthFactor = when (style) {
            HandStyle.SPORT -> 1.45f
            HandStyle.DAUPHINE -> 1.35f
            HandStyle.MINIMAL -> 0.45f
            HandStyle.CLASSIC -> 1.0f
        }
        val effWidth = (handWidth * widthFactor).coerceAtLeast(2f)
        val pad = 4
        val w = (effWidth + pad * 2).roundToInt().coerceAtLeast(12)
        val h = (lengthAbovePivot + tailBelowPivot).coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = w / 2f
        val pivotY = lengthAbovePivot.toFloat()
        val tipY = pad.toFloat()
        val tailY = (lengthAbovePivot + tailBelowPivot - pad).toFloat()
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bodyColor }
        when (style) {
            HandStyle.CLASSIC, HandStyle.MINIMAL -> {
                val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = bodyColor
                    strokeWidth = effWidth
                    strokeCap = Paint.Cap.ROUND
                }
                val startY = if (style == HandStyle.MINIMAL) tipY
                    else (pad + handWidth / 2f).coerceAtMost(pivotY)
                canvas.drawLine(cx, startY, cx, tailY, linePaint)
            }
            HandStyle.SPORT -> {
                // Badan meruncing ke ujung runcing, ekor pendek lebar.
                val half = effWidth / 2f
                val path = Path().apply {
                    moveTo(cx, tipY)
                    lineTo(cx + half, pivotY - lengthAbovePivot * 0.18f)
                    lineTo(cx + half * 0.55f, tailY)
                    lineTo(cx - half * 0.55f, tailY)
                    lineTo(cx - half, pivotY - lengthAbovePivot * 0.18f)
                    close()
                }
                canvas.drawPath(path, bodyPaint)
            }
            HandStyle.DAUPHINE -> {
                // Belah ketupat berfaset: separuh kanan diberi bayangan.
                val half = effWidth / 2f
                val shoulderY = pivotY - lengthAbovePivot * 0.30f
                val path = Path().apply {
                    moveTo(cx, tipY)
                    lineTo(cx + half, shoulderY)
                    lineTo(cx + half * 0.35f, tailY)
                    lineTo(cx - half * 0.35f, tailY)
                    lineTo(cx - half, shoulderY)
                    close()
                }
                canvas.drawPath(path, bodyPaint)
                val shade = Path().apply {
                    moveTo(cx, tipY)
                    lineTo(cx + half, shoulderY)
                    lineTo(cx + half * 0.35f, tailY)
                    lineTo(cx, tailY)
                    close()
                }
                canvas.drawPath(shade, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(80, 0, 0, 0)
                })
            }
        }
        if (style != HandStyle.MINIMAL) {
            canvas.drawCircle(
                cx, pivotY, (handWidth * 0.85f).coerceAtLeast(4f),
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hubColor }
            )
        } else {
            canvas.drawCircle(
                cx, pivotY, (handWidth * 0.45f).coerceAtLeast(2.5f),
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hubColor }
            )
        }
        val img = bitmapToRgba(bmp)
        bmp.recycle()
        return img
    }

    private fun bitmapToRgba(bitmap: Bitmap): HwtBinaryCompiler.RgbaImage {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return HwtBinaryCompiler.RgbaImage(bitmap.width, bitmap.height, pixels)
    }

    private fun drawHand(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        degreesFromTop: Double,
        length: Float,
        width: Float,
        color: Int,
        style: HandStyle = HandStyle.CLASSIC
    ) {
        val rad = (degreesFromTop - 90.0) * PI / 180.0
        val ux = cos(rad).toFloat()
        val uy = sin(rad).toFloat()
        val px = -uy
        val py = ux
        val tail = length * 0.16f
        when (style) {
            HandStyle.CLASSIC, HandStyle.MINIMAL -> {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    strokeWidth = if (style == HandStyle.MINIMAL) width * 0.45f else width
                    strokeCap = Paint.Cap.ROUND
                }
                val startX = if (style == HandStyle.MINIMAL) cx - ux * tail else cx
                val startY = if (style == HandStyle.MINIMAL) cy - uy * tail else cy
                canvas.drawLine(startX, startY, cx + ux * length, cy + uy * length, paint)
            }
            HandStyle.SPORT, HandStyle.DAUPHINE -> {
                val half = width * if (style == HandStyle.SPORT) 0.72f else 0.68f
                val shoulder = length * if (style == HandStyle.SPORT) 0.82f else 0.70f
                val tailHalf = half * if (style == HandStyle.SPORT) 0.55f else 0.35f
                fun pt(along: Float, side: Float) =
                    (cx + ux * along + px * side) to (cy + uy * along + py * side)
                val tip = pt(length, 0f)
                val rShoulder = pt(shoulder, half)
                val rTail = pt(-tail, tailHalf)
                val lTail = pt(-tail, -tailHalf)
                val lShoulder = pt(shoulder, -half)
                val path = Path().apply {
                    moveTo(tip.first, tip.second)
                    lineTo(rShoulder.first, rShoulder.second)
                    lineTo(rTail.first, rTail.second)
                    lineTo(lTail.first, lTail.second)
                    lineTo(lShoulder.first, lShoulder.second)
                    close()
                }
                canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
                if (style == HandStyle.DAUPHINE) {
                    val shade = Path().apply {
                        moveTo(tip.first, tip.second)
                        lineTo(rShoulder.first, rShoulder.second)
                        lineTo(rTail.first, rTail.second)
                        val cTail = pt(-tail, 0f)
                        lineTo(cTail.first, cTail.second)
                        close()
                    }
                    canvas.drawPath(shade, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.color = Color.argb(80, 0, 0, 0)
                    })
                }
            }
        }
    }

    private fun decodeFileSampled(path: String, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while (w / sample > maxDim || h / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(path, opts)
    }
}
