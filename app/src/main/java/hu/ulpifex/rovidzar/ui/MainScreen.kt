package hu.ulpifex.rovidzar.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import hu.ulpifex.rovidzar.BuildConfig
import hu.ulpifex.rovidzar.R
import hu.ulpifex.rovidzar.detect.ReelsApp
import hu.ulpifex.rovidzar.detect.ReelsMode
import hu.ulpifex.rovidzar.service.ServiceStatus
import hu.ulpifex.rovidzar.settings.AppSettings
import hu.ulpifex.rovidzar.settings.CoverColor
import hu.ulpifex.rovidzar.settings.Prefs

@Composable
fun MainScreen(settings: AppSettings) {
    val context = LocalContext.current
    var prefs by remember { mutableStateOf(settings.snapshot()) }
    DisposableEffect(settings) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> prefs = settings.snapshot() }
        settings.register(listener)
        onDispose { settings.unregister(listener) }
    }
    var serviceOn by remember { mutableStateOf(ServiceStatus.isEnabled(context)) }
    LifecycleResumeEffect(Unit) {
        serviceOn = ServiceStatus.isEnabled(context)
        prefs = settings.snapshot()
        onPauseOrDispose { }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.app_tagline), style = MaterialTheme.typography.bodyLarge)
            if (!prefs.introSeen) {
                Intro(onContinue = { settings.introSeen = true })
            } else {
                Status(serviceOn, context)
                Options(prefs, settings)
                HorizontalDivider()
                Text(stringResource(R.string.privacy_note), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Intro(onContinue: () -> Unit) {
    Text(
        stringResource(R.string.intro_title),
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.semantics { heading() },
    )
    for (id in listOf(R.string.intro_1, R.string.intro_2, R.string.intro_3, R.string.intro_4)) {
        Text(stringResource(id), style = MaterialTheme.typography.bodyLarge)
    }
    BigButton(stringResource(R.string.intro_continue), onContinue)
}

@Composable
private fun Status(serviceOn: Boolean, context: Context) {
    val colors = if (serviceOn) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    }
    Card(colors = colors, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (serviceOn) {
                Text(stringResource(R.string.status_on_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.status_on_text), style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(stringResource(R.string.status_off_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.status_off_text), style = MaterialTheme.typography.bodyLarge)
                BigButton(stringResource(R.string.status_open_settings)) {
                    open(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Text(stringResource(R.string.status_restricted), style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(
                        onClick = {
                            open(
                                context,
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                ),
                            )
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) {
                        Text(stringResource(R.string.status_open_app_info), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun Options(prefs: Prefs, settings: AppSettings) {
    Card(modifier = Modifier.fillMaxWidth()) {
        SwitchRow(
            title = stringResource(R.string.master_title),
            text = stringResource(if (prefs.enabled) R.string.master_on else R.string.master_off),
            checked = prefs.enabled,
            onChange = { settings.enabled = it },
            big = true,
        )
    }
    val on = prefs.enabled
    Text(
        stringResource(R.string.section_what),
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.semantics { heading() },
    )
    SwitchRow(stringResource(R.string.opt_home), stringResource(R.string.opt_home_text), prefs.hideHome, on) {
        settings.hideHome = it
    }
    SwitchRow(
        stringResource(R.string.opt_subscriptions),
        stringResource(R.string.opt_subscriptions_text),
        prefs.hideSubscriptions,
        on,
    ) { settings.hideSubscriptions = it }
    SwitchRow(
        stringResource(R.string.opt_videos_chip),
        stringResource(R.string.opt_videos_chip_text),
        prefs.pickVideosChip,
        on && prefs.hideSubscriptions,
    ) { settings.pickVideosChip = it }
    SwitchRow(
        stringResource(R.string.opt_exit_player),
        stringResource(R.string.opt_exit_player_text),
        prefs.exitShortsPlayer,
        on,
    ) { settings.exitShortsPlayer = it }
    SwitchRow(stringResource(R.string.opt_tab), stringResource(R.string.opt_tab_text), prefs.coverShortsTab, on) {
        settings.coverShortsTab = it
    }
    SwitchRow(stringResource(R.string.opt_search), stringResource(R.string.opt_search_text), prefs.hideSearch, on) {
        settings.hideSearch = it
    }

    Text(
        stringResource(R.string.section_reels),
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.semantics { heading() },
    )
    Text(stringResource(R.string.section_reels_text), style = MaterialTheme.typography.bodyMedium)
    ReelsChoice(stringResource(R.string.instagram), prefs.instagram, on) { settings.setReels(ReelsApp.INSTAGRAM, it) }
    ReelsChoice(stringResource(R.string.facebook), prefs.facebook, on) { settings.setReels(ReelsApp.FACEBOOK, it) }

    Text(
        stringResource(R.string.section_cover),
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.semantics { heading() },
    )
    Text(stringResource(R.string.cover_color), style = MaterialTheme.typography.titleMedium)
    Column(Modifier.selectableGroup()) {
        val choices = listOf(
            CoverColor.AUTO to R.string.cover_auto,
            CoverColor.LIGHT to R.string.cover_light,
            CoverColor.DARK to R.string.cover_dark,
        )
        for ((value, label) in choices) {
            RadioRow(stringResource(label), null, prefs.coverColor == value, on) { settings.coverColor = value }
        }
    }
    Text(stringResource(R.string.cover_color_hint), style = MaterialTheme.typography.bodyMedium)
    SwitchRow(stringResource(R.string.opt_label), stringResource(R.string.opt_label_text), prefs.showLabel, on) {
        settings.showLabel = it
    }
}

@Composable
private fun ReelsChoice(app: String, chosen: ReelsMode, enabled: Boolean, onChoose: (ReelsMode) -> Unit) {
    Text(app, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    Column(Modifier.selectableGroup()) {
        RadioRow(stringResource(R.string.reels_off), null, chosen == ReelsMode.OFF, enabled) { onChoose(ReelsMode.OFF) }
        RadioRow(
            stringResource(R.string.reels_one),
            stringResource(R.string.reels_one_text),
            chosen == ReelsMode.ONE_VIDEO,
            enabled,
        ) { onChoose(ReelsMode.ONE_VIDEO) }
        RadioRow(
            stringResource(R.string.reels_leave),
            stringResource(R.string.reels_leave_text),
            chosen == ReelsMode.LEAVE,
            enabled,
        ) { onChoose(ReelsMode.LEAVE) }
    }
}

@Composable
private fun RadioRow(title: String, text: String?, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = if (text != null) 6.dp else 0.dp),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (text != null) {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    text: String,
    checked: Boolean,
    enabled: Boolean = true,
    big: Boolean = false,
    onChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = if (big) 16.dp else 0.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = if (big) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
            )
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun BigButton(text: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

private fun open(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
