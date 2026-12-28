@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package moe.ouom.neriplayer.core.player.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MovAudioEffectsProcessorTest {

    private val stereoPcm16 = AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
    private val monoPcm16 = AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT)

    @Test
    fun `all bypassed configuration returns NOT_SET so DefaultAudioSink bypasses completely`() {
        val processor = MovAudioEffectsProcessor(
            volumeNormalization = VolumeNormalizationAudioProcessor {
                PlaybackVolumeNormalizationSnapshot(enabled = false, generation = 0L)
            },
            backgroundSound = BackgroundSoundAudioProcessor {
                BackgroundSoundConfig(enabled = false)
            },
            stereoBalance = StereoBalanceAudioProcessor { 0f }
        )

        val configured = processor.configure(stereoPcm16)
        assertEquals(AudioFormat.NOT_SET, configured)
        processor.flush(StreamMetadata.DEFAULT)
        assertFalse(processor.isActive)
    }

    @Test
    fun `dynamically bypassed active processor returns bit-exact PCM without modifying samples`() {
        var normEnabled = true
        val processor = MovAudioEffectsProcessor(
            volumeNormalization = VolumeNormalizationAudioProcessor {
                PlaybackVolumeNormalizationSnapshot(enabled = normEnabled, generation = if (normEnabled) 1L else 2L)
            },
            backgroundSound = BackgroundSoundAudioProcessor {
                BackgroundSoundConfig(enabled = false)
            },
            stereoBalance = StereoBalanceAudioProcessor { 0f }
        )

        val configured = processor.configure(stereoPcm16)
        assertEquals(stereoPcm16, configured)
        processor.flush(StreamMetadata.DEFAULT)
        assertTrue(processor.isActive)

        // 用户关闭音效后，未重配前 queueInput 仍走无损透传快路径
        normEnabled = false
        val inputBytes = pcm16Bytes(1000, -1000, 12345, -23456, 32767, -32768)
        val inputBuffer = ByteBuffer.wrap(inputBytes).order(ByteOrder.LITTLE_ENDIAN)
        processor.queueInput(inputBuffer)

        val output = processor.output
        assertEquals(inputBytes.size, output.remaining())
        val actual = ByteArray(output.remaining())
        output.get(actual)
        assertArrayEquals(inputBytes, actual)
        assertEquals(0, inputBuffer.remaining())
    }

    @Test
    fun `single active stereo balance matches standalone StereoBalanceAudioProcessor`() {
        val balance = 0.5f
        val fused = MovAudioEffectsProcessor(
            volumeNormalization = VolumeNormalizationAudioProcessor {
                PlaybackVolumeNormalizationSnapshot(enabled = false, generation = 0L)
            },
            backgroundSound = BackgroundSoundAudioProcessor {
                BackgroundSoundConfig(enabled = false)
            },
            stereoBalance = StereoBalanceAudioProcessor { balance }
        )
        val standalone = StereoBalanceAudioProcessor { balance }

        fused.configure(stereoPcm16)
        fused.flush(StreamMetadata.DEFAULT)
        standalone.configure(stereoPcm16)
        standalone.flush(StreamMetadata.DEFAULT)

        val inputBytes = pcm16Bytes(2000, -4000, 16000, -16000, 8000, 8000)
        fused.queueInput(ByteBuffer.wrap(inputBytes).order(ByteOrder.LITTLE_ENDIAN))
        standalone.queueInput(ByteBuffer.wrap(inputBytes).order(ByteOrder.LITTLE_ENDIAN))

        assertArrayEquals(drainBytes(standalone.output), drainBytes(fused.output))
    }

    @Test
    fun `multiple active effects match sequential VolumeNormalization then StereoBalance`() {
        val normSnapshot = PlaybackVolumeNormalizationSnapshot(enabled = true, generation = 1L)
        val balance = -0.35f

        val fused = MovAudioEffectsProcessor(
            volumeNormalization = VolumeNormalizationAudioProcessor { normSnapshot },
            backgroundSound = BackgroundSoundAudioProcessor { BackgroundSoundConfig(enabled = false) },
            stereoBalance = StereoBalanceAudioProcessor { balance }
        )
        val seqNorm = VolumeNormalizationAudioProcessor { normSnapshot }
        val seqBalance = StereoBalanceAudioProcessor { balance }

        fused.configure(stereoPcm16)
        fused.flush(StreamMetadata.DEFAULT)
        seqNorm.configure(stereoPcm16)
        seqNorm.flush(StreamMetadata.DEFAULT)
        seqBalance.configure(stereoPcm16)
        seqBalance.flush(StreamMetadata.DEFAULT)

        val samples = ShortArray(256) { i -> ((i * 197) % 12000 - 6000).toShort() }
        val inputBytes = pcm16Bytes(*samples)

        fused.queueInput(ByteBuffer.wrap(inputBytes).order(ByteOrder.LITTLE_ENDIAN))

        seqNorm.queueInput(ByteBuffer.wrap(inputBytes).order(ByteOrder.LITTLE_ENDIAN))
        seqBalance.queueInput(seqNorm.output)

        assertArrayEquals(drainBytes(seqBalance.output), drainBytes(fused.output))
    }

    @Test
    fun `mono format stays supported even when stereo balance declines configuration`() {
        val processor = MovAudioEffectsProcessor(
            volumeNormalization = VolumeNormalizationAudioProcessor {
                PlaybackVolumeNormalizationSnapshot(enabled = false, generation = 0L)
            },
            backgroundSound = BackgroundSoundAudioProcessor { BackgroundSoundConfig(enabled = false) },
            stereoBalance = StereoBalanceAudioProcessor { 0.8f }
        )

        val configured = processor.configure(monoPcm16)
        assertEquals(monoPcm16, configured)
        assertTrue(processor.isActive)
        processor.flush(StreamMetadata.DEFAULT)

        val inputBytes = pcm16Bytes(500, -500, 1500, -1500)
        processor.queueInput(ByteBuffer.wrap(inputBytes).order(ByteOrder.LITTLE_ENDIAN))
        assertArrayEquals(inputBytes, drainBytes(processor.output))
    }

    @Test
    fun `unsupported pcm24 encoding returns NOT_SET`() {
        val processor = MovAudioEffectsProcessor()
        val configured = processor.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_24BIT))
        assertEquals(AudioFormat.NOT_SET, configured)
    }

    private fun pcm16Bytes(vararg samples: Short): ByteArray {
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buf.putShort(it) }
        return buf.array()
    }

    private fun pcm16Bytes(vararg samples: Int): ByteArray {
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buf.putShort(it.toShort()) }
        return buf.array()
    }

    private fun drainBytes(buffer: ByteBuffer): ByteArray {
        val out = ByteArray(buffer.remaining())
        buffer.get(out)
        return out
    }
}
