package com.justmcomic.app.ui.screens.search

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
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
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Circular filter-menu button with a smaller paste button tucked right underneath it.
 * While visible, the two circles stay continuously connected by a lightweight metaball bridge.
 * Reads animation state only in layout/draw/layer phases to avoid per-frame recomposition.
 * The parent circle stays rigid (no jelly squash/stretch).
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
    childSize: Dp = 32.dp,
    restGap: Dp = 4.dp,
    menuContent: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val parentRadiusPx = with(density) { (parentSize / 2).toPx() }
    val childRadiusPx = with(density) { (childSize / 2).toPx() }
    val restDistancePx = with(density) { (parentSize / 2 + childSize / 2 + restGap).toPx() }
    val maxStretchPx = with(density) { (parentSize / 2 + childSize / 2 + restGap + 12.dp).toPx() }

    val popProgress = remember { Animatable(if (showPasteButton) 1f else 0f) }
    val isChildInteractive by remember { derivedStateOf { popProgress.value > 0.3f } }
    // Reused across animation frames for zero Path allocations.
    val bridgePath = remember { Path() }

    LaunchedEffect(showPasteButton) {
        if (showPasteButton) {
            popProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.58f,
                    stiffness = 260f,
                    visibilityThreshold = 0.002f,
                ),
            )
        } else {
            popProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 200),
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

    // Bounds cover both parent and resting child circle so touch hit-testing never clips the child.
    val totalHeight = parentSize + restGap + childSize + 10.dp
    Box(
        modifier = modifier
            .width(parentSize)
            .height(totalHeight),
        contentAlignment = Alignment.TopCenter,
    ) {
        // Draw-phase only: zero recompositions during animation and zero work when settled.
        Canvas(
            modifier = Modifier
                .width(parentSize)
                .height(totalHeight),
        ) {
            val progress = popProgress.value
            val cx = size.width / 2f
            val cy1 = parentRadiusPx

            if (progress > 0.01f) {
                val clamped = progress.coerceIn(0f, 1f)
                val cy2 = cy1 + restDistancePx * progress
                val currentChildRadiusPx = childRadiusPx * (0.48f + 0.52f * clamped)

                val hasBridge = fillMetaballBridgePath(
                    outPath = bridgePath,
                    c1x = cx,
                    c1y = cy1,
                    r1 = parentRadiusPx,
                    c2x = cx,
                    c2y = cy2,
                    r2 = currentChildRadiusPx,
                    maxDistance = maxStretchPx,
                )
                if (hasBridge) {
                    drawPath(path = bridgePath, color = containerColor)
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

        // Interactive paste child button below the parent (layout/layer-phase only).
        if (isChildInteractive) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset {
                        val y = parentRadiusPx + restDistancePx * popProgress.value - childRadiusPx
                        IntOffset(x = 0, y = y.roundToInt())
                    }
                    .size(childSize)
                    .graphicsLayer {
                        val p = popProgress.value
                        val clamped = p.coerceIn(0f, 1f)
                        val s = 0.65f + 0.35f * clamped
                        scaleX = s
                        scaleY = s
                        alpha = ((p - 0.15f) / 0.55f).coerceIn(0f, 1f)
                    }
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
                    modifier = Modifier.size(17.dp),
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
 * Populates [outPath] with a Hiroyuki Sato 2D metaball bridge connecting two vertically aligned
 * circles. Returns false when circles are completely nested.
 */
private fun fillMetaballBridgePath(
    outPath: Path,
    c1x: Float,
    c1y: Float,
    r1: Float,
    c2x: Float,
    c2y: Float,
    r2: Float,
    maxDistance: Float,
    v: Float = 0.52f,
    handleLenRate: Float = 2.15f,
): Boolean {
    val d = hypot(c2x - c1x, c2y - c1y)
    if (d <= abs(r1 - r2) + 0.5f || r1 <= 0f || r2 <= 0f) {
        return false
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

    val angleBetweenCenters = halfPi
    val maxSpread = acos(((r1 - r2) / d).coerceIn(-1f, 1f))
    val angle1a = angleBetweenCenters + u1 + (maxSpread - u1) * v
    val angle1b = angleBetweenCenters - u1 - (maxSpread - u1) * v
    val angle2a = angleBetweenCenters + PI.toFloat() - u2 - (PI.toFloat() - u2 - maxSpread) * v
    val angle2b = angleBetweenCenters - PI.toFloat() + u2 + (PI.toFloat() - u2 - maxSpread) * v

    val p1ax = c1x + cos(angle1a) * r1
    val p1ay = c1y + sin(angle1a) * r1
    val p1bx = c1x + cos(angle1b) * r1
    val p1by = c1y + sin(angle1b) * r1
    val p2ax = c2x + cos(angle2a) * r2
    val p2ay = c2y + sin(angle2a) * r2
    val p2bx = c2x + cos(angle2b) * r2
    val p2by = c2y + sin(angle2b) * r2

    val totalRadius = r1 + r2
    val stretchSpan = (maxDistance - totalRadius).coerceAtLeast(1f)
    val stretchFactor = (1f - ((d - totalRadius).coerceAtLeast(0f) / stretchSpan) * 0.45f)
        .coerceIn(0.45f, 1f)
    val d2Base = min(v * handleLenRate, hypot(p1ax - p2ax, p1ay - p2ay) / totalRadius)
    val d2 = d2Base * min(1f, d * 2f / totalRadius) * stretchFactor

    val h1 = r1 * d2
    val h2 = r2 * d2

    val cp1ax = p1ax + cos(angle1a - halfPi) * h1
    val cp1ay = p1ay + sin(angle1a - halfPi) * h1
    val cp2ax = p2ax + cos(angle2a + halfPi) * h2
    val cp2ay = p2ay + sin(angle2a + halfPi) * h2
    val cp2bx = p2bx + cos(angle2b - halfPi) * h2
    val cp2by = p2by + sin(angle2b - halfPi) * h2
    val cp1bx = p1bx + cos(angle1b + halfPi) * h1
    val cp1by = p1by + sin(angle1b + halfPi) * h1

    outPath.reset()
    outPath.moveTo(p1ax, p1ay)
    outPath.cubicTo(cp1ax, cp1ay, cp2ax, cp2ay, p2ax, p2ay)
    outPath.lineTo(p2bx, p2by)
    outPath.cubicTo(cp2bx, cp2by, cp1bx, cp1by, p1bx, p1by)
    outPath.close()
    return true
}

/**
 * Smartisan Big Bang-inspired dialog highlighting every recognizable digit in the clipboard
 * (0-9, full-width digits, lower/upper-case Chinese numerals, and ①-⑨/⓪).
 * Supports both single tap toggling and continuous swipe/drag range selection across digit chips.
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
    val currentSelectedIds by rememberUpdatedState(selectedIds)
    val assembled = remember(explosion, selectedIds) {
        explosion.assembleDigits(selectedIds)
    }
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val hitSlopPx = with(density) { 4.dp.toPx() }
    val chipCoords = remember(explosion.sourceText) { HashMap<Int, LayoutCoordinates>() }
    var containerCoords by remember(explosion.sourceText) { mutableStateOf<LayoutCoordinates?>(null) }

    fun findDigitAt(position: Offset): Int? {
        val root = containerCoords ?: return null
        if (!root.isAttached) return null
        for ((id, coords) in chipCoords) {
            if (!coords.isAttached) continue
            val rect = root.localBoundingBoxOf(coords, clipBounds = false)
            if (position.x >= rect.left - hitSlopPx &&
                position.x <= rect.right + hitSlopPx &&
                position.y >= rect.top - hitSlopPx &&
                position.y <= rect.bottom + hitSlopPx
            ) {
                return id
            }
        }
        return null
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
                        text = "点选或滑动数字拼出本子车号，默认选前 ${ClipboardNumberExtractor.DEFAULT_SELECTION_LIMIT} 位 0-9 数字",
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

                // Exploded tokens area: starting touch on a digit performs tap/swipe selection;
                // starting touch on empty/text area scrolls normally if content overflows.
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
                            .onGloballyPositioned { coords -> containerCoords = coords }
                            .pointerInput(explosion.sourceText) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val anchorId = findDigitAt(down.position) ?: return@awaitEachGesture

                                    val snapshot = currentSelectedIds
                                    val selectMode = anchorId !in snapshot
                                    var lastHitId = anchorId

                                    fun applyRange(targetId: Int) {
                                        val start = min(anchorId, targetId)
                                        val end = max(anchorId, targetId)
                                        val range = start..end
                                        selectedIds = if (selectMode) {
                                            snapshot + range
                                        } else {
                                            snapshot - range
                                        }
                                    }

                                    down.consume()
                                    applyRange(anchorId)
                                    performSelectionVibration(context, view, strong = true)

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val active = event.changes.firstOrNull { it.pressed }
                                            ?: break
                                        active.consume()
                                        val hitId = findDigitAt(active.position)
                                        if (hitId != null && hitId != lastHitId) {
                                            lastHitId = hitId
                                            applyRange(hitId)
                                            performSelectionVibration(context, view, strong = false)
                                        }
                                    }
                                }
                            }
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
                                        modifier = Modifier.onGloballyPositioned { coords ->
                                            chipCoords[token.id] = coords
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

private fun performSelectionVibration(
    context: Context,
    view: View,
    strong: Boolean,
) {
    val vibrated = runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator != null && vibrator.hasVibrator()) {
            val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(
                    if (strong) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_TICK
                )
            } else {
                VibrationEffect.createOneShot(
                    if (strong) 18L else 12L,
                    if (strong) 140 else 95,
                )
            }
            vibrator.vibrate(effect)
            true
        } else {
            false
        }
    }.getOrDefault(false)

    if (!vibrated) {
        view.performHapticFeedback(
            if (strong) HapticFeedbackConstants.KEYBOARD_TAP else HapticFeedbackConstants.CLOCK_TICK
        )
    }
}
