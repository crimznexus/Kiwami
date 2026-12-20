package ani.dantotsu.download.manga

import androidx.documentfile.provider.DocumentFile
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MangaPublicationTest {
    @Test
    fun successfulPublicationReplacesTheChapter() = withDirectory { root ->
        chapter(root, "chapter", "old")
        val stage = chapter(root, ".kiwami-stage-test", "new")
        publishMangaDocument(DocumentFile.fromFile(root), DocumentFile.fromFile(stage), "chapter")
        assertFalse(stage.exists())
        assertEquals("new", File(root, "chapter/000.jpg").readText())
    }

    @Test
    fun failedPublicationRestoresTheExistingChapter() = withDirectory { root ->
        chapter(root, "chapter", "old")
        val stage = File(root, ".kiwami-stage-missing")
        val result = runCatching {
            publishMangaDocument(DocumentFile.fromFile(root), DocumentFile.fromFile(stage), "chapter")
        }
        assertTrue(result.isFailure)
        assertEquals("old", File(root, "chapter/000.jpg").readText())
    }

    @Test
    fun cleanupRequiresExactPagesAndPreservesUnreadChapters() = withDirectory { root ->
        val read = chapter(root, "read", "finished")
        val next = chapter(root, "next", "unread")
        val folder = DocumentFile.fromFile(read)
        val pages = folder.listFiles().map { it.uri.toString() }.toSet()
        assertFalse(ani.dantotsu.download.deleteVerifiedChapter(DocumentFile.fromFile(next), pages))
        assertFalse(ani.dantotsu.download.deleteVerifiedChapter(folder, emptySet()))
        val extra = File(read, "001.jpg").apply { writeText("another page") }
        assertFalse(ani.dantotsu.download.deleteVerifiedChapter(folder, pages))
        assertTrue(extra.delete())
        assertTrue(ani.dantotsu.download.deleteVerifiedChapter(folder, pages))
        assertFalse(read.exists())
        assertEquals("unread", File(next, "000.jpg").readText())
    }

    private fun withDirectory(test: (File) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "manga-publication-${UUID.randomUUID()}")
        check(root.mkdir())
        try {
            test(root)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun chapter(root: File, name: String, contents: String) = File(root, name).apply {
        check(mkdir())
        File(this, "000.jpg").writeText(contents)
    }
}
