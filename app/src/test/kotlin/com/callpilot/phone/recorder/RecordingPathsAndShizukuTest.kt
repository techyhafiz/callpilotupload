package com.callpilot.phone.recorder

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordingPathsAndShizukuTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        RecordingPaths.dir(context).listFiles()?.forEach { it.delete() }
        ShizukuAuthKeyStore.setRecordingAllowed(context, false)
    }

    @Test
    fun newRecordingFileSanitizesTraversalCapsLengthAndHandlesCollisions() {
        val dir = RecordingPaths.dir(context).canonicalFile

        val traversed = RecordingPaths.newRecordingFile(context, "../../etc/passwd!@#", ".ogg")
        assertEquals(dir, traversed.canonicalFile.parentFile)
        assertTrue(traversed.name.startsWith("etcpasswd_"))
        assertTrue(traversed.name.endsWith(".ogg"))

        val longLabel = "A".repeat(80)
        val capped = RecordingPaths.newRecordingFile(context, longLabel, ".ogg")
        val prefix = capped.name.substringBefore('_')
        assertEquals(32, prefix.length)

        val fallback = RecordingPaths.newRecordingFile(context, "---", ".ogg")
        assertTrue(fallback.name.startsWith("call_"))

        // Collision increments _1 suffix cleanly
        val first = RecordingPaths.newRecordingFile(context, "987654", ".ogg")
        first.writeText("one")
        val second = RecordingPaths.newRecordingFile(context, "987654", ".ogg")
        assertEquals(first.name.removeSuffix(".ogg") + "_1.ogg", second.name)
    }

    @Test
    fun listRecordingsExcludesTmpAndSortsNewestFirst() {
        val dir = RecordingPaths.dir(context)
        val older = File(dir, "111_2026_11_01_10_00_00.ogg").apply {
            writeText("old")
            setLastModified(1_000_000L)
        }
        val newer = File(dir, "222_2026_11_02_10_00_00.ogg").apply {
            writeText("new")
            setLastModified(2_000_000L)
        }
        File(dir, "partial.ogg.tmp").writeText("tmp")

        val listed = RecordingPaths.listRecordings(context)
        assertEquals(listOf(newer.name, older.name), listed.map { it.name })
    }

    @Test
    fun metadataRoundTripAndFilenameFallbackWork() {
        val dir = RecordingPaths.dir(context)
        val rec = File(dir, "15550199_2026_11_15_09_30_00.ogg").apply { writeText("x") }
        RecordingPaths.saveNumber(context, rec.name, "+1 555 0199")
        assertEquals("+1 555 0199", RecordingPaths.getNumber(context, rec))

        RecordingPaths.removeMetadata(context, rec.name)
        assertEquals("15550199", RecordingPaths.getNumber(context, rec))

        val anon = File(dir, "call_2026_11_15_09_30_00.ogg").apply { writeText("y") }
        assertNull(RecordingPaths.getNumber(context, anon))
        assertTrue(RecordingPaths.getStartTime(anon) > 0L)
    }

    @Test
    fun shizukuConnectionManagerSafeInIsolatedEnvironment() {
        assertFalse(ShizukuConnectionManager.isInstalled(context))
        assertNull(ShizukuConnectionManager.getManagerPackageName(context))
        assertFalse(ShizukuConnectionManager.isAvailable())
        assertFalse(ShizukuConnectionManager.supportsAutomationIntents(context))
    }

    @Test
    fun callRecordingManagerRejectsWhenDisabledOrNoActiveCall() = runTest {
        assertEquals(CallRecordingManager.State.Idle, CallRecordingManager.state.value)
        CallRecordingManager.stop()
        assertEquals(CallRecordingManager.State.Idle, CallRecordingManager.state.value)

        val err1Deferred = async { CallRecordingManager.errors.first() }
        testScheduler.advanceUntilIdle()
        CallRecordingManager.start(context, "+15550100")
        assertEquals(CallRecordingManager.Error.NOT_ENABLED, err1Deferred.await())

        ShizukuAuthKeyStore.setRecordingAllowed(context, true)
        val err2Deferred = async { CallRecordingManager.errors.first() }
        testScheduler.advanceUntilIdle()
        CallRecordingManager.start(context, "+15550100")
        assertEquals(CallRecordingManager.Error.NO_ACTIVE_CALL, err2Deferred.await())
    }
}
