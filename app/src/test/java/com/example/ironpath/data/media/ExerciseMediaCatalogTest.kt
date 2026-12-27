package com.example.ironpath.data.media

import com.example.ironpath.domain.planner.DefaultExerciseCatalog
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseMediaCatalogTest {
    private val exercises = DefaultExerciseCatalog()
    private val media = ExerciseMediaCatalog(exercises)

    @Test
    fun `a known exercise has a separate thumbnail and animation at a fixed revision`() {
        val deadlift = checkNotNull(media.find("Deadlift"))

        assertTrue(deadlift.thumbnailUrl.endsWith("/media/exercises/v1/deadlift-thumb.png"))
        assertTrue(deadlift.animationUrl.endsWith("/media/exercises/v1/deadlift.gif"))
        listOf(deadlift.thumbnailUrl, deadlift.animationUrl).forEach { url ->
            assertTrue(url, url.startsWith("https://"))
            assertTrue(url, url.contains(Regex("/[0-9a-f]{40}/")))
        }
    }

    @Test
    fun `lookup ignores case and extra spaces`() {
        assertEquals(media.find("Push-ups"), media.find("  push-UPS "))
        assertNotNull(media.find("Push-ups"))
    }

    @Test
    fun `an exercise without a matching drawing and an unknown name have no picture`() {
        assertNull(media.find("Burpees"))
        assertNull(media.find("My own exercise"))
        assertNull(media.find(""))
    }

    @Test
    fun `every picture in the app exists in the repository and every file is used`() {
        val folder = File("../media/exercises/v1")
        assertTrue("Run from the app module: ${folder.absolutePath}", folder.isDirectory)

        val used =
            exercises.entries
                .mapNotNull { media.find(it.displayName) }
                .flatMap { listOf(it.thumbnailUrl, it.animationUrl) }
                .map { it.substringAfterLast('/') }
                .toSet()

        assertEquals(folder.list().orEmpty().toSet(), used)
    }
}
