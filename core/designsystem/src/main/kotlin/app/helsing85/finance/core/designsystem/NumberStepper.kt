package app.helsing85.finance.core.designsystem

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * A whole number set with − and + or typed in the small field between them, kept within [range]. A field left empty
 * counts as the lowest value until a number is typed; a number past either end becomes that end.
 */
@Composable
fun NumberStepper(value: Int, onValueChange: (Int) -> Unit, range: IntRange, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf(value.toString()) }
    // − and + change the value; the field follows, except while it is left empty on the way to a new number.
    LaunchedEffect(value) { if (text.toIntOrNull() != value && !(text.isEmpty() && value == range.first)) text = value.toString() }
    fun set(new: Int) {
        val clamped = new.coerceIn(range)
        text = clamped.toString()
        onValueChange(clamped)
    }
    val digits = range.last.toString().length
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { set(value - 1) }, enabled = value > range.first) {
            Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.stepper_less))
        }
        val colors = MaterialTheme.colorScheme
        BasicTextField(
            value = text,
            onValueChange = { typed ->
                val kept = typed.filter(Char::isDigit).take(digits)
                if (kept.isEmpty()) {
                    text = ""
                    onValueChange(range.first)
                } else {
                    set(kept.toInt())
                }
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            decorationBox = { field ->
                Box(
                    Modifier.width((24 + 10 * digits).dp).height(36.dp)
                        .border(1.dp, colors.outline, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) { field() }
            },
        )
        IconButton(onClick = { set(value + 1) }, enabled = value < range.last) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.stepper_more))
        }
    }
}
