package com.medhat.dhikri

import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SharedAudioLibraryInstrumentedTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("dhikri_shared_audio", Context.MODE_PRIVATE).edit().clear().commit()
        File(context.filesDir, "shared_adhkar_audio").deleteRecursively()
    }

    @Test
    fun longAdhkarTracksAreNotExposedAsPerTapTasbihVoicesByDefault() {
        assertTrue(SharedAudioLibrary.tracks(context).size >= 11)
        assertTrue(SharedAudioLibrary.tasbihTracks(context).isEmpty())
    }

    @Test
    fun metadataFlagControlsTasbihEligibility() {
        SharedAudioLibrary.saveMetadata(context, 11, "تسجيل ذكر مفرد", "قارئ تجريبي", "ذكر مفرد", true)
        val selected = SharedAudioLibrary.tasbihTracks(context).single()
        assertEquals(11, selected.id)
        assertEquals("تسجيل ذكر مفرد", selected.title)
        assertEquals("قارئ تجريبي", selected.reciter)

        SharedAudioLibrary.saveMetadata(context, 11, "تسجيل ذكر مفرد", "قارئ تجريبي", "ذكر مفرد", false)
        assertFalse(SharedAudioLibrary.tasbihTracks(context).any { it.id == 11 })
    }

    @Test
    fun replacementAudioIsCopiedIntoPrivateSharedLibrary() {
        val source = File(context.cacheDir, "shared-audio-source.mp3")
        source.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6))
        val track = SharedAudioLibrary.tracks(context).first { it.id == 11 }
        val stableReference = SharedAudioLibrary.audioUri(context, track)
        val saved = SharedAudioLibrary.replaceAudio(context, 11, Uri.fromFile(source), source.name)
        val updatedTrack = SharedAudioLibrary.tracks(context).first { it.id == 11 }
        val local = SharedAudioLibrary.localFile(context, updatedTrack)

        assertTrue(saved.isFile)
        assertEquals(source.length(), saved.length())
        assertEquals(saved.absolutePath, local?.absolutePath)
        assertTrue(stableReference.startsWith("dhikri-audio://track/"))
        assertEquals(saved.absolutePath, SharedAudioLibrary.resolveUri(context, stableReference).path)
        source.delete()
    }
}
