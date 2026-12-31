package com.example.ironpath.domain.planner

import org.junit.Assert.assertEquals
import org.junit.Test

class TrainingNotesMatcherTest {
    private val matcher = TrainingNotesMatcher(DefaultExerciseCatalog())
    private val squats =
        setOf(
            ExerciseCatalogIds.BARBELL_SQUATS,
            ExerciseCatalogIds.BODYWEIGHT_SQUATS,
            ExerciseCatalogIds.GOBLET_SQUATS,
        )

    @Test
    fun `dislikes match names and movement families however they are phrased`() {
        listOf(
                "squats",
                "No squats.",
                "I don't like squats",
                "I don’t like squats",
                "I hate squats"
            )
            .forEach { assertEquals(it, squats, disliked(it)) }
        assertEquals(setOf(ExerciseCatalogIds.BURPEES), disliked("Burpees, running"))
    }

    @Test
    fun `a sentence that says the opposite of its field is not used`() {
        assertEquals(emptySet<ExerciseCatalogId>(), preferred("Please avoid squats and burpees"))
        assertEquals(emptySet<ExerciseCatalogId>(), disliked("I like squats"))
        assertEquals(
            setOf(ExerciseCatalogIds.PUSH_UPS),
            preferred("no squats but I love push-ups"),
        )
    }

    @Test
    fun `unknown wording matches nothing`() {
        assertEquals(emptySet<ExerciseCatalogId>(), preferred("short sessions with dumbbells"))
        assertEquals(emptySet<ExerciseCatalogId>(), disliked("  "))
    }

    private fun preferred(note: String) = matcher.preferred(note).map { it.id }.toSet()

    private fun disliked(note: String) = matcher.disliked(note).map { it.id }.toSet()
}
