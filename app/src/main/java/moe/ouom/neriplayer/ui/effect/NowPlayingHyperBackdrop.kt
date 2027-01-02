package moe.ouom.neriplayer.ui.effect

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import moe.ouom.neriplayer.data.settings.NowPlayingBackgroundMode
import moe.ouom.neriplayer.util.media.CoverArtColorCache
import moe.ouom.neriplayer.util.media.HyperBackgroundPalette
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

private const val HYPER_PALETTE_TRANSITION_MS = 560f
private const val HYPER_ANIM_SPEED_RAD_PER_SEC = 0.52f

private const val HYPER_AGSL_SHADER = """
uniform float2 uResolution;
uniform float uTime;
uniform float4 uColor0;
uniform float4 uColor1;
uniform float4 uColor2;
uniform float4 uColor3;
uniform float4 uColor4;
uniform float uLightOffset;
uniform float uSaturateOffset;
uniform float uLightMode;

float3 rgb2hsv(float3 c) {
    float4 K = float4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
    float4 p = mix(float4(c.bg, K.wz), float4(c.gb, K.xy), step(c.b, c.g));
    float4 q = mix(float4(p.xyw, c.r), float4(c.r, p.yzx), step(p.x, c.r));
    float d = q.x - min(q.w, q.y);
    float e = 1.0e-10;
    return float3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
}

float3 hsv2rgb(float3 c) {
    float4 K = float4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
    float3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
    return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
}

float gradientNoise(float2 xy) {
    return fract(52.9829189 * fract(dot(xy, float2(0.06711056, 0.00583715))));
}

float blobWeight(float2 p, float2 center, float2 radii) {
    float2 d = (p - center) / max(radii, float2(0.08, 0.08));
    float distSq = dot(d, d);
    return exp(-distSq * 1.45);
}

half4 main(float2 fragCoord) {
    float2 safeRes = max(uResolution, float2(1.0, 1.0));
    float2 vUv = float2(fragCoord.x / safeRes.x, 1.0 - fragCoord.y / safeRes.y);
    float aspect = safeRes.x / safeRes.y;
    float2 p = float2((vUv.x - 0.5) * aspect + 0.5, vUv.y);

    float flowAmp = 0.055;
    float2 warp = float2(
        sin(p.y * 3.1 + uTime * 0.72) * cos(p.x * 2.2 - uTime * 0.48),
        cos(p.x * 2.9 - uTime * 0.64) * sin(p.y * 2.4 + uTime * 0.52)
    );
    float2 wp = p + warp * flowAmp;

    // 4 团不同李萨如轨道的光云，在深邃底色 uColor3 上拉开明暗层次，不再糊成灰汤
    float2 c0Pos = float2(0.46 + 0.22 * sin(uTime * 0.55), 0.54 + 0.18 * cos(uTime * 0.43));
    float2 c1Pos = float2(0.22 + 0.28 * cos(uTime * 0.68 + 1.1), 0.68 + 0.22 * sin(uTime * 0.51 + 0.4));
    float2 c2Pos = float2(0.78 + 0.24 * sin(uTime * 0.61 + 2.4), 0.72 + 0.20 * cos(uTime * 0.49 + 1.7));
    float2 c4Pos = float2(0.55 + 0.30 * cos(uTime * 0.47 + 3.8), 0.24 + 0.18 * sin(uTime * 0.63 + 2.1));

    float w0 = blobWeight(wp, c0Pos, float2(0.58, 0.52)) * 0.78;
    float w1 = blobWeight(wp, c1Pos, float2(0.46, 0.44)) * 0.72;
    float w2 = blobWeight(wp, c2Pos, float2(0.48, 0.42)) * 0.64;
    float w4 = blobWeight(wp, c4Pos, float2(0.54, 0.44)) * 0.62;

    // 暗色通道：深邃基底 + 逐层柔和滤色/混色，保留色彩纯度与纵深
    float3 darkRgb = uColor3.rgb * 0.90;
    darkRgb = mix(darkRgb, uColor0.rgb, clamp(w0 * 0.82, 0.0, 0.88));
    darkRgb = mix(darkRgb, uColor4.rgb, clamp(w4 * 0.72, 0.0, 0.80));
    float3 glow1 = uColor1.rgb * clamp(w1 * 0.58, 0.0, 1.0);
    float3 glow2 = uColor2.rgb * clamp(w2 * 0.50, 0.0, 1.0);
    darkRgb = 1.0 - (1.0 - darkRgb) * (1.0 - glow1 * 0.78);
    darkRgb = 1.0 - (1.0 - darkRgb) * (1.0 - glow2 * 0.68);

    // 比例饱和度控制：黑白封面 uSaturateOffset == 0 且 hsv.y ~ 0，绝不凭空注入红/粉色偏
    float3 darkHsv = rgb2hsv(clamp(darkRgb, 0.0, 1.0));
    if (uSaturateOffset > 0.001 && darkHsv.y > 0.03) {
        float satScale = 1.0 + uSaturateOffset * 0.35;
        float satLimit = mix(0.68, 0.84, smoothstep(0.28, 0.72, darkHsv.z));
        darkHsv.y = clamp(min(darkHsv.y * satScale, satLimit), 0.0, 1.0);
    }
    darkHsv.z = clamp(darkHsv.z * 0.96 + uLightOffset * 0.4, 0.0, 0.88);
    darkRgb = hsv2rgb(darkHsv);

    // 柔和暗角与上下压暗，保证专辑封面与下方播放控件始终清晰突出
    float topBottomShade = mix(0.62, 1.04, smoothstep(0.06, 0.78, vUv.y));
    float edgeDist = length((vUv - float2(0.5, 0.54)) * float2(1.15, 1.0));
    float vignette = mix(1.04, 0.76, smoothstep(0.32, 0.92, edgeDist));
    darkRgb *= topBottomShade * vignette;

    // 浅色通道：温润纸感基底 + 水彩丝绸晕染，无暗角压黑，保证深色文字通透易读
    float3 lightRgb = uColor3.rgb;
    lightRgb = mix(lightRgb, uColor0.rgb, clamp(w0 * 0.52, 0.0, 0.62));
    lightRgb = mix(lightRgb, uColor4.rgb, clamp(w4 * 0.44, 0.0, 0.54));
    lightRgb = mix(lightRgb, uColor1.rgb, clamp(w1 * 0.46, 0.0, 0.56));
    lightRgb = mix(lightRgb, uColor2.rgb, clamp(w2 * 0.40, 0.0, 0.48));
    float3 lightHsv = rgb2hsv(clamp(lightRgb, 0.0, 1.0));
    if (uSaturateOffset > 0.001 && lightHsv.y > 0.025) {
        lightHsv.y = clamp(min(lightHsv.y * (1.0 + uSaturateOffset * 0.25), 0.36), 0.0, 1.0);
    }
    lightHsv.z = clamp(max(lightHsv.z, 0.87) + uLightOffset * 0.25, 0.86, 0.975);
    lightRgb = hsv2rgb(lightHsv);
    float lightEdgeVeil = smoothstep(0.28, 0.95, edgeDist) * 0.16 + (1.0 - smoothstep(0.08, 0.75, vUv.y)) * 0.10;
    lightRgb = mix(lightRgb, float3(0.969, 0.953, 0.929), clamp(lightEdgeVeil, 0.0, 0.28));

    float3 rgb = mix(darkRgb, lightRgb, clamp(uLightMode, 0.0, 1.0));

    // 轻微抖动去色带
    float dither = (gradientNoise(fragCoord) - 0.5) * (4.0 / 255.0);
    rgb = clamp(rgb + dither, 0.0, 1.0);
    return half4(rgb, 1.0);
}
"""

private data class HyperRenderSnapshot(
    val c0: Color,
    val c1: Color,
    val c2: Color,
    val c3: Color,
    val c4: Color,
    val lightOffset: Float,
    val saturateOffset: Float,
    val lightMode: Float
) {
    companion object {
        fun from(palette: HyperBackgroundPalette, isDark: Boolean): HyperRenderSnapshot = HyperRenderSnapshot(
            c0 = Color(palette.color0Argb),
            c1 = Color(palette.color1Argb),
            c2 = Color(palette.color2Argb),
            c3 = Color(palette.color3Argb),
            c4 = Color(palette.color4Argb),
            lightOffset = palette.lightOffset,
            saturateOffset = palette.saturateOffset,
            lightMode = if (isDark) 0f else 1f
        )

        fun lerp(a: HyperRenderSnapshot, b: HyperRenderSnapshot, t: Float): HyperRenderSnapshot {
            val f = t.coerceIn(0f, 1f)
            return HyperRenderSnapshot(
                c0 = lerp(a.c0, b.c0, f),
                c1 = lerp(a.c1, b.c1, f),
                c2 = lerp(a.c2, b.c2, f),
                c3 = lerp(a.c3, b.c3, f),
                c4 = lerp(a.c4, b.c4, f),
                lightOffset = a.lightOffset + (b.lightOffset - a.lightOffset) * f,
                saturateOffset = a.saturateOffset + (b.saturateOffset - a.saturateOffset) * f,
                lightMode = a.lightMode + (b.lightMode - a.lightMode) * f
            )
        }
    }
}

/**
 * 播放页流光动态背景（支持中功耗 24fps / 高功耗 60fps 限帧，不触碰音频管线）。
 *
 * - 切后台、熄屏、退出播放页或暂停播放时自动停帧，不耗 GPU。
 * - Android 13+ 使用原生 AGSL RuntimeShader + ShaderBrush；
 * - Android 12 及以下自动降级为轻量 4 色团径向渐变动画。
 */
@Composable
internal fun NowPlayingHyperBackdrop(
    coverUrl: String?,
    mode: NowPlayingBackgroundMode,
    isPlaying: Boolean,
    active: Boolean,
    isDark: Boolean = true,
    refreshKey: Int = 0,
    offlineMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val foregroundVisible = active && lifecycleState.isAtLeast(Lifecycle.State.STARTED)

    val defaultPalette = if (isDark) HyperBackgroundPalette.DefaultDark else HyperBackgroundPalette.DefaultLight
    val initialSample = remember(coverUrl, refreshKey) {
        if (coverUrl.isNullOrBlank()) null else CoverArtColorCache.peek(coverUrl)
    }
    var targetPalette by remember {
        mutableStateOf(initialSample?.hyperPaletteFor(isDark) ?: defaultPalette)
    }
    LaunchedEffect(coverUrl, isDark, refreshKey, offlineMode) {
        val fallback = if (isDark) HyperBackgroundPalette.DefaultDark else HyperBackgroundPalette.DefaultLight
        if (coverUrl.isNullOrBlank()) {
            targetPalette = fallback
            return@LaunchedEffect
        }
        val cached = CoverArtColorCache.peek(coverUrl)
        if (cached != null) {
            targetPalette = cached.hyperPaletteFor(isDark)
            return@LaunchedEffect
        }
        val loaded = CoverArtColorCache.getOrLoad(context, coverUrl, offlineMode)
        targetPalette = loaded?.hyperPaletteFor(isDark) ?: fallback
    }

    var currentSnapshot by remember { mutableStateOf(HyperRenderSnapshot.from(targetPalette, isDark)) }
    var transitionFrom by remember { mutableStateOf(currentSnapshot) }
    var transitionTo by remember { mutableStateOf(currentSnapshot) }
    var transitionProgress by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(targetPalette, isDark) {
        val next = HyperRenderSnapshot.from(targetPalette, isDark)
        if (next != transitionTo) {
            transitionFrom = currentSnapshot
            transitionTo = next
            transitionProgress = 0f
        }
    }

    var animTimeSec by remember { mutableFloatStateOf(0f) }
    var renderTick by remember { mutableLongStateOf(0L) }

    val frameIntervalNs = mode.targetFrameIntervalNs.coerceAtLeast(16_666_667L)
    val shouldAnimate = foregroundVisible && (isPlaying || transitionProgress < 1f)

    LaunchedEffect(shouldAnimate, frameIntervalNs, isPlaying) {
        if (!shouldAnimate) {
            return@LaunchedEffect
        }
        var lastClockNs = 0L
        var lastDrawnNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastClockNs == 0L) {
                    lastClockNs = frameNs
                    lastDrawnNs = frameNs
                    renderTick++
                    return@withFrameNanos
                }
                if (frameNs - lastDrawnNs < frameIntervalNs) {
                    return@withFrameNanos
                }
                val dtSec = ((frameNs - lastClockNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                lastClockNs = frameNs
                lastDrawnNs = frameNs

                if (isPlaying) {
                    animTimeSec += dtSec * HYPER_ANIM_SPEED_RAD_PER_SEC
                }
                if (transitionProgress < 1f) {
                    transitionProgress = (transitionProgress + (dtSec * 1000f) / HYPER_PALETTE_TRANSITION_MS)
                        .coerceAtMost(1f)
                    val eased = easeInOutCubic(transitionProgress)
                    currentSnapshot = HyperRenderSnapshot.lerp(transitionFrom, transitionTo, eased)
                }

                renderTick++
            }
            if (!isPlaying && transitionProgress >= 1f) {
                break
            }
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        HyperAgslLayer(
            snapshot = currentSnapshot,
            animTimeSec = animTimeSec,
            renderTick = renderTick,
            modifier = modifier
        )
    } else {
        HyperCanvasFallbackLayer(
            snapshot = currentSnapshot,
            animTimeSec = animTimeSec,
            renderTick = renderTick,
            modifier = modifier
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun HyperAgslLayer(
    snapshot: HyperRenderSnapshot,
    animTimeSec: Float,
    renderTick: Long,
    modifier: Modifier
) {
    val shader = remember {
        runCatching { RuntimeShader(HYPER_AGSL_SHADER) }.getOrNull()
    }
    if (shader == null) {
        HyperCanvasFallbackLayer(snapshot, animTimeSec, renderTick, modifier)
        return
    }
    val brush = remember(shader) { ShaderBrush(shader) }

    Box(
        modifier = modifier.drawBehind {
            @Suppress("UNUSED_EXPRESSION")
            renderTick
            shader.setFloatUniform("uResolution", max(size.width, 1f), max(size.height, 1f))
            shader.setFloatUniform("uTime", animTimeSec)
            shader.setFloatUniform("uColor0", snapshot.c0.red, snapshot.c0.green, snapshot.c0.blue, 1f)
            shader.setFloatUniform("uColor1", snapshot.c1.red, snapshot.c1.green, snapshot.c1.blue, 1f)
            shader.setFloatUniform("uColor2", snapshot.c2.red, snapshot.c2.green, snapshot.c2.blue, 1f)
            shader.setFloatUniform("uColor3", snapshot.c3.red, snapshot.c3.green, snapshot.c3.blue, 1f)
            shader.setFloatUniform("uColor4", snapshot.c4.red, snapshot.c4.green, snapshot.c4.blue, 1f)
            shader.setFloatUniform("uLightOffset", snapshot.lightOffset)
            shader.setFloatUniform("uSaturateOffset", snapshot.saturateOffset)
            shader.setFloatUniform("uLightMode", snapshot.lightMode)
            drawRect(brush = brush)
        }
    )
}

@Composable
private fun HyperCanvasFallbackLayer(
    snapshot: HyperRenderSnapshot,
    animTimeSec: Float,
    renderTick: Long,
    modifier: Modifier
) {
    Box(
        modifier = modifier.drawBehind {
            @Suppress("UNUSED_EXPRESSION")
            renderTick
            val w = max(size.width, 1f)
            val h = max(size.height, 1f)
            val diag = sqrt(w * w + h * h)
            drawRect(color = snapshot.c3.copy(alpha = 1f))

            val isLightFallback = snapshot.lightMode >= 0.5f
            val alphaBoost = if (isLightFallback) 0.52f else 0.68f
            val pts = arrayOf(
                floatArrayOf(0.46f + 0.20f * sin(animTimeSec * 0.55f), 0.46f + 0.16f * cos(animTimeSec * 0.43f), 0.60f),
                floatArrayOf(0.22f + 0.24f * cos(animTimeSec * 0.68f + 1.1f), 0.32f + 0.20f * sin(animTimeSec * 0.51f), 0.48f),
                floatArrayOf(0.78f + 0.22f * sin(animTimeSec * 0.61f + 2.4f), 0.28f + 0.18f * cos(animTimeSec * 0.49f), 0.50f),
                floatArrayOf(0.55f + 0.26f * cos(animTimeSec * 0.47f + 3.8f), 0.76f + 0.16f * sin(animTimeSec * 0.63f), 0.56f)
            )
            val cols = arrayOf(snapshot.c0, snapshot.c1, snapshot.c2, snapshot.c4)
            for (i in 0 until 4) {
                val radius = pts[i][2] * diag * 0.58f
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(cols[i].copy(alpha = alphaBoost), Color.Transparent),
                        center = Offset(pts[i][0] * w, pts[i][1] * h),
                        radius = radius
                    )
                )
            }
            drawRect(
                brush = Brush.verticalGradient(
                    colors = if (isLightFallback) {
                        listOf(
                            Color(0xFFF7F3ED).copy(alpha = 0.14f),
                            Color.Transparent,
                            Color(0xFFF7F3ED).copy(alpha = 0.28f)
                        )
                    } else {
                        listOf(
                            Color.Black.copy(alpha = 0.12f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.40f)
                        )
                    }
                )
            )
        }
    )
}

private fun easeInOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) {
        4f * x * x * x
    } else {
        val f = -2f * x + 2f
        1f - (f * f * f) / 2f
    }
}
