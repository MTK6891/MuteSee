package com.mutesee.core.source

import org.junit.Assert.assertEquals
import org.junit.Test

class SongIdentityTest {
    @Test
    fun normalizesCaseWidthAndWhitespace() {
        assertEquals("晴天", SongIdentity.normalize("  晴天 "))
        assertEquals("helloworld", SongIdentity.normalize("ＨＥＬＬＯ\u3000World"))
        assertEquals("song|artist", SongIdentity.key(" Song ", "ARTIST"))
    }
}
