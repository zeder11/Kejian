package com.zeder11.kejian.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime

@Composable
internal fun EditorErrorBanner(message: String?) {
    if (message == null) return
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
    ) {
        Text(
            message,
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
internal fun EditorFieldPair(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 302.dp * LocalDensity.current.fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}

/** Keep manual entry and paste available alongside the system's local date/24-hour clock. */
@Composable
internal fun EditorScheduleField(
    field: EditorField,
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    example: String,
    error: EditorError?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    hint: String? = null
) {
    val isDate = field == EditorField.DATE
    var picking by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(normalizeEditorNumber(it)) },
        label = { Text(label) },
        placeholder = { Text(example) },
        supportingText = hint?.let { { Text(it) } },
        trailingIcon = {
            IconButton(
                enabled = enabled,
                onClick = {
                    focus.clearFocus()
                    picking = true
                }
            ) {
                val description = when (field) {
                    EditorField.DATE -> "选择日期"
                    EditorField.START -> "选择开始时间"
                    else -> "选择结束时间"
                }
                Icon(if (isDate) Icons.Filled.DateRange else Icons.Filled.AccessTime, description)
            }
        },
        isError = error?.field == field,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        singleLine = true,
        modifier = modifier.fillMaxWidth()
    )
    if (picking) {
        val context = LocalContext.current
        DisposableEffect(context) {
            val dialog = if (isDate) {
                val date = runCatching { LocalDate.parse(editorDate(value)) }.getOrNull()
                    ?.takeIf { it.year in 1900..2100 } ?: LocalDate.now()
                DatePickerDialog(context, { _, year, month, day ->
                    onValueChange(LocalDate.of(year, month + 1, day).toString())
                }, date.year, date.monthValue - 1, date.dayOfMonth)
            } else {
                val time = runCatching { LocalTime.parse(editorTime(value)) }.getOrElse { LocalTime.parse(example) }
                TimePickerDialog(context, { _, hour, minute ->
                    onValueChange(LocalTime.of(hour, minute).toString())
                }, time.hour, time.minute, true)
            }
            dialog.setOnDismissListener { picking = false }
            dialog.show()
            onDispose {
                dialog.setOnDismissListener(null)
                dialog.dismiss()
            }
        }
    }
}

@Composable
internal fun EditorRangeField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    maximum: Int,
    isError: Boolean,
    enabled: Boolean,
    modifier: Modifier
) {
    var picking by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(normalizeEditorNumber(it)) },
        label = { Text(label) },
        placeholder = { Text("1–$maximum") },
        trailingIcon = {
            IconButton(
                enabled = enabled,
                onClick = {
                    focus.clearFocus()
                    picking = true
                }
            ) { Icon(Icons.Filled.ArrowDropDown, "选择$label") }
        },
        isError = isError,
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
        modifier = modifier
    )
    if (picking) {
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("选择$label") },
            text = {
                LazyColumn {
                    items(maximum) { index ->
                        val option = (index + 1).toString()
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                onValueChange(option)
                                picking = false
                            }
                        ) { Text("第 $option${label.last()}") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = false }) { Text("取消") } }
        )
    }
}
