package com.mutesee.feature.recognize

import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateCountTest {
    @Test fun ignoresNestedObjectsAndEscapedPunctuation() {
        val raw = """[{"song":{"name":"A \"},{\"","quality":[{},{}]}},{"song":{"name":"[{}]"}}]"""
        assertEquals(2, candidateCount(raw))
        assertEquals(0, candidateCount("[]"))
        assertEquals(0, candidateCount(null))
        assertEquals(0, candidateCount(raw.dropLast(1)))
    }
}
