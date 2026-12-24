package org.synchz.focusgarden.feature.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.tooling.preview.Preview

/**
 * Stateless preferences dialog: one switch for the completion haptic and one for the completion
 * notification. Each row is a single toggleable element with the Switch role, so a screen reader
 * reads its label, its description and its state together, and the whole row is the touch target.
 *
 * @param notificationsAllowed Whether the system currently allows this app's notifications. When
 * the user chose notifications but they are not allowed, the sheet says that completion is still
 * shown in the app, with a button to the system settings (the way out after a permanent denial).
 * Nothing else changes: the app falls back to in-app feedback by itself.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FocusPreferencesSheet(
    state: FocusPreferencesUiState,
    notificationsAllowed: Boolean,
    onHapticsChanged: (Boolean) -> Unit,
    onCompletionNotificationChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenNotificationSettings: () -> Unit = {},
) {
    AlertDialog(
        // A dialog is its own window: set the resource id mapping again for uiautomator.
        modifier = Modifier
            .semantics { testTagsAsResourceId = true }
            .testTag(FocusTestTags.PREFERENCES_SHEET),
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.focus_preferences_title),
                modifier = Modifier.semantics { heading() },
            )
        },
        text = {
            // Scrolls, so both rows and the button stay usable at large font scales.
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FocusSpacing.sm),
            ) {
                PreferenceRow(
                    label = stringResource(R.string.focus_preferences_haptics),
                    description = stringResource(R.string.focus_preferences_haptics_description),
                    checked = state.hapticsEnabled,
                    enabled = state.loaded,
                    onCheckedChange = onHapticsChanged,
                    modifier = Modifier.testTag(FocusTestTags.PREFERENCES_HAPTICS),
                )
                PreferenceRow(
                    label = stringResource(R.string.focus_preferences_notification),
                    description = stringResource(R.string.focus_preferences_notification_description),
                    checked = state.completionNotificationEnabled,
                    enabled = state.loaded,
                    onCheckedChange = onCompletionNotificationChanged,
                    modifier = Modifier.testTag(FocusTestTags.PREFERENCES_NOTIFICATION),
                )
                if (NotificationOptIn.showsBlockedHint(state.completionNotificationEnabled, notificationsAllowed)) {
                    Text(
                        text = stringResource(R.string.focus_preferences_notification_blocked),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .testTag(FocusTestTags.PREFERENCES_BLOCKED_HINT),
                    )
                    QuietAction(
                        text = stringResource(R.string.focus_preferences_open_settings),
                        onClick = onOpenNotificationSettings,
                        modifier = Modifier.testTag(FocusTestTags.PREFERENCES_OPEN_SETTINGS),
                    )
                }
                if (state.saveFailed) {
                    Text(
                        text = stringResource(R.string.focus_preferences_save_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .testTag(FocusTestTags.PREFERENCES_SAVE_ERROR),
                    )
                }
            }
        },
        confirmButton = {
            QuietAction(
                text = stringResource(R.string.focus_preferences_close),
                onClick = onDismiss,
                modifier = Modifier.testTag(FocusTestTags.PREFERENCES_CLOSE),
            )
        },
    )
}

@Composable
private fun PreferenceRow(
    label: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = FocusSpacing.minTouchTarget)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = FocusSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FocusSpacing.md),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // The row handles the toggle; the switch only shows the state.
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Preview(showBackground = true)
@Composable
private fun FocusPreferencesSheetPreview() {
    // MaterialTheme, not the app theme: that lives in :app. The real colours are checked in tests.
    MaterialTheme {
        FocusPreferencesSheet(
            state = FocusPreferencesUiState(loaded = true, completionNotificationEnabled = true),
            notificationsAllowed = false,
            onHapticsChanged = {},
            onCompletionNotificationChanged = {},
            onDismiss = {},
        )
    }
}
