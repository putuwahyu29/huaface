package com.awd.huaface.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.awd.huaface.data.model.BezelStyle
import com.awd.huaface.data.model.DialStyle
import com.awd.huaface.data.model.HandStyle
import com.awd.huaface.data.model.ScreenShape
import com.awd.huaface.data.model.WatchComplication
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.WatchfaceDesign
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Universal Huawei Watch / Fit / Band preview canvas adapting automatically to:
 * - ROUND (Watch GT 2/3/4/5, Watch 3/4/5, Ultimate)
 * - ROUNDED_SQUARE (Watch Fit 2/3/4)
 * - BAND_CAPSULE (Huawei Band 6–11, Watch Fit 1)
 */
@Composable
fun WatchfacePreviewCanvas(
    design: WatchfaceDesign,
    title: String,
    model: WatchModel,
    modifier: Modifier = Modifier,
    hour: Int = 10,
    minute: Int = 8,
    second: Int = 36,
    isAodMode: Boolean = false,
    showBezel: Boolean = true,
    overridePreviewImagePath: String? = null
) {
    // Daftarkan konteks agar font kustom (filesDir/fonts) bisa dimuat renderer/preview.
    val previewContext = androidx.compose.ui.platform.LocalContext.current
    remember(previewContext) {
        com.awd.huaface.data.hwt.CustomFontStore.init(previewContext)
        true
    }
    val bgBitmap = remember(design.customBackgroundPath, overridePreviewImagePath) {
        val candidate = overridePreviewImagePath ?: design.customBackgroundPath
        if (!candidate.isNullOrBlank() && File(candidate).exists()) {
            try {
                BitmapFactory.decodeFile(candidate)?.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        } else null
    }

    // Detik menyapu: fraksi detik berjalan hanya bila opsi smooth nyala (preview editor);
    // mati/AOD = jarum diam melompat per detik seperti sebelumnya.
    var secondFraction by remember { mutableFloatStateOf(0f) }
    val sweep = design.smoothSecondHand && design.showSecondHand && !isAodMode
    LaunchedEffect(sweep) {
        if (!sweep) { secondFraction = 0f; return@LaunchedEffect }
        val start = System.currentTimeMillis()
        while (true) {
            withFrameMillis { }
            secondFraction = ((System.currentTimeMillis() - start) % 1000L) / 1000f
        }
    }

    Box(modifier = modifier.aspectRatio(1f)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sizeMin = min(size.width, size.height)
            val cx = size.width / 2f
            val cy = size.height / 2f

            when (model.screenShape) {
                ScreenShape.ROUND -> drawRoundWatch(
                    cx, cy, sizeMin, design, title, model, hour, minute, second,
                    isAodMode, showBezel, bgBitmap, overridePreviewImagePath != null, secondFraction
                )
                ScreenShape.ROUNDED_SQUARE, ScreenShape.BAND_CAPSULE -> drawRectangularWatch(
                    cx, cy, sizeMin, design, title, model, hour, minute,
                    isAodMode, showBezel, bgBitmap, overridePreviewImagePath != null
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRectangularWatch(
    cx: Float,
    cy: Float,
    sizeMin: Float,
    design: WatchfaceDesign,
    title: String,
    model: WatchModel,
    hour: Int,
    minute: Int,
    isAodMode: Boolean,
    showBezel: Boolean,
    bgBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    useRawPreview: Boolean
) {
    val isBand = model.screenShape == ScreenShape.BAND_CAPSULE
    val bodyH = sizeMin * 0.92f
    val bodyW = if (isBand) bodyH * (model.widthPx.toFloat() / model.heightPx.toFloat()).coerceIn(0.50f, 0.62f) else bodyH * (model.widthPx.toFloat() / model.heightPx.toFloat()).coerceIn(0.70f, 0.88f)
    val cornerOuter = if (isBand) bodyW * 0.21f else bodyW * 0.22f
    val bezelPad = if (showBezel) sizeMin * 0.040f else 0f
    val scrW = bodyW - bezelPad * 2f
    val scrH = bodyH - bezelPad * 2f
    val scrLeft = cx - scrW / 2f
    val scrTop = cy - scrH / 2f
    val cornerInner = if (isBand) scrW * 0.17f else scrW * 0.19f

    if (showBezel) {
        // Side button / crown
        drawRoundRect(
            color = Color(0xFF4B5563),
            topLeft = Offset(cx + bodyW / 2f - 4f, cy - bodyH * 0.08f),
            size = Size(sizeMin * 0.042f, bodyH * 0.15f),
            cornerRadius = CornerRadius(8f, 8f)
        )
        drawRoundRect(
            brush = Brush.linearGradient(
                listOf(Color(0xFF475569), Color(0xFF1E293B), Color(0xFF64748B))
            ),
            topLeft = Offset(cx - bodyW / 2f, cy - bodyH / 2f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(cornerOuter, cornerOuter)
        )
    }

    val screenPath = Path().apply {
        addRoundRect(
            RoundRect(
                left = scrLeft, top = scrTop, right = scrLeft + scrW, bottom = scrTop + scrH,
                cornerRadius = CornerRadius(cornerInner, cornerInner)
            )
        )
    }

    clipPath(screenPath) {
        if (useRawPreview && bgBitmap != null && !isAodMode) {
            drawImage(
                image = bgBitmap,
                dstOffset = IntOffset(scrLeft.toInt(), scrTop.toInt()),
                dstSize = IntSize(scrW.toInt(), scrH.toInt())
            )
            return@clipPath
        }

        if (isAodMode) {
            drawRect(color = Color.Black, topLeft = Offset(scrLeft, scrTop), size = Size(scrW, scrH))
        } else if (bgBitmap != null) {
            val dst = com.awd.huaface.data.hwt.WatchfaceBitmapRenderer
                .photoDestRect(bgBitmap.width, bgBitmap.height, scrW, scrH, design)
            drawImage(
                image = bgBitmap,
                dstOffset = IntOffset((scrLeft + dst.left).toInt(), (scrTop + dst.top).toInt()),
                dstSize = IntSize(dst.width().toInt(), dst.height().toInt())
            )
        } else {
            drawRect(
                brush = Brush.linearGradient(
                    listOf(Color(design.backgroundPreset.startColorHex), Color(design.backgroundPreset.endColorHex)),
                    start = Offset(scrLeft, scrTop),
                    end = Offset(scrLeft + scrW, scrTop + scrH)
                ),
                topLeft = Offset(scrLeft, scrTop),
                size = Size(scrW, scrH)
            )
        }

        val accent = Color(design.accentColorHex).let { if (isAodMode) it.copy(alpha = 0.55f) else it }
        val textColor = Color(design.textColorHex).let { if (isAodMode) it.copy(alpha = 0.8f) else it }
        val complicationColor = Color(design.complicationColorHex)

        if (!isAodMode || design.showAodRing) {
            val pad = scrW * 0.025f
            drawRoundRect(
                color = accent.copy(alpha = if (isAodMode) 0.35f else 0.50f),
                topLeft = Offset(scrLeft + pad, scrTop + pad),
                size = Size(scrW - pad * 2f, scrH - pad * 2f),
                cornerRadius = CornerRadius(scrW * 0.16f, scrW * 0.16f),
                style = Stroke(width = if (isAodMode) 1.5f else (scrW * 0.009f).coerceAtLeast(1.8f))
            )
        }

        val supported = buildList {
            if (WatchComplication.DATE in design.enabledComplications) add(WatchComplication.DATE)
            if (WatchComplication.STEPS in design.enabledComplications) add(WatchComplication.STEPS)
            if (WatchComplication.HEART_RATE in design.enabledComplications) add(WatchComplication.HEART_RATE)
            if (WatchComplication.BATTERY in design.enabledComplications) add(WatchComplication.BATTERY)
            if (WatchComplication.WEATHER in design.enabledComplications) add(WatchComplication.WEATHER)
            // CALORIES tidak ditampilkan: value_type belum terverifikasi.
        }
        val hasDate = WatchComplication.DATE in supported
        val otherComps = supported.filterNot { it == WatchComplication.DATE }
        val showTitleNow = !isAodMode && design.showTitle && title.isNotBlank()
        val slots = com.awd.huaface.data.hwt.WatchfaceBitmapRenderer.computeComplicationSlots(
            w = scrW.toInt().coerceAtLeast(100),
            h = scrH.toInt().coerceAtLeast(100),
            shape = model.screenShape,
            hasTitle = showTitleNow,
            hasDate = hasDate,
            widgetCount = otherComps.size
        )

        val native = drawContext.canvas.nativeCanvas
        if (showTitleNow) {
            val titlePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(180, (textColor.red * 255).toInt(), (textColor.green * 255).toInt(), (textColor.blue * 255).toInt())
                textSize = scrW * if (isBand) 0.058f else 0.036f
                textAlign = android.graphics.Paint.Align.CENTER
                isFakeBoldText = true
                letterSpacing = 0.06f
            }
            native.drawText(title.take(18).uppercase(), cx, scrTop + slots.titleY, titlePaint)
        }

        val scale = design.timeScale.coerceIn(0.7f, 1.35f)
        val shiftY = scrH * design.timeOffsetY.coerceIn(-0.35f, 0.35f)
        if (isBand) {
            val topSafe = slots.timeTopSafe.toFloat()
            val bottomSafe = slots.timeBottomSafe.toFloat()
            val availH = (bottomSafe - topSafe).coerceAtLeast(40f)
            val digitGap = (scrH * 0.022f).coerceIn(3f, 12f)
            val maxDigitH = ((availH - digitGap) / 2f).coerceAtLeast(16f)
            val desiredDigitH = (scrW * 0.42f * scale).coerceAtLeast(18f)
            val digitH = min(desiredDigitH, maxDigitH)
            val totalTimeH = digitH * 2f + digitGap
            val centerStart = topSafe + (availH - totalTimeH) / 2f
            val hourTop = (centerStart + shiftY).coerceIn(topSafe, (bottomSafe - totalTimeH).coerceAtLeast(topSafe))
            val minTop = hourTop + digitH + digitGap

            val tp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = digitH * 0.88f
                com.awd.huaface.data.hwt.WatchfaceBitmapRenderer.applyDigitStyle(this, design.digitFontStyle, design.customFontFileName)
                color = android.graphics.Color.argb(if (isAodMode) 200 else 255, (textColor.red * 255).toInt(), (textColor.green * 255).toInt(), (textColor.blue * 255).toInt())
            }
            val fm = tp.fontMetrics
            native.drawText(String.format("%02d", hour), cx, scrTop + hourTop + (digitH - fm.ascent - fm.descent) / 2f, tp)
            tp.color = android.graphics.Color.argb(if (isAodMode) 170 else 245, (accent.red * 255).toInt(), (accent.green * 255).toInt(), (accent.blue * 255).toInt())
            native.drawText(String.format("%02d", minute), cx, scrTop + minTop + (digitH - fm.ascent - fm.descent) / 2f, tp)
        } else {
            val hhPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(if (isAodMode) 200 else 255, (textColor.red * 255).toInt(), (textColor.green * 255).toInt(), (textColor.blue * 255).toInt())
                textSize = scrW * 0.34f * scale
                textAlign = android.graphics.Paint.Align.CENTER
                com.awd.huaface.data.hwt.WatchfaceBitmapRenderer.applyDigitStyle(this, design.digitFontStyle, design.customFontFileName)
            }
            native.drawText(String.format("%02d:%02d", hour, minute), cx, cy + scrH * 0.055f + shiftY, hhPaint)
        }

        if (!isAodMode) {
            fun drawSlot(slot: com.awd.huaface.data.hwt.WatchfaceBitmapRenderer.SlotBox, comp: WatchComplication) {
                val sx = scrLeft + slot.cx
                val sy = scrTop + slot.cy
                val hw = slot.halfW.toFloat()
                val hh = slot.halfH.toFloat()
                if (design.showComplicationPills) {
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.48f),
                        topLeft = Offset(sx - hw, sy - hh),
                        size = Size(hw * 2f, hh * 2f),
                        cornerRadius = CornerRadius(hh * 0.65f, hh * 0.65f)
                    )
                }
                val vPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb(245, (complicationColor.red * 255).toInt(), (complicationColor.green * 255).toInt(), (complicationColor.blue * 255).toInt())
                    textSize = (hh * 0.88f).coerceAtLeast(6f)
                    textAlign = android.graphics.Paint.Align.CENTER
                    com.awd.huaface.data.hwt.WatchfaceBitmapRenderer.applyDigitStyle(this, design.digitFontStyle, design.customFontFileName)
                }
                if (isBand && comp == WatchComplication.DATE) {
                    val fm = vPaint.fontMetrics
                    native.drawText("28", sx, sy - (fm.ascent + fm.descent) / 2f, vPaint)
                } else {
                    val lPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.argb(235, (accent.red * 255).toInt(), (accent.green * 255).toInt(), (accent.blue * 255).toInt())
                        textSize = (hh * 0.42f).coerceAtLeast(4f)
                        textAlign = android.graphics.Paint.Align.CENTER
                        isFakeBoldText = true
                    }
                    native.drawText(comp.sampleValue, sx, sy - hh * 0.08f, vPaint)
                    native.drawText(comp.label.take(7).uppercase(), sx, sy + hh * 0.60f, lPaint)
                }
            }
            if (hasDate && slots.dateSlot != null) {
                drawSlot(slots.dateSlot, WatchComplication.DATE)
            }
            otherComps.forEachIndexed { idx, comp ->
                slots.widgetSlots.getOrNull(idx)?.let { slot -> drawSlot(slot, comp) }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRoundWatch(
    cx: Float,
    cy: Float,
    sizeMin: Float,
    design: WatchfaceDesign,
    title: String,
    model: WatchModel,
    hour: Int,
    minute: Int,
    second: Int,
    isAodMode: Boolean,
    showBezel: Boolean,
    bgBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    useRawPreview: Boolean,
    secondFraction: Float = 0f
) {
    val outerR = sizeMin * 0.46f
    val dialR = if (showBezel) outerR * 0.86f else outerR * 0.96f

    if (showBezel) {
        val crownW = sizeMin * 0.055f
        val crownH = sizeMin * 0.12f
        drawRoundRect(
            color = Color(0xFF4B5563),
            topLeft = Offset(cx + outerR - crownW * 0.35f, cy - crownH * 0.95f),
            size = Size(crownW, crownH),
            cornerRadius = CornerRadius(crownW * 0.4f, crownW * 0.4f)
        )
        drawRoundRect(
            color = Color(0xFF334155),
            topLeft = Offset(cx + outerR - crownW * 0.45f, cy + crownH * 0.35f),
            size = Size(crownW * 0.72f, crownH * 0.65f),
            cornerRadius = CornerRadius(crownW * 0.3f, crownW * 0.3f)
        )

        val bezelBrush = when (model.bezelStyle) {
            BezelStyle.OCTAGONAL -> Brush.sweepGradient(
                listOf(Color(0xFF475569), Color(0xFF1E293B), Color(0xFF64748B), Color(0xFF0F172A), Color(0xFF475569))
            )
            BezelStyle.TACHYMETER -> Brush.linearGradient(
                listOf(Color(0xFF3F4C5D), Color(0xFF161C24), Color(0xFF3F4C5D))
            )
            BezelStyle.CLASSIC -> Brush.sweepGradient(
                listOf(Color(0xFF94A3B8), Color(0xFF334155), Color(0xFFCBD5E1), Color(0xFF1E293B), Color(0xFF94A3B8))
            )
            else -> Brush.linearGradient(listOf(Color(0xFF1F2937), Color(0xFF0B0F17)))
        }

        if (model.bezelStyle == BezelStyle.OCTAGONAL) {
            val octPath = Path().apply {
                for (i in 0 until 8) {
                    val angle = (i * 45.0 - 22.5) * PI / 180.0
                    val px = (cx + cos(angle) * (outerR * 1.02f)).toFloat()
                    val py = (cy + sin(angle) * (outerR * 1.02f)).toFloat()
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            drawPath(octPath, brush = bezelBrush)
            drawPath(octPath, color = Color(0xFF64748B).copy(alpha = 0.35f), style = Stroke(width = 2f))
        } else {
            drawCircle(brush = bezelBrush, radius = outerR, center = Offset(cx, cy))
        }

        drawCircle(color = Color(0xFF05070B), radius = outerR * 0.91f, center = Offset(cx, cy))
        if (model.bezelStyle == BezelStyle.TACHYMETER || model.bezelStyle == BezelStyle.OCTAGONAL) {
            for (i in 0 until 24) {
                val a = (i * 15.0 - 90.0) * PI / 180.0
                val r1 = outerR * 0.90f
                val r2 = outerR * 0.96f
                drawLine(
                    color = Color.White.copy(alpha = if (i % 2 == 0) 0.4f else 0.16f),
                    start = Offset((cx + cos(a) * r1).toFloat(), (cy + sin(a) * r1).toFloat()),
                    end = Offset((cx + cos(a) * r2).toFloat(), (cy + sin(a) * r2).toFloat()),
                    strokeWidth = if (i % 6 == 0) 2.5f else 1.2f
                )
            }
        }
    }

    val screenClip = Path().apply {
        addOval(Rect(cx - dialR, cy - dialR, cx + dialR, cy + dialR))
    }

    clipPath(screenClip) {
        if (useRawPreview && bgBitmap != null && !isAodMode) {
            drawImage(
                image = bgBitmap,
                dstOffset = IntOffset((cx - dialR).toInt(), (cy - dialR).toInt()),
                dstSize = IntSize((dialR * 2).toInt(), (dialR * 2).toInt())
            )
            return@clipPath
        }

        if (isAodMode) {
            drawCircle(color = Color.Black, radius = dialR, center = Offset(cx, cy))
        } else if (bgBitmap != null) {
            val dst = com.awd.huaface.data.hwt.WatchfaceBitmapRenderer
                .photoDestRect(bgBitmap.width, bgBitmap.height, dialR * 2f, dialR * 2f, design)
            drawImage(
                image = bgBitmap,
                dstOffset = IntOffset((cx - dialR + dst.left).toInt(), (cy - dialR + dst.top).toInt()),
                dstSize = IntSize(dst.width().toInt(), dst.height().toInt())
            )
        } else {
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(design.backgroundPreset.startColorHex), Color(design.backgroundPreset.endColorHex)),
                    start = Offset(cx - dialR, cy - dialR),
                    end = Offset(cx + dialR, cy + dialR)
                ),
                topLeft = Offset(cx - dialR, cy - dialR),
                size = Size(dialR * 2f, dialR * 2f)
            )
        }

        if (!isAodMode) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.Transparent, Color(0xFF05080D).copy(alpha = design.vignetteStrength.coerceIn(0f, 0.9f))),
                    center = Offset(cx, cy),
                    radius = dialR
                ),
                radius = dialR,
                center = Offset(cx, cy)
            )
        }

        val accent = Color(design.accentColorHex).let { if (isAodMode) it.copy(alpha = 0.55f) else it }
        val secondary = Color(design.secondaryColorHex).let { if (isAodMode) it.copy(alpha = 0.45f) else it }
        val textColor = Color(design.textColorHex).let { if (isAodMode) it.copy(alpha = 0.78f) else it }
        val complicationColor = Color(design.complicationColorHex)

        if (!isAodMode || design.showAodRing) {
            drawCircle(
                color = accent.copy(alpha = if (isAodMode) 0.35f else 0.7f),
                radius = dialR * 0.955f,
                center = Offset(cx, cy),
                style = Stroke(width = dialR * if (isAodMode) 0.012f else 0.022f)
            )
        }

        if (design.showTicks) {
            for (i in 0 until 60) {
                val isHour = i % 5 == 0
                if (isAodMode && !isHour) continue
                val a = (i * 6.0 - 90.0) * PI / 180.0
                val rIn = dialR * if (isHour) 0.80f else 0.87f
                val rOut = dialR * 0.92f
                drawLine(
                    color = if (isHour) textColor.copy(alpha = if (isAodMode) 0.55f else 0.9f) else accent.copy(alpha = 0.45f),
                    start = Offset((cx + cos(a) * rIn).toFloat(), (cy + sin(a) * rIn).toFloat()),
                    end = Offset((cx + cos(a) * rOut).toFloat(), (cy + sin(a) * rOut).toFloat()),
                    strokeWidth = dialR * if (isHour) 0.022f else 0.009f,
                    cap = StrokeCap.Round
                )
            }
        }

        val native = drawContext.canvas.nativeCanvas
        if (!isAodMode && design.showTitle && title.isNotBlank()) {
            val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(190, (textColor.red * 255).toInt(), (textColor.green * 255).toInt(), (textColor.blue * 255).toInt())
                textSize = dialR * 0.068f
                textAlign = android.graphics.Paint.Align.CENTER
                isFakeBoldText = true
                letterSpacing = 0.07f
            }
            native.drawText(title.take(20).uppercase(), cx, cy - dialR * 0.56f, labelPaint)
        }

        if (design.dialStyle == DialStyle.CHRONO_TACTICAL && !isAodMode) {
            val subR = dialR * 0.19f
            drawCircle(color = accent.copy(alpha = 0.35f), radius = subR, center = Offset(cx - dialR * 0.37f, cy), style = Stroke(width = dialR * 0.014f))
            drawCircle(color = secondary.copy(alpha = 0.35f), radius = subR, center = Offset(cx + dialR * 0.37f, cy), style = Stroke(width = dialR * 0.014f))
        }

        if (design.dialStyle == DialStyle.DIGITAL_MINIMAL || design.dialStyle == DialStyle.HYBRID_SPORT) {
            val scale = design.timeScale.coerceIn(0.7f, 1.35f)
            val shiftY = dialR * 2f * design.timeOffsetY.coerceIn(-0.35f, 0.35f)
            val timePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(if (isAodMode) 200 else 255, (textColor.red * 255).toInt(), (textColor.green * 255).toInt(), (textColor.blue * 255).toInt())
                textSize = dialR * 0.41f * scale
                textAlign = android.graphics.Paint.Align.CENTER
                com.awd.huaface.data.hwt.WatchfaceBitmapRenderer.applyDigitStyle(this, design.digitFontStyle, design.customFontFileName)
            }
            native.drawText(String.format("%02d:%02d", hour, minute), cx, cy + dialR * 0.10f + shiftY, timePaint)
        }

        if (!isAodMode) {
            // Slot sama persis dengan compiler .hwt (termasuk WEATHER; CALORIES
            // dikecualikan karena value_type-nya belum terverifikasi).
            val supported = buildList {
                if (WatchComplication.DATE in design.enabledComplications) add(WatchComplication.DATE)
                if (WatchComplication.STEPS in design.enabledComplications) add(WatchComplication.STEPS)
                if (WatchComplication.HEART_RATE in design.enabledComplications) add(WatchComplication.HEART_RATE)
                if (WatchComplication.BATTERY in design.enabledComplications) add(WatchComplication.BATTERY)
                if (WatchComplication.WEATHER in design.enabledComplications) add(WatchComplication.WEATHER)
            }
            val hasDate = WatchComplication.DATE in supported
            val otherComps = supported.filterNot { it == WatchComplication.DATE }
            val slots = com.awd.huaface.data.hwt.WatchfaceBitmapRenderer.computeComplicationSlots(
                w = (dialR * 2f).toInt().coerceAtLeast(100),
                h = (dialR * 2f).toInt().coerceAtLeast(100),
                shape = model.screenShape,
                hasTitle = design.showTitle && title.isNotBlank(),
                hasDate = hasDate,
                widgetCount = otherComps.size
            )
            fun drawSlot(slot: com.awd.huaface.data.hwt.WatchfaceBitmapRenderer.SlotBox, comp: WatchComplication) {
                val sx = cx - dialR + slot.cx
                val sy = cy - dialR + slot.cy
                val hw = slot.halfW.toFloat()
                val hh = slot.halfH.toFloat()
                if (design.showComplicationPills) {
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.48f),
                        topLeft = Offset(sx - hw, sy - hh),
                        size = Size(hw * 2f, hh * 2f),
                        cornerRadius = CornerRadius(hh * 0.65f, hh * 0.65f)
                    )
                }
                val vPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb(245, (complicationColor.red * 255).toInt(), (complicationColor.green * 255).toInt(), (complicationColor.blue * 255).toInt())
                    textSize = (hh * 0.88f).coerceAtLeast(6f)
                    textAlign = android.graphics.Paint.Align.CENTER
                    com.awd.huaface.data.hwt.WatchfaceBitmapRenderer.applyDigitStyle(this, design.digitFontStyle, design.customFontFileName)
                }
                val lPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb(235, (accent.red * 255).toInt(), (accent.green * 255).toInt(), (accent.blue * 255).toInt())
                    textSize = (hh * 0.42f).coerceAtLeast(4f)
                    textAlign = android.graphics.Paint.Align.CENTER
                    isFakeBoldText = true
                }
                native.drawText(comp.sampleValue, sx, sy - hh * 0.08f, vPaint)
                native.drawText(comp.label.take(7).uppercase(), sx, sy + hh * 0.60f, lPaint)
            }
            if (hasDate && slots.dateSlot != null) drawSlot(slots.dateSlot, WatchComplication.DATE)
            otherComps.forEachIndexed { idx, comp ->
                slots.widgetSlots.getOrNull(idx)?.let { slot -> drawSlot(slot, comp) }
            }
        }

        if (design.dialStyle != DialStyle.DIGITAL_MINIMAL) {
            val hourAngle = (((hour % 12) + minute / 60.0) * 30.0 - 90.0) * PI / 180.0
            val minuteAngle = ((minute + second / 60.0) * 6.0 - 90.0) * PI / 180.0
            val secondAngle = (((second + secondFraction) % 60f) * 6.0 - 90.0) * PI / 180.0
            drawStyledHand(cx, cy, hourAngle, dialR * 0.46f, dialR * 0.052f, textColor, design.handStyle)
            drawStyledHand(cx, cy, minuteAngle, dialR * 0.70f, dialR * 0.034f, accent, design.handStyle)
            if (design.showSecondHand && !isAodMode) {
                drawStyledHand(cx, cy, secondAngle, dialR * 0.78f, dialR * 0.015f, secondary, HandStyle.MINIMAL)
            }
            drawCircle(color = secondary, radius = dialR * 0.048f, center = Offset(cx, cy))
            drawCircle(color = Color.Black, radius = dialR * 0.020f, center = Offset(cx, cy))
        }
    }
}

/** Jarum preview sesuai HandStyle; bentuk sama dengan sprite .hwt di WatchfaceBitmapRenderer. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStyledHand(
    cx: Float, cy: Float, angleRad: Double, length: Float, width: Float,
    color: Color, style: HandStyle
) {
    val ux = cos(angleRad).toFloat()
    val uy = sin(angleRad).toFloat()
    val px = -uy
    val py = ux
    val tail = length * 0.16f
    when (style) {
        HandStyle.CLASSIC, HandStyle.MINIMAL -> {
            val start = if (style == HandStyle.MINIMAL)
                Offset(cx - ux * tail, cy - uy * tail) else Offset(cx, cy)
            drawLine(
                color = color, start = start,
                end = Offset(cx + ux * length, cy + uy * length),
                strokeWidth = if (style == HandStyle.MINIMAL) width * 0.45f else width,
                cap = StrokeCap.Round
            )
        }
        HandStyle.SPORT, HandStyle.DAUPHINE -> {
            val half = width * if (style == HandStyle.SPORT) 0.72f else 0.68f
            val shoulder = length * if (style == HandStyle.SPORT) 0.82f else 0.70f
            val tailHalf = half * if (style == HandStyle.SPORT) 0.55f else 0.35f
            fun pt(along: Float, side: Float) =
                Offset(cx + ux * along + px * side, cy + uy * along + py * side)
            val path = Path().apply {
                val tip = pt(length, 0f); moveTo(tip.x, tip.y)
                val rs = pt(shoulder, half); lineTo(rs.x, rs.y)
                val rt = pt(-tail, tailHalf); lineTo(rt.x, rt.y)
                val lt = pt(-tail, -tailHalf); lineTo(lt.x, lt.y)
                val ls = pt(shoulder, -half); lineTo(ls.x, ls.y)
                close()
            }
            drawPath(path, color = color)
            if (style == HandStyle.DAUPHINE) {
                val shade = Path().apply {
                    val tip = pt(length, 0f); moveTo(tip.x, tip.y)
                    val rs = pt(shoulder, half); lineTo(rs.x, rs.y)
                    val rt = pt(-tail, tailHalf); lineTo(rt.x, rt.y)
                    val ct = pt(-tail, 0f); lineTo(ct.x, ct.y)
                    close()
                }
                drawPath(shade, color = Color.Black.copy(alpha = 0.31f))
            }
        }
    }
}
