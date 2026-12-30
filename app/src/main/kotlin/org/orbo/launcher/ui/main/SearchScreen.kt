package org.orbo.launcher.ui.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.orbo.designkit.theme.OrboBlack
import org.orbo.designkit.theme.OrboCoral
import org.orbo.designkit.theme.orboAnimationsEnabled
import org.orbo.designkit.theme.orboDurationMs
import org.orbo.launcher.R
import org.orbo.launcher.data.InstalledApp
import org.orbo.launcher.data.filterApps

/**
 * Full-screen app search. Opens with the whole A-Z list and NO keyboard: the
 * field is deliberately never focused automatically. Tapping the field (or
 * its container) focuses it and raises the keyboard; closing, launching an
 * app or Back hides the keyboard first.
 */
@Composable
internal fun SearchContent(
  apps: List<InstalledApp>,
  query: String,
  onQueryChange: (String) -> Unit,
  onClose: () -> Unit,
  onAppClick: (InstalledApp) -> Unit,
  modifier: Modifier = Modifier,
) {
  val filtered = remember(apps, query) { filterApps(apps, query) }
  val searchHintText = stringResource(R.string.search_hint)
  val focusRequester = remember { FocusRequester() }
  val focusManager = LocalFocusManager.current
  val keyboard = LocalSoftwareKeyboardController.current
  val listState = rememberLazyListState()
  val scope = rememberCoroutineScope()
  val motion = orboAnimationsEnabled()
  val dragDown = remember { Animatable(0f) }
  val closeAndHide = {
    focusManager.clearFocus()
    keyboard?.hide()
    onClose()
  }
  val launch = { app: InstalledApp ->
    focusManager.clearFocus()
    keyboard?.hide()
    onAppClick(app)
  }
  LaunchedEffect(query) {
    if (listState.firstVisibleItemIndex > 0) listState.scrollToItem(0)
  }
  val count = filtered.size
  Column(
    modifier = modifier
      .fillMaxSize()
      .graphicsLayer {
        translationY = dragDown.value
        val p = (dragDown.value / 280.dp.toPx()).coerceIn(0f, 1f)
        alpha = 1f - 0.25f * p
      }
      .imePadding()
      .padding(horizontal = 20.dp)
      .testTag("searchContent"),
  ) {
    Spacer(Modifier.height(16.dp))
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .pointerInput(Unit) {
          val threshold = 96.dp.toPx()
          val maxDrag = 280.dp.toPx()
          detectVerticalDragGestures(
            onVerticalDrag = { change, amount ->
              change.consume()
              scope.launch {
                dragDown.snapTo((dragDown.value + amount).coerceIn(0f, maxDrag))
              }
            },
            onDragEnd = {
              if (dragDown.value > threshold) {
                closeAndHide()
              } else {
                scope.launch {
                  if (motion) {
                    dragDown.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                  } else {
                    dragDown.snapTo(0f)
                  }
                }
              }
            },
            onDragCancel = {
              scope.launch {
                if (motion) dragDown.animateTo(0f, spring()) else dragDown.snapTo(0f)
              }
            },
          )
        },
    ) {
      SearchField(
        query = query,
        onQueryChange = onQueryChange,
        hint = searchHintText,
        focusRequester = focusRequester,
        onSearch = { filtered.firstOrNull()?.let(launch) },
        onClearOrClose = { if (query.isEmpty()) closeAndHide() else onQueryChange("") },
        trailingDescription =
          stringResource(if (query.isEmpty()) R.string.search_close else R.string.search_clear),
      )
    }
    Spacer(Modifier.height(18.dp))
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(Modifier.size(8.dp).clip(CircleShape).background(OrboCoral))
      Spacer(Modifier.width(8.dp))
      Text(
        text = stringResource(if (query.isBlank()) R.string.all_apps else R.string.search_results),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
      )
      Spacer(Modifier.weight(1f))
      Text(
        text =
          stringResource(
            if (query.isBlank()) R.string.all_apps_count else R.string.search_results_count,
            count,
          ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Spacer(Modifier.height(8.dp))
    when {
      filtered.isEmpty() && query.isBlank() -> {
        Text(
          text = stringResource(R.string.no_apps_found),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      filtered.isEmpty() -> {
        Box(
          modifier = Modifier.fillMaxWidth().weight(1f),
          contentAlignment = Alignment.Center,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
              text = stringResource(R.string.search_no_results, query),
              style = MaterialTheme.typography.titleMedium,
              textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
              text = stringResource(R.string.search_no_results_hint),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            TextButton(
              onClick = { onQueryChange("") },
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              Text(
                text = stringResource(R.string.search_clear),
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
          }
        }
      }
      else -> {
        LazyColumn(
          state = listState,
          modifier = Modifier.fillMaxWidth().weight(1f),
          contentPadding = PaddingValues(bottom = 8.dp),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          items(filtered, key = { "${it.packageName}/${it.className}" }) { app ->
            AppRow(
              app = app,
              query = query,
              onClick = { launch(app) },
              modifier = Modifier.animateItem(),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SearchField(
  query: String,
  onQueryChange: (String) -> Unit,
  hint: String,
  focusRequester: FocusRequester,
  onSearch: () -> Unit,
  onClearOrClose: () -> Unit,
  trailingDescription: String,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val focused by interactionSource.collectIsFocusedAsState()
  val borderColor by
    animateColorAsState(
      targetValue = if (focused) MaterialTheme.colorScheme.onBackground else Color.Transparent,
      animationSpec = tween(orboDurationMs(140)),
      label = "searchFocusBorder",
    )
  val shape = RoundedCornerShape(8.dp)
  BasicTextField(
    value = query,
    onValueChange = onQueryChange,
    modifier =
      Modifier
        .fillMaxWidth()
        .focusRequester(focusRequester)
        .testTag("searchField")
        .semantics { contentDescription = hint },
    textStyle =
      MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onBackground),
    singleLine = true,
    cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground),
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    keyboardActions = KeyboardActions(onSearch = { onSearch() }, onDone = { onSearch() }),
    interactionSource = interactionSource,
    decorationBox = { innerTextField ->
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(2.dp, borderColor, shape)
            .clickable(interactionSource = interactionSource, indication = null) {
              focusRequester.requestFocus()
            }
            .padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(
          modifier =
            Modifier
              .size(36.dp)
              .clip(RoundedCornerShape(8.dp))
              .background(OrboCoral),
          contentAlignment = Alignment.Center,
        ) {
          SearchGlyph(modifier = Modifier.size(20.dp), color = OrboBlack)
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
          if (query.isEmpty()) {
            Text(
              text = hint,
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
            )
          }
          innerTextField()
        }
        IconButton(
          onClick = onClearOrClose,
          modifier = Modifier.semantics { contentDescription = trailingDescription },
        ) {
          CloseGlyph(modifier = Modifier.size(20.dp))
        }
      }
    },
  )
}

@Composable
private fun AppRow(
  app: InstalledApp,
  query: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val interactionSource = remember { MutableInteractionSource() }
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .pressScale(interactionSource, pressedScale = 0.97f)
        .clip(RoundedCornerShape(8.dp))
        .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
        .padding(horizontal = 4.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier =
        Modifier
          .size(44.dp)
          .clip(RoundedCornerShape(8.dp))
          .background(MaterialTheme.colorScheme.surfaceVariant),
      contentAlignment = Alignment.Center,
    ) {
      AppIcon(app = app, modifier = Modifier.size(36.dp))
    }
    Spacer(Modifier.width(14.dp))
    Text(
      text = highlightedLabel(app.label, query),
      style = MaterialTheme.typography.titleMedium,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f),
    )
  }
}

@Composable
private fun highlightedLabel(label: String, query: String): AnnotatedString =
  remember(label, query) {
    val ranges = matchRanges(label, query)
    if (ranges.isEmpty()) {
      AnnotatedString(label)
    } else {
      buildAnnotatedString {
        append(label)
        ranges.forEach { range ->
          addStyle(SpanStyle(fontWeight = FontWeight.ExtraBold), range.first, range.last + 1)
        }
      }
    }
  }
