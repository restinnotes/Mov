package moe.ouom.neriplayer.core.player.engine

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
 * File: moe.ouom.neriplayer.core.player/ReactiveRenderersFactory
 * Updated: 2025/8/16
 */


import android.content.Context
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.core.logging.NPLogger
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.usb.sink.UsbExclusiveAudioSink

/**
 * 自定义 RenderersFactory:
 * - 使用合并后的 MovAudioEffectsProcessor，在无音效常态下直接返回 NOT_SET 零拷贝旁路
 * - Classical 低功耗模式下 FLAC 优先走平台硬件 MediaCodec（允许硬件解码与 DSP Audio Offload），
 *   并通过 EXTENSION_RENDERER_MODE_ON + decoderFallback 保留内置 FFmpeg 作为兼容回退；
 *   非 Classical 模式沿用 FFmpeg 优先策略
 */
@UnstableApi
class ReactiveRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    private var forceFfmpegPcm16Output = true

    init {
        val preferFfmpegForFlac = !ClassicalLowPower.enabled
        val ffmpegCanDecodeFlac = if (preferFfmpegForFlac) {
            runCatching {
                FfmpegLibrary.isAvailable() && FfmpegLibrary.supportsFormat(MimeTypes.AUDIO_FLAC)
            }.getOrElse { error ->
                NPLogger.w(
                    "NERI-Player",
                    "FFmpeg FLAC decoder probe failed; keep platform decoder",
                    error
                )
                false
            }
        } else {
            false
        }
        if (ffmpegCanDecodeFlac) {
            setMediaCodecSelector(
                FfmpegFlacMediaCodecSelector(
                    delegate = MediaCodecSelector.DEFAULT,
                    shouldPreferFfmpegForFlac = true
                )
            )
            NPLogger.i(
                "NERI-Player",
                "FLAC decoder policy: prefer bundled FFmpeg over platform MediaCodec"
            )
        } else {
            NPLogger.i(
                "NERI-Player",
                if (!preferFfmpegForFlac) {
                    "FLAC decoder policy: prefer platform MediaCodec (hardware/offload eligible) with FFmpeg fallback"
                } else {
                    "Bundled FFmpeg cannot decode FLAC; keep platform MediaCodec"
                }
            )
        }
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>
    ) {
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out
        )
        val ffmpegRendererIndex = out.indexOfFirst { it is FfmpegAudioRenderer }
        if (ffmpegRendererIndex < 0) return

        out[ffmpegRendererIndex] = FfmpegAudioRenderer(
            eventHandler,
            eventListener,
            FfmpegPcm16AudioSink(
                delegate = audioSink,
                shouldForcePcm16 = {
                    forceFfmpegPcm16Output && !PlayerManager.usbExclusivePlaybackEnabled
                }
            )
        )
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        forceFfmpegPcm16Output = !enableFloatOutput
        val fallbackSink = DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf<AudioProcessor>(MovAudioEffectsProcessor()))
            .setEnableFloatOutput(enableFloatOutput)
            // 优先使用 Media3 的音频处理链, 避免部分设备在极低倍速下
            // 走平台 AudioTrack PlaybackParams 时出现明显电音/颗粒化失真
            .setEnableAudioOutputPlaybackParameters(false)
            .build()
        return UsbExclusiveAudioSink(context.applicationContext, fallbackSink)
    }
}

@UnstableApi
internal class FfmpegPcm16AudioSink(
    delegate: AudioSink,
    private val shouldForcePcm16: () -> Boolean
) : ForwardingAudioSink(delegate) {
    override fun supportsFormat(format: Format): Boolean {
        return (!shouldForcePcm16() || !format.isFloatPcm()) && super.supportsFormat(format)
    }

    override fun getFormatSupport(format: Format): Int {
        return if (shouldForcePcm16() && format.isFloatPcm()) {
            SINK_FORMAT_UNSUPPORTED
        } else {
            super.getFormatSupport(format)
        }
    }

    private fun Format.isFloatPcm(): Boolean {
        return sampleMimeType == MimeTypes.AUDIO_RAW &&
            pcmEncoding == C.ENCODING_PCM_FLOAT
    }
}

@UnstableApi
internal class FfmpegFlacMediaCodecSelector(
    private val delegate: MediaCodecSelector,
    private val shouldPreferFfmpegForFlac: Boolean
) : MediaCodecSelector {
    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean
    ) = if (
        shouldPreferFfmpegForFlac &&
        mimeType.equals(MimeTypes.AUDIO_FLAC, ignoreCase = true)
    ) {
        emptyList()
    } else {
        delegate.getDecoderInfos(
            mimeType,
            requiresSecureDecoder,
            requiresTunnelingDecoder
        )
    }
}
