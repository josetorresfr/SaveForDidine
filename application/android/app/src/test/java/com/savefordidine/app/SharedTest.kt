package com.savefordidine.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

class SharedTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun link() {
        assertEquals(SharedLink("https://example.org/a?b=c#d", null), findLink("https://example.org/a?b=c#d"))
        assertEquals(SharedLink("HTTP://Example.org", null), findLink(" HTTP://Example.org\n"))
    }

    @Test
    fun wordsAroundALinkBecomeTheNote() {
        assertEquals(SharedLink("https://example.org/a", "Une recette"), findLink("Une recette\nhttps://example.org/a"))
        assertEquals(SharedLink("https://a.org", "Lis"), findLink("Lis https://a.org."))
        assertEquals("https://b.org", findLink("(voir https://b.org)")?.url)
        assertEquals("https://b.org/Nice_(France)", findLink("https://b.org/Nice_(France)")?.url)
        assertEquals("https://a.org", findLink("https://a.org puis https://b.org")?.url)
    }

    @Test
    fun textWithoutALinkIsRefused() {
        for (text in listOf("", "bonjour", "ftp://a.org", "javascript:alert(1)", "https://")) assertNull(text, findLink(text))
    }

    @Test
    fun imageIsCopiedUnchanged() {
        val image = JPEG + ByteArray(300_000) { it.toByte() }
        val file = folder.newFile()
        assertEquals("image/jpeg", copyImage(image.inputStream(), file))
        assertArrayEquals(image, file.readBytes())
    }

    @Test
    fun imageIsCheckedByItsContent() {
        assertEquals("image/png", imageType("\u0089PNG\r\n\u001A\n1234".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("image/webp", imageType("RIFF1234WEBP".toByteArray()))
        for (content in listOf("", "<svg xmlns=\"", "RIFF1234WAVE")) {
            assertThrows(NotAnImage::class.java) { copyImage(content.byteInputStream(), folder.newFile()) }
        }
    }

    @Test
    fun imageOver20MbIsRefused() {
        val limit = MAX_IMAGE_BYTES.toInt()
        assertEquals("image/jpeg", copyImage(JPEG.copyOf(limit).inputStream(), folder.newFile()))
        assertThrows(ImageTooBig::class.java) { copyImage(JPEG.copyOf(limit + 1).inputStream(), folder.newFile()) }
    }
}
