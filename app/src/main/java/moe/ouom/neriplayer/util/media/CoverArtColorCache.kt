package moe.ouom.neriplayer.util.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.palette.graphics.Palette
import coil.Coil
import coil.request.SuccessResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.data.traffic.isOfflineModeNow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 流光动态背景的 5 角色调色板（Base / Accent / Light / Dark / Bridge）及着色器偏移量。
 */
data class HyperBackgroundPalette(
    val color0Argb: Int,
    val color1Argb: Int,
    val color2Argb: Int,
    val color3Argb: Int,
    val color4Argb: Int,
    val lightOffset: Float = -0.04f,
    val saturateOffset: Float = 0.18f,
    val isMonochrome: Boolean = false
) {
    fun colorAt(index: Int): Int = when (index) {
        0 -> color0Argb
        1 -> color1Argb
        2 -> color2Argb
        3 -> color3Argb
        else -> color4Argb
    }

    companion object {
        val DefaultDark = HyperBackgroundPalette(
            color0Argb = 0xFF1A3A54.toInt(),
            color1Argb = 0xFF28587B.toInt(),
            color2Argb = 0xFF436B88.toInt(),
            color3Argb = 0xFF0E1824.toInt(),
            color4Argb = 0xFF234263.toInt(),
            lightOffset = -0.04f,
            saturateOffset = 0.18f,
            isMonochrome = false
        )

        val DefaultLight = HyperBackgroundPalette(
            color0Argb = 0xFFE8DED2.toInt(),
            color1Argb = 0xFFDBCCBC.toInt(),
            color2Argb = 0xFFF0E8DE.toInt(),
            color3Argb = 0xFFF6F2EC.toInt(),
            color4Argb = 0xFFE3D8CC.toInt(),
            lightOffset = 0.02f,
            saturateOffset = 0.04f,
            isMonochrome = false
        )
    }
}

data class CoverArtColorSample(
    val seedHex: String,
    val baseColorArgb: Int,
    val hyperPalette: HyperBackgroundPalette = buildHyperPaletteFromSingleColor(baseColorArgb, isDark = true),
    val lightHyperPalette: HyperBackgroundPalette = buildHyperPaletteFromSingleColor(baseColorArgb, isDark = false),
    val isMonochrome: Boolean = hyperPalette.isMonochrome
) {
    fun hyperPaletteFor(isDark: Boolean): HyperBackgroundPalette =
        if (isDark) hyperPalette else lightHyperPalette
}

internal data class CoverColorSwatch(
    val rgb: Int,
    val population: Int
)

object CoverArtColorCache {
    private const val CACHE_SIZE = 64
    private const val COVER_ART_COLOR_SAMPLE_SIZE_PX = 96
    private val cache = LruCache<String, CoverArtColorSample>(CACHE_SIZE)
    private val cacheLock = Any()
    private val inFlightLoads = mutableMapOf<String, CompletableDeferred<CoverArtColorSample?>>()

    fun peek(
        coverUrl: String?,
        recordMetrics: Boolean = false
    ): CoverArtColorSample? {
        val cacheKey = normalizeCoverArtColorCacheKey(coverUrl) ?: return null
        val sample = synchronized(cacheLock) {
            cache.get(cacheKey)
        }
        if (recordMetrics && sample != null) {
            moe.ouom.neriplayer.core.classical.MovPerfDiagnostics.onCoverColorLookup(hit = true)
        }
        return sample
    }

    fun clear() {
        synchronized(cacheLock) {
            cache.evictAll()
        }
    }

    suspend fun preload(
        context: Context,
        coverUrl: String?,
        offlineMode: Boolean = context.isOfflineModeNow()
    ): CoverArtColorSample? {
        val normalized = coverUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return getOrLoad(context, normalized, offlineMode)
    }

    suspend fun getOrLoad(
        context: Context,
        coverUrl: String,
        offlineMode: Boolean = context.isOfflineModeNow()
    ): CoverArtColorSample? {
        val cacheKey = normalizeCoverArtColorCacheKey(coverUrl) ?: return null
        peek(coverUrl)?.let {
            moe.ouom.neriplayer.core.classical.MovPerfDiagnostics.onCoverColorLookup(hit = true)
            return it
        }

        var pendingLoad: CompletableDeferred<CoverArtColorSample?>? = null
        var ownsLoad = false
        synchronized(cacheLock) {
            val cached = cache.get(cacheKey)
            if (cached != null) {
                moe.ouom.neriplayer.core.classical.MovPerfDiagnostics.onCoverColorLookup(hit = true)
                return cached
            }
            pendingLoad = inFlightLoads[cacheKey]
            if (pendingLoad == null) {
                val createdLoad = CompletableDeferred<CoverArtColorSample?>()
                pendingLoad = createdLoad
                inFlightLoads[cacheKey] = createdLoad
                ownsLoad = true
            }
        }
        val deferred = pendingLoad ?: return null
        if (!ownsLoad) {
            return deferred.await()
        }
        moe.ouom.neriplayer.core.classical.MovPerfDiagnostics.onCoverColorLookup(hit = false)

        val sample = runCatching {
            loadSample(context, normalizeCoverArtRequestUrl(coverUrl), offlineMode)
        }.getOrNull()

        synchronized(cacheLock) {
            if (sample != null) {
                cache.put(cacheKey, sample)
            }
            inFlightLoads.remove(cacheKey)
        }
        deferred.complete(sample)
        return sample
    }

    private suspend fun loadSample(
        context: Context,
        coverUrl: String,
        offlineMode: Boolean
    ): CoverArtColorSample? {
        val loader = Coil.imageLoader(context)
        val request = offlineCachedImageRequest(
            context = context,
            data = coverUrl,
            sizePx = COVER_ART_COLOR_SAMPLE_SIZE_PX,
            allowHardware = false,
            offlineMode = offlineMode
        )
        val result = withContext(Dispatchers.IO) { loader.execute(request) }
        val bitmap = ((result as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap ?: return null
        return withContext(Dispatchers.Default) { extract(bitmap) }
    }

    private fun extract(bitmap: Bitmap): CoverArtColorSample {
        val palette = Palette.from(bitmap)
            .maximumColorCount(24)
            .clearFilters()
            .generate()
        val swatches = palette.swatches.map { CoverColorSwatch(it.rgb, it.population) }
        return extractCoverArtColorFromSwatches(swatches, isDark = true)
    }
}

internal fun normalizeCoverArtColorCacheKey(coverUrl: String?): String? {
    val normalized = coverUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val parsed = normalized.toHttpUrlOrNull() ?: return normalized
    if (!parsed.isNeteaseCoverHost()) return normalized
    return "netease-cover:${parsed.encodedPath}"
}

private fun normalizeCoverArtRequestUrl(coverUrl: String): String {
    val normalized = coverUrl.trim()
    val parsed = normalized.toHttpUrlOrNull() ?: return normalized
    if (!parsed.isNeteaseCoverHost() || parsed.scheme == "https") return normalized
    return parsed.newBuilder().scheme("https").build().toString()
}

private fun okhttp3.HttpUrl.isNeteaseCoverHost(): Boolean {
    return host == "music.126.net" || host.endsWith(".music.126.net")
}

private data class AnalyzedSwatch(
    val argb: Int,
    val h: Float,
    val s: Float,
    val l: Float,
    val chroma: Float,
    val area: Float,
    val bin: Int
)

private const val HUE_BIN_COUNT = 24
private const val MONOCHROME_CHROMATIC_AREA_THRESHOLD = 0.06f
private const val CHROMATIC_MIN_CHROMA = 0.10f
private const val CHROMATIC_MIN_SATURATION = 0.15f

internal fun extractCoverArtColorFromSwatches(
    swatches: List<CoverColorSwatch>,
    isDark: Boolean = true
): CoverArtColorSample {
    val valid = swatches.filter { it.population > 0 }
    if (valid.isEmpty()) {
        val neutral = 0xFF7A7E84.toInt()
        return CoverArtColorSample(
            seedHex = argbToHex(neutral),
            baseColorArgb = neutral,
            hyperPalette = buildMonochromeHyperPalette(subtleHue = 215f, subtleSat = 0.02f, isDark = isDark),
            lightHyperPalette = buildMonochromeHyperPalette(subtleHue = 215f, subtleSat = 0.02f, isDark = false),
            isMonochrome = true
        )
    }

    val totalPop = valid.sumOf { it.population.toLong() }.coerceAtLeast(1L).toFloat()
    val analyzed = valid.map { sw ->
        val argb = sw.rgb or (0xFF shl 24)
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        val hsl = pureRgbToHsl(r, g, b)
        val chroma = (maxOf(r, g, b) - minOf(r, g, b)) / 255f
        val bin = (((hsl[0] / (360f / HUE_BIN_COUNT)).toInt() % HUE_BIN_COUNT) + HUE_BIN_COUNT) % HUE_BIN_COUNT
        AnalyzedSwatch(
            argb = argb,
            h = hsl[0],
            s = hsl[1],
            l = hsl[2],
            chroma = chroma,
            area = sw.population / totalPop,
            bin = bin
        )
    }

    val chromatic = analyzed.filter {
        it.chroma >= CHROMATIC_MIN_CHROMA &&
            it.s >= CHROMATIC_MIN_SATURATION &&
            it.l in 0.08f..0.92f
    }
    val chromaticArea = chromatic.sumOf { it.area.toDouble() }.toFloat()

    // 黑白 / 极低饱和老唱片封面：保持克制炭灰/暖银阶，严禁强行染粉或硬塞色相
    if (chromatic.isEmpty() || chromaticArea < MONOCHROME_CHROMATIC_AREA_THRESHOLD) {
        val subtleTint = analyzed
            .filter { it.l in 0.14f..0.84f && it.chroma >= 0.02f }
            .maxByOrNull { it.area }
        val subtleHue = subtleTint?.h ?: 215f
        val subtleSat = ((subtleTint?.s ?: 0f) * 0.45f).coerceIn(0f, 0.055f)
        val neutralSeed = pureHslToArgb(subtleHue, subtleSat.coerceAtMost(0.03f), 0.50f)
        return CoverArtColorSample(
            seedHex = argbToHex(neutralSeed),
            baseColorArgb = neutralSeed,
            hyperPalette = buildMonochromeHyperPalette(subtleHue, subtleSat, isDark),
            lightHyperPalette = buildMonochromeHyperPalette(subtleHue, subtleSat, isDark = false),
            isMonochrome = true
        )
    }

    // 24 色相桶（每桶 15°）聚合面积，防止摄影渐变主色被拆散后输给 3% 平面红边/黄标
    val binArea = FloatArray(HUE_BIN_COUNT)
    for (sw in chromatic) {
        binArea[sw.bin] += sw.area
    }
    val smoothedShare = FloatArray(HUE_BIN_COUNT) { i ->
        val prev = binArea[(i - 1 + HUE_BIN_COUNT) % HUE_BIN_COUNT]
        val next = binArea[(i + 1) % HUE_BIN_COUNT]
        (prev * 0.5f + binArea[i] + next * 0.5f) / chromaticArea
    }

    fun swatchScore(sw: AnalyzedSwatch): Float {
        val familyShare = smoothedShare[sw.bin].coerceIn(0f, 1f)
        val midtone = (1f - abs(sw.l - 0.46f) * 1.55f).coerceIn(0.12f, 1f)
        val sat = (0.35f + 0.65f * sw.s.coerceAtMost(0.88f))
        // 占比很小的边角高饱和色块（如 3~5% 红边/角标）显式降权，防止劫持主体色
        val smallClusterPenalty = when {
            familyShare < 0.10f -> 0.28f
            familyShare < 0.16f -> 0.58f
            else -> 1f
        }
        return (0.60f * familyShare + 0.22f * sat + 0.18f * midtone) * smallClusterPenalty
    }

    val primary = chromatic.maxByOrNull { swatchScore(it) } ?: chromatic.first()

    // 在主色相族内挑选明度更干净的代表色用于 UI 强调色（避免极暗藏蓝直接进 M3）
    val primaryFamily = chromatic.filter { hyperHueDistanceDegrees(it.h, primary.h) <= 26f }
    val seedSwatch = primaryFamily.maxByOrNull { sw ->
        val cleanMid = (1f - abs(sw.l - 0.48f) * 1.8f).coerceIn(0.1f, 1f)
        val cleanSat = sw.s.coerceIn(0.20f, 0.85f)
        0.45f * (sw.area / chromaticArea) + 0.35f * cleanMid + 0.20f * cleanSat
    } ?: primary

    // 挑选第二真实色相（与主色相距 >= 32° 且色相族占比 >= 12%）
    val secondary = chromatic
        .filter {
            hyperHueDistanceDegrees(it.h, primary.h) >= 32f &&
                smoothedShare[it.bin] >= 0.12f
        }
        .maxByOrNull { sw ->
            val familyShare = smoothedShare[sw.bin].coerceIn(0f, 1f)
            val midtone = (1f - abs(sw.l - 0.50f) * 1.4f).coerceIn(0.15f, 1f)
            0.55f * familyShare + 0.25f * sw.s.coerceAtMost(0.85f) + 0.20f * midtone
        }

    // 挑选同族鲜活亮色与深暗阴影色
    val vividPrimary = primaryFamily.maxByOrNull { sw ->
        val vividness = sw.s * (1f - abs(sw.l - 0.48f) * 1.5f).coerceIn(0.15f, 1f)
        vividness * (0.4f + sw.area / chromaticArea)
    } ?: primary

    val hyperPalette = buildChromaticHyperPalette(
        primary = primary,
        vividPrimary = vividPrimary,
        secondary = secondary,
        isDark = isDark
    )
    val lightHyperPalette = buildChromaticHyperPalette(
        primary = primary,
        vividPrimary = vividPrimary,
        secondary = secondary,
        isDark = false
    )

    return CoverArtColorSample(
        seedHex = argbToHex(seedSwatch.argb),
        baseColorArgb = seedSwatch.argb,
        hyperPalette = hyperPalette,
        lightHyperPalette = lightHyperPalette,
        isMonochrome = false
    )
}

internal fun buildHyperPaletteFromSingleColor(
    baseColorArgb: Int,
    isDark: Boolean = true
): HyperBackgroundPalette {
    val r = (baseColorArgb shr 16) and 0xFF
    val g = (baseColorArgb shr 8) and 0xFF
    val b = baseColorArgb and 0xFF
    val hsl = pureRgbToHsl(r, g, b)
    val chroma = (maxOf(r, g, b) - minOf(r, g, b)) / 255f
    if (chroma < CHROMATIC_MIN_CHROMA || hsl[1] < CHROMATIC_MIN_SATURATION) {
        return buildMonochromeHyperPalette(hsl[0], (hsl[1] * 0.45f).coerceIn(0f, 0.055f), isDark)
    }
    val sw = AnalyzedSwatch(
        argb = baseColorArgb or (0xFF shl 24),
        h = hsl[0],
        s = hsl[1],
        l = hsl[2],
        chroma = chroma,
        area = 1f,
        bin = 0
    )
    return buildChromaticHyperPalette(sw, sw, secondary = null, isDark = isDark)
}

private fun buildMonochromeHyperPalette(
    subtleHue: Float,
    subtleSat: Float,
    isDark: Boolean
): HyperBackgroundPalette {
    val sat = subtleSat.coerceIn(0f, 0.055f)
    return if (isDark) {
        // 电影感黑胶/音乐厅炭灰与银雾层次，完全无粉紫偏色
        HyperBackgroundPalette(
            color0Argb = pureHslToArgb(subtleHue, sat, 0.21f),
            color1Argb = pureHslToArgb(subtleHue, sat * 0.85f, 0.32f),
            color2Argb = pureHslToArgb(subtleHue, sat * 0.70f, 0.44f),
            color3Argb = pureHslToArgb(subtleHue, sat * 0.60f, 0.09f),
            color4Argb = pureHslToArgb(subtleHue, sat * 0.80f, 0.26f),
            lightOffset = 0.0f,
            saturateOffset = 0.0f,
            isMonochrome = true
        )
    } else {
        HyperBackgroundPalette(
            color0Argb = pureHslToArgb(subtleHue, sat, 0.89f),
            color1Argb = pureHslToArgb(subtleHue, sat * 0.85f, 0.83f),
            color2Argb = pureHslToArgb(subtleHue, sat * 0.70f, 0.94f),
            color3Argb = pureHslToArgb(subtleHue, sat * 0.55f, 0.95f),
            color4Argb = pureHslToArgb(subtleHue, sat * 0.80f, 0.86f),
            lightOffset = 0.02f,
            saturateOffset = 0.0f,
            isMonochrome = true
        )
    }
}

private fun buildChromaticHyperPalette(
    primary: AnalyzedSwatch,
    vividPrimary: AnalyzedSwatch,
    secondary: AnalyzedSwatch?,
    isDark: Boolean
): HyperBackgroundPalette {
    val pH = primary.h
    val pS = primary.s
    val vH = vividPrimary.h
    val vS = vividPrimary.s

    // Base: 暗色沉稳丝绒 / 浅色清透水彩底晕
    val c0 = pureHslToArgb(
        h = pH,
        s = (pS * if (isDark) 0.92f else 0.62f).coerceIn(if (isDark) 0.32f else 0.18f, if (isDark) 0.68f else 0.42f),
        l = if (isDark) (primary.l * 0.35f + 0.16f).coerceIn(0.20f, 0.32f) else 0.86f
    )
    // Accent: 主光云（最有视觉识别度的流光主团）
    val c1 = pureHslToArgb(
        h = vH,
        s = (vS * if (isDark) 1.05f else 0.72f).coerceIn(if (isDark) 0.46f else 0.24f, if (isDark) 0.82f else 0.52f),
        l = if (isDark) (vividPrimary.l * 0.35f + 0.24f).coerceIn(0.34f, 0.48f) else 0.80f
    )
    // Light: 第二主题色（或同系 +24° 柔和邻近亮光），避免撞色发脏
    val c2 = if (secondary != null) {
        pureHslToArgb(
            h = secondary.h,
            s = (secondary.s * if (isDark) 0.92f else 0.64f).coerceIn(if (isDark) 0.34f else 0.18f, if (isDark) 0.72f else 0.44f),
            l = if (isDark) (secondary.l * 0.35f + 0.28f).coerceIn(0.40f, 0.54f) else 0.87f
        )
    } else {
        pureHslToArgb(
            h = wrapHue(pH + 24f),
            s = (vS * if (isDark) 0.90f else 0.60f).coerceIn(if (isDark) 0.38f else 0.20f, if (isDark) 0.74f else 0.44f),
            l = if (isDark) 0.46f else 0.88f
        )
    }
    // Dark / Paper Base: 暗色深邃基底 / 浅色温润纸感亮底
    val c3 = pureHslToArgb(
        h = wrapHue(pH - 12f),
        s = (pS * if (isDark) 0.78f else 0.36f).coerceIn(if (isDark) 0.28f else 0.08f, if (isDark) 0.58f else 0.24f),
        l = if (isDark) 0.10f else 0.94f
    )
    // Bridge: 在 HSL 空间短弧过渡（若互补色距 > 125° 则取 -26° 邻近色，杜绝 sRGB 混出泥灰）
    val bridgeHue = if (secondary != null && hyperHueDistanceDegrees(pH, secondary.h) <= 125f) {
        lerpHueShortest(pH, secondary.h, 0.45f)
    } else {
        wrapHue(pH - 26f)
    }
    val c4 = pureHslToArgb(
        h = bridgeHue,
        s = (pS * if (isDark) 0.88f else 0.58f).coerceIn(if (isDark) 0.36f else 0.18f, if (isDark) 0.72f else 0.40f),
        l = if (isDark) 0.30f else 0.83f
    )

    val luma = hyperColorLuma(c0)
    val lightOffset = (if (isDark) -0.04f + 0.08f * (luma - 0.35f) else 0.02f)
        .coerceIn(-0.08f, 0.08f)
    val saturateOffset = if (isDark) 0.18f else 0.06f

    return HyperBackgroundPalette(
        color0Argb = c0,
        color1Argb = c1,
        color2Argb = c2,
        color3Argb = c3,
        color4Argb = c4,
        lightOffset = lightOffset,
        saturateOffset = saturateOffset,
        isMonochrome = false
    )
}

fun adjustedAccentColorArgb(baseColorArgb: Int, isDark: Boolean): Int {
    val r = (baseColorArgb shr 16) and 0xFF
    val g = (baseColorArgb shr 8) and 0xFF
    val b = baseColorArgb and 0xFF
    val hsl = pureRgbToHsl(r, g, b)
    val chroma = (maxOf(r, g, b) - minOf(r, g, b)) / 255f

    val isNeutral = chroma < 0.06f || hsl[1] < 0.08f
    val targetS = when {
        isNeutral -> (hsl[1] * 0.35f).coerceAtMost(0.03f)
        isDark -> (hsl[1] * 0.42f).coerceAtMost(0.34f)
        else -> (hsl[1] * 0.32f).coerceAtMost(0.24f)
    }

    val targetL = if (isDark) {
        if (isNeutral) 0.14f else hsl[2].coerceIn(0.16f, 0.24f)
    } else {
        0.91f
    }

    val outInt = pureHslToArgb(hsl[0], targetS, targetL)
    val neutralInt = if (isDark) 0xFF121212.toInt() else 0xFFF7F3ED.toInt()
    return pureBlendArgb(
        outInt,
        neutralInt,
        if (isDark) 0.20f else 0.34f
    )
}

internal fun isAchromaticSeedHex(seedHex: String?): Boolean {
    if (seedHex.isNullOrBlank()) return false
    val clean = seedHex.trim().removePrefix("#")
    if (clean.length != 6) return false
    val rgb = clean.toIntOrNull(16) ?: return false
    val r = (rgb shr 16) and 0xFF
    val g = (rgb shr 8) and 0xFF
    val b = rgb and 0xFF
    val chroma = (maxOf(r, g, b) - minOf(r, g, b)) / 255f
    return chroma < 0.07f
}

private fun argbToHex(argb: Int): String {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    return String.format("%02X%02X%02X", r, g, b)
}

private fun wrapHue(h: Float): Float = ((h % 360f) + 360f) % 360f

private fun hyperHueDistanceDegrees(h1: Float, h2: Float): Float {
    val diff = abs(h1 - h2) % 360f
    return min(diff, 360f - diff)
}

private fun lerpHueShortest(h1: Float, h2: Float, t: Float): Float {
    var diff = ((h2 - h1) % 360f + 540f) % 360f - 180f
    return wrapHue(h1 + diff * t.coerceIn(0f, 1f))
}

private fun hyperColorLuma(argb: Int): Float {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    return 0.2126f * r + 0.7152f * g + 0.0722f * b
}

private fun pureRgbToHsl(r: Int, g: Int, b: Int): FloatArray {
    val rf = r / 255f
    val gf = g / 255f
    val bf = b / 255f
    val maxVal = max(rf, max(gf, bf))
    val minVal = min(rf, min(gf, bf))
    val l = (maxVal + minVal) * 0.5f
    val d = maxVal - minVal
    if (d <= 1e-6f) return floatArrayOf(0f, 0f, l)
    val s = if (l > 0.5f) d / (2f - maxVal - minVal) else d / (maxVal + minVal)
    val h = when (maxVal) {
        rf -> ((gf - bf) / d + if (gf < bf) 6f else 0f) * 60f
        gf -> ((bf - rf) / d + 2f) * 60f
        else -> ((rf - gf) / d + 4f) * 60f
    }
    return floatArrayOf(wrapHue(h), s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

private fun pureHslToArgb(h: Float, s: Float, l: Float): Int {
    val hn = wrapHue(h) / 360f
    val sc = s.coerceIn(0f, 1f)
    val lc = l.coerceIn(0f, 1f)
    if (sc <= 1e-5f) {
        val v = (lc * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }
    val q = if (lc < 0.5f) lc * (1f + sc) else lc + sc - lc * sc
    val p = 2f * lc - q
    fun hue2rgb(tRaw: Float): Float {
        var t = tRaw
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 0.5f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }
    val r = (hue2rgb(hn + 1f / 3f) * 255f).roundToInt().coerceIn(0, 255)
    val g = (hue2rgb(hn) * 255f).roundToInt().coerceIn(0, 255)
    val b = (hue2rgb(hn - 1f / 3f) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

private fun pureBlendArgb(c1: Int, c2: Int, ratio: Float): Int {
    val f = ratio.coerceIn(0f, 1f)
    val inv = 1f - f
    val r = (((c1 shr 16) and 0xFF) * inv + ((c2 shr 16) and 0xFF) * f).roundToInt().coerceIn(0, 255)
    val g = (((c1 shr 8) and 0xFF) * inv + ((c2 shr 8) and 0xFF) * f).roundToInt().coerceIn(0, 255)
    val b = ((c1 and 0xFF) * inv + (c2 and 0xFF) * f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
