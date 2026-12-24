// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.cdwijs.emergencyhearingaid.ui.App
import io.github.cdwijs.emergencyhearingaid.ui.AppTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HearingAid.init(this)
        enableEdgeToEdge()
        setContent { AppTheme { App() } }
    }
}
