package com.example.meterpicture

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth

internal enum class ReportPeriod(val label: String) {
    DAY("일별"), MONTH("월별"), YEAR("연별");

    fun includes(date: LocalDate, selected: LocalDate): Boolean = when (this) {
        DAY -> date == selected
        MONTH -> YearMonth.from(date) == YearMonth.from(selected)
        YEAR -> date.year == selected.year
    }

    fun title(day: LocalDate): String = when (this) {
        DAY -> "${day.year}.${day.monthValue.toString().padStart(2, '0')}.${day.dayOfMonth.toString().padStart(2, '0')}"
        MONTH -> "${day.year}년 ${day.monthValue}월"
        YEAR -> "${day.year}년"
    }
}

@Composable
internal fun ReportPeriodPicker(
    period: ReportPeriod,
    selected: LocalDate,
    photoDates: Set<LocalDate>,
    dataDates: Set<LocalDate>,
    onSelect: (LocalDate) -> Unit,
    onClose: () -> Unit
) {
    var page by rememberSaveable(period, selected.toString()) { mutableStateOf(selected.withDayOfMonth(1).toString()) }
    val month = YearMonth.from(LocalDate.parse(page))
    val firstYear = month.year - Math.floorMod(month.year, 12)
    val rows = when (period) {
        ReportPeriod.DAY -> {
            val first = month.atDay(1)
            List(first.dayOfWeek.value % 7) { null } + (1..month.lengthOfMonth()).map(month::atDay)
        }
        ReportPeriod.MONTH -> (1..12).map { LocalDate.of(month.year, it, 1) }
        ReportPeriod.YEAR -> (firstYear until firstYear + 12).map { LocalDate.of(it, 1, 1) }
    }
    fun move(direction: Long) {
        page = when (period) {
            ReportPeriod.DAY -> month.plusMonths(direction)
            ReportPeriod.MONTH -> month.plusYears(direction)
            ReportPeriod.YEAR -> month.plusYears(direction * 12)
        }.atDay(1).toString()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("${period.label} 선택") },
        text = {
            val columns = if (period == ReportPeriod.DAY) 7 else 3
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { move(-1) }) { Text("‹") }
                    Text(if (period == ReportPeriod.YEAR) "$firstYear–${firstYear + 11}" else period.title(month.atDay(1)).let {
                        if (period == ReportPeriod.DAY) ReportPeriod.MONTH.title(month.atDay(1)) else it
                    })
                    TextButton(onClick = { move(1) }) { Text("›") }
                }
                if (period == ReportPeriod.DAY) {
                    Row {
                        listOf("일", "월", "화", "수", "목", "금", "토").forEach { label ->
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Text(label, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                rows.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { date ->
                            if (date == null) {
                                Spacer(Modifier.weight(1f))
                            } else {
                                val hasPhoto = photoDates.any { period.includes(it, date) }
                                val hasData = dataDates.any { period.includes(it, date) }
                                val label = when (period) {
                                    ReportPeriod.DAY -> date.dayOfMonth.toString()
                                    ReportPeriod.MONTH -> "${date.monthValue}월"
                                    ReportPeriod.YEAR -> date.year.toString()
                                }
                                val isSelected = period.includes(selected, date)
                                TextButton(
                                    onClick = { onSelect(date) },
                                    modifier = Modifier.weight(1f).semantics {
                                        contentDescription = period.title(date) + when {
                                            hasPhoto && hasData -> ", 사진과 검침값 있음"
                                            hasPhoto -> ", 촬영 사진 있음"
                                            hasData -> ", 검침값 있음"
                                            else -> ""
                                        }
                                    },
                                    colors = ButtonDefaults.textButtonColors(
                                        containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                            else androidx.compose.ui.graphics.Color.Transparent
                                    ),
                                    contentPadding = PaddingValues(0.dp)
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                        Text(when {
                                            hasPhoto -> "●"
                                            hasData -> "○"
                                            else -> " "
                                        }, color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Text("● 사진 있음   ○ 검침값만 있음", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("닫기") } }
    )
}
