package com.engcamera

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.engcamera.util.OnlineBadges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlineBadgesTest {
    @Test fun supportsCutoutsAndSecondColor() {
        val bitmap = OnlineBadges.render(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 50">
                <path fill="#fff" fill-rule="evenodd" d="M0 0H100V50H0ZM10 10H90V40H10Z"/>
                <path fill="#FF9900" d="M40 20h20l-2 10H40Z"/>
            </svg>"""
        )
        assertEquals(1024, bitmap.width)
        assertEquals(512, bitmap.height)
        assertEquals(Color.WHITE, bitmap.getPixel(50, 50))
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(200, 200))
        assertEquals(Color.rgb(255, 153, 0), bitmap.getPixel(512, 256))
    }

    @Test fun rejectsUnsupportedContent() {
        for (svg in listOf(
            """<svg viewBox="0 0 0 20"><path fill="#fff" d="M0 0Z"/></svg>""",
            """<svg viewBox="0 0 20 20"><image href="file:///example"/></svg>""",
            """<svg viewBox="0 0 20 20"/>""",
        )) {
            assertTrue(runCatching { OnlineBadges.render(svg) }.isFailure)
        }
    }
}
