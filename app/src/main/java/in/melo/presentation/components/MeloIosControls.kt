/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.RectangleShape
import `in`.melo.ui.glass.meloGlass
import `in`.melo.ui.glass.meloLightGlass
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import `in`.melo.presentation.icons.MeloIcons
import `in`.melo.ui.theme.MeloAlpha
import `in`.melo.ui.theme.MeloLayout
import `in`.melo.ui.theme.controlFill
import `in`.melo.ui.theme.label
import `in`.melo.ui.theme.pressedFill
import `in`.melo.ui.theme.secondaryLabel
import `in`.melo.ui.theme.tertiaryLabel
import kotlin.math.floor

// ---------------------------------------------------------------------------------------------
// Press feedback
// ---------------------------------------------------------------------------------------------

/** iOS's touch-down: the control sinks a little ([meloPress]) and a faint shade lies over it. */
@Composable
private fun Modifier.meloTouch(source: MutableInteractionSource, enabled: Boolean, motion: Boolean = true, shape: Shape = RectangleShape): Modifier {
    val pressed by source.collectIsPressedAsState()
    val shade = MaterialTheme.colorScheme.pressedFill
    return (if (motion) meloPress(source, enabled) else this).drawWithContent {
        drawContent()
        if (pressed && enabled) drawOutline(shape.createOutline(size, layoutDirection, this), shade)
    }
}

/** A grey control's fill: the page's glass, as the tab bar wears it; any other colour as paint. */
@Composable
private fun Modifier.controlFill(container: Color, shape: Shape, carriesText: Boolean = false): Modifier =
    if (container == MaterialTheme.colorScheme.controlFill) meloLightGlass(shape, carriesText)
    else clip(shape).background(container)

// ---------------------------------------------------------------------------------------------
// Buttons
// ---------------------------------------------------------------------------------------------

/**
 * A filled icon button: a [shape] of [colors]' fill with the icon on it, sinking under the
 * finger rather than rippling. Defaults to the accent fill; [MeloTonalIconButton] is the grey one.
 */
@Composable
fun MeloFilledIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    colors: IconButtonColors? = null,
    interactionSource: MutableInteractionSource? = null,
    pressMotion: Boolean = true,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val container = colors?.let { if (enabled) it.containerColor else it.disabledContainerColor } ?: scheme.primary
    val ink = colors?.let { if (enabled) it.contentColor else it.disabledContentColor } ?: scheme.onPrimary
    IconButtonBody(onClick, modifier, enabled, shape, container, ink, interactionSource, pressMotion, content)
}

/** The grey icon button: [controlFill] under the page's ink, as iOS's secondary buttons. */
@Composable
fun MeloTonalIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    colors: IconButtonColors? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val container = colors?.let { if (enabled) it.containerColor else it.disabledContainerColor } ?: scheme.controlFill
    val ink = colors?.let { if (enabled) it.contentColor else it.disabledContentColor } ?: scheme.onSurface
    IconButtonBody(onClick, modifier, enabled, shape, container, ink, interactionSource, true, content)
}

@Composable
private fun IconButtonBody(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    shape: Shape,
    container: Color,
    ink: Color,
    interactionSource: MutableInteractionSource?,
    pressMotion: Boolean,
    content: @Composable () -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(MeloLayout.ControlVisual)
            .controlFill(container, shape)
            .meloTouch(source, enabled, pressMotion, shape)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides ink, content = content)
    }
}

/**
 * A filled text button in [shape] and [colors], with whatever [content] it carries, sinking
 * under the finger rather than rippling. Defaults to the grey fill.
 */
@Composable
fun MeloFilledButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MeloLayout.PillShape,
    colors: ButtonColors? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = MeloLayout.Space4, vertical = MeloLayout.Space2),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val container = colors?.let { if (enabled) it.containerColor else it.disabledContainerColor } ?: scheme.controlFill
    val ink = colors?.let { if (enabled) it.contentColor else it.disabledContentColor } ?: scheme.onSurface
    val source = interactionSource ?: remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .defaultMinSize(minWidth = 58.dp, minHeight = MeloLayout.ControlVisual)
            .controlFill(container, shape, carriesText = true)
            .meloTouch(source, enabled, shape = shape)
            .then(if (border != null) Modifier.border(border, shape) else Modifier)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) { content() }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Text field
// ---------------------------------------------------------------------------------------------

private val FieldShape = RoundedCornerShape(MeloLayout.CornerCard)

/**
 * A text field as iOS draws one: a grey rounded fill with the text in it, the [label] as a
 * small caption above, no outline and no floating label. Red rim and note when [isError].
 */
@Composable
fun MeloTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = FieldShape,
) {
    val colors = MaterialTheme.colorScheme
    val source = interactionSource ?: remember { MutableInteractionSource() }
    FieldFrame(modifier, enabled, isError, label, supportingText) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle.copy(color = colors.label),
            cursorBrush = SolidColor(colors.primary),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            interactionSource = source,
            decorationBox = { field ->
                FieldBox(value.isEmpty(), textStyle, isError, shape, placeholder, leadingIcon, trailingIcon, field)
            },
        )
    }
}

/** [MeloTextField] for a [TextFieldValue], when the caller moves the selection itself. */
@Composable
fun MeloTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = FieldShape,
) {
    val colors = MaterialTheme.colorScheme
    val source = interactionSource ?: remember { MutableInteractionSource() }
    FieldFrame(modifier, enabled, isError, label, supportingText) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle.copy(color = colors.label),
            cursorBrush = SolidColor(colors.primary),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            interactionSource = source,
            decorationBox = { field ->
                FieldBox(value.text.isEmpty(), textStyle, isError, shape, placeholder, leadingIcon, trailingIcon, field)
            },
        )
    }
}

/** The caption above a field and the note below it. */
@Composable
private fun FieldFrame(
    modifier: Modifier,
    enabled: Boolean,
    isError: Boolean,
    label: (@Composable () -> Unit)?,
    supportingText: (@Composable () -> Unit)?,
    field: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.alpha(if (enabled) 1f else MeloAlpha.Disabled)) {
        if (label != null) {
            Box(Modifier.padding(start = MeloLayout.Space3, bottom = 6.dp)) {
                CompositionLocalProvider(LocalContentColor provides colors.secondaryLabel) {
                    ProvideTextStyle(MaterialTheme.typography.labelMedium, label)
                }
            }
        }
        field()
        if (supportingText != null) {
            Box(Modifier.padding(start = MeloLayout.Space3, top = 6.dp)) {
                CompositionLocalProvider(LocalContentColor provides if (isError) colors.error else colors.secondaryLabel) {
                    ProvideTextStyle(MaterialTheme.typography.bodySmall, supportingText)
                }
            }
        }
    }
}

/** The grey rounded fill a field's text sits in, with its icons and placeholder. */
@Composable
private fun FieldBox(
    isEmpty: Boolean,
    textStyle: TextStyle,
    isError: Boolean,
    shape: Shape,
    placeholder: (@Composable () -> Unit)?,
    leadingIcon: (@Composable () -> Unit)?,
    trailingIcon: (@Composable () -> Unit)?,
    field: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .meloLightGlass(shape, carriesText = true)
            .then(if (isError) Modifier.border(1.dp, colors.error, shape) else Modifier)
            .padding(horizontal = MeloLayout.Space3, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space2),
    ) {
        if (leadingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides colors.secondaryLabel, content = leadingIcon)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (isEmpty && placeholder != null) {
                CompositionLocalProvider(LocalContentColor provides colors.tertiaryLabel) {
                    ProvideTextStyle(textStyle.copy(color = colors.tertiaryLabel), placeholder)
                }
            }
            field()
        }
        if (trailingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides colors.secondaryLabel, content = trailingIcon)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Progress
// ---------------------------------------------------------------------------------------------

/**
 * iOS's progress bar: a thin rounded track filled from the start. Without [progress] a short
 * segment slides along it while the length is unknown.
 */
@Composable
fun MeloProgressBar(
    modifier: Modifier = Modifier,
    progress: (() -> Float)? = null,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.controlFill,
    height: Dp = 4.dp,
) {
    val slide = if (progress == null) {
        val transition = rememberInfiniteTransition(label = "progressSlide")
        transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
            label = "progressSlide",
        )
    } else null
    Canvas(modifier.height(height)) {
        val h = size.height
        val y = h / 2f
        drawLine(trackColor, Offset(y, y), Offset(size.width - y, y), h, StrokeCap.Round)
        if (progress != null) {
            val f = progress().coerceIn(0f, 1f)
            if (f > 0f) drawLine(color, Offset(y, y), Offset(y + (size.width - h) * f, y), h, StrokeCap.Round)
        } else {
            val t = slide!!.value
            val segment = size.width * 0.3f
            val start = -segment + (size.width + segment) * t
            val from = start.coerceIn(y, size.width - y)
            val to = (start + segment).coerceIn(y, size.width - y)
            if (to > from) drawLine(color, Offset(from, y), Offset(to, y), h, StrokeCap.Round)
        }
    }
}

/**
 * iOS's activity indicator: eight spokes round a centre, the lit one stepping round. [color]
 * is the brightest spoke; the rest fade behind it.
 */
@Composable
fun MeloSpinner(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondaryLabel,
) {
    val transition = rememberInfiniteTransition(label = "spinner")
    val turn by transition.animateFloat(
        initialValue = 0f, targetValue = SPOKES.toFloat(),
        animationSpec = infiniteRepeatable(tween(SPOKES * 100, easing = LinearEasing), RepeatMode.Restart),
        label = "spinner",
    )
    Canvas(modifier.defaultMinSize(20.dp, 20.dp)) {
        val r = size.minDimension / 2f
        val lead = floor(turn).toInt()
        val width = r * 0.2f
        for (i in 0 until SPOKES) {
            val age = (lead - i + SPOKES) % SPOKES
            val alpha = 1f - age * (0.75f / SPOKES)
            rotate(i * 360f / SPOKES) {
                drawLine(
                    color.copy(alpha = color.alpha * alpha),
                    Offset(center.x, center.y - r * 0.48f),
                    Offset(center.x, center.y - r + width / 2f),
                    width, StrokeCap.Round,
                )
            }
        }
    }
}

private const val SPOKES = 8

/** A ring filling clockwise from the top, as iOS draws a download's progress. */
@Composable
fun MeloProgressRing(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.controlFill,
    strokeWidth: Dp = 2.dp,
) {
    Canvas(modifier.defaultMinSize(18.dp, 18.dp)) {
        val stroke = strokeWidth.toPx()
        val inset = stroke / 2f
        val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(inset, inset)
        drawArc(trackColor, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
        drawArc(color, -90f, 360f * progress().coerceIn(0f, 1f), false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** Pull to refresh with iOS's spinner, fading in as the list is pulled and turning while it loads. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeloPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    indicatorTop: androidx.compose.ui.unit.Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        state = state,
        indicator = {
            val shown = if (isRefreshing) 1f else state.distanceFraction.coerceIn(0f, 1f)
            if (shown > 0f) {
                MeloRefreshIndicator(
                    refreshing = isRefreshing,
                    pull = state.distanceFraction.coerceIn(0f, 1f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = indicatorTop + 8.dp)
                        .graphicsLayer {
                            alpha = shown
                            val rise = if (isRefreshing) 1f else state.distanceFraction.coerceAtMost(1.4f)
                            translationY = rise * 36.dp.toPx()
                            scaleX = 0.7f + 0.3f * shown
                            scaleY = scaleX
                        },
                )
            }
        },
        content = content,
    )
}

/**
 * The pull-to-refresh mark: an accent arc in a soft round chip. It draws itself as the page is
 * pulled, then keeps turning with a fading tail while it loads.
 */
@Composable
private fun MeloRefreshIndicator(refreshing: Boolean, pull: Float, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "refresh")
    val turn by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(1000, easing = androidx.compose.animation.core.LinearEasing),
        ),
        label = "refreshTurn",
    )
    val accent = colors.primary
    androidx.compose.foundation.layout.Box(
        modifier
            .size(40.dp)
            .androidxShadow()
            .clip(CircleShape)
            .background(colors.surfaceVariant.copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
            val stroke = 2.5.dp.toPx()
            val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(stroke / 2f, stroke / 2f)
            drawArc(accent.copy(alpha = 0.18f), 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            if (refreshing) {
                rotate(turn) {
                    drawArc(
                        androidx.compose.ui.graphics.Brush.sweepGradient(
                            0f to accent.copy(alpha = 0f), 0.75f to accent, 1f to accent,
                            center = center,
                        ),
                        0f, 270f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
            } else {
                drawArc(accent, -90f, 300f * pull, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
    }
}

private fun Modifier.androidxShadow(): Modifier =
    this.shadow(6.dp, CircleShape, clip = false)

// ---------------------------------------------------------------------------------------------
// Selection
// ---------------------------------------------------------------------------------------------

/**
 * The checkmark of an iOS choice list, where a radio button would be: the accent tick on the
 * chosen row, nothing on the others. Leave [onClick] null when the whole row is the target.
 */
@Composable
fun MeloCheckmark(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .size(MeloLayout.ControlSize)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick) else Modifier)
            .alpha(if (enabled) 1f else MeloAlpha.Disabled),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(MeloIcons.Check, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

/** iOS's round selection mark: an empty ring, or a filled accent disc with a tick. */
@Composable
fun MeloCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .size(MeloLayout.ControlSize)
            .then(
                if (onCheckedChange != null) Modifier.clickable(enabled = enabled, role = Role.Checkbox) { onCheckedChange(!checked) }
                else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .then(
                    if (checked) Modifier.background(colors.primary)
                    else Modifier.border(1.5.dp, colors.tertiaryLabel, CircleShape),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(MeloIcons.Check, null, Modifier.size(13.dp), tint = colors.onPrimary)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Rows and bars
// ---------------------------------------------------------------------------------------------

/** A row of an iOS list: an accent glyph, the title with a grey line under it, and what trails. */
@Composable
fun MeloListItem(
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = MeloLayout.Space4, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingContent != null) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalContentColor provides colors.primary, content = leadingContent)
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            CompositionLocalProvider(LocalContentColor provides colors.label) {
                ProvideTextStyle(MaterialTheme.typography.bodyLarge, headlineContent)
            }
            if (supportingContent != null) {
                CompositionLocalProvider(LocalContentColor provides colors.secondaryLabel) {
                    ProvideTextStyle(MaterialTheme.typography.bodySmall, supportingContent)
                }
            }
        }
        if (trailingContent != null) {
            Spacer(Modifier.width(MeloLayout.Space2))
            CompositionLocalProvider(LocalContentColor provides colors.secondaryLabel, content = trailingContent)
        }
    }
}

/**
 * iOS's navigation bar: the round glass back button, the title centred in semibold, and the
 * page's actions at the end, under the status bar.
 */
@Composable
fun MeloTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    containerColor: Color = Color.Transparent,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .fillMaxWidth()
            .background(containerColor)
            .windowInsetsPadding(WindowInsets.statusBars)
            .height(56.dp)
            .padding(horizontal = MeloLayout.Space2),
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.label) {
            Box(Modifier.align(Alignment.CenterStart)) { navigationIcon() }
            Box(
                Modifier.align(Alignment.Center).padding(horizontal = 64.dp).semantics { heading() },
                contentAlignment = Alignment.Center,
            ) {
                ProvideTextStyle(
                    MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                    title,
                )
            }
            Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

/** [MeloTopBar] with a text title and, when [onBack] is set, the glass back button. */
@Composable
fun MeloTopBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    backDescription: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    containerColor: Color = Color.Transparent,
) {
    MeloTopBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = modifier,
        navigationIcon = {
            if (onBack != null) MeloIconButton(
                icon = MeloIcons.ArrowBack,
                contentDescription = backDescription ?: androidx.compose.ui.res.stringResource(`in`.melo.R.string.common_back),
                onClick = onBack,
            )
        },
        actions = actions,
        containerColor = containerColor,
    )
}

// ---------------------------------------------------------------------------------------------
// Snackbar
// ---------------------------------------------------------------------------------------------

/** A message as iOS shows a passing notice: a rounded dark or light card with its action in accent. */
@Composable
fun MeloSnackbar(data: SnackbarData, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val card = if (dark) Color(0xFF2C2C2E) else Color.White
    val ink = if (dark) Color.White else Color.Black
    val shape = RoundedCornerShape(MeloLayout.CornerGroup)
    Row(
        modifier
            .padding(horizontal = MeloLayout.PageGutter, vertical = MeloLayout.Space2)
            .fillMaxWidth()
            .shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
            .meloGlass(shape, carriesText = true)
            .padding(start = MeloLayout.Space4, end = MeloLayout.Space2)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            data.visuals.message,
            Modifier.weight(1f).padding(vertical = MeloLayout.Space3),
            style = MaterialTheme.typography.bodyMedium,
            color = ink,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        data.visuals.actionLabel?.let { action ->
            Text(
                action,
                Modifier
                    .clip(MeloLayout.PillShape)
                    .clickable(role = Role.Button) { data.performAction() }
                    .padding(horizontal = MeloLayout.Space3, vertical = MeloLayout.Space3),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary,
            )
        }
    }
}
