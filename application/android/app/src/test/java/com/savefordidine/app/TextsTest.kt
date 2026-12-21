package com.savefordidine.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The same examples as the server: both must find the same items and the same duplicates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TextsTest {
    private val shared = JSONObject(File("../../tests/shared/texts.json").readText())

    private fun pairs(name: String) = shared.getJSONArray(name).run {
        (0 until length()).map { getJSONArray(it).let { pair: JSONArray -> pair.getString(0) to pair.getString(1) } }
    }

    @Test
    fun addresses() {
        for ((a, b) in pairs("same_address")) assertEquals(a, normalised(a), normalised(b))
        for ((a, b) in pairs("different_addresses")) assertNotEquals(a, normalised(a), normalised(b))
        for ((address, expected) in pairs("normalised")) assertEquals(expected, normalised(address))
        val refused = shared.getJSONArray("not_addresses")
        for (i in 0 until refused.length()) assertNull(refused.getString(i), normalised(refused.getString(i)))
        assertNull(normalised("https://example.org/" + "a".repeat(8000)))
    }

    @Test
    fun plainText() {
        for ((text, expected) in pairs("plain")) assertEquals(expected, plain(text))
    }

    @Test
    fun readableAddress() {
        assertEquals("example.org/tarte", readable("https://www.example.org/tarte/?x=1#y"))
    }
}
