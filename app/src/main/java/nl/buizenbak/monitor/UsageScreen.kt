package nl.buizenbak.monitor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

private const val WEEK = 7
private const val MONTH = 30
private const val YEAR = 365

private fun LocalDate.show(pattern: String) = format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))

@Composable
fun UsageScreen(model: MonitorViewModel) {
    BackHandler(onBack = model::closeUsage)
    val state = model.usage ?: return
    var range by rememberSaveable { mutableIntStateOf(WEEK) }
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) }      // a day in the graph
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model.address) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watchUsage(model.address) }
    }

    Scaffold { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(if (model.isDemo) "Usage per day (demo)" else "Usage per day", Modifier.padding(vertical = 16.dp), fontSize = 28.sp, fontWeight = FontWeight.Bold)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(WEEK to "Last week", MONTH to "Last month", YEAR to "Last year").forEachIndexed { i, (days, name) ->
                    SegmentedButton(
                        selected = range == days,
                        onClick = { range = days; chosen = null },
                        shape = SegmentedButtonDefaults.itemShape(i, 3),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primary,
                            activeContentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        icon = {},
                    ) { Text(name, textAlign = TextAlign.Center) }
                }
            }
            val logged = state.logged
            val status = state.status
            if (logged != null && status != null) {
                val period = remember(logged, status, range) { usagePeriod(logged, status, range, ZonedDateTime.now()) }
                Text(
                    if (period.total > 0) formatHours(period.total) else "Not used",
                    Modifier.padding(top = 16.dp), fontSize = 32.sp,
                )
                Text(
                    "in the last $range days, used on ${period.used} ${if (period.used == 1) "day" else "days"}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ChosenDay(period, chosen) { chosen = it }
                key(range) { Graph(period, chosen) { chosen = it } }
                val notes = listOfNotNull(
                    period.logStart?.let { "The log starts on ${it.show("d MMM")}." },
                    period.undated.takeIf { it > 0 }
                        ?.let { "Not in the graph: ${formatHours(it)} for which the board didn't know the date." },
                )
                if (notes.isNotEmpty()) Text(
                    notes.joinToString(" "), Modifier.padding(top = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
            if (state.message.isNotEmpty()) Text(
                state.message, Modifier.padding(top = 16.dp), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
            Button(onClick = model::closeUsage, Modifier.padding(vertical = 20.dp)) { Text("Back") }
        }
    }
}

/** The arrows are for the year: its bars are too thin to tap exactly the right one. */
@Composable
private fun ChosenDay(period: UsagePeriod, chosen: Int?, onChoose: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        val day = chosen?.let(period.days::getOrNull)
        if (day == null) {
            Text("Tap a day to see its usage", Modifier.weight(1f), textAlign = TextAlign.Center)
        } else {
            TextButton(onClick = { onChoose(chosen - 1) }, Modifier.semantics { contentDescription = "Day before" }, enabled = chosen > 0) {
                Text("◀")
            }
            Text("${day.date.show("EEE d MMMM yyyy")}\n${formatHours(day.seconds)}", Modifier.weight(1f), textAlign = TextAlign.Center)
            TextButton(
                onClick = { onChoose(chosen + 1) }, Modifier.semantics { contentDescription = "Next day" },
                enabled = chosen < period.days.lastIndex,
            ) { Text("▶") }
        }
    }
}

@Composable
private fun Graph(period: UsagePeriod, chosen: Int?, onChoose: (Int) -> Unit) {
    val count = period.days.size
    val most = period.days.maxOf { it.seconds }
    val unit = scaleUnit(most)
    val top = max(1, (most + unit - 1) / unit) * unit
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val colors = MaterialTheme.colorScheme
    val small = TextStyle(fontSize = 12.sp, color = colors.onSurfaceVariant)
    val number = TextStyle(fontSize = 12.sp, color = colors.onSurface)
    val above = 24.dp           // room for the number above the highest bar
    val below = 26.dp           // for the dates

    Row(Modifier.fillMaxWidth().height(300.dp)) {
        Canvas(Modifier.width(48.dp).height(300.dp)) {
            val bottom = size.height - below.toPx()
            for (s in 0..top step unit) {
                val text = measurer.measure(if (unit < 3600) "${s / 60} min" else "${s / 3600} h", small)
                val y = bottom - (bottom - above.toPx()) * s / top
                drawText(text, topLeft = Offset(size.width - text.size.width - 6.dp.toPx(), y - text.size.height / 2))
            }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val step = if (count == YEAR) 3.dp else maxWidth / count        // a year is wider than the screen
            val scroll = rememberScrollState(initial = Int.MAX_VALUE)       // starts at the end: today
            Canvas(
                Modifier.horizontalScroll(scroll).width(step * count).height(300.dp)
                    .semantics { contentDescription = "Bar graph of the hours per day" }
                    .pointerInput(count) {
                        detectTapGestures { onChoose((it.x / step.toPx()).toInt().coerceIn(0, count - 1)) }
                    },
            ) {
                val bottom = size.height - below.toPx()
                val stepPx = size.width / count
                val bar = (stepPx - (step / 4).coerceIn(1.dp, 8.dp).toPx()).coerceAtMost(48.dp.toPx())
                val line = 1.dp.toPx()
                for (s in 0..top step unit) {
                    val y = bottom - (bottom - above.toPx()) * s / top
                    drawLine(if (s == 0L) colors.outline else colors.outlineVariant, Offset(0f, y), Offset(size.width, y), line)
                }
                val every = ceil(64.dp / step).toInt()      // days between the dates in a month
                period.days.forEachIndexed { i, day ->
                    val middle = (i + 0.5f) * stepPx
                    if (day.seconds > 0) {
                        val height = ((bottom - above.toPx()) * day.seconds / top).coerceAtLeast(2.dp.toPx())
                        val round = CornerRadius(minOf(4.dp.toPx(), bar / 3, height))
                        val shape = Path().apply {
                            addRoundRect(RoundRect(Rect(Offset(middle - bar / 2, bottom - height), Size(bar, height)), topLeft = round, topRight = round))
                        }
                        drawPath(shape, colors.primary, alpha = if (chosen == null || chosen == i) 1f else 0.4f)
                        if (count == WEEK) {
                            val minutes = (day.seconds + 30) / 60
                            val text = measurer.measure("%d:%02d".format(Locale.ROOT, minutes / 60, minutes % 60), number)
                            drawText(text, topLeft = Offset(middle - text.size.width / 2, bottom - height - text.size.height - 2.dp.toPx()))
                        }
                    }
                    val label = when {
                        count == WEEK -> day.date.show("EEE d")
                        count == MONTH -> if ((count - 1 - i) % every == 0) day.date.show("d MMM") else null
                        day.date.dayOfMonth == 1 -> day.date.show(if (day.date.monthValue == 1) "MMM yyyy" else "MMM")
                        else -> null
                    } ?: return@forEachIndexed
                    val text = measurer.measure(label, small)
                    val x = if (count == YEAR) i * stepPx + 3.dp.toPx() else middle - text.size.width / 2
                    if (count == YEAR) {
                        drawLine(colors.outline, Offset(i * stepPx, bottom), Offset(i * stepPx, bottom + 6.dp.toPx()), line)
                        if (x + text.size.width > size.width) return@forEachIndexed
                    }
                    drawText(text, topLeft = Offset(x.coerceIn(0f, max(0f, size.width - text.size.width)), bottom + 6.dp.toPx()))
                }
            }
        }
    }
}
