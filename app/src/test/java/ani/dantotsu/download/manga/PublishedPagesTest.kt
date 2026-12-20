package ani.dantotsu.download.manga

import org.junit.Assert.assertEquals
import org.junit.Test

class PublishedPagesTest {
    @Test fun recoveryAndReadingAgreeOnMixedPages() {
        val files = listOf("10.jpg", "2.PNG", ".stage.jpg", "data.json", "001.webp", "jpg", "3.jpeg")
        assertEquals(listOf("001.webp", "2.PNG", "3.jpeg", "10.jpg"),
            files.filter(::isPublishedPage).sortedWith(pageNameOrder))
    }
}
