package com.example.ironpath.domain.session

import com.example.ironpath.data.local.entity.SessionSet

object SessionSetInput {
    fun parseWeight(text: String): Double? =
        text.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }

    fun parseReps(text: String): Int? = text.toIntOrNull()?.takeIf { it > 0 }

    fun withWeight(set: SessionSet, text: String, nowMillis: Long): SessionSet {
        return applyCompletion(set.copy(weightKg = parseWeight(text)), nowMillis)
    }

    fun withReps(set: SessionSet, text: String, nowMillis: Long): SessionSet {
        return applyCompletion(set.copy(reps = parseReps(text)), nowMillis)
    }

    private fun applyCompletion(set: SessionSet, nowMillis: Long): SessionSet =
        set.copy(
            completedAt =
                if (set.reps != null && set.weightKg != null) {
                    set.completedAt ?: nowMillis
                } else {
                    null
                },
        )
}
