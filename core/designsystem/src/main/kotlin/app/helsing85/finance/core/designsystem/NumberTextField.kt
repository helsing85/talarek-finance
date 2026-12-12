package app.helsing85.finance.core.designsystem

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue

/**
 * A text field for an amount or a rate whose first tap selects the whole number, so typing replaces it and a second tap
 * places the cursor as usual (the user's request, 2026-12-11, chosen over a clear button, which would take room from the
 * amount). It takes and gives a plain [String], as the callers' drafts hold text.
 */
@Composable
fun NumberTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    // A value set from outside, such as a calculator's result or an amount filled in from a rate, puts the cursor at its end.
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    var focused by remember { mutableStateOf(false) }
    // The tap that gives the field focus arrives after the focus as a cursor at the tapped place, which would undo the
    // selection; this keeps the selection through that one change.
    var keepSelection by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = field,
        onValueChange = { next ->
            val textChanged = next.text != field.text
            field = if (keepSelection && !textChanged && next.selection.collapsed) {
                next.copy(selection = TextRange(0, next.text.length))
            } else {
                next
            }
            keepSelection = false
            if (textChanged) onValueChange(next.text)
        },
        label = label,
        suffix = suffix,
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        isError = isError,
        singleLine = true,
        keyboardOptions = keyboardOptions,
        modifier = modifier.onFocusChanged { state ->
            if (state.isFocused && !focused && field.text.isNotEmpty()) {
                field = field.copy(selection = TextRange(0, field.text.length))
                keepSelection = true
            }
            if (!state.isFocused) keepSelection = false
            focused = state.isFocused
        },
    )
}
