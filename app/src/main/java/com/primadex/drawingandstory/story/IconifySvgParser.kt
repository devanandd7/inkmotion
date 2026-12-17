package com.primadex.drawingandstory.story

import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PointF
import android.graphics.RectF
import android.util.Xml
import androidx.core.graphics.PathParser
import com.primadex.drawingandstory.export.InkStroke
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

data class SvgFillLayer(
    val path: Path,
    val color: Int,
    val bounds: RectF
)

data class ParsedIconVector(
    val outlineStrokes: List<InkStroke>,
    val fillLayers: List<SvgFillLayer>,
    val overallBounds: RectF
)

private data class InheritedStyle(
    val fill: String? = null,
    val stroke: String? = null,
    val strokeWidth: Float = 1.5f,
    val fillOpacity: Float = 1f,
    val strokeOpacity: Float = 1f,
    val opacity: Float = 1f,
    val matrix: Matrix = Matrix()
)

/**
 * Converts Iconify SVG markup into:
 * 1) Outline InkStrokes sampled along vector paths (for hand-drawn animation)
 * 2) Multicolor SvgFillLayers (for smooth wipe-fill reveal after outlines finish)
 */
object IconifySvgParser {

    fun parseToTargetBox(svg: IconifySvgData, targetBox: RectF): ParsedIconVector {
        val vw = svg.width.coerceAtLeast(1f)
        val vh = svg.height.coerceAtLeast(1f)
        val scale = min(targetBox.width() / vw, targetBox.height() / vh) * 0.90f
        val drawW = vw * scale
        val drawH = vh * scale
        val offX = targetBox.left + (targetBox.width() - drawW) / 2f
        val offY = targetBox.top + (targetBox.height() - drawH) / 2f

        val baseMatrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(offX, offY)
        }

        val explicitStrokes = mutableListOf<InkStroke>()
        val fillLayers = mutableListOf<SvgFillLayer>()
        val derivedOutlineCandidates = mutableListOf<Pair<Path, Float>>()

        val styleStack = ArrayDeque<InheritedStyle>()
        styleStack.addLast(InheritedStyle(matrix = baseMatrix))
        val nonDrawableTags = setOf("defs", "clippath", "mask", "symbol", "lineargradient", "radialgradient", "pattern", "filter", "style", "title", "desc")
        var ignoredDepth = 0

        // Declare common SVG/Inkscape namespace prefixes so real-world SVGs (bioicons etc.) parse cleanly
        val wrappedXml = "<svg xmlns=\"http://www.w3.org/2000/svg\" " +
            "xmlns:xlink=\"http://www.w3.org/1999/xlink\" " +
            "xmlns:inkscape=\"http://www.inkscape.org/namespaces/inkscape\" " +
            "xmlns:sodipodi=\"http://sodipodi.sourceforge.net/DTD/sodipodi-0.dtd\" " +
            "xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\" " +
            "xmlns:cc=\"http://creativecommons.org/ns#\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\">${svg.body}</svg>"
        try {
            val parser = Xml.newPullParser()
            parser.setInput(StringReader(wrappedXml))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name?.lowercase() ?: ""
                        if (ignoredDepth > 0 || tag in nonDrawableTags) {
                            ignoredDepth++
                            event = parser.next()
                            continue
                        }
                        val parent = styleStack.last()
                        val cssMap = parseInlineStyle(parser.getAttributeValue(null, "style"))
                        val rawFillAttr = parser.getAttributeValue(null, "fill") ?: cssMap["fill"]
                        val localFill = rawFillAttr ?: parent.fill
                        val localStroke = parser.getAttributeValue(null, "stroke") ?: cssMap["stroke"] ?: parent.stroke
                        val localStrokeW = (parser.getAttributeValue(null, "stroke-width") ?: cssMap["stroke-width"])
                            ?.removeSuffix("px")?.toFloatOrNull() ?: parent.strokeWidth
                        val localOp = (parser.getAttributeValue(null, "opacity") ?: cssMap["opacity"])?.toFloatOrNull() ?: 1f
                        val localFillOp = (parser.getAttributeValue(null, "fill-opacity") ?: cssMap["fill-opacity"])?.toFloatOrNull() ?: parent.fillOpacity
                        val localStrokeOp = (parser.getAttributeValue(null, "stroke-opacity") ?: cssMap["stroke-opacity"])?.toFloatOrNull() ?: parent.strokeOpacity

                        val combinedOp = (parent.opacity * localOp).coerceIn(0f, 1f)
                        val nextMatrix = Matrix(parent.matrix)
                        parser.getAttributeValue(null, "transform")?.let { tf ->
                            val localM = parseTransform(tf)
                            nextMatrix.preConcat(localM)
                        }

                        val curStyle = InheritedStyle(
                            fill = localFill,
                            stroke = localStroke,
                            strokeWidth = localStrokeW,
                            fillOpacity = localFillOp,
                            strokeOpacity = localStrokeOp,
                            opacity = combinedOp,
                            matrix = nextMatrix
                        )
                        styleStack.addLast(curStyle)

                        val rawPath = buildShapePath(tag, parser)
                        if (rawPath != null) {
                            val transformed = Path(rawPath).apply { transform(curStyle.matrix) }
                            val bounds = RectF().also { transformed.computeBounds(it, true) }
                            val area = bounds.width() * bounds.height()
                            val isFullBleedUnfilledRect = tag == "rect" &&
                                rawFillAttr == null &&
                                curStyle.fill == null &&
                                bounds.width() >= targetBox.width() * 0.86f &&
                                bounds.height() >= targetBox.height() * 0.86f

                            // Respect inherited fill="none" strictly, keep SVG spec default black fill when unset
                            val fillColor = if (isFullBleedUnfilledRect) {
                                null
                            } else {
                                resolveSvgColor(
                                    curStyle.fill,
                                    defaultIfUnset = if (tag == "line" || tag == "polyline") null else "#1E293B",
                                    alphaMul = curStyle.opacity * curStyle.fillOpacity
                                )
                            }
                            if (fillColor != null && area > 1f) {
                                fillLayers.add(SvgFillLayer(transformed, fillColor, bounds))
                                derivedOutlineCandidates.add(transformed to bounds.width() + bounds.height())
                            }

                            val strokeColor = resolveSvgColor(
                                curStyle.stroke,
                                defaultIfUnset = null,
                                alphaMul = curStyle.opacity * curStyle.strokeOpacity
                            )
                            if (strokeColor != null) {
                                val sw = (curStyle.strokeWidth * scale).coerceIn(1.8f, 6.5f)
                                val sampled = samplePathToStrokes(transformed, strokeColor, sw)
                                explicitStrokes.addAll(sampled)
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (ignoredDepth > 0) {
                            ignoredDepth--
                        } else if (styleStack.size > 1) {
                            styleStack.removeLast()
                        }
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
            // Best-effort SVG parse
        }

        // If pack (e.g. fluent-emoji-flat or flat-color-icons) has no explicit strokes,
        // derive crisp dark marker outlines from the largest filled shapes so the hand draws them first!
        val outlinePool = if (explicitStrokes.isNotEmpty()) {
            explicitStrokes
        } else {
            val out = mutableListOf<InkStroke>()
            val topShapes = derivedOutlineCandidates
                .sortedByDescending { it.second }
                .take(10)
            val outlineW = max(2.2f, min(targetBox.width(), targetBox.height()) * 0.014f)
            for ((p, _) in topShapes) {
                out.addAll(samplePathToStrokes(p, Color.parseColor("#1E293B"), outlineW))
            }
            out
        }

        // Keep up to 26 longest outline strokes in original order so scene animation stays fast & crisp
        val finalOutlines = if (outlinePool.size > 26) {
            outlinePool.withIndex()
                .sortedByDescending { it.value.length }
                .take(26)
                .sortedBy { it.index }
                .map { it.value }
        } else {
            outlinePool
        }

        val overall = RectF(offX, offY, offX + drawW, offY + drawH)
        return ParsedIconVector(
            outlineStrokes = finalOutlines,
            fillLayers = fillLayers,
            overallBounds = overall
        )
    }

    private fun normalizeScientificNotation(d: String): String {
        if (!d.contains('e', ignoreCase = true)) return d
        return Regex("([-+]?[0-9]*\\.?[0-9]+)[eE]([-+]?[0-9]+)").replace(d) { m ->
            val num = m.groupValues[0].toDoubleOrNull()
            if (num != null && num.isFinite()) String.format(java.util.Locale.US, "%.4f", num) else "0"
        }
    }

    private fun buildShapePath(tag: String, parser: XmlPullParser): Path? {
        return when (tag) {
            "path" -> {
                val rawD = parser.getAttributeValue(null, "d")?.trim() ?: return null
                if (rawD.isEmpty()) return null
                val normalizedD = normalizeScientificNotation(rawD)
                try { PathParser.createPathFromPathData(normalizedD) } catch (_: Exception) { null }
            }
            "circle" -> {
                val cx = parser.getAttributeValue(null, "cx")?.toFloatOrNull() ?: 0f
                val cy = parser.getAttributeValue(null, "cy")?.toFloatOrNull() ?: 0f
                val r = parser.getAttributeValue(null, "r")?.toFloatOrNull() ?: return null
                if (r <= 0f) return null
                Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
            }
            "ellipse" -> {
                val cx = parser.getAttributeValue(null, "cx")?.toFloatOrNull() ?: 0f
                val cy = parser.getAttributeValue(null, "cy")?.toFloatOrNull() ?: 0f
                val rx = parser.getAttributeValue(null, "rx")?.toFloatOrNull() ?: return null
                val ry = parser.getAttributeValue(null, "ry")?.toFloatOrNull() ?: return null
                if (rx <= 0f || ry <= 0f) return null
                Path().apply { addOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), Path.Direction.CW) }
            }
            "rect" -> {
                val x = parser.getAttributeValue(null, "x")?.toFloatOrNull() ?: 0f
                val y = parser.getAttributeValue(null, "y")?.toFloatOrNull() ?: 0f
                val w = parser.getAttributeValue(null, "width")?.toFloatOrNull() ?: return null
                val h = parser.getAttributeValue(null, "height")?.toFloatOrNull() ?: return null
                if (w <= 0f || h <= 0f) return null
                val rx = parser.getAttributeValue(null, "rx")?.toFloatOrNull() ?: 0f
                val ry = parser.getAttributeValue(null, "ry")?.toFloatOrNull() ?: rx
                Path().apply { addRoundRect(RectF(x, y, x + w, y + h), rx, ry, Path.Direction.CW) }
            }
            "line" -> {
                val x1 = parser.getAttributeValue(null, "x1")?.toFloatOrNull() ?: 0f
                val y1 = parser.getAttributeValue(null, "y1")?.toFloatOrNull() ?: 0f
                val x2 = parser.getAttributeValue(null, "x2")?.toFloatOrNull() ?: 0f
                val y2 = parser.getAttributeValue(null, "y2")?.toFloatOrNull() ?: 0f
                Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
            }
            "polyline", "polygon" -> {
                val ptsStr = parser.getAttributeValue(null, "points")?.trim() ?: return null
                val nums = Regex("[-+]?[0-9]*\\.?[0-9]+").findAll(ptsStr).mapNotNull { it.value.toFloatOrNull() }.toList()
                if (nums.size < 4) return null
                Path().apply {
                    moveTo(nums[0], nums[1])
                    var i = 2
                    while (i + 1 < nums.size) {
                        lineTo(nums[i], nums[i + 1])
                        i += 2
                    }
                    if (tag == "polygon") close()
                }
            }
            else -> null
        }
    }

    private fun samplePathToStrokes(path: Path, color: Int, width: Float): List<InkStroke> {
        val out = mutableListOf<InkStroke>()
        val pm = PathMeasure(path, false)
        val pos = FloatArray(2)
        do {
            val len = pm.length
            if (len < 3f) continue
            val steps = ceil(len / 8f).toInt().coerceIn(8, 56)
            val pts = ArrayList<PointF>(steps + 1)
            for (i in 0..steps) {
                val d = len * i / steps
                if (pm.getPosTan(d, pos, null)) {
                    pts.add(PointF(pos[0], pos[1]))
                }
            }
            if (pts.size >= 2) {
                out.add(InkStroke(pts, color, width, fill = false))
            }
        } while (pm.nextContour())
        return out
    }

    private fun parseTransform(tf: String): Matrix {
        val matrix = Matrix()
        val matcher = Regex("([a-zA-Z]+)\\(([^)]*)\\)").findAll(tf)
        for (m in matcher) {
            val fn = m.groupValues[1].lowercase()
            val args = Regex("[-+]?[0-9]*\\.?[0-9]+(?:[eE][-+]?[0-9]+)?")
                .findAll(m.groupValues[2])
                .mapNotNull { it.value.toFloatOrNull() }
                .toList()
            when (fn) {
                "translate" -> if (args.isNotEmpty()) {
                    matrix.preTranslate(args[0], args.getOrElse(1) { 0f })
                }
                "scale" -> if (args.isNotEmpty()) {
                    val sx = args[0]
                    val sy = args.getOrElse(1) { sx }
                    matrix.preScale(sx, sy)
                }
                "rotate" -> if (args.isNotEmpty()) {
                    val deg = args[0]
                    if (args.size >= 3) matrix.preRotate(deg, args[1], args[2])
                    else matrix.preRotate(deg)
                }
                "matrix" -> if (args.size >= 6) {
                    val mat = Matrix()
                    mat.setValues(floatArrayOf(args[0], args[2], args[4], args[1], args[3], args[5], 0f, 0f, 1f))
                    matrix.preConcat(mat)
                }
            }
        }
        return matrix
    }

    private fun parseInlineStyle(styleAttr: String?): Map<String, String> {
        if (styleAttr.isNullOrBlank()) return emptyMap()
        val out = HashMap<String, String>(6)
        styleAttr.split(';').forEach { decl ->
            val idx = decl.indexOf(':')
            if (idx > 0 && idx < decl.length - 1) {
                val k = decl.substring(0, idx).trim().lowercase()
                val v = decl.substring(idx + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
            }
        }
        return out
    }

    private fun resolveSvgColor(raw: String?, defaultIfUnset: String?, alphaMul: Float): Int? {
        val v = (raw ?: defaultIfUnset)?.trim()?.lowercase() ?: return null
        if (v == "none" || v == "transparent" || v.startsWith("url(")) return null
        val base = when {
            v == "currentcolor" -> Color.parseColor("#1E293B")
            v.startsWith("#") -> parseHexColor(v)
            v.startsWith("rgb") -> parseRgbColor(v)
            else -> namedColor(v)
        } ?: return null
        val alpha = ((Color.alpha(base) * alphaMul.coerceIn(0f, 1f))).toInt().coerceIn(0, 255)
        if (alpha <= 2) return null
        return Color.argb(alpha, Color.red(base), Color.green(base), Color.blue(base))
    }

    private fun parseHexColor(hex: String): Int? = try {
        val h = hex.removePrefix("#")
        when (h.length) {
            3 -> {
                val r = "${h[0]}${h[0]}".toInt(16)
                val g = "${h[1]}${h[1]}".toInt(16)
                val b = "${h[2]}${h[2]}".toInt(16)
                Color.rgb(r, g, b)
            }
            6 -> Color.parseColor("#$h")
            8 -> {
                val r = h.substring(0, 2).toInt(16)
                val g = h.substring(2, 4).toInt(16)
                val b = h.substring(4, 6).toInt(16)
                val a = h.substring(6, 8).toInt(16)
                Color.argb(a, r, g, b)
            }
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    private fun parseRgbColor(rgb: String): Int? {
        val nums = Regex("[0-9]+\\.?[0-9]*").findAll(rgb).mapNotNull { it.value.toFloatOrNull() }.toList()
        if (nums.size < 3) return null
        val a = if (nums.size >= 4) (nums[3] * 255f).toInt().coerceIn(0, 255) else 255
        return Color.argb(a, nums[0].toInt().coerceIn(0, 255), nums[1].toInt().coerceIn(0, 255), nums[2].toInt().coerceIn(0, 255))
    }

    private fun namedColor(name: String): Int? = when (name) {
        "black" -> Color.BLACK
        "white" -> Color.WHITE
        "red" -> Color.RED
        "green" -> Color.parseColor("#16A34A")
        "blue" -> Color.parseColor("#2563EB")
        "yellow" -> Color.parseColor("#EAB308")
        "orange" -> Color.parseColor("#F97316")
        "purple" -> Color.parseColor("#9333EA")
        "pink" -> Color.parseColor("#EC4899")
        "gray", "grey" -> Color.GRAY
        "cyan" -> Color.CYAN
        "brown" -> Color.parseColor("#92400E")
        else -> try { Color.parseColor(name) } catch (_: Exception) { null }
    }
}
