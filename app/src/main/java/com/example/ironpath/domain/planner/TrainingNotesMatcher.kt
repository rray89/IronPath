package com.example.ironpath.domain.planner

import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds catalog exercises named in a free-text note. It recognizes exercise names and movement
 * families only, so its result may guide a choice but must never act as a limit.
 */
@Singleton
class TrainingNotesMatcher @Inject constructor(catalog: ExerciseCatalog) {
    private val catalogPhrases =
        catalog.entries
            .map { it to it.displayName.catalogWords() }
            .sortedByDescending { it.second.length }

    fun match(
        note: String,
        matchCautionTags: Boolean = false,
    ): Set<ExerciseCatalogEntry> = matchClauses(note.split(noteSeparators), matchCautionTags)

    /** Exercises the text asks for. "Avoid squats" inside a preference is not one of them. */
    fun preferred(note: String): Set<ExerciseCatalogEntry> =
        matchClauses(note.clausesByPolarity().filter { it.second != false }.map { it.first })

    /** Exercises the text rejects. "I like squats" inside a dislike is not one of them. */
    fun disliked(note: String): Set<ExerciseCatalogEntry> =
        matchClauses(note.clausesByPolarity().filter { it.second != true }.map { it.first })

    /** True for liked, false for disliked. A bare "and lunges" keeps the sentence's polarity. */
    private fun String.clausesByPolarity(): List<Pair<String, Boolean?>> =
        split(sentenceSeparators).flatMap { sentence ->
            var liked: Boolean? = null
            sentence.split(noteSeparators).map { clause ->
                if (negative.containsMatchIn(clause)) liked = false
                else if (positive.containsMatchIn(clause)) liked = true
                clause to liked
            }
        }

    private fun matchClauses(
        clauses: List<String>,
        matchCautionTags: Boolean = false,
    ): Set<ExerciseCatalogEntry> {
        val phrases = clauses.map { it.catalogWords().trim().replaceFirst(noteLeadIn, "") }.toSet()
        // Match at the start of a clause after its lead-in so an unsupported
        // qualifier such as "kettlebell deadlift" cannot become "Deadlift".
        val namedMatches =
            phrases
                .mapNotNull { phrase ->
                    val paddedPhrase = " $phrase "
                    catalogPhrases
                        .firstOrNull { (_, name) ->
                            name.trim() !in movementFamilies && paddedPhrase.startsWith(name)
                        }
                        ?.let { phrase to it.first }
                }
                .toMap()
        val remainingPhrases = phrases - namedMatches.keys
        val aliases = remainingPhrases.mapNotNull(exerciseAliases::get).toSet()
        val families = remainingPhrases.intersect(movementFamilies)
        return buildSet {
            addAll(namedMatches.values)
            catalogPhrases.forEach { (entry, phrase) ->
                if (
                    entry.id in aliases ||
                        families.any { " $it " in phrase } ||
                        (matchCautionTags &&
                            entry.cautionTags.any { tag ->
                                remainingPhrases.any { " $it ".contains(tag.name.catalogWords()) }
                            })
                )
                    add(entry)
            }
        }
    }

    private fun String.catalogWords(): String =
        lowercase(Locale.ROOT).split(nonWord).filter(String::isNotEmpty).joinToString(
            separator = " ",
            prefix = " ",
            postfix = " "
        ) { word ->
            val singular = if (word == "presses") "press" else word.removeSuffix("s")
            when {
                word == "pushups" || word == "pushup" -> "push up"
                word == "ups" -> "up"
                singular in movementFamilies -> singular
                else -> word
            }
        }

    private companion object {
        val nonWord = Regex("[^\\p{L}\\p{N}]+")
        val movementFamilies = setOf("squat", "lunge", "row", "deadlift", "curl", "press", "raise")
        val exerciseAliases = mapOf("bench press" to ExerciseCatalogIds.BARBELL_BENCH_PRESS)
        val noteSeparators = Regex("[,;.!?•\\n]|\\b(?:and|or|but)\\b", RegexOption.IGNORE_CASE)
        val sentenceSeparators = Regex("[;.!?•\\n]|\\bbut\\b", RegexOption.IGNORE_CASE)
        val noteLeadIn =
            Regex(
                "^(?:i )?(?:really )?(?:don t like|do not like|like|love|prefer|enjoy|dislike|hate|" +
                    "avoid|skip|no|prioritize) "
            )
        val negative =
            Regex(
                "\\b(?:don.?t|do not|not|no|never|avoid|skip|dislike|hate|without)\\b",
                RegexOption.IGNORE_CASE,
            )
        val positive = Regex("\\b(?:like|love|prefer|enjoy|prioritize)\\b", RegexOption.IGNORE_CASE)
    }
}
