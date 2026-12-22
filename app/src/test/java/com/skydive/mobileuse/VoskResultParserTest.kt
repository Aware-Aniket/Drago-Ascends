package com.skydive.mobileuse

import com.skydive.mobileuse.audio.VoskResultParser
import org.junit.Assert.assertEquals
import org.junit.Test

class VoskResultParserTest {

    @Test
    fun extractsPartialAndFinalTextCleanly() {
        assertEquals("open settings", VoskResultParser.extractPartial("""{"partial": "  open settings "}"""))
        assertEquals("open youtube", VoskResultParser.extractText("""{"result": [{"word": "open"}], "text": " open youtube "}"""))
    }

    @Test
    fun returnsEmptyStringForMissingEmptyOrMalformedJson() {
        assertEquals("", VoskResultParser.extractPartial("""{"partial": ""}"""))
        assertEquals("", VoskResultParser.extractPartial("""{"text": "wrong key"}"""))
        assertEquals("", VoskResultParser.extractText("""{"partial": "wrong key"}"""))
        assertEquals("", VoskResultParser.extractPartial(""))
        assertEquals("", VoskResultParser.extractText(null))
        assertEquals("", VoskResultParser.extractText("{not valid json"))
        assertEquals("", VoskResultParser.extractPartial("[]"))
    }
}
