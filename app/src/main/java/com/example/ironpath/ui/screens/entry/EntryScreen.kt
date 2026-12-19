package com.example.ironpath.ui.screens.entry

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.ironpath.R
import com.example.ironpath.ui.components.GreenGradientButton
import com.example.ironpath.ui.screens.accountbackup.ACCOUNT_EXPERIENCE_PREVIEW_ENABLED
import com.example.ironpath.ui.screens.accountbackup.accountExperienceEntryContent
import com.example.ironpath.ui.testing.TestTags

@Composable
fun EntryScreen(
    onGetStarted: () -> Unit,
    modifier: Modifier = Modifier,
    continuing: Boolean = false,
    onSignIn: () -> Unit = {},
    accountExperiencePreviewEnabled: Boolean = ACCOUNT_EXPERIENCE_PREVIEW_ENABLED,
    accountSignInAvailable: Boolean = true,
    accountBusy: Boolean = false,
) {
    val previewContent = accountExperienceEntryContent.takeIf { accountExperiencePreviewEnabled }
    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Column(
            modifier =
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(48.dp))

            Image(
                painter = painterResource(R.drawable.ironpath_logo),
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier.width(208.dp).aspectRatio(150f / 96f),
            )

            Spacer(Modifier.height(20.dp))

            // Tagline
            Text(
                text = "OWN YOUR PROGRESS",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            Spacer(Modifier.height(12.dp))

            Text(
                text =
                    previewContent?.privacyCopy
                        ?: run {
                            "Your training data is already saved on this device. " +
                                "IronPath cloud backup is not available in this version. " +
                                "Android device-to-device transfer may copy it to a new phone during setup."
                        },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(48.dp))

            GreenGradientButton(
                text = if (continuing) "Continuing…" else "Continue on this device",
                onClick = onGetStarted,
                enabled = !continuing,
                modifier = Modifier.testTag(TestTags.ENTRY_GET_STARTED),
            )

            if (previewContent != null) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onSignIn,
                    enabled = !accountBusy && !continuing && accountSignInAvailable,
                ) {
                    Text(previewContent.signInLabel)
                }
                Text(
                    if (accountSignInAvailable) previewContent.signInNotice
                    else
                        "Google sign-in is unavailable until private Firebase preview configuration is supplied.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Spacer(Modifier.height(32.dp))

            // Version
            Text(
                text = "v1.0.0",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )

            Spacer(Modifier.height(32.dp))
        }
    }
}
