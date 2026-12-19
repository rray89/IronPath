package com.example.ironpath.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.ironpath.R
import com.example.ironpath.ui.testing.TestTags

@Composable
internal fun IronPathMark(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.ironpath_mark),
        contentDescription = null,
        modifier = modifier.testTag(TestTags.BRAND_MARK),
    )
}

@Composable
internal fun IronPathWordmark(modifier: Modifier = Modifier) {
    // Keep the original title semantics and the full touch target around the artwork.
    Image(
        painter = painterResource(R.drawable.ironpath_wordmark),
        contentDescription = null,
        modifier = modifier.size(132.dp, 48.dp).semantics { text = AnnotatedString("IRONPATH") },
    )
}
