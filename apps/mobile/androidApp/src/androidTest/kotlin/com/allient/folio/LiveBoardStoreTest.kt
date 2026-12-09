package com.allient.folio

import android.content.Context
import android.content.ContextWrapper
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import kotlin.coroutines.CoroutineContext

/** Live boards on disk: the screens read them off the main thread, a board that never saved opens empty, and saving keeps the file whole. */
@RunWith(AndroidJUnit4::class)
class LiveBoardStoreTest {
    private lateinit var directory: File
    private lateinit var isolated: Context

    /** Counts what runs through it and on which thread, so a read can be shown to leave the caller's thread. */
    private class RecordingDispatcher : CoroutineDispatcher() {
        val threads = mutableListOf<Thread>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            Dispatchers.IO.dispatch(context, Runnable { threads += Thread.currentThread(); block.run() })
        }
    }

    @Before fun setup() {
        val real = InstrumentationRegistry.getInstrumentation().targetContext
        directory = File(real.cacheDir, "board-test-${UUID.randomUUID()}").apply { mkdirs() }
        isolated = object : ContextWrapper(real) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(directory, "files").apply { mkdirs() }
        }
    }

    @After fun cleanup() { directory.deleteRecursively() }

    @Test fun theReadsRunOffTheCallersThread() = runBlocking {
        val recording = RecordingDispatcher()
        val store = LiveBoardStore(isolated, recording)
        val board = store.create("Plan")
        store.save(board.id, "[{\"id\":\"a\"}]", "{\"zoom\":1}", null)
        val callers = mutableListOf<Thread>()
        val results = withContext(Dispatchers.Main) {
            callers += Thread.currentThread()
            assertTrue(Looper.myLooper() == Looper.getMainLooper())
            Triple(store.listOffMain(), store.boardOffMain(board.id), store.sceneOffMain(board.id))
        }
        assertEquals(listOf(board.id), results.first.map { it.id })
        assertEquals("Plan", results.second?.title)
        assertEquals("[{\"id\":\"a\"}]" to "{\"zoom\":1}", results.third)
        assertEquals("Three reads went through the IO dispatcher", 3, recording.threads.size)
        assertTrue("None on the main thread", recording.threads.none { it === callers.single() })
    }

    @Test fun aBoardThatNeverSavedOpensEmptyAndAMissingOneIsNull() = runBlocking {
        val store = LiveBoardStore(isolated)
        val board = store.create("New")
        assertEquals("[]" to "{}", store.sceneOffMain(board.id))
        assertEquals(null, store.boardOffMain("nope"))
    }

    @Test fun aDamagedSceneFileReadsAsEmptyInsteadOfFailing() = runBlocking {
        val store = LiveBoardStore(isolated)
        val board = store.create("Broken")
        File(isolated.filesDir, "liveboards/${board.id}.json").writeText("{not json")
        assertEquals("[]" to "{}", store.sceneOffMain(board.id))
    }

    @Test fun theLastSavedSceneSurvivesWhenALaterSaveNeverHappens() = runBlocking {
        val store = LiveBoardStore(isolated)
        val board = store.create("Kept")
        store.save(board.id, "[1]", "{}", null)
        // Closing after a timeout writes nothing: the file is still the last one saved, whole.
        assertEquals("[1]" to "{}", store.sceneOffMain(board.id))
        assertFalse(File(isolated.filesDir, "liveboards/${board.id}.json.tmp").exists())
        assertNotNull(store.board(board.id))
    }
}
