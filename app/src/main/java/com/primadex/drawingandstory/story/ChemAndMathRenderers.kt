package com.primadex.drawingandstory.story

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import com.primadex.drawingandstory.export.InkStroke
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.JLatexMathDrawable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Programmatic Whiteboard Renderers for:
 * 1) Chemistry Molecular Structures (Glucose, Water, CO2, O2, Methane, Benzene, Ethanol, etc.)
 * 2) Physics / Math / Chemistry LaTeX Formulas via JLatexMathDrawable
 * 3) Historical / Economic / Tech Timelines & Bar Diagrams
 */
object ChemAndMathRenderers {

    @Volatile
    private var latexInitialized = false

    private fun ensureLatexInit(context: Context) {
        if (!latexInitialized) {
            synchronized(this) {
                if (!latexInitialized) {
                    runCatching { JLatexMathAndroid.init(context.applicationContext) }
                    latexInitialized = true
                }
            }
        }
    }

    // -------------------- 1. LATEX FORMULA -> CRISP BITMAP REVEAL --------------------

    fun buildFormulaStrokes(
        context: Context,
        latex: String,
        targetBox: RectF,
        color: Int
    ): List<InkStroke> {
        val clean = latex.trim()
        if (clean.isEmpty()) return emptyList()
        ensureLatexInit(context)

        val bmp = try {
            val drawable = JLatexMathDrawable.builder(clean)
                .textSize(54f)
                .color(color)
                .padding(8)
                .align(JLatexMathDrawable.ALIGN_CENTER)
                .build()
            val dw = drawable.intrinsicWidth.coerceAtLeast(32)
            val dh = drawable.intrinsicHeight.coerceAtLeast(24)
            val b = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            drawable.setBounds(0, 0, dw, dh)
            drawable.draw(c)
            b
        } catch (_: Exception) {
            null
        }

        if (bmp != null) {
            val scale = min(targetBox.width() / bmp.width, targetBox.height() / bmp.height) * 0.88f
            val drawW = bmp.width * scale
            val drawH = bmp.height * scale
            val offX = targetBox.left + (targetBox.width() - drawW) / 2f
            val offY = targetBox.top + (targetBox.height() - drawH) / 2f
            val dest = RectF(offX, offY, offX + drawW, offY + drawH)

            // Professional "equation card": faint rounded card fill + thin frame around the LaTeX formula
            val padX = 26f
            val padY = 16f
            val cardRect = RectF(dest.left - padX, dest.top - padY, dest.right + padX, dest.bottom + padY)
            val r = 18f
            val cardPath = Path().apply { addRoundRect(cardRect, r, r, Path.Direction.CW) }
            val framePts = listOf(
                PointF(cardRect.left + r, cardRect.top),
                PointF(cardRect.right - r, cardRect.top),
                PointF(cardRect.right, cardRect.top + r),
                PointF(cardRect.right, cardRect.bottom - r),
                PointF(cardRect.right - r, cardRect.bottom),
                PointF(cardRect.left + r, cardRect.bottom),
                PointF(cardRect.left, cardRect.bottom - r),
                PointF(cardRect.left, cardRect.top + r),
                PointF(cardRect.left + r, cardRect.top)
            )
            return listOf(
                InkStroke(
                    points = framePts,
                    color = Color.parseColor("#64748B"),
                    width = 2.2f,
                    fillLayers = listOf(
                        SvgFillLayer(cardPath, Color.argb(22, 100, 116, 139), cardRect)
                    ),
                    revealBounds = cardRect
                ),
                InkStroke(
                    points = framePts,
                    color = Color.parseColor("#64748B"),
                    width = 2.0f
                ),
                InkStroke(
                    points = listOf(PointF(dest.left, dest.centerY()), PointF(dest.right, dest.centerY())),
                    color = color,
                    width = 3f,
                    bitmapReveal = bmp,
                    revealBounds = dest
                )
            )
        }

        // Plain fallback text reveal if LaTeX has unsupported macro
        val plain = clean.replace(Regex("\\\\[a-zA-Z]+"), " ").replace("{", "").replace("}", "").trim()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = min(38f, targetBox.height() * 0.45f)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            this.color = color
        }
        val b = Bitmap.createBitmap(max(120, targetBox.width().toInt()), max(60, targetBox.height().toInt()), Bitmap.Config.ARGB_8888)
        Canvas(b).drawText(plain, b.width / 2f, b.height * 0.62f, paint)
        return listOf(
            InkStroke(
                points = listOf(PointF(targetBox.left, targetBox.centerY()), PointF(targetBox.right, targetBox.centerY())),
                color = color,
                width = 3f,
                bitmapReveal = b,
                revealBounds = targetBox
            )
        )
    }

    // -------------------- 2. CHEMISTRY MOLECULE BONDS & ATOMS --------------------

    private data class AtomNode(val id: Int, val label: String, val x: Float, val y: Float, val color: Int)
    private data class BondEdge(val a: Int, val b: Int, val order: Int = 1)

    fun buildMoleculeStrokes(query: String, targetBox: RectF): List<InkStroke> {
        val q = query.lowercase().trim()
        val (atoms, bonds) = when {
            "glucose" in q || "c6h12o6" in q -> glucoseStructure()
            "co2" in q || "carbon dioxide" in q -> co2Structure()
            "h2o" in q || "water" in q -> waterStructure()
            "o2" in q || "oxygen" in q -> o2Structure()
            "ch4" in q || "methane" in q -> methaneStructure()
            "benzene" in q || "c6h6" in q || "c1ccccc1" in q -> benzeneStructure()
            "ethanol" in q || "c2h5oh" in q -> ethanolStructure()
            else -> glucoseStructure()
        }

        // Fit molecule coordinates into targetBox
        val minX = atoms.minOf { it.x }
        val maxX = atoms.maxOf { it.x }
        val minY = atoms.minOf { it.y }
        val maxY = atoms.maxOf { it.y }
        val mw = (maxX - minX).coerceAtLeast(1f)
        val mh = (maxY - minY).coerceAtLeast(1f)
        val scale = min(targetBox.width() / mw, targetBox.height() / mh) * 0.72f
        val offX = targetBox.centerX() - ((minX + maxX) / 2f) * scale
        val offY = targetBox.centerY() - ((minY + maxY) / 2f) * scale

        fun pt(a: AtomNode) = PointF(offX + a.x * scale, offY + a.y * scale)
        val nodeMap = atoms.associateBy { it.id }
        val out = mutableListOf<InkStroke>()
        val bondColor = Color.parseColor("#1E293B")
        val sw = (min(targetBox.width(), targetBox.height()) * 0.022f).coerceIn(2.5f, 5.2f)

        for (edge in bonds) {
            val a = nodeMap[edge.a] ?: continue
            val b = nodeMap[edge.b] ?: continue
            val p1 = pt(a)
            val p2 = pt(b)
            val dx = p2.x - p1.x
            val dy = p2.y - p1.y
            val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
            // Shorten ends slightly so lines stop cleanly around atom letters
            val trim = min(len * 0.24f, sw * 4.5f)
            val ux = dx / len
            val uy = dy / len
            val sx = p1.x + ux * trim
            val sy = p1.y + uy * trim
            val ex = p2.x - ux * trim
            val ey = p2.y - uy * trim

            if (edge.order == 1) {
                out.add(InkStroke(listOf(PointF(sx, sy), PointF(ex, ey)), bondColor, sw))
            } else {
                val nx = -uy * sw * 1.4f
                val ny = ux * sw * 1.4f
                out.add(InkStroke(listOf(PointF(sx + nx, sy + ny), PointF(ex + nx, ey + ny)), bondColor, sw * 0.85f))
                out.add(InkStroke(listOf(PointF(sx - nx, sy - ny), PointF(ex - nx, ey - ny)), bondColor, sw * 0.85f))
            }
        }

        // Draw atom labels with StrokeFont
        val chH = (min(targetBox.width(), targetBox.height()) * 0.12f).coerceIn(14f, 34f)
        val chW = chH * 0.56f
        val gap = chH * 0.16f
        for (atom in atoms) {
            if (atom.label.isBlank()) continue
            val center = pt(atom)
            val totalW = atom.label.length * chW + max(0, atom.label.length - 1) * gap
            val startX = center.x - totalW / 2f
            val startY = center.y - chH / 2f
            atom.label.uppercase().forEachIndexed { idx, ch ->
                val glyph = StrokeFont.glyphs[ch] ?: return@forEachIndexed
                val gx0 = startX + idx * (chW + gap)
                for (stroke in glyph) {
                    val pts = stroke.map { (gx, gy) -> PointF(gx0 + gx * chW, startY + gy * chH) }
                    if (pts.size >= 2) out.add(InkStroke(pts, atom.color, max(2f, chH * 0.14f)))
                }
            }
        }

        return out
    }

    private fun glucoseStructure(): Pair<List<AtomNode>, List<BondEdge>> {
        val cCol = Color.parseColor("#1E293B")
        val oCol = Color.parseColor("#DC2626")
        val ohCol = Color.parseColor("#0284C7")
        val atoms = listOf(
            AtomNode(1, "O", 0.5f, -0.86f, oCol),
            AtomNode(2, "C", 1.0f, 0.0f, cCol),
            AtomNode(3, "C", 0.5f, 0.86f, cCol),
            AtomNode(4, "C", -0.5f, 0.86f, cCol),
            AtomNode(5, "C", -1.0f, 0.0f, cCol),
            AtomNode(6, "C", -0.5f, -0.86f, cCol),
            AtomNode(7, "CH2OH", -0.85f, -1.72f, ohCol),
            AtomNode(8, "OH", 1.85f, 0.0f, ohCol),
            AtomNode(9, "OH", 0.92f, 1.65f, ohCol),
            AtomNode(10, "OH", -0.92f, 1.65f, ohCol),
            AtomNode(11, "OH", -1.85f, 0.0f, ohCol)
        )
        val bonds = listOf(
            BondEdge(1, 2), BondEdge(2, 3), BondEdge(3, 4),
            BondEdge(4, 5), BondEdge(5, 6), BondEdge(6, 1),
            BondEdge(6, 7), BondEdge(2, 8), BondEdge(3, 9),
            BondEdge(4, 10), BondEdge(5, 11)
        )
        return atoms to bonds
    }

    private fun co2Structure(): Pair<List<AtomNode>, List<BondEdge>> =
        listOf(
            AtomNode(1, "O", -1.2f, 0f, Color.parseColor("#DC2626")),
            AtomNode(2, "C", 0f, 0f, Color.parseColor("#1E293B")),
            AtomNode(3, "O", 1.2f, 0f, Color.parseColor("#DC2626"))
        ) to listOf(BondEdge(1, 2, 2), BondEdge(2, 3, 2))

    private fun waterStructure(): Pair<List<AtomNode>, List<BondEdge>> =
        listOf(
            AtomNode(1, "O", 0f, -0.45f, Color.parseColor("#DC2626")),
            AtomNode(2, "H", -0.95f, 0.45f, Color.parseColor("#0284C7")),
            AtomNode(3, "H", 0.95f, 0.45f, Color.parseColor("#0284C7"))
        ) to listOf(BondEdge(1, 2), BondEdge(1, 3))

    private fun o2Structure(): Pair<List<AtomNode>, List<BondEdge>> =
        listOf(
            AtomNode(1, "O", -0.7f, 0f, Color.parseColor("#DC2626")),
            AtomNode(2, "O", 0.7f, 0f, Color.parseColor("#DC2626"))
        ) to listOf(BondEdge(1, 2, 2))

    private fun methaneStructure(): Pair<List<AtomNode>, List<BondEdge>> =
        listOf(
            AtomNode(1, "C", 0f, 0f, Color.parseColor("#1E293B")),
            AtomNode(2, "H", 0f, -1f, Color.parseColor("#0284C7")),
            AtomNode(3, "H", 0f, 1f, Color.parseColor("#0284C7")),
            AtomNode(4, "H", -1f, 0f, Color.parseColor("#0284C7")),
            AtomNode(5, "H", 1f, 0f, Color.parseColor("#0284C7"))
        ) to listOf(BondEdge(1, 2), BondEdge(1, 3), BondEdge(1, 4), BondEdge(1, 5))

    private fun benzeneStructure(): Pair<List<AtomNode>, List<BondEdge>> {
        val cCol = Color.parseColor("#1E293B")
        val atoms = (0 until 6).map { i ->
            val a = i * PI / 3.0 - PI / 2.0
            AtomNode(i + 1, "C", cos(a).toFloat(), sin(a).toFloat(), cCol)
        }
        val bonds = listOf(
            BondEdge(1, 2, 2), BondEdge(2, 3, 1), BondEdge(3, 4, 2),
            BondEdge(4, 5, 1), BondEdge(5, 6, 2), BondEdge(6, 1, 1)
        )
        return atoms to bonds
    }

    private fun ethanolStructure(): Pair<List<AtomNode>, List<BondEdge>> =
        listOf(
            AtomNode(1, "CH3", -1.2f, 0.2f, Color.parseColor("#1E293B")),
            AtomNode(2, "CH2", 0f, -0.35f, Color.parseColor("#1E293B")),
            AtomNode(3, "OH", 1.2f, 0.2f, Color.parseColor("#DC2626"))
        ) to listOf(BondEdge(1, 2), BondEdge(2, 3))

    // -------------------- 3. HISTORICAL / DATA TIMELINE --------------------

    /**
     * Parses "1809:BORN IN KENTUCKY|1860:ELECTED PRESIDENT|1863:EMANCIPATION|1865:UNION SAVED"
     * into a crisp horizontal whiteboard timeline drawn stroke-by-stroke.
     */
    fun buildTimelineStrokes(spec: String, targetBox: RectF, accentColor: Int): List<InkStroke> {
        val rawEntries = if (spec.contains(';')) spec.split(';') else spec.split('|')
        val entries = rawEntries
            .mapNotNull { part ->
                val colonIdx = part.indexOf(':')
                val pipeIdx = part.indexOf('|')
                val sepIdx = when {
                    colonIdx > 0 && (pipeIdx < 0 || colonIdx < pipeIdx) -> colonIdx
                    pipeIdx > 0 -> pipeIdx
                    else -> -1
                }
                if (sepIdx > 0) part.substring(0, sepIdx).trim() to part.substring(sepIdx + 1).trim()
                else part.trim().takeIf { it.isNotEmpty() }?.let { "" to it }
            }
            .take(5)
        if (entries.isEmpty()) return emptyList()

        val out = mutableListOf<InkStroke>()
        val axisY = targetBox.centerY()
        val leftX = targetBox.left + targetBox.width() * 0.08f
        val rightX = targetBox.right - targetBox.width() * 0.08f
        val sw = max(2.5f, targetBox.height() * 0.022f)
        val ink = Color.parseColor("#1E293B")

        // Main horizontal timeline axis
        out.add(InkStroke(listOf(PointF(leftX, axisY), PointF(rightX, axisY)), ink, sw * 1.2f))

        val chH = min(18f, targetBox.height() * 0.14f).coerceAtLeast(11f)
        val chW = chH * 0.54f
        val gap = chH * 0.18f

        entries.forEachIndexed { idx, (year, label) ->
            val frac = if (entries.size == 1) 0.5f else idx.toFloat() / (entries.size - 1)
            val cx = leftX + (rightX - leftX) * frac
            val up = idx % 2 == 0
            val stemEndY = if (up) axisY - targetBox.height() * 0.16f else axisY + targetBox.height() * 0.16f

            // Node circle + vertical stem
            val r = sw * 2.2f
            val circlePts = (0..16).map { k ->
                val a = k * 2.0 * PI / 16.0
                PointF(cx + (cos(a) * r).toFloat(), axisY + (sin(a) * r).toFloat())
            }
            out.add(InkStroke(circlePts, accentColor, sw))
            out.add(InkStroke(listOf(PointF(cx, axisY), PointF(cx, stemEndY)), accentColor, sw * 0.85f))

            // Render year + label via Hindi/English-safe TextRevealSpec strictly outside the stem
            val boxW = max(130f, (rightX - leftX) / entries.size.coerceAtLeast(1) * 0.92f)
            val boxLeft = (cx - boxW / 2f).coerceIn(targetBox.left + 2f, (targetBox.right - boxW - 2f).coerceAtLeast(targetBox.left + 2f))
            val combinedText = listOf(year, label).filter { it.isNotBlank() }.joinToString("\n").take(36)
            if (combinedText.isNotEmpty()) {
                val lblBox = if (up) {
                    RectF(boxLeft, max(targetBox.top, stemEndY - targetBox.height() * 0.28f), boxLeft + boxW, stemEndY - 6f)
                } else {
                    RectF(boxLeft, stemEndY + 6f, boxLeft + boxW, min(targetBox.bottom, stemEndY + targetBox.height() * 0.28f))
                }
                val ts = min(20f, targetBox.height() * 0.085f).coerceAtLeast(14f)
                out.add(
                    InkStroke(
                        points = listOf(PointF(lblBox.left, lblBox.centerY()), PointF(lblBox.right, lblBox.centerY())),
                        color = ink,
                        width = 2f,
                        textReveal = com.primadex.drawingandstory.export.TextRevealSpec(
                            lines = combinedText.split('\n'),
                            startX = lblBox.centerX(),
                            startY = lblBox.centerY(),
                            textSize = ts,
                            lineHeight = ts * 1.2f,
                            color = ink,
                            alignCenter = true,
                            bounds = lblBox
                        )
                    )
                )
            }
        }
        return out
    }
}
