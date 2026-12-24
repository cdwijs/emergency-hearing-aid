// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.ui

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

val MeterGreen = Color(0xFF6FD08C)
val MeterAmber = Color(0xFFFFB74D)
val MeterRed = Color(0xFFFF6B6B)

/** Always dark: the app is used in public and on OLED this saves battery. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val scheme = if (Build.VERSION.SDK_INT >= 31) {
        dynamicDarkColorScheme(LocalContext.current)
    } else {
        darkColorScheme(primary = Color(0xFF7CC4FF), primaryContainer = Color(0xFF2A4A63))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
