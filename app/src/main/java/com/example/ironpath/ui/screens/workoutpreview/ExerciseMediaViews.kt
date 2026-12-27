package com.example.ironpath.ui.screens.workoutpreview

import android.animation.ValueAnimator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.gif.repeatCount
import coil3.request.ImageRequest
import com.example.ironpath.data.media.ExerciseMedia
import com.example.ironpath.ui.testing.TestTags
import com.example.ironpath.ui.theme.SurfaceContainerHigh
import com.example.ironpath.ui.theme.SurfaceContainerHighest

/** Decorative: the row that holds it names the exercise and carries the click action. */
@Composable
internal fun ExerciseThumbnail(media: ExerciseMedia?, modifier: Modifier = Modifier) {
    var loaded by remember(media) { mutableStateOf(false) }
    Box(
        modifier =
            modifier.size(56.dp).clip(RoundedCornerShape(4.dp)).background(SurfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Icon(
                imageVector = Icons.Default.FitnessCenter,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (media != null) {
            AsyncImage(
                model =
                    ImageRequest.Builder(LocalContext.current)
                        .data(media.thumbnailUrl)
                        // A named key lets the large view show this picture while it loads.
                        .memoryCacheKey(media.thumbnailUrl)
                        .build(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                onState = { loaded = it is AsyncImagePainter.State.Success },
            )
            Icon(
                imageVector = Icons.Default.ZoomIn,
                contentDescription = null,
                modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp).size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
internal fun ExerciseMediaDialog(
    exerciseName: String,
    media: ExerciseMedia,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) { ExerciseMediaContent(exerciseName, media, onDismiss) }
}

@Composable
internal fun ExerciseMediaContent(
    exerciseName: String,
    media: ExerciseMedia,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag(TestTags.EXERCISE_MEDIA_DIALOG),
        color = SurfaceContainerHighest,
        shape = RoundedCornerShape(4.dp),
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = exerciseName,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            ExerciseAnimation(exerciseName, media)
            // The license asks for the creator, a link to the license, and a note of the change.
            Text(
                text = "Drawing by Everkinetic, CC BY-SA 4.0, modified.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                val uriHandler = LocalUriHandler.current
                TextButton(
                    // A device can have no app that opens web pages.
                    onClick = { runCatching { uriHandler.openUri(LICENSE_URL) } },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("VIEW LICENSE")
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("CLOSE")
                }
            }
        }
    }
}

private const val LICENSE_URL = "https://creativecommons.org/licenses/by-sa/4.0/"

@Composable
private fun ExerciseAnimation(exerciseName: String, media: ExerciseMedia) {
    var attempt by remember(media) { mutableIntStateOf(0) }
    var failed by remember(media) { mutableStateOf(false) }

    if (failed) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "The picture could not be loaded. Check your connection.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            TextButton(
                onClick = {
                    failed = false
                    attempt++
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("TRY AGAIN")
            }
        }
        return
    }

    val request =
        ImageRequest.Builder(LocalContext.current)
            .data(media.animationUrl)
            .placeholderMemoryCacheKey(media.thumbnailUrl)
            // Play once and stop when the person has turned animations off in Android settings.
            .apply { if (!ValueAnimator.areAnimatorsEnabled()) repeatCount(0) }
            .build()
    key(attempt) {
        AsyncImage(
            model = request,
            contentDescription = "$exerciseName, start and end positions",
            modifier =
                Modifier.fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(4.dp))
                    .background(SurfaceContainerHigh),
            onState = { if (it is AsyncImagePainter.State.Error) failed = true },
        )
    }
}
