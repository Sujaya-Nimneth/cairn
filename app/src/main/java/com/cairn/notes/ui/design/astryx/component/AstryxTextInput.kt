package com.cairn.notes.ui.design.astryx.component

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme

/**
 * Controlled Astryx text field. State always lives above the component;
 * there is no internal value.
 */
@Composable
fun AstryxTextInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    textStyle: TextStyle = AstryxTheme.typography.body,
) {
    val colors = AstryxTheme.colors
    val shapes = AstryxTheme.shapes
    val typography = AstryxTheme.typography

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle,
        label = label?.let { { Text(text = it, style = typography.supporting) } },
        placeholder = placeholder?.let {
            { Text(text = it, style = typography.body, color = colors.textSecondary) }
        },
        supportingText = supportingText?.let {
            { Text(text = it, style = typography.supporting) }
        },
        isError = isError,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        shape = shapes.control,
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = colors.textPrimary,
            unfocusedTextColor = colors.textPrimary,
            disabledTextColor = colors.textDisabled,
            errorTextColor = colors.textPrimary,
            focusedContainerColor = colors.backgroundSurface,
            unfocusedContainerColor = colors.backgroundSurface,
            disabledContainerColor = colors.backgroundMuted,
            errorContainerColor = colors.backgroundSurface,
            cursorColor = colors.accent,
            errorCursorColor = colors.error,
            selectionColors = androidx.compose.foundation.text.selection.TextSelectionColors(
                handleColor = colors.accent,
                backgroundColor = colors.accentMuted,
            ),
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = colors.borderEmphasized,
            disabledBorderColor = colors.border,
            errorBorderColor = colors.error,
            focusedLabelColor = colors.textSecondary,
            unfocusedLabelColor = colors.textSecondary,
            disabledLabelColor = colors.textDisabled,
            errorLabelColor = colors.textError,
            focusedLeadingIconColor = colors.iconSecondary,
            unfocusedLeadingIconColor = colors.iconSecondary,
            disabledLeadingIconColor = colors.iconDisabled,
            errorLeadingIconColor = colors.textError,
            focusedTrailingIconColor = colors.iconSecondary,
            unfocusedTrailingIconColor = colors.iconSecondary,
            disabledTrailingIconColor = colors.iconDisabled,
            errorTrailingIconColor = colors.textError,
            focusedSupportingTextColor = colors.textSecondary,
            unfocusedSupportingTextColor = colors.textSecondary,
            disabledSupportingTextColor = colors.textDisabled,
            errorSupportingTextColor = colors.textError,
            focusedPlaceholderColor = colors.textSecondary,
            unfocusedPlaceholderColor = colors.textSecondary,
            disabledPlaceholderColor = colors.textDisabled,
            errorPlaceholderColor = colors.textSecondary,
        ),
    )
}
