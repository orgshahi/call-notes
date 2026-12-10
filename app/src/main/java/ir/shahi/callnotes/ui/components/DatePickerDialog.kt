package ir.shahi.callnotes.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ir.shahi.callnotes.core.Jalali
import ir.shahi.callnotes.core.JalaliDate
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.settings.CalendarKind
import ir.shahi.callnotes.ui.Formats
import java.time.LocalDate

/** A month in either calendar: where it starts (epoch day), how long it is, and its title. */
private data class MonthModel(val year: Int, val month: Int, val calendar: CalendarKind) {
    val firstDay: Long = when (calendar) {
        CalendarKind.SHAMSI -> Jalali.toEpochDay(JalaliDate(year, month, 1))
        CalendarKind.GREGORIAN -> LocalDate.of(year, month, 1).toEpochDay()
    }
    val length: Int = when (calendar) {
        CalendarKind.SHAMSI -> Jalali.monthLength(year, month)
        CalendarKind.GREGORIAN -> LocalDate.of(year, month, 1).lengthOfMonth()
    }
    val title: String = PersianDigits.toPersian(
        when (calendar) {
            CalendarKind.SHAMSI -> "${Jalali.MONTH_NAMES[month - 1]} $year"
            CalendarKind.GREGORIAN -> "${Jalali.GREGORIAN_MONTH_NAMES[month - 1]} $year"
        }
    )

    fun plus(months: Int): MonthModel {
        val index = year * 12 + (month - 1) + months
        return MonthModel(index / 12, index % 12 + 1, calendar)
    }

    companion object {
        fun containing(epochDay: Long, calendar: CalendarKind): MonthModel = when (calendar) {
            CalendarKind.SHAMSI -> Jalali.fromEpochDay(epochDay).let { MonthModel(it.year, it.month, calendar) }
            CalendarKind.GREGORIAN -> LocalDate.ofEpochDay(epochDay).let { MonthModel(it.year, it.monthValue, calendar) }
        }
    }
}

private val WEEK_HEADER = listOf("ش", "ی", "د", "س", "چ", "پ", "ج")

/** Month-grid date picker in the Shamsi (or Gregorian) calendar. Returns an epoch day. */
@Composable
fun CalendarDatePickerDialog(
    initialEpochDay: Long?,
    calendar: CalendarKind,
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit,
) {
    val today = Formats.today()
    var selected by remember { mutableLongStateOf(initialEpochDay ?: today) }
    var offset by remember { mutableIntStateOf(0) }
    val base = remember { MonthModel.containing(initialEpochDay ?: today, calendar) }
    val month = base.plus(offset)

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(selected) }) { Text("تأیید") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } },
        title = { Text(Formats.date(selected, calendar)) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Auto-mirrored "back" arrow: points right in RTL, at the start (right) side.
                    IconButton(onClick = { offset-- }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "ماه قبل")
                    }
                    Text(
                        month.title,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    IconButton(onClick = { offset++ }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "ماه بعد")
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    WEEK_HEADER.forEach {
                        Text(
                            it,
                            modifier = Modifier.weight(1f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val lead = Jalali.weekdayIndex(month.firstDay)
                val cells = lead + month.length
                val rows = (cells + 6) / 7
                for (r in 0 until rows) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        for (c in 0 until 7) {
                            val dayNumber = r * 7 + c - lead + 1
                            Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                                if (dayNumber in 1..month.length) {
                                    val epochDay = month.firstDay + dayNumber - 1
                                    val isSelected = epochDay == selected
                                    val isToday = epochDay == today
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    isSelected -> MaterialTheme.colorScheme.primary
                                                    isToday -> MaterialTheme.colorScheme.secondaryContainer
                                                    else -> Color.Transparent
                                                }
                                            )
                                            .clickable { selected = epochDay },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            PersianDigits.toPersian(dayNumber),
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}
