package moe.ouom.neriplayer.core.player.engine

import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * 合并音效处理器：把响度归一化、背景声混音与声道平衡收敛到单个 AudioProcessor 中。
 *
 * - 当所有音效都处于关闭/直通态（绝大多数古典乐纯享聆听场景）时，onConfigure 直接返回
 *   AudioFormat.NOT_SET 使 DefaultAudioSink 彻底旁路本处理器（零拷贝且不阻断硬件直通）；
 * - 当任意子音效开启时，仅执行激活的子处理器，严格保持
 *   volumeNormalization -> backgroundSound -> stereoBalance 的原有顺序与比特级输出。
 */
@UnstableApi
internal class MovAudioEffectsProcessor(
    private val volumeNormalization: VolumeNormalizationAudioProcessor = VolumeNormalizationAudioProcessor(),
    private val backgroundSound: BackgroundSoundAudioProcessor = BackgroundSoundAudioProcessor(),
    private val stereoBalance: StereoBalanceAudioProcessor = StereoBalanceAudioProcessor(),
) : BaseAudioProcessor() {

    private var normConfigured = false
    private var bgConfigured = false
    private var balConfigured = false

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (
            volumeNormalization.isBypassed() &&
            backgroundSound.isBypassed() &&
            stereoBalance.isBypassed()
        ) {
            volumeNormalization.reset()
            backgroundSound.reset()
            stereoBalance.reset()
            normConfigured = false
            bgConfigured = false
            balConfigured = false
            return AudioFormat.NOT_SET
        }
        normConfigured = configureStage(volumeNormalization, inputAudioFormat)
        bgConfigured = configureStage(backgroundSound, inputAudioFormat)
        balConfigured = configureStage(stereoBalance, inputAudioFormat)
        return if (normConfigured || bgConfigured || balConfigured) {
            inputAudioFormat
        } else {
            AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val inputSize = inputBuffer.remaining()
        if (inputSize == 0) return

        val runNorm = normConfigured && !volumeNormalization.isBypassed()
        val runBg = bgConfigured && !backgroundSound.isBypassed()
        val runBal = balConfigured && !stereoBalance.isBypassed()

        if (!runNorm && !runBg && !runBal) {
            val output = replaceOutputBuffer(inputSize)
            output.put(inputBuffer)
            output.flip()
            return
        }

        var current = inputBuffer
        if (runNorm) {
            current = runStage(volumeNormalization, current)
        }
        if (runBg) {
            current = runStage(backgroundSound, current)
        }
        if (runBal) {
            current = runStage(stereoBalance, current)
        }

        val outSize = current.remaining()
        val output = replaceOutputBuffer(outSize)
        if (outSize > 0) {
            output.put(current)
        }
        output.flip()
    }

    override fun onFlush(streamMetadata: StreamMetadata) {
        if (normConfigured) volumeNormalization.flush(streamMetadata)
        if (bgConfigured) backgroundSound.flush(streamMetadata)
        if (balConfigured) stereoBalance.flush(streamMetadata)
    }

    override fun onReset() {
        volumeNormalization.reset()
        backgroundSound.reset()
        stereoBalance.reset()
        normConfigured = false
        bgConfigured = false
        balConfigured = false
    }

    private fun configureStage(
        processor: AudioProcessor,
        inputAudioFormat: AudioFormat
    ): Boolean {
        return try {
            val configured = processor.configure(inputAudioFormat)
            val active = configured != AudioFormat.NOT_SET
            if (active) {
                processor.flush(StreamMetadata.DEFAULT)
            } else {
                processor.reset()
            }
            active
        } catch (_: AudioProcessor.UnhandledAudioFormatException) {
            processor.reset()
            false
        }
    }

    private fun runStage(
        processor: AudioProcessor,
        input: ByteBuffer
    ): ByteBuffer {
        if (!input.hasRemaining()) return input
        processor.queueInput(input)
        return processor.output
    }
}
