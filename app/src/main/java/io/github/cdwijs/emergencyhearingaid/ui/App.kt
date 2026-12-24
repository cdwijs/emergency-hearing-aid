// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.cdwijs.emergencyhearingaid.HearingAid
import io.github.cdwijs.emergencyhearingaid.R
import io.github.cdwijs.emergencyhearingaid.audio.AudioService

private enum class Tab(val label: Int, val icon: Int) {
    LISTEN(R.string.tab_listen, R.drawable.ic_tab_listen),
    FILTER(R.string.tab_filter, R.drawable.ic_tab_filter),
    LIMITER(R.string.tab_limiter, R.drawable.ic_tab_limiter),
    SETUP(R.string.tab_setup, R.drawable.ic_tab_setup),
}

@Composable
fun App() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val params by HearingAid.params.collectAsState()
    val status by HearingAid.status.collectAsState()
    val micSource by HearingAid.micSource.collectAsState()
    val inputDevice by HearingAid.inputDevice.collectAsState()
    val outputDevice by HearingAid.outputDevice.collectAsState()
    val context = LocalContext.current

    // Device and microphone-source changes need a new AudioRecord/AudioTrack.
    fun <T> restarting(set: (T) -> Unit): (T) -> Unit = { value ->
        set(value)
        if (HearingAid.status.value.running) AudioService.restart(context)
    }

    Scaffold(
        bottomBar = {
            Column {
                Disclaimer()
                NavigationBar {
                    Tab.entries.forEachIndexed { i, t ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = { Icon(painterResource(t.icon), contentDescription = null) },
                            label = { Text(stringResource(t.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (Tab.entries[tab]) {
                Tab.LISTEN -> ListenScreen(params, status, HearingAid::setParams) { tab = Tab.SETUP.ordinal }
                Tab.FILTER -> FilterScreen(params, HearingAid::setParams)
                Tab.LIMITER -> LimiterScreen(params, HearingAid::setParams)
                Tab.SETUP -> SetupScreen(
                    status, inputDevice, outputDevice, micSource,
                    restarting(HearingAid::setInputDevice),
                    restarting(HearingAid::setOutputDevice),
                    restarting(HearingAid::setMicSource),
                )
            }
        }
    }
}
