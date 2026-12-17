package com.primadex.drawingandstory.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.primadex.drawingandstory.R
import com.primadex.drawingandstory.story.CameraDirective
import com.primadex.drawingandstory.story.IconifyRepository
import com.primadex.drawingandstory.story.IconifySvgParser
import com.primadex.drawingandstory.story.MotionBeat
import com.primadex.drawingandstory.story.Scene
import com.primadex.drawingandstory.story.Story
import com.primadex.drawingandstory.story.StoryItem
import com.primadex.drawingandstory.story.StrokeFont
import com.primadex.drawingandstory.story.SvgFillLayer
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class NumberCounterSpec(
    val startValue: Double = 0.0,
    val endValue: Double,
    val prefix: String = "",
    val suffix: String = "",
    val label: String = "",
    val color: Int,
    val textSize: Float,
    val bounds: RectF
)

data class TocBoardSpec(
    val items: List<String>,
    val doneCount: Int,
    val activeIdx: Int,
    val accentColor: Int,
    val textColor: Int,
    val bounds: RectF
)

data class InkStroke(
    val points: List<PointF>,
    val color: Int,
    val width: Float,
    val fill: Boolean = false,
    val fillLayers: List<SvgFillLayer>? = null,
    val bitmapReveal: Bitmap? = null,
    val revealBounds: RectF? = null,
    val textReveal: TextRevealSpec? = null,
    val counterSpec: NumberCounterSpec? = null,
    val tocSpec: TocBoardSpec? = null,
    val elementId: String? = null,
    val animType: String = "hand_draw"
) {
    val path: Path = Path().apply {
        if (points.isNotEmpty()) {
            moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
            if (fill) close()
        }
    }
    val length: Float = when {
        tocSpec != null -> (tocSpec.bounds.width() * 1.5f).coerceAtLeast(120f)
        counterSpec != null -> (counterSpec.bounds.width() * 1.3f).coerceAtLeast(90f)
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
    val bounds: RectF = revealBounds
        ?: textReveal?.bounds
        ?: counterSpec?.bounds
        ?: tocSpec?.bounds
        ?: RectF().also { path.computeBounds(it, true) }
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

class SceneDrawing(
    val strokes: List<InkStroke>,
    val theme: String = "dot_grid",
    val camera: CameraDirective = CameraDirective(),
    val beats: List<MotionBeat> = emptyList(),
    val narration: String = "",
    @Volatile var segmentTimings: List<TtsSegmentTiming> = emptyList(),
    @Volatile var spokenDurationUs: Long = 0L
) {
    val totalLength: Float = strokes.sumOf { it.length.toDouble() }.toFloat().coerceAtLeast(1f)
    val elementBoundsMap: Map<String, RectF> = buildMap {
        for (s in strokes) {
            val eid = s.elementId?.takeIf { it.isNotBlank() } ?: continue
            val existing = this[eid]
            if (existing == null) {
                this[eid] = RectF(s.bounds)
            } else {
                existing.union(s.bounds)
            }
        }
    }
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

    fun buildScene(context: Context, scene: Scene, width: Int, height: Int, theme: String? = "dot_grid"): SceneDrawing {
        val safeTheme = "dot_grid"
        val strokes = mutableListOf<InkStroke>()
        for (item in scene.items) {
            val built = buildItem(context, item, width, height)
            val safeAnim = item.anim?.takeIf { it.isNotBlank() } ?: "hand_draw"
            val tagged = if (!item.id.isNullOrBlank() || safeAnim != "hand_draw") {
                built.map { s ->
                    s.copy(
                        elementId = item.id ?: s.elementId,
                        animType = safeAnim
                    )
                }
            } else built
            strokes.addAll(tagged)
        }
        return SceneDrawing(
            strokes = strokes,
            theme = safeTheme,
            camera = scene.camera ?: CameraDirective(),
            beats = scene.beats ?: emptyList(),
            narration = scene.narration
        )
    }

    fun buildItem(context: Context, item: StoryItem, width: Int, height: Int): List<InkStroke> {
        return when (item.type) {
            "number" -> buildNumberCounter(
                value = item.numberValue ?: 0.0,
                prefix = item.prefix.orEmpty(),
                suffix = item.suffix.orEmpty(),
                label = item.text.orEmpty(),
                placement = item.placement,
                color = parseColor(item.color, 0xFF2563EB.toInt()),
                width = width,
                height = height
            )
            "toc" -> buildTocBoard(
                rawItems = item.text.orEmpty(),
                meta = item.icon.orEmpty(),
                placement = item.placement,
                accentColor = parseColor(item.color, 0xFF2563EB.toInt()),
                width = width,
                height = height
            )
            "text" -> buildText(
                text = item.text.orEmpty(),
                placement = item.placement,
                sizeKey = item.size ?: "md",
                color = parseColor(item.color, INK),
                style = item.style ?: "marker",
                align = item.align ?: "center",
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
            "photo" -> {
                // Real Wikipedia/Wikimedia photo card (buildings, documents, events, people) with caption
                val query = (item.icon ?: item.label ?: "").trim()
                val caption = (item.label ?: "").trim()
                val hasCaption = caption.isNotEmpty() && item.placement != "mid-wide" && item.placement != "center-mid"
                val baseBox = placementBox(item.placement, width, height, 0.70f)
                val cardBox = if (hasCaption) {
                    RectF(baseBox.left, baseBox.top, baseBox.right, baseBox.bottom - 32f)
                } else baseBox
                val accent = parseColor(item.color, 0xFF2563EB.toInt())
                val card = com.primadex.drawingandstory.story.DomainAssetsRepository.buildPhotoCardStrokes(
                    context = context,
                    query = query,
                    targetBox = cardBox,
                    accentColor = accent
                )
                if (card != null) {
                    if (hasCaption) {
                        val lblBox = RectF(baseBox.left, baseBox.bottom - 28f, baseBox.right, baseBox.bottom + 2f)
                        card + buildUnicodeTextReveal(caption, lblBox, "sm", INK, "center", width, height)
                    } else card
                } else {
                    buildIconifyItem(
                        context = context,
                        query = query.ifBlank { caption },
                        label = caption,
                        placement = item.placement,
                        fallbackColor = accent,
                        width = width,
                        height = height
                    )
                }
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
        val clean = hex?.trim().orEmpty()
        when {
            clean.equals("#F8FAFC", ignoreCase = true) || clean.equals("#FFFFFF", ignoreCase = true) -> INK
            Regex("^#[0-9a-fA-F]{6}$").matches(clean) -> Color.parseColor(clean)
            else -> defaultColor
        }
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
            "bottom" -> RectF(padX + innerW * 0.06f, padY + innerH * 0.72f, padX + innerW * 0.94f, h - padY)

            "left" -> RectF(padX + innerW * 0.03f, padY + innerH * 0.18f, padX + innerW * 0.44f, padY + innerH * 0.71f)
            "right" -> RectF(padX + innerW * 0.56f, padY + innerH * 0.18f, padX + innerW * 0.97f, padY + innerH * 0.71f)
            "center-mid" -> RectF(padX + innerW * 0.44f, padY + innerH * 0.34f, padX + innerW * 0.56f, padY + innerH * 0.54f)

            // Hero Left + 3 Sequential Bullets (yebook / GIGL style)
            "hero-left" -> RectF(padX + innerW * 0.02f, padY + innerH * 0.17f, padX + innerW * 0.43f, padY + innerH * 0.85f)
            "bullet-1" -> RectF(padX + innerW * 0.48f, padY + innerH * 0.18f, padX + innerW * 0.98f, padY + innerH * 0.38f)
            "bullet-2" -> RectF(padX + innerW * 0.48f, padY + innerH * 0.41f, padX + innerW * 0.98f, padY + innerH * 0.61f)
            "bullet-3" -> RectF(padX + innerW * 0.48f, padY + innerH * 0.64f, padX + innerW * 0.98f, padY + innerH * 0.85f)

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
        val box = placementBox(placement, width, height, 0.58f)
        val svg = IconifyRepository.resolveIcon(context, query, label)
        val cleanLabel = label?.trim().orEmpty().take(30)
        if (svg != null) {
            val iconBox = if (cleanLabel.isNotEmpty() && box.height() >= 110f) {
                RectF(box.left, box.top, box.right, box.bottom - box.height() * 0.24f)
            } else box
            val built = buildSvgDataInBox(svg, iconBox, fallbackColor, width)
            if (built.isNotEmpty()) {
                if (cleanLabel.isNotEmpty() && box.height() >= 110f) {
                    val lblBox = RectF(box.left, iconBox.bottom + 4f, box.right, box.bottom)
                    return built + buildUnicodeTextReveal(cleanLabel, lblBox, "sm", INK, "center", width, height)
                }
                return built
            }
        }
        val cardText = cleanLabel.ifBlank { query?.trim().orEmpty().ifBlank { "KEY POINT" } }
        return buildStyledTextCard(box, cardText, fallbackColor, width, height)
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
            val built = buildSvgDataInBox(svg, box, fallbackColor, width)
            if (built.isNotEmpty()) return built
        }
        return buildStyledTextCard(box, "VISUAL", fallbackColor, width, height)
    }

    private fun buildSvgDataInBox(
        svg: com.primadex.drawingandstory.story.IconifySvgData,
        box: RectF,
        fallbackColor: Int,
        width: Int
    ): List<InkStroke> {
        val parsed = IconifySvgParser.parseToTargetBox(svg, box)
        val result = mutableListOf<InkStroke>()
        result.addAll(parsed.outlineStrokes)
        if (parsed.fillLayers.isNotEmpty()) {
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
        return result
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

    private fun buildStyledTextCard(box: RectF, text: String, color: Int, width: Int, height: Int): List<InkStroke> {
        val cardW = min(box.width() * 0.92f, max(220f, width * 0.30f))
        val cardH = min(box.height() * 0.72f, max(78f, height * 0.19f))
        val cx = box.centerX()
        val cy = box.centerY()
        val rect = RectF(cx - cardW / 2f, cy - cardH / 2f, cx + cardW / 2f, cy + cardH / 2f)
        val r = 16f
        val fillPath = Path().apply { addRoundRect(rect, r, r, Path.Direction.CW) }
        val borderPts = listOf(
            PointF(rect.left + r, rect.top),
            PointF(rect.right - r, rect.top),
            PointF(rect.right, rect.top + r),
            PointF(rect.right, rect.bottom - r),
            PointF(rect.right - r, rect.bottom),
            PointF(rect.left + r, rect.bottom),
            PointF(rect.left, rect.bottom - r),
            PointF(rect.left, rect.top + r),
            PointF(rect.left + r, rect.top)
        )
        val sw = (width / 1280f * 3.0f).coerceAtLeast(2.0f)
        val tintFill = Color.argb(26, Color.red(color), Color.green(color), Color.blue(color))
        val out = mutableListOf(
            InkStroke(
                points = borderPts,
                color = color,
                width = 1f,
                fillLayers = listOf(SvgFillLayer(fillPath, tintFill, rect)),
                revealBounds = rect
            ),
            InkStroke(borderPts, color, sw, animType = "pop_scale")
        )
        val innerBox = RectF(rect.left + 12f, rect.top + 8f, rect.right - 12f, rect.bottom - 8f)
        out.addAll(buildUnicodeTextReveal(text.take(42), innerBox, "md", INK, "center", width, height))
        return out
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
        val inkColor = readableInk(color)
        val hasNonAscii = trimmed.any { it.code > 127 }
        if (hasNonAscii) {
            return buildUnicodeTextReveal(trimmed, box, sizeKey, inkColor, align, width, height)
        }

        // StrokeFont has no '&' glyph; convert to readable AND / + so words never disappear
        val clean = trimmed.uppercase()
            .replace(Regex("\\s*&\\s*"), " AND ")
            .replace("&", "+")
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
                // Real highlighter-marker swash behind the text (pastel palette, dark ink stays crisp on top)
                val marker = markerColorFor(text)
                val hlColor = Color.argb(150, Color.red(marker), Color.green(marker), Color.blue(marker))
                val hlY = y0 + charH * 0.55f
                val x0 = startX - 9f
                val x1 = startX + lineW + 11f
                val mid = (x0 + x1) / 2f
                out.add(
                    InkStroke(
                        listOf(
                            PointF(x0, hlY + charH * 0.05f),
                            PointF(mid, hlY - charH * 0.05f),
                            PointF(x1, hlY + charH * 0.03f)
                        ),
                        hlColor,
                        charH * 1.02f
                    )
                )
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
                        out.add(InkStroke(pts, inkColor, baseW))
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
                        inkColor,
                        max(1.4f, baseW * 0.72f)
                    )
                )
            }
        }

        if (style == "callout" && minBoxX < Float.MAX_VALUE && maxBoxX > minBoxX) {
            // Modern whiteboard callout: accent marker bar on the left + hand-drawn underline
            val accent = readableInk(color)
            val x1 = minBoxX - 12f
            val x2 = maxBoxX + 10f
            val y1 = minBoxY - 5f
            val y2 = maxBoxY + 7f
            out.add(
                InkStroke(
                    listOf(PointF(x1, y1), PointF(x1, y2)),
                    accent,
                    max(4.2f, baseW * 1.9f)
                )
            )
            out.add(
                InkStroke(
                    listOf(
                        PointF(x1 + 7f, y2 + 2.5f),
                        PointF((x1 + x2) / 2f, y2 - 0.5f),
                        PointF(x2, y2 + 1.5f)
                    ),
                    accent,
                    max(2.0f, baseW * 0.9f)
                )
            )
        }

        return out
    }

    /** Ensures text color has strong contrast on the white whiteboard background (>= ~4.5:1). */
    private fun readableInk(color: Int): Int {
        fun lin(c: Int): Float {
            val f = c / 255f
            return if (f <= 0.03928f) f / 12.92f else ((f + 0.055f) / 1.055f).pow(2.4f)
        }
        var r = Color.red(color).toFloat()
        var g = Color.green(color).toFloat()
        var b = Color.blue(color).toFloat()
        var lum = 0.2126f * lin(r.toInt()) + 0.7152f * lin(g.toInt()) + 0.0722f * lin(b.toInt())
        var guard = 0
        while (lum > 0.22f && guard < 12) {
            r *= 0.80f; g *= 0.80f; b *= 0.80f
            lum = 0.2126f * lin(r.toInt()) + 0.7152f * lin(g.toInt()) + 0.0722f * lin(b.toInt())
            guard++
        }
        return Color.rgb(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255))
    }

    private val MARKER_PALETTE = intArrayOf(
        0xFFFDE047.toInt(), // yellow
        0xFF86EFAC.toInt(), // mint
        0xFF93C5FD.toInt(), // sky
        0xFFFDBA74.toInt(), // peach
        0xFFF9A8D4.toInt()  // pink
    )

    private fun markerColorFor(text: String): Int =
        MARKER_PALETTE[(text.hashCode() and 0x7fffffff) % MARKER_PALETTE.size]

    private fun buildUnicodeTextReveal(
        text: String,
        box: RectF,
        sizeKey: String,
        color: Int,
        align: String,
        width: Int,
        height: Int
    ): List<InkStroke> {
        val unitScale = min(width / 820f, height / 480f).coerceIn(0.65f, 1.85f)
        var ts = (when (sizeKey) {
            "lg" -> 26f
            "md" -> 21f
            else -> 17f
        }) * unitScale

        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = ts
        }
        val availW = max(60, (box.width() - 16f).toInt())
        val layoutAlign = if (align == "left") Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER
        var sl = StaticLayout.Builder.obtain(text, 0, text.length, tp, availW)
            .setAlignment(layoutAlign)
            .setLineSpacing(0f, 1.18f)
            .setIncludePad(false)
            .build()
        while (sl.height > box.height() && ts > 12f * unitScale) {
            ts *= 0.88f
            tp.textSize = ts
            sl = StaticLayout.Builder.obtain(text, 0, text.length, tp, availW)
                .setAlignment(layoutAlign)
                .setLineSpacing(0f, 1.18f)
                .setIncludePad(false)
                .build()
        }

        val startY = box.top + max(0f, (box.height() - sl.height) / 2f)
        val centerAlign = align != "left"
        val startX = if (centerAlign) box.left + (box.width() - availW) / 2f else box.left + 8f

        val lines = (0 until sl.lineCount).map { li ->
            text.substring(sl.getLineStart(li), sl.getLineEnd(li)).trim()
        }.filter { it.isNotEmpty() }

        val spec = TextRevealSpec(
            lines = lines,
            startX = startX,
            startY = startY,
            textSize = ts,
            lineHeight = (sl.height.toFloat() / sl.lineCount.coerceAtLeast(1)),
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

    private fun buildNumberCounter(
        value: Double,
        prefix: String,
        suffix: String,
        label: String,
        placement: String,
        color: Int,
        width: Int,
        height: Int
    ): List<InkStroke> {
        val box = placementBox(placement, width, height, 0.56f)
        val numSize = min(box.height() * 0.44f, width / 11f).coerceIn(28f, 76f)
        return listOf(
            InkStroke(
                points = listOf(PointF(box.left, box.centerY()), PointF(box.right, box.centerY())),
                color = color,
                width = 2f,
                animType = "number_counter",
                counterSpec = NumberCounterSpec(
                    startValue = 0.0,
                    endValue = value,
                    prefix = prefix,
                    suffix = suffix,
                    label = label.take(28),
                    color = color,
                    textSize = numSize,
                    bounds = box
                )
            )
        )
    }

    private fun buildTocBoard(
        rawItems: String,
        meta: String,
        placement: String,
        accentColor: Int,
        width: Int,
        height: Int
    ): List<InkStroke> {
        val box = placementBox(placement, width, height, 0.85f)
        val entries = rawItems.split("|").map { it.trim() }.filter { it.isNotEmpty() }.take(5)
        val doneCount = Regex("done:(\\d+)").find(meta)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val activeIdx = Regex("active:(-?\\d+)").find(meta)?.groupValues?.get(1)?.toIntOrNull() ?: -1
        return listOf(
            InkStroke(
                points = listOf(PointF(box.left, box.centerY()), PointF(box.right, box.centerY())),
                color = accentColor,
                width = 2f,
                animType = "top_down_wipe",
                tocSpec = TocBoardSpec(
                    items = entries,
                    doneCount = doneCount,
                    activeIdx = activeIdx,
                    accentColor = accentColor,
                    textColor = INK,
                    bounds = box
                )
            )
        )
    }
}

internal fun resolveBeatTimingFraction(
    triggerWord: String,
    beatIdx: Int,
    beatCount: Int,
    narration: String,
    segmentTimings: List<TtsSegmentTiming>,
    spokenDurationUs: Long
): Float {
    val trigger = triggerWord.trim()
    val totalUs = (spokenDurationUs.takeIf { it > 0L }
        ?: segmentTimings.lastOrNull()?.endUs
        ?: 0L)
    if (trigger.isNotEmpty() && segmentTimings.isNotEmpty() && totalUs > 0L) {
        val seg = segmentTimings.firstOrNull { it.text.contains(trigger, ignoreCase = true) }
        if (seg != null) {
            val segWords = seg.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val wIdx = segWords.indexOfFirst { it.contains(trigger, ignoreCase = true) }
            val innerFrac = if (wIdx >= 0 && segWords.isNotEmpty()) {
                wIdx.toFloat() / segWords.size.toFloat()
            } else 0.35f
            val exactUs = seg.startUs + ((seg.endUs - seg.startUs).coerceAtLeast(0L) * innerFrac).toLong()
            return (exactUs.toFloat() / totalUs.toFloat()).coerceIn(0.08f, 0.90f)
        }
    }
    val words = narration.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (trigger.isNotEmpty() && words.isNotEmpty()) {
        val wordIdx = words.indexOfFirst { it.contains(trigger, ignoreCase = true) }
        if (wordIdx >= 0) {
            return (wordIdx.toFloat() / words.size.toFloat()).coerceIn(0.10f, 0.90f)
        }
    }
    return 0.14f + (beatIdx.toFloat() / beatCount.coerceAtLeast(1).toFloat()) * 0.72f
}

internal fun formatCounterDisplay(
    intVal: Long,
    endValue: Long,
    prefix: String = "",
    suffix: String = ""
): String {
    val isYearLike = endValue in 1000L..2150L && prefix.isBlank()
    val formatted = if (isYearLike) {
        intVal.toString()
    } else {
        NumberFormat.getIntegerInstance(Locale.forLanguageTag("en-IN")).format(intVal)
    }
    return "$prefix$formatted$suffix"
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

    private fun easeOutCubic(t: Float): Float {
        val u = 1f - t.coerceIn(0f, 1f)
        return 1f - u * u * u
    }

    private fun easeInOutCubic(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f
    }

    private fun easeOutBack(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        val c1 = 1.70158f
        val c3 = c1 + 1f
        return 1f + c3 * (x - 1f).pow(3) + c1 * (x - 1f).pow(2)
    }

    private fun resolveBeatTriggerFraction(
        beat: MotionBeat,
        beatIdx: Int,
        beatCount: Int,
        drawing: SceneDrawing
    ): Float = resolveBeatTimingFraction(
        triggerWord = beat.triggerWord,
        beatIdx = beatIdx,
        beatCount = beatCount,
        narration = drawing.narration,
        segmentTimings = drawing.segmentTimings,
        spokenDurationUs = drawing.spokenDurationUs
    )

    fun drawScene(
        canvas: Canvas,
        drawing: SceneDrawing,
        progress: Float,
        width: Int,
        height: Int,
        drawHand: Boolean = true,
        footerText: String? = null
    ) {
        val isSlate = false
        val isCoral = false
        val bgColor = WhiteboardSceneBuilder.backgroundColor()
        canvas.drawColor(bgColor)
        drawDotGrid(canvas, width, height, "dot_grid")
        drawPaperTexture(canvas, width, height)

        if (drawing.strokes.isEmpty()) return

        val p = progress.coerceIn(0f, 1f)

        // Frame-safe Virtual 2D Camera keeping all animated whiteboard content inside the frame
        val wF = width.toFloat()
        val hF = height.toFloat()
        val camTargetBox = drawing.elementBoundsMap[drawing.camera.target]
        val camT = easeInOutCubic((p / 0.78f).coerceIn(0f, 1f))
        val targetZoom = when (drawing.camera.action) {
            "zoom_in" -> if (camTargetBox != null) 1.09f else 1.0f
            "pan_to" -> if (camTargetBox != null) 1.06f else 1.0f
            "zoom_out" -> 1.0f
            else -> 1.0f
        }
        val startZoom = if (drawing.camera.action == "zoom_out") 1.07f else 1.0f
        val zoom = startZoom + (targetZoom - startZoom) * camT

        val rawTargetCx = camTargetBox?.centerX() ?: (wF / 2f)
        val rawTargetCy = camTargetBox?.centerY() ?: (hF / 2f)
        val halfVisibleW = (wF / 2f) / zoom.coerceAtLeast(1f)
        val halfVisibleH = (hF / 2f) / zoom.coerceAtLeast(1f)
        val safeCx = rawTargetCx.coerceIn(halfVisibleW, (wF - halfVisibleW).coerceAtLeast(halfVisibleW))
        val safeCy = rawTargetCy.coerceIn(halfVisibleH, (hF - halfVisibleH).coerceAtLeast(halfVisibleH))

        val camCx = if (drawing.camera.action == "zoom_out") {
            safeCx + ((wF / 2f) - safeCx) * camT
        } else {
            (wF / 2f) + (safeCx - (wF / 2f)) * camT
        }
        val camCy = if (drawing.camera.action == "zoom_out") {
            safeCy + ((hF / 2f) - safeCy) * camT
        } else {
            (hF / 2f) + (safeCy - (hF / 2f)) * camT
        }

        // Resolve active sequential highlight beat using exact Piper TTS clause timing
        var activeHighlightTarget: String? = null
        var highlightLocalProgress = 0f
        val beatCount = drawing.beats.size.coerceAtLeast(1)
        drawing.beats.forEachIndexed { beatIdx, beat ->
            if (beat.action == "highlight" || beat.anim == "circle_loop") {
                val trigFrac = resolveBeatTriggerFraction(beat, beatIdx, beatCount, drawing)
                if (p >= trigFrac) {
                    activeHighlightTarget = beat.target
                    highlightLocalProgress = ((p - trigFrac) / 0.28f).coerceIn(0f, 1f)
                }
            }
        }

        canvas.save()
        canvas.clipRect(0f, 0f, wF, hF)

        // Subtle inner whiteboard margin (0.96x) so all animated strokes & labels stay comfortably under the frame
        canvas.save()
        canvas.translate(wF / 2f, hF / 2f)
        canvas.scale(zoom * 0.96f, zoom * 0.96f)
        canvas.translate(-camCx, -camCy)

        // Finish ink strokes, counters & color fills cleanly by 80% of scene time so zero counters/bullets remain unfinished
        val drawP = (p / 0.80f).coerceIn(0f, 1f)
        val allStrokes = drawing.strokes
        // Natural marker motion: each stroke is preceded by a short lifted-hand travel gap.
        val gapTotal = allStrokes.indices.sumOf { i ->
            (if (i == 0) 0f else (24f + min(46f, allStrokes[i].length * 0.05f))).toDouble()
        }.toFloat()
        var remaining = (drawing.totalLength + gapTotal) * drawP
        var lastPoint: PointF? = null
        var lastColor = if (isSlate) 0xFFF8FAFC.toInt() else 0xFF1E293B.toInt()
        var stillDrawing = false
        var transitHand: PointF? = null
        var transitLift = 0f
        var prevEnd: PointF? = null
        var strokeIndex = -1

        for (stroke in allStrokes) {
            strokeIndex++
            if (remaining <= 0f) break
            if (strokeIndex > 0) {
                val gap = 24f + min(46f, stroke.length * 0.05f)
                val from = prevEnd
                val to = stroke.points.firstOrNull()
                if (remaining < gap && from != null && to != null) {
                    // Hand travels lifted through the air from previous stroke end to next start
                    val t = 1f - (remaining / gap).coerceIn(0f, 1f)
                    transitHand = PointF(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
                    transitLift = sin(PI.toFloat() * t) * 18f
                    remaining = 0f
                    stillDrawing = false
                    break
                }
                remaining -= gap
                if (remaining <= 0f) break
            }
            val len = stroke.length
            val localProgress: Float
            val fullyDrawn: Boolean
            var partialLen = 0f
            if (len <= remaining) {
                localProgress = 1f
                fullyDrawn = true
                remaining -= len
            } else {
                val rawFrac = (remaining / len).coerceIn(0f, 1f)
                // Ease-in-out per stroke so marker speeds up out of corners and slows naturally
                val eased = (0.5f - 0.5f * cos(PI.toFloat() * rawFrac)).coerceIn(0.001f, 1f)
                localProgress = eased
                fullyDrawn = false
                partialLen = len * eased
                remaining = 0f
            }

            // Focus dimming: NEVER fade counters/stats below full opacity; keep unfocused elements readable (0.78f)
            val isDimmed = activeHighlightTarget != null &&
                stroke.counterSpec == null &&
                stroke.elementId != null &&
                stroke.elementId != activeHighlightTarget &&
                !stroke.elementId.contains("hdr")
            val dimAlphaFactor = if (isDimmed) 0.78f else 1f

            // Apply motion graphics transform per element animation type
            val bCenter = stroke.bounds
            canvas.save()
            when (stroke.animType) {
                "pop_scale" -> {
                    val s = if (fullyDrawn) 1f else (0.76f + 0.24f * easeOutBack(localProgress))
                    canvas.scale(s, s, bCenter.centerX(), bCenter.centerY())
                }
                "slide_in" -> {
                    val dx = if (fullyDrawn) 0f else (1f - easeOutCubic(localProgress)) * (-wF * 0.08f)
                    canvas.translate(dx, 0f)
                }
            }

            when {
                stroke.tocSpec != null -> {
                    val spec = stroke.tocSpec
                    val tb = spec.bounds
                    canvas.save()
                    if (!fullyDrawn) {
                        canvas.clipRect(tb.left - 4f, tb.top - 4f, tb.right + 4f, tb.top + tb.height() * easeOutCubic(localProgress) + 4f)
                    }
                    val rowH = (tb.height() / spec.items.size.coerceAtLeast(1)).coerceIn(34f, 68f)
                    val rowTextSize = (rowH * 0.44f).coerceIn(17f, 28f)
                    val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        textSize = rowTextSize
                    }
                    val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
                    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f }

                    spec.items.forEachIndexed { idx, label ->
                        val ryTop = tb.top + idx * rowH + 4f
                        val ryBot = ryTop + rowH - 8f
                        val rowRect = RectF(tb.left + 12f, ryTop, tb.right - 12f, ryBot)
                        val isDone = idx < spec.doneCount
                        val isActive = idx == spec.activeIdx

                        cardPaint.color = when {
                            isActive -> if (isSlate) Color.argb(85, 56, 189, 248) else Color.argb(42, 37, 99, 235)
                            isDone -> Color.argb(26, 22, 163, 74)
                            else -> if (isSlate) Color.argb(36, 148, 163, 184) else Color.argb(18, 100, 116, 139)
                        }
                        canvas.drawRoundRect(rowRect, 14f, 14f, cardPaint)

                        rowPaint.color = when {
                            isDone -> 0xFF16A34A.toInt()
                            isActive -> spec.accentColor
                            else -> if (isSlate) 0xFFE2E8F0.toInt() else spec.textColor
                        }
                        rowPaint.alpha = (255 * dimAlphaFactor).toInt()
                        val textY = rowRect.centerY() + rowTextSize * 0.34f
                        canvas.drawText(label, rowRect.left + 20f, textY, rowPaint)

                        if (isDone) {
                            // Draw crisp green checkmark on finished chapter
                            val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = 0xFF16A34A.toInt()
                                style = Paint.Style.STROKE
                                strokeWidth = 4.5f
                                strokeCap = Paint.Cap.ROUND
                                strokeJoin = Paint.Join.ROUND
                            }
                            val cx = rowRect.right - 34f
                            val cy = rowRect.centerY()
                            val chk = Path().apply {
                                moveTo(cx - 10f, cy)
                                lineTo(cx - 2f, cy + 8f)
                                lineTo(cx + 12f, cy - 8f)
                            }
                            canvas.drawPath(chk, checkPaint)
                        } else if (isActive) {
                            // Active chapter: accent marker bar on the left (no circle/oval)
                            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = spec.accentColor
                                style = Paint.Style.FILL
                            }
                            canvas.drawRoundRect(
                                RectF(rowRect.left + 7f, rowRect.top + 9f, rowRect.left + 16f, rowRect.bottom - 9f),
                                5f, 5f, barPaint
                            )
                        }
                    }
                    canvas.restore()
                    lastPoint = PointF(tb.centerX(), tb.top + tb.height() * localProgress)
                    lastColor = spec.accentColor
                }
                stroke.counterSpec != null -> {
                    val spec = stroke.counterSpec
                    val cb = spec.bounds
                    val tCount = if (fullyDrawn) 1f else easeOutCubic(localProgress)
                    val curVal = if (fullyDrawn) spec.endValue else spec.startValue + (spec.endValue - spec.startValue) * tCount
                    val fullNum = formatCounterDisplay(curVal.toLong(), spec.endValue.toLong(), spec.prefix, spec.suffix)

                    val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = spec.color
                        alpha = 255
                        textSize = spec.textSize
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        textAlign = Paint.Align.CENTER
                    }
                    canvas.drawText(fullNum, cb.centerX(), cb.centerY(), numPaint)
                    if (spec.label.isNotBlank()) {
                        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (isSlate) 0xFFCBD5E1.toInt() else 0xFF1E293B.toInt()
                            alpha = 255
                            textSize = (spec.textSize * 0.38f).coerceIn(17f, 28f)
                            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                            textAlign = Paint.Align.CENTER
                        }
                        canvas.drawText(spec.label.uppercase(), cb.centerX(), cb.centerY() + spec.textSize * 0.65f, subPaint)
                    }
                    lastPoint = PointF(cb.centerX(), cb.centerY())
                    lastColor = spec.color
                }
                stroke.fillLayers != null && stroke.revealBounds != null -> {
                    val b = stroke.revealBounds
                    canvas.save()
                    if (!fullyDrawn) {
                        if (stroke.animType == "top_down_wipe") {
                            canvas.clipRect(b.left - 2f, b.top - 2f, b.right + 2f, b.top + b.height() * easeOutCubic(localProgress) + 2f)
                        } else {
                            canvas.clipRect(b.left - 2f, b.top - 2f, b.left + b.width() * localProgress + 2f, b.bottom + 2f)
                        }
                    }
                    for (layer in stroke.fillLayers) {
                        fillPaint.color = layer.color and 0x00FFFFFF
                        fillPaint.alpha = (((layer.color ushr 24) and 0xFF) * dimAlphaFactor).toInt()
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
                        if (stroke.animType == "top_down_wipe") {
                            canvas.clipRect(b.left - 2f, b.top - 2f, b.right + 2f, b.top + b.height() * easeOutCubic(localProgress) + 2f)
                        } else {
                            canvas.clipRect(b.left - 2f, b.top - 2f, b.left + b.width() * localProgress + 2f, b.bottom + 2f)
                        }
                    }
                    val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = (255 * dimAlphaFactor).toInt() }
                    canvas.drawBitmap(bmp, null, b, bmpPaint)
                    canvas.restore()
                    lastPoint = PointF(b.left + b.width() * localProgress, b.centerY())
                    lastColor = stroke.color
                }
                stroke.textReveal != null -> {
                    val spec = stroke.textReveal
                    val b = spec.bounds
                    val fullText = spec.lines.joinToString("\n")
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = if (isSlate && spec.color == 0xFF1E293B.toInt()) 0xFFF8FAFC.toInt() else spec.color
                        alpha = (255 * dimAlphaFactor).toInt()
                        textSize = spec.textSize
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    }
                    val availW = max(40, (b.width() - 8f).toInt())
                    val sl = StaticLayout.Builder.obtain(fullText, 0, fullText.length, tp, availW)
                        .setAlignment(if (spec.alignCenter) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(0f, 1.18f)
                        .setIncludePad(false)
                        .build()

                    canvas.save()
                    if (!fullyDrawn) {
                        if (stroke.animType == "top_down_wipe") {
                            canvas.clipRect(b.left - 2f, b.top - 2f, b.right + 2f, b.top + b.height() * easeOutCubic(localProgress) + 2f)
                        } else {
                            canvas.clipRect(b.left - 2f, b.top - 2f, b.left + b.width() * localProgress + 2f, b.bottom + 2f)
                        }
                    }
                    val drawX = if (spec.alignCenter) b.left + (b.width() - availW) / 2f else b.left + 4f
                    val drawY = b.top + max(0f, (b.height() - sl.height) / 2f)
                    canvas.translate(drawX, drawY)
                    sl.draw(canvas)
                    canvas.restore()
                    lastPoint = PointF(b.left + b.width() * localProgress, b.centerY())
                    lastColor = spec.color
                }
                stroke.fill -> {
                    fillPaint.color = stroke.color
                    fillPaint.alpha = (255 * dimAlphaFactor).toInt()
                    canvas.drawPath(stroke.path, fillPaint)
                    lastPoint = stroke.points.lastOrNull()
                    lastColor = stroke.color
                }
                else -> {
                    strokePaint.color = if (isSlate && stroke.color == 0xFF1E293B.toInt()) 0xFFF8FAFC.toInt() else stroke.color
                    strokePaint.alpha = (255 * dimAlphaFactor).toInt()
                    strokePaint.strokeWidth = if (fullyDrawn) stroke.width else stroke.width * (0.86f + 0.14f * sin(PI.toFloat() * localProgress))
                    lastColor = stroke.color
                    if (fullyDrawn) {
                        canvas.drawPath(stroke.path, strokePaint)
                        lastPoint = stroke.points.lastOrNull()
                    } else {
                        val partial = partialStroke(stroke, partialLen)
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
            canvas.restore()

            prevEnd = stroke.points.lastOrNull() ?: prevEnd
            if (fullyDrawn) {
                stillDrawing = remaining > 0f
            } else {
                remaining = 0f
                stillDrawing = true
                break
            }
        }

        // Active beat highlight: translucent highlighter-marker swipe (no circle/oval)
        if (activeHighlightTarget != null && highlightLocalProgress > 0f) {
            drawing.elementBoundsMap[activeHighlightTarget]?.let { tb ->
                val hlRect = RectF(tb.left - 12f, tb.top - 7f, tb.right + 12f, tb.bottom + 7f)
                val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFDE047.toInt()
                    alpha = 124
                    style = Paint.Style.FILL
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
                }
                val doneW = hlRect.width() * easeOutCubic(highlightLocalProgress)
                canvas.save()
                canvas.clipRect(hlRect.left, hlRect.top - 4f, hlRect.left + doneW, hlRect.bottom + 4f)
                canvas.drawRoundRect(hlRect, 16f, 16f, markerPaint)
                canvas.restore()
            }
        }

        canvas.restore()

        // Draw real transparent marker-hand image inside the clipped frame, aligned to screen-space ink nib tip
        if (drawHand && p < 1f) {
            val effectiveScale = zoom * 0.96f
            val handScenePt = when {
                transitHand != null -> transitHand
                stillDrawing -> lastPoint
                else -> null
            }
            if (handScenePt != null) {
                val screenTipX = (handScenePt.x - camCx) * effectiveScale + (wF / 2f)
                val screenTipY = (handScenePt.y - camCy) * effectiveScale + (hF / 2f) - transitLift
                drawWritingHand(canvas, screenTipX, screenTipY, lastColor, width, height, lifting = transitHand != null)
            }
        }

        // Optional source credit footer (e.g., Wikipedia attribution)
        if (!footerText.isNullOrBlank()) {
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(135, 71, 85, 105)
                textSize = (width / 92f).coerceIn(10f, 16f)
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            canvas.drawText(footerText, wF - 14f, hF - 10f, footerPaint)
        }

        // Subtle crisp frame border so all animated whiteboard scenes stay cleanly framed
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = if (isSlate) Color.argb(48, 148, 163, 184) else Color.argb(38, 15, 23, 42)
        }
        canvas.drawRect(1f, 1f, wF - 1f, hF - 1f, framePaint)

        canvas.restore()
    }

    @Volatile
    private var dotGridCache: Triple<Int, Int, Bitmap>? = null

    @Volatile
    private var paperTextureCache: Triple<Int, Int, Bitmap>? = null

    /** Very subtle paper grain + soft vignette so the whiteboard looks like real paper/marker board. */
    private fun drawPaperTexture(canvas: Canvas, width: Int, height: Int) {
        val existing = paperTextureCache
        val bmp = if (existing != null && existing.first == width && existing.second == height && !existing.third.isRecycled) {
            existing.third
        } else {
            val fresh = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val c = Canvas(fresh)
            val rnd = java.util.Random(20261217L)
            val specks = ((width.toLong() * height) / 650L).toInt().coerceIn(400, 5000)
            val speckPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            repeat(specks) {
                val x = rnd.nextFloat() * width
                val y = rnd.nextFloat() * height
                val r = 0.6f + rnd.nextFloat() * 1.5f
                speckPaint.color = if (rnd.nextBoolean()) {
                    Color.argb(9 + rnd.nextInt(9), 120, 113, 100)
                } else {
                    Color.argb(7 + rnd.nextInt(7), 255, 255, 255)
                }
                c.drawCircle(x, y, r, speckPaint)
            }
            val vignette = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    width / 2f,
                    height / 2f,
                    max(width, height) * 0.72f,
                    intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(22, 120, 110, 95)),
                    floatArrayOf(0f, 0.68f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vignette)
            paperTextureCache = Triple(width, height, fresh)
            fresh
        }
        canvas.drawBitmap(bmp, 0f, 0f, null)
    }

    private fun drawDotGrid(canvas: Canvas, width: Int, height: Int, theme: String = "dot_grid") {
        val existing = dotGridCache
        val bmp = if (existing != null && existing.first == width && existing.second == height && !existing.third.isRecycled) {
            existing.third
        } else {
            val fresh = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val c = Canvas(fresh)
            gridPaint.color = when (theme) {
                "slate_board" -> Color.argb(55, 148, 163, 184)
                "coral_board" -> Color.argb(65, 251, 146, 60)
                else -> Color.argb(65, 148, 163, 184)
            }
            val step = max(28f, width / 28f)
            val dotR = max(1.2f, width / 750f)
            var x = step
            while (x < width) {
                var y = step
                while (y < height) {
                    c.drawCircle(x, y, dotR, gridPaint)
                    y += step
                }
                x += step
            }
            dotGridCache = Triple(width, height, fresh)
            fresh
        }
        canvas.drawBitmap(bmp, 0f, 0f, null)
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

    @Volatile
    private var handBitmapCache: Bitmap? = null
    private val handBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun ensureHandBitmap(context: Context) {
        if (handBitmapCache != null) return
        synchronized(this) {
            if (handBitmapCache == null) {
                handBitmapCache = runCatching {
                    BitmapFactory.decodeResource(context.resources, R.drawable.writing_hand)
                }.getOrNull()
            }
        }
    }

    private fun drawWritingHand(canvas: Canvas, tipX: Float, tipY: Float, inkColor: Int, width: Int, height: Int, lifting: Boolean = false) {
        val handBmp = handBitmapCache ?: return
        // Align marker nib pixel fraction (0.0024, 0.0678) directly at (tipX, tipY) inside the clipped video frame
        val destH = (height * 0.72f).coerceIn(180f, 760f)
        val destW = destH * (handBmp.width.toFloat() / handBmp.height.toFloat())
        val nibOffsetX = destW * 0.0024f
        val nibOffsetY = destH * 0.0678f

        val left = tipX - nibOffsetX
        val top = tipY - nibOffsetY
        val destRect = RectF(left, top, left + destW, top + destH)

        val tipGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(50, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            style = Paint.Style.FILL
        }
        if (!lifting) canvas.drawCircle(tipX, tipY, max(3f, width / 260f), tipGlow)
        handBitmapPaint.alpha = if (lifting) 205 else 255
        canvas.drawBitmap(handBmp, null, destRect, handBitmapPaint)
        handBitmapPaint.alpha = 255
    }
}

/** Whiteboard animation timeline: scene strokes + timing + writing hand. */
class StoryAnimation(
    context: Context,
    val story: Story,
    val width: Int,
    val height: Int,
    val sceneTotalDurationsUs: List<Long>,
    val sceneDrawDurationsUs: List<Long>,
    sceneSegmentTimings: List<List<TtsSegmentTiming>> = emptyList()
) {
    private val drawings: List<SceneDrawing> = story.scenes.mapIndexed { idx, scene ->
        WhiteboardSceneBuilder.buildScene(context, scene, width, height, story.theme ?: "dot_grid").apply {
            segmentTimings = sceneSegmentTimings.getOrElse(idx) { emptyList() }
            spokenDurationUs = sceneDrawDurationsUs.getOrElse(idx) { 0L }
        }
    }
    init {
        WhiteboardDraw.ensureHandBitmap(context)
    }
    private val footerCredit: String? = run {
        val cred = story.credits.orEmpty().firstOrNull {
            it.asset.contains("wiki", true) || it.author.contains("wiki", true) ||
                it.url.contains("wikipedia", true) || it.url.contains("wikimedia", true)
        }
        if (cred != null) {
            val lic = cred.license.ifBlank { "CC BY-SA 4.0" }.take(30)
            "Source: Wikipedia / Wikimedia Commons ($lic)"
        } else null
    }
    val totalDurationUs: Long = sceneTotalDurationsUs.sum()

    fun updateSceneSegmentTimings(sceneIdx: Int, timings: List<TtsSegmentTiming>, spokenUs: Long) {
        drawings.getOrNull(sceneIdx)?.let { d ->
            d.segmentTimings = timings
            d.spokenDurationUs = spokenUs
        }
    }

    fun sceneIndexAt(timeUs: Long): Int {
        var acc = 0L
        for (i in sceneTotalDurationsUs.indices) {
            val d = sceneTotalDurationsUs[i]
            if (timeUs < acc + d) return i
            acc += d
        }
        return (sceneTotalDurationsUs.size - 1).coerceAtLeast(0)
    }

    fun sceneAndProgressAt(timeUs: Long): Pair<Int, Float> {
        if (drawings.isEmpty()) return 0 to 1f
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
        // Pace drawing smoothly across 90% of spoken audio (eliminating 10-14s static freezes!)
        val fastDrawUs = max(2_200_000L, (drawUs * 0.90f).toLong()).coerceAtMost(drawUs)
        val progress = (localUs.toFloat() / fastDrawUs.toFloat()).coerceIn(0f, 1f)
        return idx to progress
    }

    fun renderFrame(timeUs: Long, bitmap: Bitmap) {
        val canvas = Canvas(bitmap)
        if (drawings.isEmpty()) {
            canvas.drawColor(WhiteboardSceneBuilder.backgroundColor())
            return
        }
        val (idx, progress) = sceneAndProgressAt(timeUs)
        var startUs = 0L
        for (i in 0 until idx) startUs += sceneTotalDurationsUs.getOrElse(i) { 0L }
        val localUs = (timeUs - startUs).coerceAtLeast(0L)
        val transitionUs = 380_000L
        if (idx > 0 && localUs < transitionUs && sceneDrawDurationsUs.getOrElse(idx) { 0L } > 900_000L) {
            // Whiteboard eraser wipe transition between scenes
            val t = (localUs.toFloat() / transitionUs.toFloat()).coerceIn(0f, 1f)
            WhiteboardDraw.drawScene(canvas, drawings[idx - 1], 1f, width, height, drawHand = false, footerText = footerCredit)
            val wipeX = (-width * 0.06f) + t * (width * 1.12f)
            canvas.save()
            canvas.clipRect(0f, 0f, wipeX.coerceAtLeast(0f), height.toFloat())
            WhiteboardDraw.drawScene(canvas, drawings[idx], progress, width, height, drawHand = false, footerText = footerCredit)
            canvas.restore()
            drawBoardEraser(canvas, wipeX, width, height)
            return
        }
        WhiteboardDraw.drawScene(
            canvas,
            drawings[idx],
            progress,
            width,
            height,
            drawHand = progress < 1f,
            footerText = footerCredit
        )
    }

    private fun drawBoardEraser(canvas: Canvas, x: Float, width: Int, height: Int) {
        // Soft wipe band at the eraser edge
        val bandW = width * 0.032f
        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(42, 100, 116, 139) }
        canvas.drawRect(x - bandW, 0f, x + bandW * 0.35f, height.toFloat(), bandPaint)

        val ew = width * 0.15f
        val eh = height * 0.13f
        canvas.save()
        canvas.translate(x, height * 0.5f)
        canvas.rotate(-9f)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(42, 15, 23, 42) }
        canvas.drawRoundRect(RectF(-ew / 2f + 8f, -eh / 2f + 12f, ew / 2f + 8f, eh / 2f + 12f), 18f, 18f, shadowPaint)
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF38BDF8.toInt() }
        canvas.drawRoundRect(RectF(-ew / 2f, -eh / 2f, ew / 2f, eh / 2f), 16f, 16f, bodyPaint)
        val feltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF334155.toInt() }
        canvas.drawRoundRect(RectF(-ew / 2f, eh * 0.08f, ew / 2f, eh / 2f), 14f, 14f, feltPaint)
        val gripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE0F2FE.toInt() }
        canvas.drawRoundRect(RectF(-ew / 2f + 12f, -eh / 2f + 12f, ew / 2f - 12f, -eh * 0.16f), 8f, 8f, gripPaint)
        canvas.restore()
    }

    fun renderScene(sceneIdx: Int, progress: Float, bitmap: Bitmap) {
        val canvas = Canvas(bitmap)
        val drawing = drawings.getOrNull(sceneIdx)
        if (drawing == null) {
            canvas.drawColor(WhiteboardSceneBuilder.backgroundColor())
            return
        }
        val p = progress.coerceIn(0f, 1f)
        WhiteboardDraw.drawScene(canvas, drawing, p, width, height, drawHand = p < 1f, footerText = footerCredit)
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
