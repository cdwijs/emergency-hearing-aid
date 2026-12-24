// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import io.github.cdwijs.emergencyhearingaid.HearingAid
import io.github.cdwijs.emergencyhearingaid.R

/**
 * Card asking the user to exempt the app from battery optimization, shown until
 * the exemption is granted or the user dismisses it.
 */
@Composable
fun BatteryHint() {
    val context = LocalContext.current
    var exempt by remember { mutableStateOf(context.isIgnoringBatteryOptimizations()) }
    var dismissed by remember { mutableStateOf(HearingAid.batteryHintDismissed) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        exempt = context.isIgnoringBatteryOptimizations()
    }
    if (exempt || dismissed) return

    SectionCard(stringResource(R.string.battery_title)) {
        Text(stringResource(R.string.battery_text), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = {
                HearingAid.batteryHintDismissed = true
                dismissed = true
            }) { Text(stringResource(R.string.battery_dismiss)) }
            TextButton(onClick = { launcher.launch(requestExemptionIntent(context)) }) {
                Text(stringResource(R.string.battery_allow))
            }
        }
    }
}

private fun Context.isIgnoringBatteryOptimizations() =
    getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

// A real-time amplifier is a legitimate use; F-Droid has no policy against this intent.
@SuppressLint("BatteryLife")
private fun requestExemptionIntent(context: Context) =
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
