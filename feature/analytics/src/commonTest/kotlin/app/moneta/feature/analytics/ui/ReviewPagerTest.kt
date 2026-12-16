package app.moneta.feature.analytics.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class ReviewPagerTest {
    @Test
    fun `WHEN two slides fit into the width EXPECT two in view`() {
        // Prepare
        val expected = 2

        // Do
        val actual = slidesInView(width = 800, slideWidth = 360, spacing = 12)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the width is narrower than a slide EXPECT one in view`() {
        // Prepare
        val expected = 1

        // Do
        val actual = slidesInView(width = 200, slideWidth = 360, spacing = 12)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than three slides fit EXPECT three in view`() {
        // Prepare
        val expected = 3

        // Do
        val actual = slidesInView(width = 2000, slideWidth = 360, spacing = 12)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is one slide and room for three EXPECT one in view`() {
        // Prepare
        val expected = 1

        // Do
        val actual = slidesInView(width = 2000, slideWidth = 360, spacing = 12, slides = 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pager is at the first slide EXPECT the slides in view lit from it`() {
        // Prepare
        val expected = 0..1

        // Do
        val actual = litSlides(current = 0, count = 5, perView = 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pager is at the end EXPECT the last slides lit`() {
        // Prepare
        val expected = 3..4

        // Do
        val actual = litSlides(current = 4, count = 5, perView = 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fewer slides than fit EXPECT all of them lit`() {
        // Prepare
        val expected = 0..0

        // Do
        val actual = litSlides(current = 0, count = 1, perView = 3)

        // Check
        assertEquals(expected, actual)
    }
}
