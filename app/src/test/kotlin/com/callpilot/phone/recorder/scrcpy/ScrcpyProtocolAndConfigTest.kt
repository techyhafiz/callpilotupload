package com.callpilot.phone.recorder.scrcpy

import android.os.ParcelFileDescriptor
import io.mockk.mockk
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScrcpyProtocolAndConfigTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun codecAndSourceLookupsCoverAllEntriesAndRejectUnknown() {
        assertEquals(ScrcpyAudioCodec.OPUS, ScrcpyAudioCodec.fromKey("opus"))
        assertEquals(ScrcpyAudioCodec.AAC, ScrcpyAudioCodec.fromKey("aac"))
        assertEquals(ScrcpyAudioCodec.OPUS, ScrcpyAudioCodec.fromFourCC(0x6F707573))
        assertEquals(ScrcpyAudioCodec.AAC, ScrcpyAudioCodec.fromFourCC(0x00616163))
        assertEquals(ScrcpyAudioSource.VOICE_CALL, ScrcpyAudioSource.fromKey("voice-call"))

        var threwCodec = false
        try {
            ScrcpyAudioCodec.fromKey("flac")
        } catch (_: IllegalArgumentException) {
            threwCodec = true
        }
        assertTrue(threwCodec)

        var threwSource = false
        try {
            ScrcpyAudioSource.fromKey("unknown-source")
        } catch (_: IllegalArgumentException) {
            threwSource = true
        }
        assertTrue(threwSource)
    }

    @Test
    fun configBuildsArgsAndRandom8HexSocketName() {
        val socketName = ScrcpyConfig.getRandomSocketName()
        assertEquals(8, socketName.length)
        assertTrue(socketName.all { it in '0'..'9' || it in 'a'..'f' })

        val opusArgs = ScrcpyConfig.buildServerArgs(socketName, ScrcpyAudioSource.VOICE_CALL, ScrcpyAudioCodec.OPUS, 16000)
        assertTrue(opusArgs.contains("scid=$socketName"))
        assertTrue(opusArgs.contains("audio_source=voice-call"))
        assertTrue(opusArgs.contains("audio_codec=opus"))
        assertTrue(opusArgs.contains("audio_bit_rate=16000"))
        assertFalse(opusArgs.contains("audio_dup=true"))

        val playbackArgs = ScrcpyConfig.buildServerArgs(socketName, ScrcpyAudioSource.PLAYBACK, ScrcpyAudioCodec.AAC, 0)
        assertFalse(playbackArgs.any { it.startsWith("audio_bit_rate=") })
        assertTrue(playbackArgs.contains("audio_dup=true"))
    }

    @Test
    fun scrcpyClientParsesConfigAndMediaPacketsCleanly() {
        val streamFile = tmp.newFile("valid_stream.bin")
        val csd = byteArrayOf(0x4F, 0x70, 0x75, 0x73)
        val audio = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05)
        DataOutputStream(FileOutputStream(streamFile)).use { out ->
            out.writeInt(ScrcpyAudioCodec.OPUS.codecFourCC)
            // Frame 1: config packet (bit 62 set)
            out.writeLong((1L shl 62) or 100L)
            out.writeInt(csd.size)
            out.write(csd)
            // Frame 2: media packet (bit 61 key frame set)
            out.writeLong((1L shl 61) or 20_000L)
            out.writeInt(audio.size)
            out.write(audio)
        }

        val pfd = ParcelFileDescriptor.open(streamFile, ParcelFileDescriptor.MODE_READ_ONLY)
        var resolvedCodec: ScrcpyAudioCodec? = null
        val packets = mutableListOf<ScrcpyClient.AudioPacket>()
        var streamEndError: String? = "NOT_CALLED"

        val client = ScrcpyClient(
            inputPfd = pfd,
            expectedCodec = ScrcpyAudioCodec.OPUS,
            listener = object : ScrcpyClient.AudioPacketListener {
                override fun onMetadataReceived(codec: ScrcpyAudioCodec) {
                    resolvedCodec = codec
                }

                override fun onAudioPacket(packet: ScrcpyClient.AudioPacket) {
                    packets.add(packet)
                }

                override fun onStreamEnd(error: String?) {
                    streamEndError = error
                }
            }
        )
        client.use { it.start() }

        assertEquals(ScrcpyAudioCodec.OPUS, resolvedCodec)
        assertEquals(2, packets.size)
        assertTrue(packets[0].isConfigPacket)
        assertArrayEquals(csd, packets[0].data)
        assertFalse(packets[1].isConfigPacket)
        assertEquals(20_000L, packets[1].pts)
        assertArrayEquals(audio, packets[1].data)
        assertNull(streamEndError)
    }

    @Test
    fun scrcpyClientReportsProtocolErrorWhenFirstPacketIsNotConfigOrOversized() {
        val badOrder = tmp.newFile("bad_order.bin")
        DataOutputStream(FileOutputStream(badOrder)).use { out ->
            out.writeInt(ScrcpyAudioCodec.OPUS.codecFourCC)
            out.writeLong(100L) // missing config bit
            out.writeInt(4)
            out.write(byteArrayOf(1, 2, 3, 4))
        }
        var endErr1: String? = null
        ScrcpyClient(
            ParcelFileDescriptor.open(badOrder, ParcelFileDescriptor.MODE_READ_ONLY),
            ScrcpyAudioCodec.OPUS,
            object : ScrcpyClient.AudioPacketListener {
                override fun onMetadataReceived(codec: ScrcpyAudioCodec) = Unit
                override fun onAudioPacket(packet: ScrcpyClient.AudioPacket) = Unit
                override fun onStreamEnd(error: String?) { endErr1 = error }
            }
        ).use { it.start() }
        assertNotNull(endErr1)

        val oversized = tmp.newFile("oversized.bin")
        DataOutputStream(FileOutputStream(oversized)).use { out ->
            out.writeInt(ScrcpyAudioCodec.OPUS.codecFourCC)
            out.writeLong(1L shl 62)
            out.writeInt(2 * 1024 * 1024) // > 1 MiB
        }
        var endErr2: String? = null
        ScrcpyClient(
            ParcelFileDescriptor.open(oversized, ParcelFileDescriptor.MODE_READ_ONLY),
            ScrcpyAudioCodec.OPUS,
            object : ScrcpyClient.AudioPacketListener {
                override fun onMetadataReceived(codec: ScrcpyAudioCodec) = Unit
                override fun onAudioPacket(packet: ScrcpyClient.AudioPacket) = Unit
                override fun onStreamEnd(error: String?) { endErr2 = error }
            }
        ).use { it.start() }
        assertNotNull(endErr2)
    }

    @Test
    fun audioPacketEqualityAndUninitializedMuxerGuardWork() {
        val a = ScrcpyClient.AudioPacket(10L, false, byteArrayOf(1, 2))
        val b = ScrcpyClient.AudioPacket(10L, false, byteArrayOf(1, 2))
        val c = ScrcpyClient.AudioPacket(10L, false, byteArrayOf(1, 3))
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)

        val outFile: File = tmp.newFile("empty.ogg")
        FileOutputStream(outFile).use { stream ->
            val muxer = ScrcpyAudioMuxer(stream.fd, "empty.ogg")
            assertFalse(muxer.writePacket(a, ScrcpyAudioCodec.OPUS))
            muxer.close()
        }
    }
}
