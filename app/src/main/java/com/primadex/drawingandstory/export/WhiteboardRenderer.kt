package com.primadex.drawingandstory.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.primadex.drawingandstory.story.IconifyRepository
import com.primadex.drawingandstory.story.IconifySvgParser
import com.primadex.drawingandstory.story.Scene
import com.primadex.drawingandstory.story.Story
import com.primadex.drawingandstory.story.StoryItem
import com.primadex.drawingandstory.story.StrokeFont
import com.primadex.drawingandstory.story.SvgFillLayer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class InkStroke(
    val points: List<PointF>,
    val color: Int,
    val width: Float,
    val fill: Boolean = false,
    val fillLayers: List<SvgFillLayer>? = null,
    val bitmapReveal: Bitmap? = null,
    val revealBounds: RectF? = null,
    val textReveal: TextRevealSpec? = null
) {
    val path: Path = Path().apply {
        if (points.isNotEmpty()) {
            moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
            if (fill) close()
        }
    }
    val length: Float = when {
        fillLayers != null && revealBounds != null -> (revealBounds.width() * 1.4f).coerceAtLeast(80f)
        bitmapReveal != null && revealBounds != null -> (revealBounds.width() * 1.3f).coerceAtLeast(80f)
        textReveal != null -> (textReveal.bounds.width() * 1.3f).coerceAtLeast(60f)
        else -> {
            var total = 0f
            for (i in 1 until points.size) {
                val dx = points[i].x - points[i - 1].x
                val dy = points[i].y - points[i - 1].y
                total += sqrt(dx * dx + dy * dy)
            }
            total
        }
    }
    val bounds: RectF = revealBounds ?: textReveal?.bounds ?: RectF().also { path.computeBounds(it, true) }
}

data class TextRevealSpec(
    val lines: List<String>,
    val startX: Float,
    val startY: Float,
    val textSize: Float,
    val lineHeight: Float,
    val color: Int,
    val alignCenter: Boolean,
    val bounds: RectF
)

class SceneDrawing(val strokes: List<InkStroke>) {
    val totalLength: Float = strokes.sumOf { it.length.toDouble() }.toFloat().coerceAtLeast(1f)
}

/**
 * Builds crisp multicolor Iconify outline-then-color-fill whiteboard strokes
 * across airy multi-slot layouts (3-col-flow, 2x2-grid, 2-panel, hero).
 */
object WhiteboardSceneBuilder {

    private const val INK = 0xFF1E293B.toInt()
    private const val SLATE = 0xFF64748B.toInt()
    private const val PAPER_BG = 0xFFFCFCF9.toInt()

    fun backgroundColor(): Int = PAPER_BG

    fun buildScene(context: Context, scene: Scene, width: Int, height: Int): SceneDrawing {
        val strokes = mutableListOf<InkStroke>()
        for (item in scene.items) {
            strokes.addAll(buildItem(context, item, width, height))
        }
        return SceneDrawing(strokes)
    }

    fun buildItem(context: Context, item: StoryItem, width: Int, height: Int): List<InkStroke> {
        return when (item.type) {
            "text" -> buildText(
                text = item.text.orEmpty(),
                placement = item.placement,
                sizeKey = item.size ?: "md",
                color = parseColor(item.color, INK),
                style = item.style,
                align = item.align,
                width = width,
                height = height
            )
            "icon" -> buildIconifyItem(
                context = context,
                query = item.icon ?: item.label,
                label = item.label,
                placement = item.placement,
                fallbackColor = parseColor(item.color, INK),
                width = width,
                height = height
            )
            "portrait" -> {
                val box = placementBox(item.placement, width, height, 0.58f)
                com.primadex.drawingandstory.story.DomainAssetsRepository.buildPortraitStrokes(
                    context = context,
                    personQuery = item.icon ?: item.label ?: "",
                    targetBox = box,
                    accentColor = parseColor(item.color, 0xFF2563EB.toInt())
                )
            }
            "bioicon" -> buildSvgDataItem(
                svg = com.primadex.drawingandstory.story.DomainAssetsRepository.resolveBioiconSvg(
                    context,
                    item.icon ?: item.label ?: "leaf"
                ),
                placement = item.placement,
                fallbackColor = parseColor(item.color, INK),
                width = width,
                height = height
            )
            "map" -> {
                val box = placementBox(item.placement, width, height, 0.72f)
                com.primadex.drawingandstory.story.DomainAssetsRepository.buildMapStrokes(
                    context = context,
                    regionQuery = item.icon ?: item.label ?: "WORLD",
                    targetBox = box,
                    highlightColor = parseColor(item.color, 0xFF2563EB.toInt())
                )
            }
            "molecule" -> {
                val box = placementBox(item.placement, width, height, 0.62f)
                com.primadex.drawingandstory.story.ChemAndMathRenderers.buildMoleculeStrokes(
                    query = item.text ?: item.icon ?: item.label ?: "glucose",
                    targetBox = box
                )
            }
            "formula" -> {
                val box = placementBox(item.placement, width, height, 0.78f)
                com.primadex.drawingandstory.story.ChemAndMathRenderers.buildFormulaStrokes(
                    context = context,
                    latex = item.text.orEmpty(),
                    targetBox = box,
                    color = parseColor(item.color, INK)
                )
            }
            "timeline" -> {
                val box = placementBox(item.placement, width, height, 0.85f)
                com.primadex.drawingandstory.story.ChemAndMathRenderers.buildTimelineStrokes(
                    spec = item.text.orEmpty(),
                    targetBox = box,
                    accentColor = parseColor(item.color, 0xFF2563EB.toInt())
                )
            }
            "arrow" -> buildArrowItem(
                context = context,
                placement = item.placement,
                color = parseColor(item.color, SLATE),
                width = width,
                height = height
            )
            "grid-dividers" -> buildGridDividers(width, height)
            else -> emptyList()
        }
    }

    private fun parseColor(hex: String?, defaultColor: Int): Int = try {
        if (hex != null && Regex("^#[0-9a-fA-F]{6}$").matches(hex.trim())) Color.parseColor(hex.trim()) else defaultColor
    } catch (_: Exception) {
        defaultColor
    }

    private fun placementBox(placement: String, width: Int, height: Int, scaleFactor: Float = 0.65f): RectF {
        val w = width.toFloat()
        val h = height.toFloat()
        val padX = max(18f, w * 0.045f)
        val padY = max(14f, h * 0.045f)
        val innerW = w - padX * 2f
        val innerH = h - padY * 2f

        return when (placement) {
            "top" -> RectF(padX, padY, padX + innerW, padY + innerH * 0.14f)
            "bottom" -> RectF(padX, h - padY - innerH * 0.13f, padX + innerW, h - padY)

            "left" -> RectF(padX, padY + innerH * 0.18f, padX + innerW * 0.43f, padY + innerH * 0.80f)
            "right" -> RectF(padX + innerW * 0.57f, padY + innerH * 0.18f, padX + innerW, padY + innerH * 0.80f)
            "center-mid" -> RectF(padX + innerW * 0.44f, padY + innerH * 0.36f, padX + innerW * 0.56f, padY + innerH * 0.58f)

            // 3-Column Flow Layout
            "c3-1-icon" -> RectF(padX + innerW * 0.01f, padY + innerH * 0.19f, padX + innerW * 0.27f, padY + innerH * 0.61f)
            "c3-1-cap" -> RectF(padX + innerW * 0.00f, padY + innerH * 0.63f, padX + innerW * 0.28f, padY + innerH * 0.84f)
            "c3-arrow-1" -> RectF(padX + innerW * 0.29f, padY + innerH * 0.32f, padX + innerW * 0.36f, padY + innerH * 0.48f)
            "c3-2-icon" -> RectF(padX + innerW * 0.37f, padY + innerH * 0.19f, padX + innerW * 0.63f, padY + innerH * 0.61f)
            "c3-2-cap" -> RectF(padX + innerW * 0.36f, padY + innerH * 0.63f, padX + innerW * 0.64f, padY + innerH * 0.84f)
            "c3-arrow-2" -> RectF(padX + innerW * 0.64f, padY + innerH * 0.32f, padX + innerW * 0.71f, padY + innerH * 0.48f)
            "c3-3-icon" -> RectF(padX + innerW * 0.73f, padY + innerH * 0.19f, padX + innerW * 0.99f, padY + innerH * 0.61f)
            "c3-3-cap" -> RectF(padX + innerW * 0.72f, padY + innerH * 0.63f, padX + innerW * 1.00f, padY + innerH * 0.84f)

            // 2x2 Quadrant Grid Layout
            "q1-icon" -> RectF(padX + innerW * 0.01f, padY + innerH * 0.19f, padX + innerW * 0.17f, padY + innerH * 0.51f)
            "q1-text" -> RectF(padX + innerW * 0.18f, padY + innerH * 0.19f, padX + innerW * 0.47f, padY + innerH * 0.51f)
            "q2-icon" -> RectF(padX + innerW * 0.53f, padY + innerH * 0.19f, padX + innerW * 0.69f, padY + innerH * 0.51f)
            "q2-text" -> RectF(padX + innerW * 0.70f, padY + innerH * 0.19f, padX + innerW * 0.99f, padY + innerH * 0.51f)
            "q3-icon" -> RectF(padX + innerW * 0.01f, padY + innerH * 0.56f, padX + innerW * 0.17f, padY + innerH * 0.88f)
            "q3-text" -> RectF(padX + innerW * 0.18f, padY + innerH * 0.56f, padX + innerW * 0.47f, padY + innerH * 0.88f)
            "q4-icon" -> RectF(padX + innerW * 0.53f, padY + innerH * 0.56f, padX + innerW * 0.69f, padY + innerH * 0.88f)
            "q4-text" -> RectF(padX + innerW * 0.70f, padY + innerH * 0.56f, padX + innerW * 0.99f, padY + innerH * 0.88f)

            "top-left" -> RectF(padX + innerW * 0.02f, padY + innerH * 0.16f, padX + innerW * 0.48f, padY + innerH * 0.50f)
            "top-right" -> RectF(padX + innerW * 0.52f, padY + innerH * 0.16f, padX + innerW * 0.98f, padY + innerH * 0.50f)
            "bottom-left" -> RectF(padX + innerW * 0.02f, padY + innerH * 0.52f, padX + innerW * 0.48f, padY + innerH * 0.86f)
            "bottom-right" -> RectF(padX + innerW * 0.52f, padY + innerH * 0.52f, padX + innerW * 0.98f, padY + innerH * 0.86f)
            "mid-wide" -> RectF(padX + innerW * 0.04f, padY + innerH * 0.22f, padX + innerW * 0.96f, padY + innerH * 0.78f)

            "full" -> RectF(padX, padY, padX + innerW, padY + innerH)
            else -> {
                val bw = innerW * scaleFactor
                val bh = innerH * scaleFactor
                val bx = (w - bw) / 2f
                val by = (h - bh) / 2f
                RectF(bx, by, bx + bw, by + bh)
            }
        }
    }

    private fun buildIconifyItem(
        context: Context,
        query: String?,
        label: String?,
        placement: String,
        fallbackColor: Int,
        width: Int,
        height: Int
    ): List<InkStroke> {
        val svg = IconifyRepository.resolveIcon(context, query, label)
        return buildSvgDataItem(svg, placement, fallbackColor, width, height)
    }

    private fun buildSvgDataItem(
        svg: com.primadex.drawingandstory.story.IconifySvgData?,
        placement: String,
        fallbackColor: Int,
        width: Int,
        height: Int
    ): List<InkStroke> {
        val box = placementBox(placement, width, height, 0.56f)
        if (svg != null) {
            val parsed = IconifySvgParser.parseToTargetBox(svg, box)
            val result = mutableListOf<InkStroke>()
            result.addAll(parsed.outlineStrokes)
            if (parsed.fillLayers.isNotEmpty()) {
                // Wipe-reveal multicolor fill layers immediately after outlines finish!
                val anchorPt = parsed.outlineStrokes.lastOrNull()?.points?.lastOrNull()
                    ?: PointF(parsed.overallBounds.right, parsed.overallBounds.centerY())
                result.add(
                    InkStroke(
                        points = listOf(PointF(parsed.overallBounds.left, parsed.overallBounds.centerY()), anchorPt),
                        color = fallbackColor,
                        width = 1f,
                        fill = false,
                        fillLayers = parsed.fillLayers,
                        revealBounds = parsed.overallBounds
                    )
                )
            }
            if (result.isNotEmpty()) return result
        }
        return buildFallbackBadge(box, fallbackColor, width)
    }

    private fun buildArrowItem(
        context: Context,
        placement: String,
        color: Int,
        width: Int,
        height: Int
    ): List<InkStroke> {
        val box = placementBox(placement, width, height, 0.25f)
        val cx = box.centerX()
        val cy = box.centerY()
        val r = min(box.width(), box.height()) * 0.42f
        val sw = (width / 1280f * 4.2f).coerceIn(2.2f, 5f)
        return listOf(
            InkStroke(listOf(PointF(cx - r * 0.85f, cy), PointF(cx + r * 0.85f, cy)), color, sw),
            InkStroke(
                listOf(
                    PointF(cx + r * 0.25f, cy - r * 0.48f),
                    PointF(cx + r * 0.85f, cy),
                    PointF(cx + r * 0.25f, cy + r * 0.48f)
                ),
                color,
                sw
            )
        )
    }

    private fun buildGridDividers(width: Int, height: Int): List<InkStroke> {
        val w = width.toFloat()
        val h = height.toFloat()
        val padX = max(18f, w * 0.045f)
        val padY = max(14f, h * 0.045f)
        val innerW = w - padX * 2f
        val innerH = h - padY * 2f
        val midX = padX + innerW * 0.50f
        val midY = padY + innerH * 0.535f
        val lineColor = Color.argb(95, 148, 163, 184)
        val sw = (width / 1280f * 2.4f).coerceAtLeast(1.5f)
        return listOf(
            InkStroke(listOf(PointF(midX, padY + innerH * 0.19f), PointF(midX, padY + innerH * 0.88f)), lineColor, sw),
            InkStroke(listOf(PointF(padX + innerW * 0.03f, midY), PointF(padX + innerW * 0.97f, midY)), lineColor, sw)
        )
    }

    private fun buildFallbackBadge(box: RectF, color: Int, width: Int): List<InkStroke> {
        val cx = box.centerX()
        val cy = box.centerY()
        val r = min(box.width(), box.height()) * 0.36f
        val sw = (width / 1280f * 4f).coerceAtLeast(2.2f)
        val pts = (0..24).map { i ->
            val a = i * 2.0 * PI / 24.0
            PointF(cx + (cos(a) * r).toFloat(), cy + (sin(a) * r).toFloat())
        }
        return listOf(
            InkStroke(pts, color, sw),
            InkStroke(listOf(PointF(cx - r * 0.35f, cy), PointF(cx - r * 0.05f, cy + r * 0.32f), PointF(cx + r * 0.42f, cy - r * 0.3f)), color, sw)
        )
    }

    private fun buildText(
        text: String,
        placement: String,
        sizeKey: String,
        color: Int,
        style: String,
        align: String,
        width: Int,
        height: Int
    ): List<InkStroke> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()

        val box = placementBox(placement, width, height, 0.88f)
        val hasNonAscii = trimmed.any { it.code > 127 }
        if (hasNonAscii) {
            return buildUnicodeTextReveal(trimmed, box, sizeKey, color, align, width, height)
        }

        val clean = trimmed.uppercase()
        val unitScale = min(width / 820f, height / 480f).coerceIn(0.6f, 1.85f)
        var charH = (when (sizeKey) {
            "lg" -> 22f
            "md" -> 16.5f
            "xs" -> 10.5f
            else -> 12.5f
        }) * unitScale

        data class TextLayout(val lines: List<String>, val charW: Float, val gapX: Float, val lineGap: Float, val totalH: Float)

        fun computeLayout(chH: Float): TextLayout {
            val chW = chH * (if (style == "handwritten") 0.56f else 0.60f)
            val gX = chH * (if (style == "bold") 0.26f else 0.22f)
            val lGap = chH * 0.48f
            val maxCols = max(8, ((box.width() - 12f) / (chW + gX)).toInt())
            val words = clean.split(Regex("\\s+"))
            val lines = mutableListOf<String>()
            var cur = ""
            for (w in words) {
                val cand = if (cur.isEmpty()) w else "$cur $w"
                if (cand.length <= maxCols) {
                    cur = cand
                } else {
                    if (cur.isNotEmpty()) lines.add(cur)
                    cur = if (w.length > maxCols) w.take(maxCols) else w
                }
            }
            if (cur.isNotEmpty()) lines.add(cur)
            val totalH = lines.size * chH + max(0, lines.size - 1) * lGap
            return TextLayout(lines, chW, gX, lGap, totalH)
        }

        var layout = computeLayout(charH)
        while (layout.totalH > box.height() - 6f && charH > 8.5f * unitScale) {
            charH *= 0.88f
            layout = computeLayout(charH)
        }

        var baseW = max(1.6f, charH * 0.135f)
        if (style == "bold") baseW *= 1.4f

        val startY = box.top + max(2f, (box.height() - layout.totalH) / 2f)
        val out = mutableListOf<InkStroke>()
        var minBoxX = Float.MAX_VALUE
        var maxBoxX = -Float.MAX_VALUE
        val minBoxY = startY
        val maxBoxY = startY + layout.totalH

        fun jitter(seed: Int, amp: Float): Float = (sin(seed * 12.9898f) * amp)

        layout.lines.forEachIndexed { lineIdx, line ->
            val lineW = line.length * layout.charW + max(0, line.length - 1) * layout.gapX
            val startX = if (align == "left") box.left + 4f else box.left + max(4f, (box.width() - lineW) / 2f)
            val y0 = startY + lineIdx * (charH + layout.lineGap)
            minBoxX = min(minBoxX, startX)
            maxBoxX = max(maxBoxX, startX + lineW)

            if (style == "highlight") {
                val hlY = y0 + charH * 0.54f
                val hlColor = Color.argb(115, 250, 204, 21)
                out.add(InkStroke(listOf(PointF(startX - 6f, hlY), PointF(startX + lineW + 6f, hlY)), hlColor, charH * 1.05f))
            }

            line.forEachIndexed { i, ch ->
                val glyph = StrokeFont.glyphs[ch] ?: return@forEachIndexed
                val x0 = startX + i * (layout.charW + layout.gapX)
                val bounce = if (style == "handwritten") jitter(lineIdx * 40 + i + 1, charH * 0.045f) else 0f

                glyph.forEachIndexed { sIdx, stroke ->
                    val pts = stroke.mapIndexed { pIdx, (gx, gy) ->
                        var px = x0 + gx * layout.charW
                        var py = y0 + gy * charH + bounce
                        if (style == "italic") px += (1f - gy) * charH * 0.24f
                        else if (style == "handwritten") {
                            px += (1f - gy) * charH * 0.07f + jitter((i + 1) * 7 + sIdx * 3 + pIdx, 0.9f)
                            py += jitter((i + 2) * 11 + sIdx * 5 + pIdx, 0.7f)
                        }
                        PointF(px, py)
                    }
                    if (pts.size >= 2) {
                        out.add(InkStroke(pts, color, baseW))
                    }
                }
            }

            if (style == "handwritten" && layout.lines.size == 1) {
                val ulY = y0 + charH + 5f
                out.add(
                    InkStroke(
                        listOf(
                            PointF(startX - 2f, ulY + 1f),
                            PointF(startX + lineW * 0.5f, ulY - 1.2f),
                            PointF(startX + lineW + 2f, ulY + 1f)
                        ),
                        color,
                        max(1.4f, baseW * 0.72f)
                    )
                )
            }
        }

        if (style == "callout" && minBoxX < Float.MAX_VALUE && maxBoxX > minBoxX) {
            val padX = 10f
            val padY = 6f
            val x1 = minBoxX - padX
            val x2 = maxBoxX + padX
            val y1 = minBoxY - padY
            val y2 = maxBoxY + padY
            out.add(
                InkStroke(
                    listOf(PointF(x1, y1), PointF(x2, y1), PointF(x2, y2), PointF(x1, y2), PointF(x1, y1)),
                    color,
                    max(1.8f, baseW * 0.85f)
                )
            )
        }

        return out
    }

    private fun buildUnicodeTextReveal(
        text: String,
        box: RectF,
        sizeKey: String,
        color: Int,
        align: String,
        width: Int,
        height: Int
    ): List<InkStroke> {
        val unitScale = min(width / 820f, height / 480f).coerceIn(0.6f, 1.85f)
        var ts = (when (sizeKey) {
            "lg" -> 26f
            "md" -> 20f
            else -> 15f
        }) * unitScale

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        fun wrap(size: Float): List<String> {
            paint.textSize = size
            val words = text.split(Regex("\\s+"))
            val lines = mutableListOf<String>()
            var cur = ""
            for (w in words) {
                val cand = if (cur.isEmpty()) w else "$cur $w"
                if (paint.measureText(cand) <= box.width() - 12f) {
                    cur = cand
                } else {
                    if (cur.isNotEmpty()) lines.add(cur)
                    cur = w
                }
            }
            if (cur.isNotEmpty()) lines.add(cur)
            return lines
        }

        var lines = wrap(ts)
        while (lines.size * ts * 1.28f > box.height() && ts > 11f * unitScale) {
            ts *= 0.88f
            lines = wrap(ts)
        }
        val lineH = ts * 1.28f
        val totalH = lines.size * lineH
        val startY = box.top + max(0f, (box.height() - totalH) / 2f) + ts
        val centerAlign = align != "left"
        val startX = if (centerAlign) box.centerX() else box.left + 6f

        val spec = TextRevealSpec(
            lines = lines,
            startX = startX,
            startY = startY,
            textSize = ts,
            lineHeight = lineH,
            color = color,
            alignCenter = centerAlign,
            bounds = box
        )
        return listOf(
            InkStroke(
                points = listOf(PointF(box.left, box.centerY()), PointF(box.right, box.centerY())),
                color = color,
                width = 2f,
                textReveal = spec
            )
        )
    }
}

/**
 * Draws progressive whiteboard frames + realistic pen-holding hand.
 */
object WhiteboardDraw {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint().apply {
        color = Color.argb(65, 148, 163, 184)
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    fun drawScene(
        canvas: Canvas,
        drawing: SceneDrawing,
        progress: Float,
        width: Int,
        height: Int,
        drawHand: Boolean = true
    ) {
        canvas.drawColor(WhiteboardSceneBuilder.backgroundColor())
        drawDotGrid(canvas, width, height)

        if (drawing.strokes.isEmpty()) return

        val p = progress.coerceIn(0f, 1f)
        var remaining = drawing.totalLength * p
        var lastPoint: PointF? = null
        var lastColor = 0xFF1E293B.toInt()
        var stillDrawing = false

        for (stroke in drawing.strokes) {
            if (remaining <= 0f) break
            val len = stroke.length
            val localProgress: Float
            val fullyDrawn: Boolean
            if (len <= remaining) {
                localProgress = 1f
                fullyDrawn = true
                remaining -= len
            } else {
                localProgress = (remaining / len).coerceIn(0f, 1f)
                fullyDrawn = false
            }

            when {
                stroke.fillLayers != null && stroke.revealBounds != null -> {
                    val b = stroke.revealBounds
                    canvas.save()
                    if (!fullyDrawn) {
                        canvas.clipRect(b.left - 2f, b.top - 2f, b.left + b.width() * localProgress + 2f, b.bottom + 2f)
                    }
                    for (layer in stroke.fillLayers) {
                        fillPaint.color = layer.color
                        canvas.drawPath(layer.path, fillPaint)
                    }
                    canvas.restore()
                    lastPoint = PointF(b.left + b.width() * localProgress, b.centerY())
                    lastColor = stroke.color
                }
                stroke.bitmapReveal != null && stroke.revealBounds != null -> {
                    val b = stroke.revealBounds
                    val bmp = stroke.bitmapReveal
                    canvas.save()
                    if (!fullyDrawn) {
                        canvas.clipRect(b.left - 2f, b.top - 2f, b.left + b.width() * localProgress + 2f, b.bottom + 2f)
                    }
                    canvas.drawBitmap(bmp, null, b, null)
                    canvas.restore()
                    lastPoint = PointF(b.left + b.width() * localProgress, b.centerY())
                    lastColor = stroke.color
                }
                stroke.textReveal != null -> {
                    val spec = stroke.textReveal
                    val b = spec.bounds
                    canvas.save()
                    if (!fullyDrawn) {
                        canvas.clipRect(b.left - 2f, b.top - 2f, b.left + b.width() * localProgress + 2f, b.bottom + 2f)
                    }
                    textPaint.color = spec.color
                    textPaint.textSize = spec.textSize
                    textPaint.textAlign = if (spec.alignCenter) Paint.Align.CENTER else Paint.Align.LEFT
                    spec.lines.forEachIndexed { idx, line ->
                        canvas.drawText(line, spec.startX, spec.startY + idx * spec.lineHeight, textPaint)
                    }
                    canvas.restore()
                    lastPoint = PointF(b.left + b.width() * localProgress, b.centerY())
                    lastColor = spec.color
                }
                stroke.fill -> {
                    fillPaint.color = stroke.color
                    canvas.drawPath(stroke.path, fillPaint)
                    lastPoint = stroke.points.lastOrNull()
                    lastColor = stroke.color
                }
                else -> {
                    strokePaint.color = stroke.color
                    strokePaint.strokeWidth = stroke.width
                    lastColor = stroke.color
                    if (fullyDrawn) {
                        canvas.drawPath(stroke.path, strokePaint)
                        lastPoint = stroke.points.lastOrNull()
                    } else {
                        val partial = partialStroke(stroke, remaining)
                        if (partial.size >= 2) {
                            val path = Path().apply {
                                moveTo(partial[0].x, partial[0].y)
                                for (i in 1 until partial.size) lineTo(partial[i].x, partial[i].y)
                            }
                            canvas.drawPath(path, strokePaint)
                        }
                        lastPoint = partial.lastOrNull()
                    }
                }
            }

            if (fullyDrawn) {
                stillDrawing = remaining > 0f
            } else {
                remaining = 0f
                stillDrawing = true
                break
            }
        }

        if (drawHand && stillDrawing && p < 1f && lastPoint != null) {
            drawWritingHand(canvas, lastPoint.x, lastPoint.y, lastColor, width, height)
        }
    }

    private fun drawDotGrid(canvas: Canvas, width: Int, height: Int) {
        val step = max(28f, width / 28f)
        val dotR = max(1.2f, width / 750f)
        var x = step
        while (x < width) {
            var y = step
            while (y < height) {
                canvas.drawCircle(x, y, dotR, gridPaint)
                y += step
            }
            x += step
        }
    }

    private fun partialStroke(stroke: InkStroke, amount: Float): List<PointF> {
        val out = mutableListOf<PointF>()
        val pts = stroke.points
        if (pts.isEmpty()) return out
        out.add(pts[0])
        var left = amount
        for (i in 1 until pts.size) {
            val dx = pts[i].x - pts[i - 1].x
            val dy = pts[i].y - pts[i - 1].y
            val seg = sqrt(dx * dx + dy * dy)
            if (seg <= 0f) continue
            if (seg <= left) {
                out.add(pts[i])
                left -= seg
            } else {
                val t = left / seg
                out.add(PointF(pts[i - 1].x + dx * t, pts[i - 1].y + dy * t))
                break
            }
        }
        return out
    }

    private fun drawWritingHand(canvas: Canvas, tipX: Float, tipY: Float, inkColor: Int, width: Int, height: Int) {
        val scale = (min(width, height) / 480f).coerceIn(0.62f, 1.35f)
        canvas.save()
        canvas.translate(tipX, tipY)
        canvas.scale(scale, scale)

        // Cast shadow
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(38, 15, 23, 42)
            style = Paint.Style.FILL
        }
        val shadow = Path().apply {
            moveTo(12f, 16f)
            cubicTo(30f, 4f, 90f, -2f, 142f, 38f)
            cubicTo(174f, 62f, 206f, 106f, 232f, 162f)
            lineTo(140f, 182f)
            cubicTo(104f, 142f, 70f, 116f, 42f, 100f)
            cubicTo(22f, 86f, 10f, 60f, 12f, 16f)
            close()
        }
        canvas.drawPath(shadow, shadowPaint)

        // Curled lower fingers
        val skinBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#9A6548")
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        fun drawFinger(cx: Float, cy: Float, w: Float, h: Float, rotDeg: Float, c1: Int, c2: Int) {
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(rotDeg)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, -h / 2f, 0f, h / 2f, c1, c2, Shader.TileMode.CLAMP)
            }
            val rect = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
            canvas.drawRoundRect(rect, h * 0.48f, h * 0.48f, p)
            canvas.drawRoundRect(rect, h * 0.48f, h * 0.48f, skinBorder)
            canvas.restore()
        }
        drawFinger(56f, 68f, 44f, 17f, 19.5f, Color.parseColor("#E5B392"), Color.parseColor("#C88C69"))
        drawFinger(48f, 52f, 50f, 19f, 16f, Color.parseColor("#ECC0A1"), Color.parseColor("#D19672"))
        drawFinger(38f, 34f, 54f, 20f, 12.6f, Color.parseColor("#F2C8AB"), Color.parseColor("#D79E7A"))

        // Whiteboard marker pen (nib tip at 0,0)
        canvas.save()
        canvas.rotate(-35.5f)
        val nibPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inkColor }
        val nib = Path().apply { moveTo(0f, 0f); lineTo(10f, -3.5f); lineTo(10f, 3.5f); close() }
        canvas.drawPath(nib, nibPaint)

        val collarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, -7f, 0f, 7f, Color.parseColor("#334155"), Color.parseColor("#0F172A"), Shader.TileMode.CLAMP)
        }
        val collar = Path().apply { moveTo(9f, -3.8f); lineTo(28f, -7.2f); lineTo(28f, 7.2f); lineTo(9f, 3.8f); close() }
        canvas.drawPath(collar, collarPaint)
        canvas.drawRect(27f, -7.4f, 35f, 7.4f, nibPaint)

        val barrelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, -8.5f, 0f, 8.5f, Color.WHITE, Color.parseColor("#CBD5E1"), Shader.TileMode.CLAMP)
        }
        val barrelStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            style = Paint.Style.STROKE
            strokeWidth = 1.1f
        }
        val barrelRect = RectF(34f, -8f, 152f, 8f)
        canvas.drawRoundRect(barrelRect, 3f, 3f, barrelPaint)
        canvas.drawRoundRect(barrelRect, 3f, 3f, barrelStroke)
        canvas.drawRect(62f, -3.2f, 114f, 1f, nibPaint)
        canvas.drawRoundRect(RectF(148f, -7.8f, 162f, 7.8f), 4f, 4f, nibPaint)
        canvas.restore()

        // Palm + wrist
        val palmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(30f, -10f, 150f, 120f, Color.parseColor("#F8D5BA"), Color.parseColor("#D9A380"), Shader.TileMode.CLAMP)
        }
        val palm = Path().apply {
            moveTo(64f, -2f)
            cubicTo(96f, -12f, 132f, 4f, 156f, 36f)
            cubicTo(174f, 62f, 186f, 86f, 200f, 114f)
            lineTo(138f, 148f)
            cubicTo(114f, 118f, 86f, 98f, 60f, 84f)
            cubicTo(44f, 74f, 44f, 48f, 52f, 22f)
            close()
        }
        canvas.drawPath(palm, palmPaint)
        canvas.drawPath(palm, skinBorder)

        // Index finger
        val idxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(16f, -24f, 86f, 8f, Color.parseColor("#FAE0CB"), Color.parseColor("#ECC0A1"), Shader.TileMode.CLAMP)
        }
        val idxFinger = Path().apply {
            moveTo(80f, -4f)
            cubicTo(56f, -22f, 34f, -24f, 19f, -15f)
            cubicTo(12f, -10f, 13f, -1f, 21f, 2f)
            cubicTo(36f, 7f, 56f, 4f, 80f, 14f)
            close()
        }
        canvas.drawPath(idxFinger, idxPaint)
        canvas.drawPath(idxFinger, skinBorder)

        // Thumb
        val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(16f, 4f, 96f, 62f, Color.parseColor("#FAE0CB"), Color.parseColor("#E7B897"), Shader.TileMode.CLAMP)
        }
        val thumb = Path().apply {
            moveTo(92f, 48f)
            cubicTo(64f, 46f, 40f, 34f, 24f, 20f)
            cubicTo(16f, 13f, 18f, 3f, 28f, 3f)
            cubicTo(45f, 4f, 68f, 16f, 94f, 24f)
            close()
        }
        canvas.drawPath(thumb, thumbPaint)
        canvas.drawPath(thumb, skinBorder)

        // Sleeve cuff
        val sleevePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(132f, 134f, 220f, 180f, Color.parseColor("#1E293B"), Color.parseColor("#020617"), Shader.TileMode.CLAMP)
        }
        val sleeve = Path().apply {
            moveTo(132f, 134f)
            lineTo(194f, 98f)
            lineTo(246f, 184f)
            lineTo(176f, 224f)
            close()
        }
        canvas.drawPath(sleeve, sleevePaint)
        val cuffPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(135f, 136f, 192f, 102f, cuffPaint)

        canvas.restore()
    }
}

/** Whiteboard animation timeline: scene strokes + timing + writing hand. */
class StoryAnimation(
    context: Context,
    val story: Story,
    val width: Int,
    val height: Int,
    val sceneTotalDurationsUs: List<Long>,
    val sceneDrawDurationsUs: List<Long>
) {
    private val drawings: List<SceneDrawing> = story.scenes.map { WhiteboardSceneBuilder.buildScene(context, it, width, height) }
    val totalDurationUs: Long = sceneTotalDurationsUs.sum()

    fun sceneIndexAt(timeUs: Long): Int {
        var acc = 0L
        for (i in sceneTotalDurationsUs.indices) {
            val d = sceneTotalDurationsUs[i]
            if (timeUs < acc + d) return i
            acc += d
        }
        return (sceneTotalDurationsUs.size - 1).coerceAtLeast(0)
    }

    fun renderFrame(timeUs: Long, bitmap: Bitmap) {
        val canvas = Canvas(bitmap)
        if (drawings.isEmpty()) {
            canvas.drawColor(WhiteboardSceneBuilder.backgroundColor())
            return
        }
        var acc = 0L
        var idx = drawings.size - 1
        var localUs = 0L
        for (i in drawings.indices) {
            val d = sceneTotalDurationsUs.getOrElse(i) { 1L }
            if (timeUs < acc + d) {
                idx = i
                localUs = (timeUs - acc).coerceAtLeast(0L)
                break
            }
            acc += d
        }
        val drawUs = sceneDrawDurationsUs.getOrElse(idx) { 1L }.coerceAtLeast(1L)
        val fastDrawUs = min(drawUs, max(2_200_000L, (drawUs * 0.58f).toLong())).coerceAtMost(5_200_000L)
        val progress = (localUs.toFloat() / fastDrawUs.toFloat()).coerceIn(0f, 1f)
        WhiteboardDraw.drawScene(canvas, drawings[idx], progress, width, height, drawHand = progress < 1f)
    }

    fun renderScene(sceneIdx: Int, progress: Float, bitmap: Bitmap) {
        val canvas = Canvas(bitmap)
        val drawing = drawings.getOrNull(sceneIdx)
        if (drawing == null) {
            canvas.drawColor(WhiteboardSceneBuilder.backgroundColor())
            return
        }
        val p = progress.coerceIn(0f, 1f)
        WhiteboardDraw.drawScene(canvas, drawing, p, width, height, drawHand = p < 1f)
    }
}

object ItemPreviewRenderer {
    fun render(context: Context, item: StoryItem, width: Int = 420, height: Int = 300): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val strokes = WhiteboardSceneBuilder.buildItem(context, item, width, height)
        val drawing = SceneDrawing(strokes)
        WhiteboardDraw.drawScene(canvas, drawing, 1f, width, height, drawHand = false)
        return bmp
    }
}
