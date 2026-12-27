package com.mbazed.budgify

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider

/** Use compositor blur once per modal window. The panel itself always has an opaque base. */
@Composable
internal fun ModalDiffusion() {
    if (Build.VERSION.SDK_INT < 31) return
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    DisposableEffect(window) {
        val manager = window.windowManager
        val previous = WindowManager.LayoutParams().apply { copyFrom(window.attributes) }
        val update = java.util.function.Consumer<Boolean> { supported ->
            window.attributes = window.attributes.apply {
                flags = if (supported) flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                    else flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                blurBehindRadius = if (supported) GlassMaterial.Dense.blurPixels else 0
                dimAmount = if (supported) 0.42f else 0.58f
            }
        }
        manager.addCrossWindowBlurEnabledListener(update)
        onDispose {
            manager.removeCrossWindowBlurEnabledListener(update)
            window.attributes = previous
        }
    }
}

@Composable
internal fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val scheme = MaterialTheme.colorScheme
    Switch(
        checked, onCheckedChange, modifier.heightIn(min = 48.dp), enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedTrackColor = scheme.primary,
            checkedThumbColor = scheme.onPrimary,
            uncheckedTrackColor = scheme.surfaceVariant,
            uncheckedThumbColor = scheme.onSurfaceVariant
        )
    )
}

@Composable
internal fun InsetField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String,
    placeholder: (@Composable () -> Unit)? = null,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val material = GlassMaterial.Inset
    val alpha = if (LocalBudgifyPalette.current.isLight) material.baseAlphaLight else material.baseAlphaDark
    val fill = scheme.onSurface.copy(alpha = alpha).compositeOver(scheme.surface)
    val accent = when {
        isError -> scheme.error
        focused -> scheme.primary
        else -> scheme.onSurfaceVariant
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CompositionLocalProvider(LocalContentColor provides accent) {
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
        CompositionLocalProvider(
            LocalTextSelectionColors provides TextSelectionColors(scheme.primary, scheme.primary.copy(alpha = 0.28f))
        ) {
            OutlinedTextField(
                value, onValueChange, Modifier.fillMaxWidth().semantics { contentDescription = label }, enabled = enabled,
                interactionSource = interaction, placeholder = placeholder, singleLine = singleLine,
                visualTransformation = visualTransformation, trailingIcon = trailingIcon,
                keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
                supportingText = supportingText, isError = isError,
                shape = RoundedCornerShape(material.corner),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = fill, unfocusedContainerColor = fill,
                    disabledContainerColor = fill, errorContainerColor = fill,
                    focusedBorderColor = scheme.primary,
                    unfocusedBorderColor = scheme.onSurfaceVariant.copy(alpha = 0.46f),
                    cursorColor = scheme.primary
                )
            )
        }
    }
}
