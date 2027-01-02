package moe.ouom.neriplayer.core.player.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal data class PlaybackVolumeNormalizationSnapshot(
    val enabled: Boolean,
    val generation: Long,
    /** 非空时启用纯静态等比线性增益模式（ITU-R BS.1770-4 / EBU R128），绝不压缩动态范围 */
    val staticGain: Float? = null,
    /** 应用独立音量线性增益（0.0f..=1.0f），默认 1.0f 直通不影响系统音量和其他混音应用 */
    val appVolumeGain: Float = 1.0f,
    /** 当前曲目的临时等比增强倍数（1.0f..=2.0f），切歌自动清零 */
    val trackBoostGain: Float = 1.0f
) {
    val requiresProcessing: Boolean
        get() = enabled || trackBoostGain > 1.0001f || appVolumeGain < 0.9999f
}

internal object PlaybackVolumeNormalizationState {
    private val ref = AtomicReference(
        PlaybackVolumeNormalizationSnapshot(enabled = false, generation = 0L)
    )

    fun updateEnabled(enabled: Boolean) {
        while (true) {
            val current = ref.get()
            if (current.enabled == enabled) return
            val next = current.copy(
                enabled = enabled,
                generation = current.generation + 1L
            )
            if (ref.compareAndSet(current, next)) return
        }
    }

    fun updateGainControls(
        staticGain: Float?,
        trackBoostGain: Float,
        appVolumeGain: Float = 1.0f
    ) {
        val safeStatic = staticGain?.takeIf { it.isFinite() }?.coerceIn(0.25f, 4.0f)
        val safeAppVol = if (appVolumeGain.isFinite()) appVolumeGain.coerceIn(0.0f, 1.0f) else 1.0f
        val safeBoost = if (trackBoostGain.isFinite()) trackBoostGain.coerceIn(1.0f, 2.0f) else 1.0f
        while (true) {
            val current = ref.get()
            if (
                current.staticGain == safeStatic &&
                current.appVolumeGain == safeAppVol &&
                current.trackBoostGain == safeBoost
            ) {
                return
            }
            val next = current.copy(
                staticGain = safeStatic,
                appVolumeGain = safeAppVol,
                trackBoostGain = safeBoost
            )
            if (ref.compareAndSet(current, next)) return
        }
    }

    fun resetForNewTrack() {
        while (true) {
            val current = ref.get()
            val next = current.copy(generation = current.generation + 1L)
            if (ref.compareAndSet(current, next)) return
        }
    }

    fun current(): PlaybackVolumeNormalizationSnapshot = ref.get()
}

@UnstableApi
internal class VolumeNormalizationAudioProcessor(
    private val stateProvider: () -> PlaybackVolumeNormalizationSnapshot =
        PlaybackVolumeNormalizationState::current
) : BaseAudioProcessor() {
    // 开启高解析度输出时音源会以 PCM_FLOAT 进链, 这里按编码切换归一化器
    // 避免只支持 16-bit 时对 float 直接返回 NOT_SET 让响度归一化被整段旁路
    private var normalizer: VolumeNormalizer = Pcm16VolumeNormalizer()
    private val reusableStats = Pcm16LevelStats()
    private var sampleRate = 0
    private var channelCount = 0
    private var appliedGeneration = Long.MIN_VALUE
    private var smoothedStaticGain = 1.0f

    internal fun isBypassed(): Boolean = !stateProvider().requiresProcessing

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (
            inputAudioFormat.channelCount <= 0 ||
            inputAudioFormat.sampleRate <= 0
        ) {
            return AudioFormat.NOT_SET
        }
        normalizer = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT ->
                normalizer as? Pcm16VolumeNormalizer ?: Pcm16VolumeNormalizer()
            C.ENCODING_PCM_FLOAT ->
                normalizer as? FloatVolumeNormalizer ?: FloatVolumeNormalizer()
            // 其它编码 (如 24/32-bit 整数 PCM) 不在处理链支持范围内, 安全旁路
            else -> return AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val inputSize = inputBuffer.remaining()
        if (inputSize == 0) return

        val outputBuffer = replaceOutputBuffer(inputSize)
        val state = stateProvider()
        if (state.generation != appliedGeneration) {
            normalizer.reset()
            appliedGeneration = state.generation
        }
        if (!state.requiresProcessing) {
            smoothedStaticGain = 1.0f
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        // 纯静态线性增益模式（已知 LUFS 静态增益，或仅开启应用独立音量 / 临时曲目增强而未开动态归一化）
        val useStaticLinear = state.staticGain != null || !state.enabled
        if (useStaticLinear) {
            val normGain = if (state.enabled) (state.staticGain ?: 1.0f) else 1.0f
            val targetGain = (normGain * state.appVolumeGain * state.trackBoostGain).coerceIn(0.0f, 4.0f)
            if (
                abs(targetGain - 1.0f) < 1e-4f &&
                abs(smoothedStaticGain - 1.0f) < 1e-4f
            ) {
                smoothedStaticGain = 1.0f
                outputBuffer.put(inputBuffer)
                outputBuffer.flip()
                return
            }
            smoothedStaticGain = normalizer.processStaticLinear(
                inputBuffer = inputBuffer,
                outputBuffer = outputBuffer,
                sampleRate = sampleRate,
                channelCount = channelCount,
                startGain = smoothedStaticGain,
                targetGain = targetGain
            )
            outputBuffer.flip()
            return
        }

        normalizer.process(
            inputBuffer = inputBuffer,
            outputBuffer = outputBuffer,
            sampleRate = sampleRate,
            channelCount = channelCount,
            stats = reusableStats
        )
        outputBuffer.flip()
    }

    override fun onReset() {
        sampleRate = 0
        channelCount = 0
        normalizer.reset()
        smoothedStaticGain = 1.0f
        appliedGeneration = Long.MIN_VALUE
    }
}

/**
 * 与采样格式无关的响度归一化核心: 增益追踪, 限幅包络等纯数学逻辑集中在此
 * 采样点的读取/写入由子类按 PCM_16BIT 或 PCM_FLOAT 实现
 */
internal abstract class VolumeNormalizer {
    private var currentGain = 1f
    private var limiterGain = 1f
    private var accumulatedSumSquares = 0.0
    private var analyzedSampleCount = 0L
    private var analyzedPeak = 0f
    private var limiterEnvelope = FloatArray(0)

    /** 单个采样点的字节数 (16-bit=2, float=4) */
    protected abstract val bytesPerSample: Int

    /** 统计当前缓冲区的 rms/peak/采样点数, 不得移动 buffer 的 position */
    protected abstract fun analyze(buffer: ByteBuffer, stats: Pcm16LevelStats)

    /** 按绝对字节偏移读取归一化到 [-1, 1] 的采样值, 不得移动 buffer 的 position */
    protected abstract fun readNormalizedAt(buffer: ByteBuffer, byteIndex: Int): Float

    /** 顺序读取一个采样, 乘增益后写出, 读写各前进一个采样 */
    protected abstract fun writeScaledSample(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        gain: Float
    )

    fun reset() {
        currentGain = 1f
        limiterGain = 1f
        accumulatedSumSquares = 0.0
        analyzedSampleCount = 0L
        analyzedPeak = 0f
    }

    /**
     * 纯静态等比线性增益：仅做逐帧平滑过渡（~25ms）消除切歌或切换开关瞬间的咔嗒声，
     * 绝不进行动态范围压缩或实时 AGC。
     */
    fun processStaticLinear(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        sampleRate: Int,
        channelCount: Int,
        startGain: Float,
        targetGain: Float
    ): Float {
        if (sampleRate <= 0 || channelCount <= 0) {
            outputBuffer.put(inputBuffer)
            return targetGain
        }
        val frameBytes = bytesPerSample * channelCount
        val frameCount = inputBuffer.remaining() / frameBytes
        if (frameCount == 0) {
            outputBuffer.put(inputBuffer)
            return startGain
        }
        val maxStepPerFrame = (1f / (sampleRate * STATIC_GAIN_RAMP_SECONDS).coerceAtLeast(1f)) *
            maxOf(targetGain, 1f)
        var g = startGain
        repeat(frameCount) {
            val diff = targetGain - g
            g = if (abs(diff) <= maxStepPerFrame) {
                targetGain
            } else {
                g + if (diff > 0f) maxStepPerFrame else -maxStepPerFrame
            }
            repeat(channelCount) {
                writeScaledSample(inputBuffer, outputBuffer, g)
            }
        }
        while (inputBuffer.hasRemaining()) {
            if (inputBuffer.remaining() >= bytesPerSample) {
                writeScaledSample(inputBuffer, outputBuffer, g)
            } else {
                outputBuffer.put(inputBuffer.get())
            }
        }
        return g
    }

    fun process(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        sampleRate: Int,
        channelCount: Int,
        stats: Pcm16LevelStats = Pcm16LevelStats()
    ) {
        analyze(inputBuffer, stats)
        if (stats.sampleCount == 0 || sampleRate <= 0 || channelCount <= 0) {
            outputBuffer.put(inputBuffer)
            return
        }

        val frameCount = stats.sampleCount / channelCount
        if (frameCount == 0) {
            outputBuffer.put(inputBuffer)
            return
        }
        val blockDurationSeconds = frameCount.toFloat() / sampleRate
        val targetGain = observeAndResolveTargetGain(stats)
        val timeConstantSeconds = if (targetGain < currentGain) {
            GAIN_REDUCTION_TIME_SECONDS
        } else {
            GAIN_INCREASE_TIME_SECONDS
        }
        val smoothing = smoothingFactor(blockDurationSeconds, timeConstantSeconds)
        val nextGain = currentGain + (targetGain - currentGain) * smoothing
        val gainStepPerFrame = (nextGain - currentGain) / frameCount
        ensureLimiterEnvelopeCapacity(frameCount)
        buildLimiterEnvelope(
            inputBuffer = inputBuffer,
            sampleRate = sampleRate,
            channelCount = channelCount,
            frameCount = frameCount,
            baseGainStep = gainStepPerFrame
        )

        repeat(frameCount) { frameIndex ->
            val gain = limiterEnvelope[frameIndex]
            repeat(channelCount) {
                writeScaledSample(inputBuffer, outputBuffer, gain)
            }
        }
        val tailGain = limiterEnvelope[frameCount - 1]
        while (inputBuffer.hasRemaining()) {
            if (inputBuffer.remaining() >= bytesPerSample) {
                writeScaledSample(inputBuffer, outputBuffer, tailGain)
            } else {
                outputBuffer.put(inputBuffer.get())
            }
        }
        currentGain = nextGain
        limiterGain = tailGain
    }

    internal fun observeAndResolveTargetGain(stats: Pcm16LevelStats): Float {
        if (stats.rms < SILENCE_GATE_RMS) return currentGain
        accumulatedSumSquares += stats.rms * stats.rms * stats.sampleCount
        analyzedSampleCount += stats.sampleCount
        analyzedPeak = maxOf(analyzedPeak, stats.peak)
        val integratedRms = sqrt(accumulatedSumSquares / analyzedSampleCount).toFloat()
        val rmsGain = (TARGET_RMS / integratedRms).coerceIn(MIN_GAIN, MAX_GAIN)
        val peakGain = resolvePeakSafeGain(analyzedPeak)
        return min(rmsGain, peakGain).coerceIn(MIN_GAIN, MAX_GAIN)
    }

    private fun resolvePeakSafeGain(peak: Float): Float {
        if (peak <= 0f) return MAX_GAIN
        return (PEAK_CEILING / peak).coerceAtMost(MAX_GAIN)
    }

    private fun ensureLimiterEnvelopeCapacity(frameCount: Int) {
        if (limiterEnvelope.size >= frameCount) return
        limiterEnvelope = FloatArray(Integer.highestOneBit(frameCount - 1).coerceAtLeast(1) shl 1)
    }

    private fun buildLimiterEnvelope(
        inputBuffer: ByteBuffer,
        sampleRate: Int,
        channelCount: Int,
        frameCount: Int,
        baseGainStep: Float
    ) {
        val frameSizeBytes = channelCount * bytesPerSample
        val inputStart = inputBuffer.position()
        repeat(frameCount) { frameIndex ->
            val frameStart = inputStart + frameIndex * frameSizeBytes
            var framePeak = 0f
            repeat(channelCount) { channelIndex ->
                val sample = readNormalizedAt(
                    inputBuffer,
                    frameStart + channelIndex * bytesPerSample
                )
                framePeak = maxOf(framePeak, abs(sample))
            }
            val baseGain = currentGain + baseGainStep * (frameIndex + 1)
            limiterEnvelope[frameIndex] = min(baseGain, resolvePeakSafeGain(framePeak))
        }

        val attackStep = limiterGainStep(sampleRate, LIMITER_ATTACK_TIME_SECONDS)
        for (frameIndex in frameCount - 2 downTo 0) {
            limiterEnvelope[frameIndex] = min(
                limiterEnvelope[frameIndex],
                limiterEnvelope[frameIndex + 1] + attackStep
            )
        }

        val releaseStep = limiterGainStep(sampleRate, LIMITER_RELEASE_TIME_SECONDS)
        var previousGain = limiterGain
        repeat(frameCount) { frameIndex ->
            val releasedGain = min(limiterEnvelope[frameIndex], previousGain + releaseStep)
            limiterEnvelope[frameIndex] = releasedGain
            previousGain = releasedGain
        }
    }

    private fun limiterGainStep(sampleRate: Int, durationSeconds: Float): Float {
        val durationFrames = sampleRate * durationSeconds
        if (durationFrames <= 1f) return MAX_GAIN - MIN_GAIN
        return (MAX_GAIN - MIN_GAIN) / durationFrames
    }

    companion object {
        const val TARGET_RMS = 0.12589254f
        const val SILENCE_GATE_RMS = 0.00177828f
        const val MIN_GAIN = 0.25118864f
        const val MAX_GAIN = 1.9952623f
        const val PEAK_CEILING = 0.7943282f
        const val GAIN_REDUCTION_TIME_SECONDS = 0.25f
        const val GAIN_INCREASE_TIME_SECONDS = 4f
        const val LIMITER_ATTACK_TIME_SECONDS = 0.005f
        const val LIMITER_RELEASE_TIME_SECONDS = 0.1f
        const val STATIC_GAIN_RAMP_SECONDS = 0.025f
    }
}

internal class Pcm16VolumeNormalizer : VolumeNormalizer() {
    override val bytesPerSample: Int = BYTES_PER_PCM16_SAMPLE

    override fun analyze(buffer: ByteBuffer, stats: Pcm16LevelStats) {
        analyzePcm16(buffer, stats)
    }

    override fun readNormalizedAt(buffer: ByteBuffer, byteIndex: Int): Float {
        return buffer.getShort(byteIndex) / PCM16_FULL_SCALE
    }

    override fun writeScaledSample(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        gain: Float
    ) {
        outputBuffer.putShort(scalePcm16(inputBuffer.short, gain))
    }

    private fun scalePcm16(sample: Short, gain: Float): Short {
        return (sample.toInt() * gain)
            .roundToInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            .toShort()
    }

    companion object {
        private const val BYTES_PER_PCM16_SAMPLE = 2
        private const val PCM16_FULL_SCALE = 32768f
    }
}

internal class FloatVolumeNormalizer : VolumeNormalizer() {
    override val bytesPerSample: Int = BYTES_PER_FLOAT_SAMPLE

    override fun analyze(buffer: ByteBuffer, stats: Pcm16LevelStats) {
        analyzePcmFloat(buffer, stats)
    }

    override fun readNormalizedAt(buffer: ByteBuffer, byteIndex: Int): Float {
        return buffer.getFloat(byteIndex)
    }

    override fun writeScaledSample(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        gain: Float
    ) {
        // float PCM 约定值域为 [-1, 1], 写出前钳位避免应用增益后溢出
        outputBuffer.putFloat((inputBuffer.float * gain).coerceIn(-1f, 1f))
    }
}

internal data class Pcm16LevelStats(
    var rms: Float = 0f,
    var peak: Float = 0f,
    var sampleCount: Int = 0
)

internal fun analyzePcm16(buffer: ByteBuffer): Pcm16LevelStats {
    return analyzePcm16(buffer, Pcm16LevelStats())
}

private fun analyzePcm16(
    buffer: ByteBuffer,
    result: Pcm16LevelStats
): Pcm16LevelStats {
    var sumSquares = 0.0
    var peak = 0.0
    var sampleCount = 0
    var index = buffer.position()
    val lastSampleStart = buffer.limit() - 2
    while (index <= lastSampleStart) {
        val normalized = buffer.getShort(index) / 32768.0
        val absolute = abs(normalized)
        sumSquares += normalized * normalized
        peak = maxOf(peak, absolute)
        sampleCount++
        index += 2
    }
    val rms = if (sampleCount > 0) sqrt(sumSquares / sampleCount).toFloat() else 0f
    result.rms = rms
    result.peak = peak.toFloat()
    result.sampleCount = sampleCount
    return result
}

internal fun analyzePcmFloat(buffer: ByteBuffer): Pcm16LevelStats {
    return analyzePcmFloat(buffer, Pcm16LevelStats())
}

private fun analyzePcmFloat(
    buffer: ByteBuffer,
    result: Pcm16LevelStats
): Pcm16LevelStats {
    var sumSquares = 0.0
    var peak = 0.0
    var sampleCount = 0
    var index = buffer.position()
    val lastSampleStart = buffer.limit() - BYTES_PER_FLOAT_SAMPLE
    while (index <= lastSampleStart) {
        val normalized = buffer.getFloat(index).toDouble()
        val absolute = abs(normalized)
        sumSquares += normalized * normalized
        peak = maxOf(peak, absolute)
        sampleCount++
        index += BYTES_PER_FLOAT_SAMPLE
    }
    val rms = if (sampleCount > 0) sqrt(sumSquares / sampleCount).toFloat() else 0f
    result.rms = rms
    result.peak = peak.toFloat()
    result.sampleCount = sampleCount
    return result
}

internal fun smoothingFactor(durationSeconds: Float, timeConstantSeconds: Float): Float {
    if (durationSeconds <= 0f) return 0f
    if (timeConstantSeconds <= 0f) return 1f
    return (1.0 - exp(-durationSeconds / timeConstantSeconds)).toFloat().coerceIn(0f, 1f)
}

private const val BYTES_PER_FLOAT_SAMPLE = 4
