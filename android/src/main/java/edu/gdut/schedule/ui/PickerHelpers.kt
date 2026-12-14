package edu.gdut.schedule.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import edu.gdut.schedule.domain.ScheduleDomain
import java.time.LocalDate
import java.util.Locale

fun showNativeDatePicker(
    context: Context,
    initialDateKey: String,
    onPicked: (String) -> Unit,
) {
    val base = ScheduleDomain.parseDateKey(initialDateKey.trim()) ?: LocalDate.now()
    DatePickerDialog(
        context,
        { _, year, monthZero, dayOfMonth ->
            val formatted = String.format(Locale.US, "%04d-%02d-%02d", year, monthZero + 1, dayOfMonth)
            onPicked(formatted)
        },
        base.year,
        base.monthValue - 1,
        base.dayOfMonth,
    ).show()
}

fun showNativeTimePicker(
    context: Context,
    initialTime: String,
    onPicked: (String) -> Unit,
) {
    val match = Regex("""(\d{1,2}):(\d{2})""").find(initialTime.trim())
    val initHour = match?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 23) ?: 9
    val initMin = match?.groupValues?.get(2)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
    TimePickerDialog(
        context,
        { _, hour, minute ->
            val formatted = String.format(Locale.US, "%02d:%02d", hour, minute)
            onPicked(formatted)
        },
        initHour,
        initMin,
        true,
    ).show()
}

fun showNativeTimeRangePicker(
    context: Context,
    initialRange: String,
    onPicked: (String) -> Unit,
) {
    val parts = initialRange.split("-")
    val startInit = parts.getOrNull(0)?.trim().orEmpty().ifEmpty { "09:00" }
    val endInit = parts.getOrNull(1)?.trim().orEmpty().ifEmpty { "11:00" }
    showNativeTimePicker(context, startInit) { pickedStart ->
        showNativeTimePicker(context, endInit) { pickedEnd ->
            onPicked("$pickedStart-$pickedEnd")
        }
    }
}

fun copyTextToClipboard(context: Context, label: String, text: String) {
    if (text.isBlank()) return
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
