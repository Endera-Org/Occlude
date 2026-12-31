package org.endera.occlude

import org.endera.occlude.entity.EntityTrace
import org.endera.occlude.view.Eye
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EntityTraceTest {
    @Test
    fun `slow motion and dimension changes both count as movement`() {
        val view = TestView()
        assertTrue(EntityTrace.moved(view, Eye(0.5, 1.6, 0.5, "world")))
        assertFalse(EntityTrace.moved(view, Eye(0.5, 1.6, 0.5, "world")))
        assertTrue(EntityTrace.moved(view, Eye(0.501, 1.6, 0.5, "world")))
        assertTrue(EntityTrace.moved(view, Eye(0.501, 1.6, 0.5, "nether")))
    }
}
