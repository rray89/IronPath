package com.example.ironpath.ui.screens.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.ironpath.domain.planner.PlanNotice
import com.example.ironpath.domain.planner.PlanNoticeCode
import com.example.ironpath.ui.testing.TestTags
import com.example.ironpath.ui.theme.SurfaceContainerHigh

/**
 * Shared by both review screens. It keeps what the app already changed apart from what the user may
 * want to look at, because only the second needs a decision.
 */
@Composable
internal fun PlanReviewNotes(
    adjustments: List<String>,
    notices: List<PlanNotice>,
    hasDefaultWeights: Boolean,
) {
    if (hasDefaultWeights) {
        Spacer(Modifier.height(20.dp))
        Text(
            text =
                "We don’t have recent records for these exercises, so we don’t know how much you " +
                    "can handle. These are very light default weights, such as an empty bar. " +
                    "Change any of them before you start.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier =
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(SurfaceContainerHigh)
                    .padding(16.dp)
                    .testTag(TestTags.PLAN_DEFAULT_WEIGHT_NOTICE),
        )
    }
    val (aboutNotes, overSuggestion) = notices.partition { it.code in noteCodes }
    NoteGroup("ADJUSTED TO YOUR SETTINGS", adjustments, TestTags.PLAN_ADJUSTMENT)
    NoteGroup(
        "OVER YOUR SUGGESTIONS · YOU CAN STILL ACCEPT",
        overSuggestion.map(PlanNotice::message),
        TestTags.PLAN_NOTICE,
    )
    NoteGroup(
        "ABOUT WHAT YOU WROTE",
        aboutNotes.map(PlanNotice::message),
        TestTags.PLAN_NOTICE,
    )
}

@Composable
private fun NoteGroup(title: String, messages: List<String>, tag: String) {
    if (messages.isEmpty()) return
    Spacer(Modifier.height(20.dp))
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(6.dp))
    messages.distinct().forEach { message ->
        Text(
            text = "• $message",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(tag).padding(vertical = 3.dp),
        )
    }
}

@Composable
internal fun DefaultWeightTag() {
    Text(
        text = "Default weight",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.testTag(TestTags.PLAN_DEFAULT_WEIGHT_TAG),
    )
}

private val noteCodes =
    setOf(
        PlanNoticeCode.DISLIKED_EXERCISE,
        PlanNoticeCode.NOTES_NOT_USED,
        PlanNoticeCode.UNCHECKED_EXERCISE,
    )
