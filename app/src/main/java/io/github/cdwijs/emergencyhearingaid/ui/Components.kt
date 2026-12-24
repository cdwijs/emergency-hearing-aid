// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.cdwijs.emergencyhearingaid.R
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

@Composable
fun SectionCard(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) {
                Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

/** Medical-device disclaimer, shown above the navigation bar on every screen. */
@Composable
fun Disclaimer() {
    Text(
        stringResource(R.string.disclaimer),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/** Slider with a label and a formatted value; linear or logarithmic mapping. */
@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    log: Boolean = false,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(format(value), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        }
        if (log) {
            val lo = range.start
            val hi = range.endInclusive
            val pos = (ln(value / lo) / ln(hi / lo)).coerceIn(0f, 1f)
            Slider(value = pos, onValueChange = { onChange(lo * (hi / lo).pow(it)) })
        } else {
            Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range)
        }
    }
}

/** Horizontal level meter for a dBFS value, −60…0 dB. */
@Composable
fun LevelMeter(label: String, db: Float) {
    val fraction = ((db + 60f) / 60f).coerceIn(0f, 1f)
    val color = when {
        db > -3f -> MeterRed
        db > -12f -> MeterAmber
        else -> MeterGreen
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 4.dp))
        Box(
            Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(color))
        }
        Text(
            formatDb(db),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
        )
    }
}

/** Vertical bar showing gain reduction (0…−20 dB), drawn from the top. */
@Composable
fun ReductionBar(label: String, db: Float, modifier: Modifier = Modifier) {
    val fraction = (-db / 20f).coerceIn(0f, 1f)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.weight(1f).fillMaxWidth(0.4f).clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(fraction).background(MeterAmber))
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

fun formatDb(db: Float): String = if (db <= -99f) "−∞ dB" else String.format(Locale.US, "%.0f dB", db).replace('-', '−')

fun formatSignedDb(db: Float): String = String.format(Locale.US, "%+.0f dB", db).replace('-', '−')

fun formatHz(hz: Float): String =
    if (hz >= 1000f) String.format(Locale.US, "%.1f kHz", hz / 1000f) else String.format(Locale.US, "%.0f Hz", hz)

fun formatMs(ms: Float): String =
    if (ms < 10f) String.format(Locale.US, "%.1f ms", ms) else String.format(Locale.US, "%.0f ms", ms)
