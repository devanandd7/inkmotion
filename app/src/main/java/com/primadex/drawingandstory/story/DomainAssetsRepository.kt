package com.primadex.drawingandstory.story

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import androidx.core.graphics.PathParser
import com.primadex.drawingandstory.export.InkStroke
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private data class MapCountryEntry(
    val id: String,
    val name: String,
    val pathData: String
)

private data class BioiconEntry(
    val name: String,
    val category: String,
    val license: String,
    val author: String
)

/**
 * Provides domain-specific open-source visual assets:
 * 1) World & country maps from bundled world_countries.json (stephanwagner/world-map-data)
 * 2) Scientific Biology SVGs from Bioicons (duerrsimon/bioicons) offline + online
 * 3) Historical & 2026 Political Leader Portraits (bundled + live Wikipedia REST API)
 *    converted into real hand-drawn sketch strokes + circular portrait reveal
 */
object DomainAssetsRepository {

    private val svgCache = ConcurrentHashMap<String, IconifySvgData>()
    private val bitmapCache = ConcurrentHashMap<String, Bitmap>()
    private var worldCountries: Map<String, MapCountryEntry>? = null
    private var worldWidth = 1000f
    private var worldHeight = 500f
    private var indiaOfficialData: IndiaMapAsset? = null
    private var indiaHistoricalData: IndiaMapAsset? = null
    private var bioIndex: List<BioiconEntry>? = null
    private val loadLock = Any()

    private data class IndiaMapAsset(
        val license: String,
        val minLon: Float,
        val maxLon: Float,
        val minLat: Float,
        val maxLat: Float,
        val primaryRings: List<List<Pair<Float, Float>>>,
        val extendedRings: List<List<Pair<Float, Float>>>
    )

    private val INDIA_PLACE_KEYWORDS = setOf(
        "india", "bharat", "hindustan", "dandi", "sabarmati", "champaran", "porbandar",
        "ahmedabad", "gujarat", "delhi", "new delhi", "mumbai", "bombay", "kolkata",
        "calcutta", "lahore", "amritsar", "wardha", "chauri", "kashmir", "ladakh",
        "bihar", "bengal", "punjab", "partition", "quit india", "swaraj", "satyagraha",
        "mahatma", "gandhi"
    )

    private val HISTORICAL_INDIA_KEYWORDS = setOf(
        "historical", "1947", "1942", "1930", "1920", "1917", "1915", "1869", "1857",
        "undivided", "british", "partition", "dandi", "sabarmati", "champaran", "porbandar",
        "lahore", "khilafat", "quit india", "gandhi"
    )

    private val INDIA_CITY_COORDS = mapOf(
        "porbandar" to Pair(21.64f, 69.63f),
        "sabarmati" to Pair(23.06f, 72.58f),
        "ahmedabad" to Pair(23.02f, 72.57f),
        "dandi" to Pair(20.89f, 72.80f),
        "champaran" to Pair(26.65f, 84.91f),
        "motihari" to Pair(26.65f, 84.91f),
        "delhi" to Pair(28.61f, 77.21f),
        "mumbai" to Pair(19.07f, 72.88f),
        "bombay" to Pair(19.07f, 72.88f),
        "kolkata" to Pair(22.57f, 88.36f),
        "calcutta" to Pair(22.57f, 88.36f),
        "lahore" to Pair(31.55f, 74.36f),
        "amritsar" to Pair(31.63f, 74.87f),
        "wardha" to Pair(20.74f, 78.60f),
        "chauri" to Pair(26.65f, 83.58f),
        "srinagar" to Pair(34.08f, 74.79f),
        "kashmir" to Pair(34.08f, 74.79f),
        "leh" to Pair(34.15f, 77.57f),
        "ladakh" to Pair(34.15f, 77.57f),
        "gujarat" to Pair(22.25f, 71.19f),
        "bihar" to Pair(25.60f, 85.13f),
        "bengal" to Pair(22.98f, 87.85f)
    )

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private val COUNTRY_ALIASES = mapOf(
        "usa" to "US", "united states" to "US", "america" to "US", "us" to "US",
        "india" to "IN", "bharat" to "IN", "in" to "IN",
        "uk" to "GB", "britain" to "GB", "england" to "GB", "united kingdom" to "GB", "gb" to "GB",
        "france" to "FR", "fr" to "FR",
        "germany" to "DE", "de" to "DE",
        "china" to "CN", "cn" to "CN",
        "russia" to "RU", "ru" to "RU",
        "japan" to "JP", "jp" to "JP",
        "brazil" to "BR", "br" to "BR",
        "canada" to "CA", "ca" to "CA",
        "australia" to "AU", "au" to "AU",
        "egypt" to "EG", "eg" to "EG",
        "italy" to "IT", "rome" to "IT", "it" to "IT",
        "greece" to "GR", "gr" to "GR",
        "mexico" to "MX", "mx" to "MX",
        "south africa" to "ZA", "za" to "ZA"
    )

    // -------------------- 1. WORLD & COUNTRY MAPS --------------------

    private fun ensureMaps(context: Context): Map<String, MapCountryEntry> {
        worldCountries?.let { return it }
        synchronized(loadLock) {
            worldCountries?.let { return it }
            val map = LinkedHashMap<String, MapCountryEntry>(450)
            try {
                val json = context.assets.open("maps/world_countries.json").bufferedReader().use { it.readText() }
                val root = JSONObject(json)
                worldWidth = root.optDouble("w", 1000.0).toFloat()
                worldHeight = root.optDouble("h", 500.0).toFloat()
                val countriesObj = root.optJSONObject("countries")
                if (countriesObj != null) {
                    val keys = countriesObj.keys()
                    while (keys.hasNext()) {
                        val id = keys.next()
                        val entry = countriesObj.optJSONObject(id) ?: continue
                        val d = entry.optString("d", "")
                        if (d.isNotEmpty()) {
                            map[id.uppercase()] = MapCountryEntry(id.uppercase(), entry.optString("n", id), d)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("DomainAssets", "Failed loading world_countries.json", e)
            }
            worldCountries = map
            return map
        }
    }

    private fun ensureIndiaMap(context: Context, historical: Boolean): IndiaMapAsset? {
        val cached = if (historical) indiaHistoricalData else indiaOfficialData
        if (cached != null) return cached
        synchronized(loadLock) {
            val recheck = if (historical) indiaHistoricalData else indiaOfficialData
            if (recheck != null) return recheck
            val assetPath = if (historical) "maps/india_historical.json" else "maps/india_official.json"
            return try {
                val json = context.assets.open(assetPath).bufferedReader().use { it.readText() }
                val root = JSONObject(json)
                val b = root.getJSONObject("bounds")
                fun parseRingArray(arr: JSONArray?): List<List<Pair<Float, Float>>> {
                    if (arr == null) return emptyList()
                    val out = ArrayList<List<Pair<Float, Float>>>(arr.length())
                    for (i in 0 until arr.length()) {
                        val ring = arr.optJSONArray(i) ?: continue
                        val pts = ArrayList<Pair<Float, Float>>(ring.length())
                        for (j in 0 until ring.length()) {
                            val pt = ring.optJSONArray(j) ?: continue
                            pts.add(pt.optDouble(0).toFloat() to pt.optDouble(1).toFloat())
                        }
                        if (pts.size >= 3) out.add(pts)
                    }
                    return out
                }
                val asset = IndiaMapAsset(
                    license = root.optString("license", "Survey of India aligned India boundary (MIT)"),
                    minLon = b.getDouble("minLon").toFloat(),
                    maxLon = b.getDouble("maxLon").toFloat(),
                    minLat = b.getDouble("minLat").toFloat(),
                    maxLat = b.getDouble("maxLat").toFloat(),
                    primaryRings = parseRingArray(root.optJSONArray("indiaRings")),
                    extendedRings = parseRingArray(root.optJSONArray("extendedRings"))
                )
                if (historical) indiaHistoricalData = asset else indiaOfficialData = asset
                asset
            } catch (e: Exception) {
                Log.w("DomainAssets", "Failed loading $assetPath", e)
                null
            }
        }
    }

    private fun buildIndiaSpecificMapStrokes(
        context: Context,
        regionQuery: String,
        targetBox: RectF,
        highlightColor: Int
    ): List<InkStroke> {
        val lower = regionQuery.lowercase()
        val isHistorical = HISTORICAL_INDIA_KEYWORDS.any { it in lower }
        val asset = ensureIndiaMap(context, isHistorical) ?: return emptyList()

        val lonSpan = (asset.maxLon - asset.minLon).coerceAtLeast(1f)
        val latSpan = (asset.maxLat - asset.minLat).coerceAtLeast(1f)
        val padScale = min(targetBox.width() / lonSpan, targetBox.height() / latSpan) * 0.90f
        val drawW = lonSpan * padScale
        val drawH = latSpan * padScale
        val offX = targetBox.left + (targetBox.width() - drawW) / 2f
        val offY = targetBox.top + (targetBox.height() - drawH) / 2f

        fun projLonLat(lon: Float, lat: Float): PointF {
            val x = offX + (lon - asset.minLon) * padScale
            val y = offY + (asset.maxLat - lat) * padScale
            return PointF(
                x.coerceIn(targetBox.left + 3f, targetBox.right - 3f),
                y.coerceIn(targetBox.top + 3f, targetBox.bottom - 3f)
            )
        }

        val fillLayers = mutableListOf<SvgFillLayer>()
        val strokes = mutableListOf<InkStroke>()
        val outlineColor = Color.parseColor("#1E293B")
        val primaryFill = if (isHistorical) Color.parseColor("#FEF3C7") else Color.parseColor("#DBEAFE")
        val extFill = Color.parseColor("#FDE68A")
        val sw = max(2.2f, min(targetBox.width(), targetBox.height()) * 0.009f)

        fun addRings(rings: List<List<Pair<Float, Float>>>, fillCol: Int, drawOutline: Boolean) {
            for (ring in rings) {
                val pts = ring.map { (lon, lat) -> projLonLat(lon, lat) }
                if (pts.size < 3) continue
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    for (k in 1 until pts.size) lineTo(pts[k].x, pts[k].y)
                    close()
                }
                val b = RectF().also { path.computeBounds(it, true) }
                fillLayers.add(SvgFillLayer(path, fillCol, b))
                if (drawOutline && pts.size >= 6) {
                    strokes.add(InkStroke(pts, outlineColor, sw))
                }
            }
        }

        if (asset.extendedRings.isNotEmpty()) {
            addRings(asset.extendedRings, extFill, drawOutline = true)
        }
        addRings(asset.primaryRings, primaryFill, drawOutline = true)

        // Keep top ~18 longest boundary strokes so drawing stays snappy while showing full India + J&K
        val keptBoundaries = if (strokes.size > 18) {
            strokes.withIndex().sortedByDescending { it.value.length }.take(18).sortedBy { it.index }.map { it.value }
        } else strokes

        val out = mutableListOf<InkStroke>()
        out.addAll(keptBoundaries)

        val mapBounds = RectF(offX, offY, offX + drawW, offY + drawH)
        if (fillLayers.isNotEmpty()) {
            out.add(
                InkStroke(
                    points = listOf(PointF(mapBounds.left, mapBounds.centerY()), PointF(mapBounds.right, mapBounds.centerY())),
                    color = highlightColor,
                    width = 1f,
                    fillLayers = fillLayers,
                    revealBounds = mapBounds
                )
            )
        }

        // Plot lat-long markers & animated dotted route if specific Indian cities/places appear
        val matchedPins = mutableListOf<Pair<String, PointF>>()
        if ("dandi" in lower || "sabarmati" in lower) {
            INDIA_CITY_COORDS["sabarmati"]?.let { matchedPins.add("Sabarmati" to projLonLat(it.second, it.first)) }
            INDIA_CITY_COORDS["dandi"]?.let { matchedPins.add("Dandi" to projLonLat(it.second, it.first)) }
        } else {
            for ((city, coord) in INDIA_CITY_COORDS) {
                if (city in lower && matchedPins.none { it.first.equals(city, true) }) {
                    matchedPins.add(city.replaceFirstChar { it.uppercase() } to projLonLat(coord.second, coord.first))
                    if (matchedPins.size >= 3) break
                }
            }
        }
        if (matchedPins.isEmpty() && ("partition" in lower || "1947" in lower)) {
            INDIA_CITY_COORDS["delhi"]?.let { matchedPins.add("Delhi" to projLonLat(it.second, it.first)) }
            INDIA_CITY_COORDS["lahore"]?.let { matchedPins.add("Lahore" to projLonLat(it.second, it.first)) }
        }

        // Animated dashed route connecting 2 matched cities (e.g. Sabarmati -> Dandi 24-day march)
        val routeColor = Color.parseColor("#DC2626")
        if (matchedPins.size >= 2) {
            val pA = matchedPins[0].second
            val pB = matchedPins[1].second
            val dashCount = 7
            for (d in 0 until dashCount) {
                val f0 = d.toFloat() / dashCount
                val f1 = (d + 0.55f) / dashCount
                out.add(
                    InkStroke(
                        points = listOf(
                            PointF(pA.x + (pB.x - pA.x) * f0, pA.y + (pB.y - pA.y) * f0),
                            PointF(pA.x + (pB.x - pA.x) * f1, pA.y + (pB.y - pA.y) * f1)
                        ),
                        color = routeColor,
                        width = sw * 1.4f
                    )
                )
            }
        }

        // Draw crisp pin dots + labels right on the projected lat-long points (alternate above/below to avoid overlap)
        val pinR = max(5.5f, min(targetBox.width(), targetBox.height()) * 0.025f)
        val placedLabelCenters = mutableListOf<PointF>()
        for ((pinIdx, pair) in matchedPins.withIndex()) {
            val (cityName, pt) = pair
            val ringPts = (0..14).map { k ->
                val a = k * 2.0 * Math.PI / 14.0
                PointF(pt.x + (kotlin.math.cos(a) * pinR).toFloat(), pt.y + (kotlin.math.sin(a) * pinR).toFloat())
            }
            out.add(InkStroke(ringPts, routeColor, sw * 1.3f, fill = true))
            val placeBelow = pinIdx % 2 == 1 || placedLabelCenters.any { kotlin.math.abs(it.x - pt.x) < 95f && kotlin.math.abs(it.y - pt.y) < 42f }
            val lblTop = if (placeBelow) {
                (pt.y + pinR + 4f).coerceAtMost(targetBox.bottom - 26f)
            } else {
                (pt.y - pinR - 30f).coerceAtLeast(targetBox.top)
            }
            val lblBot = (lblTop + 26f).coerceAtMost(targetBox.bottom)
            placedLabelCenters.add(PointF(pt.x, (lblTop + lblBot) / 2f))
            val lblBox = RectF(
                (pt.x - 90f).coerceAtLeast(targetBox.left),
                lblTop,
                (pt.x + 90f).coerceAtMost(targetBox.right),
                lblBot
            )
            out.add(
                InkStroke(
                    points = listOf(PointF(lblBox.left, lblBox.centerY()), PointF(lblBox.right, lblBox.centerY())),
                    color = outlineColor,
                    width = 2f,
                    textReveal = com.primadex.drawingandstory.export.TextRevealSpec(
                        lines = listOf(cityName),
                        startX = lblBox.centerX(),
                        startY = lblBox.bottom - 4f,
                        textSize = max(14f, pinR * 2.1f),
                        lineHeight = max(18f, pinR * 2.4f),
                        color = routeColor,
                        alignCenter = true,
                        bounds = lblBox
                    )
                )
            )
        }
        return out
    }

    fun buildMapStrokes(
        context: Context,
        regionQuery: String,
        targetBox: RectF,
        highlightColor: Int
    ): List<InkStroke> {
        val lowerQuery = regionQuery.lowercase()
        if (INDIA_PLACE_KEYWORDS.any { it in lowerQuery }) {
            val indiaResult = buildIndiaSpecificMapStrokes(context, regionQuery, targetBox, highlightColor)
            if (indiaResult.isNotEmpty()) return indiaResult
        }

        val countries = ensureMaps(context)
        if (countries.isEmpty()) return emptyList()

        val tokens = regionQuery.split(',', '|', ';', ' ')
            .map { it.trim().lowercase() }
            .filter { it.length >= 2 }

        val highlightIds = mutableSetOf<String>()
        // Check multi-word country aliases first (e.g. "south africa", "united states")
        for ((alias, code) in COUNTRY_ALIASES) {
            if (alias.length >= 3 && alias in lowerQuery && countries.containsKey(code)) {
                highlightIds.add(code)
            }
        }
        var showWorld = lowerQuery.isBlank() || tokens.any { it == "world" || it == "earth" || it == "globe" }
        if (highlightIds.isEmpty()) {
            for (t in tokens) {
                val code = COUNTRY_ALIASES[t] ?: t.uppercase()
                if (countries.containsKey(code)) {
                    highlightIds.add(code)
                } else {
                    countries.values.firstOrNull { it.name.lowercase() == t }?.let {
                        highlightIds.add(it.id)
                    }
                }
            }
        }
        if (highlightIds.isEmpty()) showWorld = true

        val parsedHighlight = mutableListOf<Pair<String, Path>>()
        val highlightBounds = RectF()
        var hasHighlightBounds = false

        for (id in highlightIds) {
            val entry = countries[id] ?: continue
            val p = try { PathParser.createPathFromPathData(entry.pathData) } catch (_: Exception) { null } ?: continue
            parsedHighlight.add(id to p)
            val b = RectF().also { p.computeBounds(it, true) }
            if (!hasHighlightBounds) {
                highlightBounds.set(b)
                hasHighlightBounds = true
            } else {
                highlightBounds.union(b)
            }
        }

        val viewBounds = if (!showWorld && hasHighlightBounds && highlightBounds.width() > 5f && highlightBounds.height() > 5f) {
            val padX = highlightBounds.width() * 0.28f
            val padY = highlightBounds.height() * 0.28f
            RectF(
                max(0f, highlightBounds.left - padX),
                max(0f, highlightBounds.top - padY),
                min(worldWidth, highlightBounds.right + padX),
                min(worldHeight, highlightBounds.bottom + padY)
            )
        } else {
            RectF(0f, 0f, worldWidth, worldHeight)
        }

        val scale = min(targetBox.width() / viewBounds.width().coerceAtLeast(1f), targetBox.height() / viewBounds.height().coerceAtLeast(1f)) * 0.94f
        val drawW = viewBounds.width() * scale
        val drawH = viewBounds.height() * scale
        val offX = targetBox.left + (targetBox.width() - drawW) / 2f
        val offY = targetBox.top + (targetBox.height() - drawH) / 2f

        val matrix = Matrix().apply {
            postTranslate(-viewBounds.left, -viewBounds.top)
            postScale(scale, scale)
            postTranslate(offX, offY)
        }

        // Strict targetBox clip path so neighbor countries NEVER bleed onto scene title or expand orange loop
        val strictClipBox = RectF(offX, offY, offX + drawW, offY + drawH)
        val clipPath = Path().apply { addRect(strictClipBox, Path.Direction.CW) }

        val outStrokes = mutableListOf<InkStroke>()
        val fillLayers = mutableListOf<SvgFillLayer>()
        val strokeSamples = mutableListOf<InkStroke>()

        val outlineColor = Color.parseColor("#1E293B")
        val contextFillColor = Color.parseColor("#E2E8F0")
        val contextBorderColor = Color.parseColor("#94A3B8")

        for ((id, entry) in countries) {
            if (id in highlightIds) continue
            val raw = try { PathParser.createPathFromPathData(entry.pathData) } catch (_: Exception) { null } ?: continue
            val rawB = RectF().also { raw.computeBounds(it, true) }
            if (!RectF.intersects(rawB, viewBounds)) continue

            val mapped = Path(raw).apply { transform(matrix) }
            mapped.op(clipPath, Path.Op.INTERSECT)
            val mb = RectF().also { mapped.computeBounds(it, true) }
            if (mb.width() < 2f || mb.height() < 2f) continue
            fillLayers.add(SvgFillLayer(mapped, contextFillColor, mb))
            if (mb.width() + mb.height() > 28f) {
                samplePath(mapped, contextBorderColor, 1.8f, maxSteps = 26, clipRect = strictClipBox)?.let { strokeSamples.add(it) }
            }
        }

        for ((_, raw) in parsedHighlight) {
            val mapped = Path(raw).apply { transform(matrix) }
            mapped.op(clipPath, Path.Op.INTERSECT)
            val mb = RectF().also { mapped.computeBounds(it, true) }
            fillLayers.add(SvgFillLayer(mapped, highlightColor, mb))
            val pm = PathMeasure(mapped, false)
            val pos = FloatArray(2)
            do {
                if (pm.length >= 8f) {
                    val steps = ceil(pm.length / 10f).toInt().coerceIn(8, 60)
                    val pts = ArrayList<PointF>(steps + 1)
                    for (s in 0..steps) {
                        if (pm.getPosTan(pm.length * s / steps, pos, null)) {
                            pts.add(PointF(pos[0].coerceIn(strictClipBox.left, strictClipBox.right), pos[1].coerceIn(strictClipBox.top, strictClipBox.bottom)))
                        }
                    }
                    if (pts.size >= 2) strokeSamples.add(InkStroke(pts, outlineColor, 2.8f))
                }
            } while (pm.nextContour())
        }

        val kept = if (strokeSamples.size > 28) {
            strokeSamples.withIndex()
                .sortedByDescending { it.value.length }
                .take(28)
                .sortedBy { it.index }
                .map { it.value }
        } else strokeSamples

        outStrokes.addAll(kept)
        if (fillLayers.isNotEmpty()) {
            outStrokes.add(
                InkStroke(
                    points = listOf(PointF(strictClipBox.left, strictClipBox.centerY()), PointF(strictClipBox.right, strictClipBox.centerY())),
                    color = highlightColor,
                    width = 1f,
                    fillLayers = fillLayers,
                    revealBounds = strictClipBox
                )
            )
        }
        return outStrokes
    }

    private fun samplePath(path: Path, color: Int, width: Float, maxSteps: Int, clipRect: RectF? = null): InkStroke? {
        val pm = PathMeasure(path, false)
        if (pm.length < 6f) return null
        val steps = ceil(pm.length / 12f).toInt().coerceIn(6, maxSteps)
        val pos = FloatArray(2)
        val pts = ArrayList<PointF>(steps + 1)
        for (i in 0..steps) {
            if (pm.getPosTan(pm.length * i / steps, pos, null)) {
                val px = clipRect?.let { pos[0].coerceIn(it.left, it.right) } ?: pos[0]
                val py = clipRect?.let { pos[1].coerceIn(it.top, it.bottom) } ?: pos[1]
                pts.add(PointF(px, py))
            }
        }
        return if (pts.size >= 2) InkStroke(pts, color, width) else null
    }

    // -------------------- 2. BIOICONS BIOLOGY SVGs --------------------

    private fun ensureBioIndex(context: Context): List<BioiconEntry> {
        bioIndex?.let { return it }
        synchronized(loadLock) {
            bioIndex?.let { return it }
            val list = ArrayList<BioiconEntry>(2900)
            try {
                val json = context.assets.open("bioicons/index.json").bufferedReader().use { it.readText() }
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    list.add(
                        BioiconEntry(
                            name = o.optString("name", ""),
                            category = o.optString("category", ""),
                            license = o.optString("license", "cc-0"),
                            author = o.optString("author", "")
                        )
                    )
                }
            } catch (e: Exception) {
                Log.w("DomainAssets", "Bioicons index read failed", e)
            }
            bioIndex = list
            return list
        }
    }

    fun resolveBioiconSvg(context: Context, query: String): IconifySvgData? {
        val q = query.lowercase().trim()
        val offlineAsset = when {
            "chloroplast" in q -> "bioicons/svgs/chloroplast.svg"
            "leaf" in q || "photosynth" in q -> "bioicons/svgs/leaf.svg"
            "seedling" in q || "plant" in q -> "bioicons/svgs/dicotseedling.svg"
            "mitochond" in q || "atp" in q -> "bioicons/svgs/mitochondria.svg"
            "dna" in q || "gene" in q || "helix" in q -> "bioicons/svgs/dna_double_helix.svg"
            "neuron" in q || "nerve" in q -> "bioicons/svgs/pyramidal_neuron.svg"
            "cell" in q -> "bioicons/svgs/simple_cell1.svg"
            else -> null
        }
        if (offlineAsset != null) {
            svgCache[offlineAsset]?.let { return it }
            loadAssetSvg(context, offlineAsset, "bio:$q")?.let {
                svgCache[offlineAsset] = it
                return it
            }
        }

        val tokens = q.split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }
        if (tokens.isNotEmpty()) {
            val match = ensureBioIndex(context).maxByOrNull { entry ->
                val lower = entry.name.lowercase()
                var score = 0
                for (t in tokens) {
                    if (lower == t) score += 20
                    else if (lower.contains(t)) score += 8
                }
                if (entry.license == "cc-0") score += 2
                score
            }
            if (match != null && tokens.any { match.name.lowercase().contains(it) }) {
                val key = "bio:${match.license}/${match.category}/${match.name}"
                svgCache[key]?.let { return it }
                val cacheFile = File(context.cacheDir, "bio_cache/${match.name}.svg")
                if (cacheFile.exists()) {
                    parseRawSvgMarkup(key, "bioicons", cacheFile.readText())?.let {
                        svgCache[key] = it
                        return it
                    }
                }
                val url = "https://raw.githubusercontent.com/duerrsimon/bioicons/main/static/icons/" +
                    "${match.license}/${match.category}/${URLEncoder.encode(match.author, "UTF-8").replace("+", "%20")}/${match.name}.svg"
                fetchSvgUrl(url, key, "bioicons", cacheFile)?.let { return it }
            }
        }

        return IconifyRepository.resolveIcon(context, query)
    }

    // -------------------- 3. HISTORICAL & POLITICAL LEADER PORTRAITS --------------------

    fun buildPortraitStrokes(
        context: Context,
        personQuery: String,
        targetBox: RectF,
        accentColor: Int
    ): List<InkStroke> {
        val rawBmp = resolvePortraitBitmap(context, personQuery)
        if (rawBmp != null) {
            return convertPortraitBitmapToWhiteboard(rawBmp, targetBox, accentColor)
        }

        // Fallback to Iconify bust/person icon if completely offline & unknown person
        val fallbackSvg = IconifyRepository.resolveIcon(context, personQuery, "openmoji:bust-in-silhouette")
        if (fallbackSvg != null) {
            val parsed = IconifySvgParser.parseToTargetBox(fallbackSvg, targetBox)
            if (parsed.outlineStrokes.isNotEmpty()) return parsed.outlineStrokes
        }
        return emptyList()
    }

    // -------------------- 3b. GENERAL WIKIPEDIA / WIKIMEDIA PHOTO RESOLVER --------------------

    private val photoBitmapCache = ConcurrentHashMap<String, Bitmap>()

    /**
     * Resolves a real photo bitmap for any Wikipedia/Wikimedia query:
     * - "White House", "Gettysburg Address", "Emancipation Proclamation" -> Wikipedia lead image
     * - "File:Abraham_Lincoln_1860.jpg" -> Wikimedia Commons file directly
     * - "https://..." -> direct download
     * Cached in memory + disk (photo_cache) so repeated scenes are instant/offline.
     */
    fun resolvePhotoBitmap(context: Context, query: String): Bitmap? {
        val raw = query.trim()
        if (raw.isEmpty()) return null
        val q = raw.lowercase()
        photoBitmapCache[q]?.let { return it }

        // 1) Offline bundled verified portraits
        val offlineAsset = when {
            "gandhi" in q || "mahatma" in q || "mohandas" in q || "satyagraha" in q -> "portraits/mahatma_gandhi.jpg"
            "lincoln" in q || "abraham" in q -> "portraits/abraham_lincoln.jpg"
            "modi" in q || "narendra" in q -> "portraits/narendra_modi.jpg"
            "rahul" in q -> "portraits/rahul_gandhi.png"
            "lalu" in q || "prasad yadav" in q -> "portraits/lalu_yadav.jpg"
            "kejriwal" in q || "arvind" in q -> "portraits/arvind_kejriwal.jpg"
            else -> null
        }
        if (offlineAsset != null) {
            try {
                context.assets.open(offlineAsset).use { stream ->
                    BitmapFactory.decodeStream(stream)?.let { bmp ->
                        photoBitmapCache[q] = bmp
                        return bmp
                    }
                }
            } catch (_: Exception) {}
        }

        // 2) Disk cache
        val slug = q.replace(Regex("[^a-z0-9]+"), "_").trim('_').take(80).ifEmpty { "photo" }
        val cacheFile = File(context.cacheDir, "photo_cache/$slug.img")
        if (cacheFile.exists() && cacheFile.length() > 500) {
            BitmapFactory.decodeFile(cacheFile.absolutePath)?.let { bmp ->
                photoBitmapCache[q] = bmp
                return bmp
            }
        }

        // 3) Resolve image URL
        val url: String? = try {
            when {
                raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
                raw.startsWith("//") -> "https:$raw"
                raw.startsWith("File:", true) || raw.startsWith("Image:", true) -> {
                    val fileName = raw.substringAfter(':').trim().replace(' ', '_')
                    val enc = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
                    "https://commons.wikimedia.org/wiki/Special:FilePath/$enc?width=960"
                }
                else -> fetchWikipediaThumbnailUrl(raw)
            }
        } catch (t: Throwable) {
            Log.w("DomainAssets", "photo url error for '$raw': ${t.message}")
            null
        }
        if (url.isNullOrBlank()) {
            Log.w("DomainAssets", "photo url null for '$raw'")
            return null
        }
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "InkMotionApp/1.0 (https://github.com/devanandd7/inkmotion)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w("DomainAssets", "photo http ${resp.code} for '$raw' url=$url")
                    return null
                }
                val bytes = resp.body.bytes()
                if (bytes.size <= 500) {
                    Log.w("DomainAssets", "photo too small for '$raw' bytes=${bytes.size}")
                    return null
                }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp == null) {
                    Log.w("DomainAssets", "photo decode failed for '$raw' bytes=${bytes.size}")
                    return null
                }
                cacheFile.parentFile?.mkdirs()
                cacheFile.writeBytes(bytes)
                photoBitmapCache[q] = bmp
                bmp
            }
        } catch (t: Throwable) {
            Log.w("DomainAssets", "photo fetch error for '$raw': ${t.javaClass.simpleName} ${t.message}")
            null
        }
    }

    fun buildPhotoCardStrokes(
        context: Context,
        query: String,
        targetBox: RectF,
        accentColor: Int
    ): List<InkStroke>? {
        val bmp = resolvePhotoBitmap(context, query) ?: return null
        return convertPortraitBitmapToWhiteboard(bmp, targetBox, accentColor)
    }

    private fun resolvePortraitBitmap(context: Context, personQuery: String): Bitmap? {
        // Prefer the generalized photo resolver (handles offline portraits, cache, wiki, File: titles & URLs)
        resolvePhotoBitmap(context, personQuery)?.let { return it }
        val q = personQuery.lowercase().trim()
        bitmapCache[q]?.let { return it }

        // 1. Offline bundled verified portraits (Gandhi + Lincoln + 2026 Indian leaders)
        val offlineAsset = when {
            "gandhi" in q || "mahatma" in q || "mohandas" in q || "satyagraha" in q -> "portraits/mahatma_gandhi.jpg"
            "lincoln" in q || "abraham" in q -> "portraits/abraham_lincoln.jpg"
            "modi" in q || "narendra" in q -> "portraits/narendra_modi.jpg"
            "rahul" in q -> "portraits/rahul_gandhi.png"
            "lalu" in q || "prasad yadav" in q -> "portraits/lalu_yadav.jpg"
            "kejriwal" in q || "arvind" in q -> "portraits/arvind_kejriwal.jpg"
            else -> null
        }
        if (offlineAsset != null) {
            try {
                context.assets.open(offlineAsset).use { stream ->
                    BitmapFactory.decodeStream(stream)?.let { bmp ->
                        bitmapCache[q] = bmp
                        return bmp
                    }
                }
            } catch (_: Exception) {}
        }

        // 2. Disk cache check
        val slug = q.replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "person" }
        val cacheFile = File(context.cacheDir, "portrait_cache/$slug.img")
        if (cacheFile.exists() && cacheFile.length() > 500) {
            BitmapFactory.decodeFile(cacheFile.absolutePath)?.let { bmp ->
                bitmapCache[q] = bmp
                return bmp
            }
        }

        // 3. Live Wikipedia REST Summary API + Search API fallback (100% free, works for any famous leader/scientist)
        val wikiThumbUrl = fetchWikipediaThumbnailUrl(personQuery)
        if (wikiThumbUrl != null) {
            try {
                val req = Request.Builder()
                    .url(wikiThumbUrl)
                    .header("User-Agent", "InkMotionApp/1.0 (https://github.com/devanandd7/inkmotion)")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val bytes = resp.body.bytes()
                        if (bytes.size > 500) {
                            cacheFile.parentFile?.mkdirs()
                            cacheFile.writeBytes(bytes)
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { bmp ->
                                bitmapCache[q] = bmp
                                return bmp
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }

    private fun fetchWikipediaThumbnailUrl(query: String): String? {
        val cleaned = query.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return null

        // Direct summary try (e.g., "Narendra Modi" -> "Narendra_Modi")
        val directSlug = URLEncoder.encode(cleaned.replace(' ', '_'), "UTF-8")
        queryWikiSummaryThumb("https://en.wikipedia.org/api/rest_v1/page/summary/$directSlug")?.let { return it }

        // Fallback: Wikipedia search API to resolve fuzzy names (e.g. "Modi" -> "Narendra Modi", "Lalu" -> "Lalu Prasad Yadav")
        return try {
            val searchQ = URLEncoder.encode(cleaned, "UTF-8")
            val searchUrl = "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$searchQ&srlimit=1&format=json"
            val req = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", "InkMotionApp/1.0 (https://github.com/devanandd7/inkmotion)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body.string()
                val title = JSONObject(body)
                    .optJSONObject("query")
                    ?.optJSONArray("search")
                    ?.optJSONObject(0)
                    ?.optString("title")
                if (title.isNullOrBlank()) return null
                val titleSlug = URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
                queryWikiSummaryThumb("https://en.wikipedia.org/api/rest_v1/page/summary/$titleSlug")
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryWikiSummaryThumb(url: String): String? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "InkMotionApp/1.0 (https://github.com/devanandd7/inkmotion)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body.string())
                // Skip disambiguation pages or non-person unrelated matches
                val typeStr = obj.optString("type", "")
                if (typeStr == "disambiguation") return null
                val thumb = obj.optJSONObject("thumbnail")?.optString("source")?.takeIf { it.isNotBlank() }
                val orig = obj.optJSONObject("originalimage")?.optString("source")?.takeIf { it.isNotBlank() }
                // Crisp 960px lead photo for the rectangular photo card (use classic upload CDN, memory safe)
                thumb?.replace("://thumb.wikimedia.org/", "://upload.wikimedia.org/")
                    ?.replace(Regex("/(\\d+)px-"), "/960px-")
                    ?: orig
            }
        } catch (t: Exception) {
            Log.w("DomainAssets", "wiki summary thumb failed: ${t.javaClass.simpleName} ${t.message}")
            null
        }
    }

    /**
     * Converts a portrait/photo Bitmap into a clean rectangular "sketch card" (no circular frame):
     * 1) Hand-drawn rounded-rectangle card outline + Sobel facial/contour sketch InkStrokes
     * 2) Rounded-rectangle framed photo card BitmapReveal (left->right wipe once sketch finishes)
     */
    private fun convertPortraitBitmapToWhiteboard(
        src: Bitmap,
        targetBox: RectF,
        accentColor: Int
    ): List<InkStroke> {
        // Card aspect follows the source image (portraits ~0.72-1.0, landscapes/buildings up to ~1.7)
        val srcAspect = (src.width.toFloat() / src.height.coerceAtLeast(1)).coerceIn(0.72f, 1.7f)
        val maxH = targetBox.height() * 0.94f
        val maxW = targetBox.width() * 0.94f
        var cardH = maxH
        var cardW = cardH * srcAspect
        if (cardW > maxW) {
            cardW = maxW
            cardH = cardW / srcAspect
        }
        val left = targetBox.centerX() - cardW / 2f
        val top = targetBox.centerY() - cardH / 2f
        val frameRect = RectF(left, top, left + cardW, top + cardH)

        // 1) Center-top biased crop matching the card aspect ratio
        val cropW: Int
        val cropH: Int
        if (src.width.toFloat() / src.height.coerceAtLeast(1) > srcAspect) {
            cropH = src.height
            cropW = (cropH * srcAspect).toInt().coerceIn(1, src.width)
        } else {
            cropW = src.width
            cropH = (cropW / srcAspect).toInt().coerceIn(1, src.height)
        }
        val cropX = (src.width - cropW) / 2
        val cropY = ((src.height - cropH) * 0.15f).toInt().coerceIn(0, (src.height - cropH).coerceAtLeast(0))

        // 2) Rounded-rectangle "polaroid" photo card bitmap (white border, soft shadow, accent outline)
        val outW = 420
        val outH = (outW / srcAspect).toInt().coerceAtLeast(160)
        val cardBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val cCanvas = Canvas(cardBmp)
        val radius = outW * 0.075f
        val borderInset = 12f
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(34, 15, 23, 42) }
        cCanvas.drawRoundRect(RectF(6f, 9f, outW - 2f, outH - 1f), radius, radius, shadowPaint)
        val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        cCanvas.drawRoundRect(RectF(0f, 0f, outW - 8f, outH - 8f), radius, radius, cardBgPaint)
        val photoRect = RectF(borderInset, borderInset, outW - 8f - borderInset, outH - 8f - borderInset)
        val clipPath = Path().apply { addRoundRect(photoRect, radius * 0.72f, radius * 0.72f, Path.Direction.CW) }
        cCanvas.save()
        cCanvas.clipPath(clipPath)
        cCanvas.drawBitmap(
            src,
            Rect(cropX, cropY, cropX + cropW, cropY + cropH),
            photoRect,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )
        cCanvas.restore()
        val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = Color.argb(120, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        }
        cCanvas.drawRoundRect(RectF(2f, 2f, outW - 10f, outH - 10f), radius, radius, cardBorderPaint)

        // 3) Sobel edge contours across the full rectangular photo area
        val gSize = 112
        val small = Bitmap.createScaledBitmap(
            Bitmap.createBitmap(src, cropX, cropY, cropW, cropH),
            gSize,
            gSize,
            true
        )
        val pixels = IntArray(gSize * gSize)
        small.getPixels(pixels, 0, gSize, 0, 0, gSize, gSize)
        small.recycle()
        val lum = FloatArray(gSize * gSize)
        for (i in pixels.indices) {
            val p = pixels[i]
            lum[i] = 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)
        }
        val edgeMap = BooleanArray(gSize * gSize)
        for (y in 2 until gSize - 2) {
            for (x in 2 until gSize - 2) {
                val idx = y * gSize + x
                val gx = -lum[idx - gSize - 1] + lum[idx - gSize + 1] -
                    2f * lum[idx - 1] + 2f * lum[idx + 1] -
                    lum[idx + gSize - 1] + lum[idx + gSize + 1]
                val gy = -lum[idx - gSize - 1] - 2f * lum[idx - gSize] - lum[idx - gSize + 1] +
                    lum[idx + gSize - 1] + 2f * lum[idx + gSize] + lum[idx + gSize + 1]
                if (hypot(gx, gy) > 105f) edgeMap[idx] = true
            }
        }

        val photoLeft = frameRect.left + frameRect.width() * (borderInset / outW.toFloat())
        val photoTop = frameRect.top + frameRect.height() * (borderInset / outH.toFloat())
        val photoW = frameRect.width() * ((outW - 8f - borderInset * 2f) / outW.toFloat())
        val photoH = frameRect.height() * ((outH - 8f - borderInset * 2f) / outH.toFloat())

        // Trace connected edge chains into smooth InkStrokes
        val visited = BooleanArray(gSize * gSize)
        val chains = mutableListOf<List<PointF>>()
        val dxs = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1)
        val dys = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)
        for (y in 2 until gSize - 2) {
            for (x in 2 until gSize - 2) {
                val startIdx = y * gSize + x
                if (!edgeMap[startIdx] || visited[startIdx]) continue
                val chain = mutableListOf<PointF>()
                var curX = x
                var curY = y
                while (chain.size < 45) {
                    val idx = curY * gSize + curX
                    visited[idx] = true
                    chain.add(
                        PointF(
                            photoLeft + (curX.toFloat() / gSize.toFloat()) * photoW,
                            photoTop + (curY.toFloat() / gSize.toFloat()) * photoH
                        )
                    )
                    var nextFound = false
                    for (k in 0 until 8) {
                        val nx = curX + dxs[k]
                        val ny = curY + dys[k]
                        if (nx in 1 until gSize - 1 && ny in 1 until gSize - 1) {
                            val nIdx = ny * gSize + nx
                            if (edgeMap[nIdx] && !visited[nIdx]) {
                                curX = nx
                                curY = ny
                                nextFound = true
                                break
                            }
                        }
                    }
                    if (!nextFound) break
                }
                if (chain.size >= 5) {
                    val simplified = chain.filterIndexed { i, _ -> i == 0 || i == chain.lastIndex || i % 2 == 0 }
                    if (simplified.size >= 3) chains.add(simplified)
                }
            }
        }

        val out = mutableListOf<InkStroke>()
        val sketchColor = Color.parseColor("#1E293B")
        val sw = max(2.0f, min(frameRect.width(), frameRect.height()) * 0.012f)

        // Hand-drawn rounded-rectangle card frame (replaces the old circular outline)
        out.add(InkStroke(roundedRectStrokePoints(frameRect, corner = 16f), accentColor, sw * 1.25f))

        // Top facial/contour sketch strokes
        chains.sortedByDescending { it.size }.take(26).forEach { pts ->
            out.add(InkStroke(pts, sketchColor, sw))
        }

        // Rectangular photo card reveal (left -> right wipe)
        out.add(
            InkStroke(
                points = listOf(PointF(frameRect.left, frameRect.centerY()), PointF(frameRect.right, frameRect.centerY())),
                color = accentColor,
                width = sw,
                bitmapReveal = cardBmp,
                revealBounds = frameRect
            )
        )
        return out
    }

    private fun roundedRectStrokePoints(rect: RectF, corner: Float): List<PointF> {
        val c = min(corner, min(rect.width(), rect.height()) * 0.22f)
        val pts = mutableListOf<PointF>()
        fun arc(cx: Float, cy: Float, startDeg: Double) {
            for (k in 0..6) {
                val a = Math.toRadians(startDeg + k * 15.0)
                pts.add(PointF(cx + (cos(a) * c).toFloat(), cy + (sin(a) * c).toFloat()))
            }
        }
        pts.add(PointF(rect.left + c, rect.top - 1.5f))
        pts.add(PointF(rect.right - c, rect.top - 1f))
        arc(rect.right - c, rect.top + c, -90.0)
        pts.add(PointF(rect.right + 1f, rect.bottom - c))
        arc(rect.right - c, rect.bottom - c, 0.0)
        pts.add(PointF(rect.left + c, rect.bottom + 1f))
        arc(rect.left + c, rect.bottom - c, 90.0)
        pts.add(PointF(rect.left - 1f, rect.top + c))
        arc(rect.left + c, rect.top + c, 180.0)
        return pts
    }

    private fun loadAssetSvg(context: Context, assetPath: String, id: String): IconifySvgData? {
        return try {
            val markup = context.assets.open(assetPath).bufferedReader().use { it.readText() }
            parseRawSvgMarkup(id, "local", markup)
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchSvgUrl(url: String, id: String, prefix: String, cacheFile: File): IconifySvgData? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "InkMotionApp/1.0 (https://github.com/devanandd7/inkmotion)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body.string()
                if (!raw.contains("<svg", ignoreCase = true)) return null
                cacheFile.parentFile?.mkdirs()
                cacheFile.writeText(raw)
                val parsed = parseRawSvgMarkup(id, prefix, raw)
                if (parsed != null) svgCache[id] = parsed
                parsed
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseRawSvgMarkup(id: String, prefix: String, rawSvg: String): IconifySvgData? {
        val vbMatch = Regex("viewBox\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(rawSvg)
        var w = 100f
        var h = 100f
        if (vbMatch != null) {
            val nums = vbMatch.groupValues[1].trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
            if (nums.size >= 4 && nums[2] > 0f && nums[3] > 0f) {
                w = nums[2]
                h = nums[3]
            }
        } else {
            val wm = Regex("\\bwidth\\s*=\\s*[\"']([0-9.]+)", RegexOption.IGNORE_CASE).find(rawSvg)
            val hm = Regex("\\bheight\\s*=\\s*[\"']([0-9.]+)", RegexOption.IGNORE_CASE).find(rawSvg)
            w = wm?.groupValues?.get(1)?.toFloatOrNull() ?: 100f
            h = hm?.groupValues?.get(1)?.toFloatOrNull() ?: 100f
        }
        val bodyStart = rawSvg.indexOf('>', rawSvg.indexOf("<svg", ignoreCase = true))
        val bodyEnd = rawSvg.lastIndexOf("</svg>", ignoreCase = true)
        if (bodyStart < 0 || bodyEnd <= bodyStart) return null
        val body = rawSvg.substring(bodyStart + 1, bodyEnd)
        return IconifySvgData(id = id, prefix = prefix, width = w, height = h, body = body)
    }
}
