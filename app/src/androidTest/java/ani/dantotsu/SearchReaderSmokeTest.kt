package ani.dantotsu

import android.graphics.Bitmap
import android.view.View
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ani.dantotsu.media.MediaSingleton
import ani.dantotsu.media.SearchActivity
import ani.dantotsu.media.Selected
import ani.dantotsu.media.emptyMedia
import ani.dantotsu.media.manga.Manga
import ani.dantotsu.media.manga.MangaChapter
import ani.dantotsu.media.manga.mangareader.MangaReaderActivity
import ani.dantotsu.parsers.MangaImage
import eu.kanade.tachiyomi.source.model.SChapter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchReaderSmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun searchAdultToggleRequiresPermissionAndIsNeverSelectedByDefault() {
        val gate = ani.dantotsu.settings.AdultContent
        val account = ani.dantotsu.connections.anilist.Anilist
        val previous = gate.enabled
        val previousAccount = account.adult
        try {
            for (allowed in listOf(false, true)) {
                gate.enabled = allowed
                account.adult = true
                ActivityScenario.launch(SearchActivity::class.java).use { screen ->
                    instrumentation.waitForIdleSync()
                    screen.onActivity {
                        val toggle = it.findViewById<android.widget.CompoundButton>(R.id.searchAdultCheck)
                        assertTrue(toggle.isShown)
                        assertTrue(!toggle.isChecked && !it.aniMangaResult.isAdult)
                        toggle.performClick()
                        assertEquals(allowed, toggle.isChecked)
                        assertEquals(allowed, it.aniMangaResult.isAdult)
                        if (allowed) {
                            toggle.performClick()
                            assertTrue(!it.aniMangaResult.isAdult)
                            it.emptyMediaAdapter()
                        }
                    }
                    if (!allowed) instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                }
            }
        } finally {
            gate.enabled = previous
            account.adult = previousAccount
        }
    }

    @Test fun clearingLiveSearchCancelsPendingPage() {
        ActivityScenario.launch(SearchActivity::class.java).use { screen ->
            instrumentation.waitForIdleSync()
            screen.onActivity {
                val input = it.findViewById<EditText>(R.id.searchBarText)
                it.aniMangaResult.page = 3
                input.setText("Title B")
                assertEquals(1, it.aniMangaResult.page)
                input.setText("")
            }
            Thread.sleep(550)
            screen.onActivity {
                assertTrue(it.aniMangaResult.search.isNullOrBlank())
                assertTrue(it.aniMangaResult.results.isEmpty())
            }
        }
    }

    @Test fun autoDeleteIsOptInAndScopedToOneTitle() {
        val prefs = ani.dantotsu.settings.saving.PrefManager
        val downloads = ani.dantotsu.download.manga.MangaAutoDownloader
        val id = -43211
        try {
            prefs.removeCustomVal(id.toString() + "_delete_after_reading")
            instrumentation.runOnMainSync {
                val toggle = android.widget.CheckBox(instrumentation.targetContext)
                downloads.bindDeleteAfterReading(toggle, id)
                assertTrue(!toggle.isChecked)
                toggle.performClick()
                assertTrue(downloads.deleteAfterReading(id))
                val other = android.widget.CheckBox(instrumentation.targetContext)
                downloads.bindDeleteAfterReading(other, id - 1)
                assertTrue(!other.isChecked)
                downloads.bindDeleteAfterReading(other, id)
                assertTrue(other.isChecked)
                assertTrue(!downloads.deleteAfterReading(id - 1))
                other.performClick()
                assertTrue(!downloads.deleteAfterReading(id))
            }
        } finally {
            prefs.removeCustomVal(id.toString() + "_delete_after_reading")
            prefs.removeCustomVal((id - 1).toString() + "_delete_after_reading")
        }
    }

    @Test fun readerOpensLocalPageAndSurvivesRecreation() {
        val file = File.createTempFile("reader-test", ".jpg", instrumentation.targetContext.cacheDir)
        try {
            file.outputStream().use {
                Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)
                    .compress(Bitmap.CompressFormat.JPEG, 90, it)
            }
            val chapter = MangaChapter("1", "local", sChapter = SChapter.create())
            chapter.addImages(listOf(MangaImage(file.absolutePath)))
            MediaSingleton.media = emptyMedia().copy(
                id = -43210, format = "MANGA", selected = Selected(),
                manga = Manga(selectedChapter = chapter, chapters = mutableMapOf(chapter.uniqueNumber() to chapter))
            )
            ActivityScenario.launch(MangaReaderActivity::class.java).use { screen ->
                repeat(2) { pass ->
                    if (pass == 1) screen.recreate()
                    var visible = false
                    for (attempt in 1..50) {
                        screen.onActivity {
                            visible = it.findViewById<View>(R.id.imgProgImageNoGestures)?.isShown == true
                        }
                        if (visible) break
                        Thread.sleep(100)
                    }
                    assertTrue("Local page was not visible on pass $pass", visible)
                }
            }
        } finally {
            MediaSingleton.media = null
            file.delete()
        }
    }
}
