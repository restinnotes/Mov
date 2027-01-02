package moe.ouom.neriplayer.ui

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.ui/CustomBackground
 * Created: 2025/8/19
 */

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.net.toUri
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Size
import coil.transform.Transformation
import moe.ouom.neriplayer.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt


@Composable
fun CustomBackground(
    imageUri: String?,
    blur: Float,
    alpha: Float,
    modifier: Modifier = Modifier
) {
    if (imageUri != null) {
        val context = LocalContext.current
        val composeResources = LocalResources.current
        val backgroundBaseColor = MaterialTheme.colorScheme.background
        val legacyBlur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0f else blur

        val imageRequest = remember(context, imageUri, legacyBlur) {
            ImageRequest.Builder(context)
                .data(imageUri.toUri())
                .crossfade(false)
                .diskCachePolicy(CachePolicy.ENABLED)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .networkCachePolicy(CachePolicy.ENABLED)
                .transformations(
                    if (legacyBlur > 0f) {
                        listOf(BlurTransformation(context, radius = legacyBlur))
                    } else {
                        emptyList()
                    }
                )
                .build()
        }

        Box(modifier = modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(backgroundBaseColor)
            )
            AsyncImage(
                model = imageRequest,
                contentDescription = composeResources.getString(R.string.cd_app_background),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .let { base ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blur > 0f) {
                            base.blur(blur.dp)
                        } else {
                            base
                        }
                    }
                    .alpha(alpha)
            )
        }
    }
}

/**
 * 渐进降采样 + 三遍可分离盒式高斯近似模糊（纯 Kotlin ARGB_8888，零 RenderScript 兼容性隐患与色带）。
 *
 * @param context Context（保留构造签名兼容）
 * @param radius 模糊强度，范围 [0, 500]
 * @param ambientEnhance 开启后对彩色封面做轻微氛围提纯（黑白封面自动保持零偏色），避免模糊后发灰发闷
 */
class BlurTransformation(
    @Suppress("UNUSED_PARAMETER") private val context: Context,
    private val radius: Float,
    private val ambientEnhance: Boolean = false,
) : Transformation {

    override val cacheKey: String = "${this::class.java.name}-v2-$radius-$ambientEnhance"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val strength = radius.coerceIn(0f, 500f)
        if (strength <= 0.1f) return input

        // 统一转为软件 ARGB_8888，避免 RGB_565 色带与硬件位图不可读问题
        val argbSource = if (input.config == Bitmap.Config.ARGB_8888) {
            input
        } else {
            input.copy(Bitmap.Config.ARGB_8888, false)
        }

        // 渐进降采样到适合的模糊工作尺寸：既光滑无块状伪影，又大幅降低 CPU 耗时
        val targetMaxEdge = when {
            strength >= 240f -> 64
            strength >= 110f -> 96
            strength >= 45f -> 144
            else -> 224
        }
        val workBitmap = progressiveDownscale(argbSource, targetMaxEdge)
        val w = workBitmap.width
        val h = workBitmap.height
        val scaleRatio = max(argbSource.width, argbSource.height).toFloat() / max(w, h).coerceAtLeast(1)
        val effectiveRadius = (strength / scaleRatio).roundToInt().coerceIn(2, max(w, h) / 2 + 1).coerceAtMost(48)

        val pixels = IntArray(w * h)
        workBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        // 3 遍可分离盒式模糊近似真正的高斯核，且边界钳制不透黑边
        val scratch = IntArray(w * h)
        val passRadii = intArrayOf(
            effectiveRadius,
            (effectiveRadius * 0.85f).roundToInt().coerceAtLeast(1),
            (effectiveRadius * 0.7f).roundToInt().coerceAtLeast(1)
        )
        for (r in passRadii) {
            boxBlurHorizontal(pixels, scratch, w, h, r)
            boxBlurVertical(scratch, pixels, w, h, r)
        }

        val blurred = createBitmap(w, h, Bitmap.Config.ARGB_8888)
        blurred.setPixels(pixels, 0, w, 0, 0, w, h)

        val enhanced = if (ambientEnhance && hasVisibleColor(pixels)) {
            applyAmbientColorLift(blurred)
        } else {
            blurred
        }

        // 上采样到足够清晰的输出缓冲，交由 GPU 双线性缩放铺满屏幕
        val outMaxEdge = min(max(argbSource.width, argbSource.height), 320).coerceAtLeast(max(w, h))
        val outW = (w * (outMaxEdge.toFloat() / max(w, h))).roundToInt().coerceAtLeast(w)
        val outH = (h * (outMaxEdge.toFloat() / max(w, h))).roundToInt().coerceAtLeast(h)
        val finalBitmap = if (outW != w || outH != h) {
            enhanced.scale(outW, outH, true)
        } else {
            enhanced
        }

        if (argbSource !== input) argbSource.recycle()
        if (workBitmap !== argbSource) workBitmap.recycle()
        if (enhanced !== blurred) blurred.recycle()
        if (finalBitmap !== enhanced) enhanced.recycle()
        return finalBitmap
    }

    private fun progressiveDownscale(src: Bitmap, maxEdge: Int): Bitmap {
        var current = src
        while (max(current.width, current.height) > maxEdge * 2) {
            val nextW = (current.width / 2).coerceAtLeast(1)
            val nextH = (current.height / 2).coerceAtLeast(1)
            val next = current.scale(nextW, nextH, true)
            if (current !== src) current.recycle()
            current = next
        }
        val longest = max(current.width, current.height)
        if (longest > maxEdge) {
            val ratio = maxEdge.toFloat() / longest
            val nextW = (current.width * ratio).roundToInt().coerceAtLeast(1)
            val nextH = (current.height * ratio).roundToInt().coerceAtLeast(1)
            val next = current.scale(nextW, nextH, true)
            if (current !== src) current.recycle()
            current = next
        }
        return current
    }

    private fun hasVisibleColor(pixels: IntArray): Boolean {
        if (pixels.isEmpty()) return false
        val step = (pixels.size / 128).coerceAtLeast(1)
        var chromatic = 0
        var total = 0
        var i = 0
        while (i < pixels.size) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val diff = max(r, max(g, b)) - min(r, min(g, b))
            if (diff >= 24) chromatic++
            total++
            i += step
        }
        return total > 0 && chromatic.toFloat() / total >= 0.08f
    }

    private fun applyAmbientColorLift(src: Bitmap): Bitmap {
        val out = createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val satMatrix = ColorMatrix().apply { setSaturation(1.24f) }
        val contrast = 1.06f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        satMatrix.postConcat(contrastMatrix)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(satMatrix)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }
}

private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
    val window = radius * 2 + 1
    for (y in 0 until h) {
        val row = y * w
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (i in -radius..radius) {
            val c = src[row + i.coerceIn(0, w - 1)]
            rSum += (c shr 16) and 0xFF
            gSum += (c shr 8) and 0xFF
            bSum += c and 0xFF
        }
        for (x in 0 until w) {
            dst[row + x] = (0xFF shl 24) or
                ((rSum / window) shl 16) or
                ((gSum / window) shl 8) or
                (bSum / window)
            val addC = src[row + (x + radius + 1).coerceIn(0, w - 1)]
            val subC = src[row + (x - radius).coerceIn(0, w - 1)]
            rSum += ((addC shr 16) and 0xFF) - ((subC shr 16) and 0xFF)
            gSum += ((addC shr 8) and 0xFF) - ((subC shr 8) and 0xFF)
            bSum += (addC and 0xFF) - (subC and 0xFF)
        }
    }
}

private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
    val window = radius * 2 + 1
    for (x in 0 until w) {
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (i in -radius..radius) {
            val c = src[i.coerceIn(0, h - 1) * w + x]
            rSum += (c shr 16) and 0xFF
            gSum += (c shr 8) and 0xFF
            bSum += c and 0xFF
        }
        for (y in 0 until h) {
            dst[y * w + x] = (0xFF shl 24) or
                ((rSum / window) shl 16) or
                ((gSum / window) shl 8) or
                (bSum / window)
            val addC = src[(y + radius + 1).coerceIn(0, h - 1) * w + x]
            val subC = src[(y - radius).coerceIn(0, h - 1) * w + x]
            rSum += ((addC shr 16) and 0xFF) - ((subC shr 16) and 0xFF)
            gSum += ((addC shr 8) and 0xFF) - ((subC shr 8) and 0xFF)
            bSum += (addC and 0xFF) - (subC and 0xFF)
        }
    }
}
