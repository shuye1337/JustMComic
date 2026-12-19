package com.justmcomic.app.ui.screens.search

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.justmcomic.app.ui.common.ClipboardExplosionResult
import com.justmcomic.app.ui.common.ClipboardExplosionSegment
import com.justmcomic.app.ui.common.ClipboardNumberExtractor
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Circular filter-menu button with a smaller gooey/metaball paste button that springs out below it
 * when the clipboard contains recognizable digits. The parent circle deliberately stays rigid
 * (no jelly squash/stretch).
 */
@Composable
fun StickyPasteMenuButton(
    hasActiveFilters: Boolean,
    activeFilterCount: Int,
    showPasteButton: Boolean,
    onMenuClick: () -> Unit,
    onPasteClick: () -> Unit,
    modifier: Modifier = Modifier,
    parentSize: Dp = 44.dp,
    childSize: Dp = 34.dp,
    restGap: Dp = 10.dp,
    menuContent: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val parentRadiusPx = with(density) { (parentSize / 2).toPx() }
    val childRadiusPx = with(density) { (childSize / 2).toPx() }
    val restDistancePx = with(density) { (parentSize / 2 + childSize / 2 + restGap).toPx() }
    val snapDistancePx = with(density) { (parentSize / 2 + childSize / 2 + restGap + 6.dp).toPx() }

    val popProgress = remember { Animatable(if (showPasteButton) 1f else 0f) }
    var hasSnappedOut by remember { mutableStateOf(showPasteButton) }

    LaunchedEffect(showPasteButton) {
        if (showPasteButton) {
            hasSnappedOut = false
            popProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.56f,
                    stiffness = 220f,
                    visibilityThreshold = 0.002f,
                ),
            )
            hasSnappedOut = true
        } else {
            hasSnappedOut = false
            popProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 240),
            )
        }
    }

    val containerColor by animateColorAsState(
        targetValue = if (hasActiveFilters) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = tween(180),
        label = "menu_btn_bg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (hasActiveFilters) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(180),
        label = "menu_btn_fg",
    )
    val badgeBg = MaterialTheme.colorScheme.tertiary
    val badgeFg = MaterialTheme.colorScheme.onTertiary

    val progress = popProgress.value
    val clamped = progress.coerceIn(0f, 1f)
    val childOffsetYPx = restDistancePx * progress
    val currentChildRadiusPx = childRadiusPx * (0.45f + 0.55f * clamped)

    // Root bounds encompass both parent and resting child circle so Compose hit-testing never clips the child.
    val totalHeight = parentSize + restGap + childSize + 12.dp
    Box(
        modifier = modifier
            .width(parentSize)
            .height(totalHeight),
        contentAlignment = Alignment.TopCenter,
    ) {
        // Metaball canvas drawn strictly behind icons; covers parent + child travel area cleanly.
        Canvas(
            modifier = Modifier
                .width(parentSize)
                .height(totalHeight),
        ) {
            val cx = size.width / 2f
            val cy1 = parentRadiusPx
            val cy2 = cy1 + childOffsetYPx

            // Child circle + sticky Bezier bridge only while popping/visible.
            if (progress > 0.01f) {
                val dist = (cy2 - cy1).coerceAtLeast(0f)
                val shouldDrawBridge = !hasSnappedOut && dist <= snapDistancePx
                if (shouldDrawBridge) {
                    val bridgePath = buildMetaballBridgePath(
                        c1 = Offset(cx, cy1),
                        r1 = parentRadiusPx,
                        c2 = Offset(cx, cy2),
                        r2 = currentChildRadiusPx,
                        maxDistance = snapDistancePx,
                    )
                    if (bridgePath != null) {
                        drawPath(path = bridgePath, color = containerColor)
                    }
                }
                drawCircle(
                    color = containerColor,
                    radius = currentChildRadiusPx,
                    center = Offset(cx, cy2),
                )
            }

            // Rigid parent circle (never deformed / no jelly effect).
            drawCircle(
                color = containerColor,
                radius = parentRadiusPx,
                center = Offset(cx, cy1),
            )
        }

        // Interactive paste child button below the parent.
        if (progress > 0.25f) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset {
                        IntOffset(
                            x = 0,
                            y = (parentRadiusPx + childOffsetYPx - childRadiusPx).roundToInt(),
                        )
                    }
                    .size(childSize)
                    .scale(0.6f + 0.4f * clamped)
                    .alpha(((progress - 0.15f) / 0.55f).coerceIn(0f, 1f))
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(bounded = true, radius = childSize / 2),
                        onClick = onPasteClick,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentPaste,
                    contentDescription = "从剪贴板发车",
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // Interactive parent expand-menu button.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(parentSize)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true, radius = parentSize / 2),
                    onClick = onMenuClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = "筛选与选项",
                tint = contentColor,
                modifier = Modifier.size(21.dp),
            )
        }

        // Tiny active-filter count badge.
        if (activeFilterCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = activeFilterCount.coerceAtMost(9).toString(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        lineHeight = 10.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = badgeFg,
                )
            }
        }

        // Anchored dropdown menu below the parent button.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(parentSize),
        ) {
            menuContent()
        }
    }
}

/**
 * Classic Hiroyuki Sato 2D metaball connector bridge between two circles.
 * Returns null when circles are fully nested or beyond [maxDistance].
 */
private fun buildMetaballBridgePath(
    c1: Offset,
    r1: Float,
    c2: Offset,
    r2: Float,
    maxDistance: Float,
    v: Float = 0.5f,
    handleLenRate: Float = 2.0f,
): Path? {
    val d = hypot(c2.x - c1.x, c2.y - c1.y)
    if (d <= kotlin.math.abs(r1 - r2) + 0.5f || d > maxDistance || r1 <= 0f || r2 <= 0f) {
        return null
    }

    val halfPi = (PI / 2.0).toFloat()
    val u1: Float
    val u2: Float
    if (d < r1 + r2) {
        u1 = acos(((r1 * r1 + d * d - r2 * r2) / (2f * r1 * d)).coerceIn(-1f, 1f))
        u2 = acos(((r2 * r2 + d * d - r1 * r1) / (2f * r2 * d)).coerceIn(-1f, 1f))
    } else {
        u1 = 0f
        u2 = 0f
    }

    // Center-to-center angle is straight down (+pi/2).
    val angleBetweenCenters = halfPi
    val maxSpread = acos(((r1 - r2) / d).coerceIn(-1f, 1f))
    val angle1a = angleBetweenCenters + u1 + (maxSpread - u1) * v
    val angle1b = angleBetweenCenters - u1 - (maxSpread - u1) * v
    val angle2a = angleBetweenCenters + PI.toFloat() - u2 - (PI.toFloat() - u2 - maxSpread) * v
    val angle2b = angleBetweenCenters - PI.toFloat() + u2 + (PI.toFloat() - u2 - maxSpread) * v

    val p1a = pointOnCircle(c1, angle1a, r1)
    val p1b = pointOnCircle(c1, angle1b, r1)
    val p2a = pointOnCircle(c2, angle2a, r2)
    val p2b = pointOnCircle(c2, angle2b, r2)

    val totalRadius = r1 + r2
    val stretchFade = (1f - ((d - totalRadius).coerceAtLeast(0f) / (maxDistance - totalRadius).coerceAtLeast(1f)))
        .coerceIn(0.25f, 1f)
    val d2Base = min(v * handleLenRate, hypot(p1a.x - p2a.x, p1a.y - p2a.y) / totalRadius)
    val d2 = d2Base * min(1f, d * 2f / totalRadius) * stretchFade

    val h1 = r1 * d2
    val h2 = r2 * d2

    val cp1a = pointOnCircle(p1a, angle1a - halfPi, h1)
    val cp2a = pointOnCircle(p2a, angle2a + halfPi, h2)
    val cp2b = pointOnCircle(p2b, angle2b - halfPi, h2)
    val cp1b = pointOnCircle(p1b, angle1b + halfPi, h1)

    return Path().apply {
        moveTo(p1a.x, p1a.y)
        cubicTo(cp1a.x, cp1a.y, cp2a.x, cp2a.y, p2a.x, p2a.y)
        lineTo(p2b.x, p2b.y)
        cubicTo(cp2b.x, cp2b.y, cp1b.x, cp1b.y, p1b.x, p1b.y)
        close()
    }
}

private fun pointOnCircle(center: Offset, radians: Float, radius: Float): Offset =
    Offset(
        x = center.x + cos(radians) * radius,
        y = center.y + sin(radians) * radius,
    )

/**
 * Smartisan Big Bang-inspired dialog highlighting every recognizable digit in the clipboard
 * (0-9, full-width digits, lower/upper-case Chinese numerals, and ①-⑨/⓪).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipboardBigBangDialog(
    explosion: ClipboardExplosionResult,
    onDismiss: () -> Unit,
    onConfirm: (albumId: String) -> Unit,
) {
    var selectedIds by remember(explosion.sourceText) {
        mutableStateOf(explosion.defaultSelectedIds)
    }
    val assembled = remember(explosion, selectedIds) {
        explosion.assembleDigits(selectedIds)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "从剪贴板发车",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "点选数字拼出本子车号，默认选中前 ${ClipboardNumberExtractor.DEFAULT_SELECTION_LIMIT} 位",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Selected ID preview bar
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = if (assembled.isNotEmpty()) "JM$assembled" else "未选择数字",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (assembled.isNotEmpty()) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${selectedIds.size}/${explosion.digits.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            QuickSelectPill(
                                label = "前${ClipboardNumberExtractor.DEFAULT_SELECTION_LIMIT}位",
                                onClick = { selectedIds = explosion.defaultSelectedIds },
                            )
                            QuickSelectPill(
                                label = "全选",
                                onClick = {
                                    selectedIds = explosion.digits.mapTo(LinkedHashSet()) { it.id }
                                },
                            )
                            QuickSelectPill(
                                label = "清空",
                                onClick = { selectedIds = emptySet() },
                            )
                        }
                    }
                }

                // Exploded tokens area
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 84.dp, max = 260.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                ) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        explosion.segments.forEach { segment ->
                            when (segment) {
                                is ClipboardExplosionSegment.Text -> {
                                    val displayText = segment.value.trim()
                                    if (displayText.isNotEmpty()) {
                                        val compact = if (displayText.length > 20) {
                                            displayText.take(9) + "…" + displayText.takeLast(8)
                                        } else {
                                            displayText
                                        }
                                        Text(
                                            text = compact,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                            modifier = Modifier.padding(horizontal = 2.dp),
                                        )
                                    }
                                }
                                is ClipboardExplosionSegment.Digit -> {
                                    val token = segment.token
                                    val isSelected = token.id in selectedIds
                                    val bgColor = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    }
                                    val fgColor = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = bgColor,
                                        contentColor = fgColor,
                                        tonalElevation = if (isSelected) 2.dp else 0.dp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                selectedIds = if (isSelected) {
                                                    selectedIds - token.id
                                                } else {
                                                    selectedIds + token.id
                                                }
                                            },
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Text(
                                                text = token.rawChar.toString(),
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontFeatureSettings = "tnum",
                                                ),
                                            )
                                            if (token.isNormalized) {
                                                Text(
                                                    text = token.digit.toString(),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 10.sp,
                                                        lineHeight = 10.sp,
                                                    ),
                                                    color = fgColor.copy(alpha = 0.8f),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("取消")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onConfirm(assembled) },
                        enabled = assembled.isNotEmpty(),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DirectionsCar,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("发车")
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickSelectPill(
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
