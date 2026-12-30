package org.orbo.launcher.ui.main

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.orbo.designkit.theme.OrboBlack
import org.orbo.designkit.theme.OrboCoral
import org.orbo.designkit.theme.orboDurationMs
import org.orbo.launcher.R
import org.orbo.launcher.data.InstalledApp

/**
 * Half-circle app dial. With the dial open the user can either tap a tile or
 * press and drag across the arc: the tile nearest the finger highlights (coral
 * ring, slight scale, haptic tick and a label chip at the top) and releasing
 * on a tile launches it. Releasing on empty space leaves the dial open; a tap
 * outside the tiles closes it.
 */
@Composable
internal fun DialOverlay(
  apps: List<InstalledApp>,
  interactive: Boolean,
  onAppClick: (InstalledApp) -> Unit,
  onClose: () -> Unit,
  focalBottomInset: Dp = 104.dp,
) {
  val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  val tileDuration = orboDurationMs(200)
  val scrimDuration = orboDurationMs(180)
  val closeDescription = stringResource(R.string.app_dial_dismiss_desc)
  val scrimAlpha = remember { Animatable(if (scrimDuration == 0) 1f else 0f) }
  LaunchedEffect(scrimDuration) { scrimAlpha.animateTo(1f, tween(scrimDuration)) }
  var dragSelected by remember { mutableStateOf<Int?>(null) }
  var lastSelectedLabel by remember { mutableStateOf("") }
  val haptics = LocalHapticFeedback.current
  val currentSelected = dragSelected?.let { apps.getOrNull(it) }
  LaunchedEffect(currentSelected) {
    if (currentSelected != null) lastSelectedLabel = currentSelected.label
  }

  BoxWithConstraints(
    modifier = Modifier
      .fillMaxSize()
      .testTag("dialOverlay")
      .semantics {
        contentDescription = closeDescription
        onClick(label = closeDescription) {
          if (interactive) onClose()
          true
        }
      }
      .pointerInput(apps, interactive, focalBottomInset) {
        if (!interactive || apps.isEmpty()) return@pointerInput
        val widthPx = size.width.toFloat()
        val heightPx = size.height.toFloat()
        val focalYInsetPx = focalBottomInset.toPx()
        val radiusPx =
          minOf(190.dp.toPx(), heightPx - focalYInsetPx - 28.dp.toPx())
            .coerceAtLeast(110.dp.toPx())
        val focalXInsetPx = DIAL_FOCAL_X_INSET_DP.dp.toPx()
        val tileHalfPx = DIAL_TILE_HALF_DP.dp.toPx()
        val hitSlopPx = 22.dp.toPx()
        fun hit(position: Offset): Int? =
          dialHitTest(
            pointerX = position.x,
            pointerY = position.y,
            widthPx = widthPx,
            heightPx = heightPx,
            focalXInsetPx = focalXInsetPx,
            focalYInsetPx = focalYInsetPx,
            radiusPx = radiusPx,
            tileHalfPx = tileHalfPx,
            hitSlopPx = hitSlopPx,
            count = apps.size,
          )
        awaitEachGesture {
          val down = awaitFirstDown(requireUnconsumed = false)
          val downHit = hit(down.position)
          var dragging = false
          var selected = downHit
          var total = Offset.Zero
          while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
              change.consume()
              if (dragging) {
                dragSelected = null
                if (selected != null) onAppClick(apps[selected])
              } else {
                if (downHit != null) onAppClick(apps[downHit]) else onClose()
              }
              break
            }
            total += change.positionChange()
            if (!dragging && total.getDistance() > viewConfiguration.touchSlop) {
              dragging = true
              dragSelected = selected
            }
            if (dragging) {
              change.consume()
              val now = hit(change.position)
              if (now != selected) {
                selected = now
                dragSelected = now
                if (now != null) {
                  haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
              }
            }
          }
          dragSelected = null
        }
      },
  ) {
    val radiusDp =
      minOf(190f, (maxHeight - focalBottomInset - 28.dp).value).coerceAtLeast(110f)
    Box(
      modifier = Modifier
        .fillMaxSize()
        .graphicsLayer { alpha = scrimAlpha.value }
        .background(Color.Black.copy(alpha = 0.35f)),
    )
    apps.forEachIndexed { index, app ->
      val angle = dialAngleDegrees(index, apps.size)
      val (ox, oy) = dialTileOffset(angle, radiusDp)
      val dx = ox - DIAL_FOCAL_X_INSET_DP + DIAL_TILE_HALF_DP
      val dy = oy - focalBottomInset.value + DIAL_TILE_HALF_DP
      val pop = remember(index) { Animatable(if (tileDuration == 0) 1f else 0f) }
      LaunchedEffect(index) {
        pop.animateTo(
          1f,
          tween(
            durationMillis = tileDuration,
            delayMillis = if (tileDuration == 0) 0 else index * 40,
          ),
        )
      }
      val selected = dragSelected == index
      val selectionScale by
        animateFloatAsState(
          targetValue = if (selected) 1.12f else 1f,
          animationSpec = tween(orboDurationMs(120)),
          label = "dialTileScale",
        )
      val ringAlpha by
        animateFloatAsState(
          targetValue = if (selected) 1f else 0f,
          animationSpec = tween(orboDurationMs(120)),
          label = "dialTileRing",
        )
      val tileColor = if (dark) MaterialTheme.colorScheme.surfaceContainerHigh else OrboBlack
      Box(
        modifier = Modifier
          .align(Alignment.BottomEnd)
          .offset(x = dx.dp, y = dy.dp)
          .size(56.dp)
          .graphicsLayer {
            val p = pop.value
            val s = (0.7f + 0.3f * p) * selectionScale
            scaleX = s
            scaleY = s
            alpha = p
          }
          .clip(RoundedCornerShape(8.dp))
          .background(tileColor)
          .drawWithContent {
            drawContent()
            val a = ringAlpha
            if (a > 0f) {
              val inset = 1.5.dp.toPx()
              drawRoundRect(
                color = OrboCoral.copy(alpha = a),
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                cornerRadius = CornerRadius(6.5.dp.toPx(), 6.5.dp.toPx()),
                style = Stroke(width = 3.dp.toPx()),
              )
            }
          }
          .semantics {
            contentDescription = app.label
            role = Role.Button
            onClick(label = app.label) {
              if (interactive) onAppClick(app)
              true
            }
          },
        contentAlignment = Alignment.Center,
      ) {
        AppIcon(app = app, modifier = Modifier.size(40.dp))
      }
    }
    AnimatedVisibility(
      visible = currentSelected != null,
      enter = fadeIn(tween(orboDurationMs(120))),
      exit = fadeOut(tween(orboDurationMs(120))),
      modifier =
        Modifier
          .align(Alignment.TopCenter)
          .statusBarsPadding()
          .padding(top = 24.dp),
    ) {
      Text(
        text = lastSelectedLabel,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.background,
        modifier =
          Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.onBackground)
            .padding(horizontal = 14.dp, vertical = 8.dp),
      )
    }
  }
}

/**
 * Coral corner handle for the dial. Tap toggles the dial; dragging up-left
 * opens it as soon as the drag passes the threshold (a horizontal edge swipe
 * has no upward component, so system Back gestures cannot trigger it).
 */
@Composable
internal fun DialHandle(
  open: Boolean,
  onToggle: () -> Unit,
  onDragOpen: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val description =
    stringResource(if (open) R.string.app_dial_close_desc else R.string.app_dial_open_desc)
  val interactionSource = remember { MutableInteractionSource() }
  val openProgress by
    animateFloatAsState(
      targetValue = if (open) 1f else 0f,
      animationSpec = tween(orboDurationMs(220)),
      label = "dialHandleOpen",
    )
  Box(
    modifier = modifier
      .size(88.dp)
      .pressScale(interactionSource, pressedScale = 0.92f)
      .semantics(mergeDescendants = true) { contentDescription = description }
      .clickable(
        interactionSource = interactionSource,
        indication = null,
        role = Role.Button,
        onClick = onToggle,
      )
      .pointerInput(Unit) {
        var totalX = 0f
        var totalY = 0f
        var opened = false
        val threshold = 48.dp.toPx()
        detectDragGestures(
          onDrag = { change, amount ->
            totalX += amount.x
            totalY += amount.y
            change.consume()
            if (!opened && totalY < -threshold && totalX < 0f) {
              opened = true
              onDragOpen()
            }
          },
          onDragEnd = {
            totalX = 0f
            totalY = 0f
            opened = false
          },
          onDragCancel = {
            totalX = 0f
            totalY = 0f
            opened = false
          },
        )
      },
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      drawCircle(
        color = OrboCoral,
        radius = 88.dp.toPx(),
        center = Offset(size.width, size.height),
      )
      val rotation = 45.0 * openProgress
      listOf(195.0, 225.0, 255.0).forEach { degrees ->
        val rad = Math.toRadians(degrees + rotation)
        drawCircle(
          color = Color.White,
          radius = 4.dp.toPx(),
          center =
            Offset(
              x = size.width + 54.dp.toPx() * kotlin.math.cos(rad).toFloat(),
              y = size.height + 54.dp.toPx() * kotlin.math.sin(rad).toFloat(),
            ),
        )
      }
    }
  }
}
