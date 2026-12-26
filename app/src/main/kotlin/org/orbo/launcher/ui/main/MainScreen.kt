package org.orbo.launcher.ui.main

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.orbo.launcher.R
import org.orbo.launcher.data.DefaultLauncherAppRepository
import org.orbo.launcher.data.InstalledApp
import org.orbo.launcher.data.filterApps
import org.orbo.launcher.data.loadLaunchCounts
import org.orbo.launcher.data.mostUsedApps
import org.orbo.launcher.data.recordLaunch
import org.orbo.launcher.ui.theme.OrboBlack
import org.orbo.launcher.ui.theme.OrboCoral
import org.orbo.launcher.ui.theme.orboDurationMs
import org.orbo.launcher.ui.theme.OrboTheme
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun MainScreen(
  homeResetSignal: Int,
  userName: String,
  countsVersion: Int,
  onOpenSettingsScreen: () -> Unit,
  onSaveUserName: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val viewModel: MainScreenViewModel =
    viewModel {
      MainScreenViewModel(DefaultLauncherAppRepository(context.applicationContext))
    }
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var launchRefresh by remember { mutableIntStateOf(0) }
  when (val state = uiState) {
    MainScreenUiState.Loading -> {
      Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        CircularProgressIndicator()
      }
    }
    is MainScreenUiState.Success -> {
      val mostUsed =
        remember(state.apps, launchRefresh, countsVersion) {
          mostUsedApps(state.apps, loadLaunchCounts(context))
        }
      HomeScreenContent(
        apps = state.apps,
        homeResetSignal = homeResetSignal,
        userName = userName,
        mostUsedApps = mostUsed,
        onAppClick = { app ->
          val launched = launchApp(context, app)
          if (launched) {
            recordLaunch(context, app)
            launchRefresh++
          }
          launched
        },
        onOpenSettingsScreen = onOpenSettingsScreen,
        onSaveUserName = onSaveUserName,
        modifier = modifier,
      )
    }
    is MainScreenUiState.Error -> {
      Column(
        modifier = modifier
          .fillMaxSize()
          .statusBarsPadding()
          .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Text("Error loading apps: ${state.throwable.message}")
        SettingsButton(onOpenSettings = { openPhoneSettings(context) })
      }
    }
  }
}

@Composable
internal fun HomeScreenContent(
  apps: List<InstalledApp>,
  userName: String = "",
  mostUsedApps: List<InstalledApp> = emptyList(),
  onAppClick: (InstalledApp) -> Boolean,
  onOpenSettingsScreen: () -> Unit,
  onSaveUserName: (String) -> Unit = {},
  modifier: Modifier = Modifier,
  homeResetSignal: Int = 0,
) {
  var showNameDialog by rememberSaveable { mutableStateOf(false) }
  var nameDraft by rememberSaveable(userName, showNameDialog) { mutableStateOf(userName) }
  var searchOpen by rememberSaveable { mutableStateOf(false) }
  var query by rememberSaveable { mutableStateOf("") }
  val closeSearch = {
    searchOpen = false
    query = ""
  }
  BackHandler(enabled = searchOpen) { closeSearch() }
  var dialOpen by rememberSaveable { mutableStateOf(false) }
  BackHandler(enabled = dialOpen) { dialOpen = false }
  LaunchedEffect(homeResetSignal) {
    if (homeResetSignal > 0) {
      searchOpen = false
      query = ""
      dialOpen = false
    }
  }
  val dialApps = remember(apps, mostUsedApps) { (mostUsedApps.ifEmpty { apps }).take(6) }
  val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
  // Keep the whole handle (and the dial's west tile) clear of the navigation
  // bar even in gesture-nav mode, where the reported inset undershoots the
  // visible gesture strip height.
  val handleBottomPadding = maxOf(navigationBottom + 12.dp, 72.dp)
  val dialFocalBottomInset = maxOf(navigationBottom + 56.dp, 104.dp)

  Scaffold(
    modifier = modifier,
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    if (!searchOpen) {
    Box(modifier = Modifier.fillMaxSize()) {
      OrboCircleBackground()
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(horizontal = 20.dp)
          .pointerInput(Unit) {
            var totalDrag = 0f
            val threshold = 96.dp.toPx()
            detectVerticalDragGestures(
              onVerticalDrag = { change, amount ->
                totalDrag += amount
                change.consume()
              },
              onDragEnd = {
                // Open only as the gesture ends, so the rest of the swipe
                // cannot momentum-scroll the freshly opened results list.
                if (totalDrag < -threshold) searchOpen = true
                totalDrag = 0f
              },
              onDragCancel = { totalDrag = 0f },
            )
          },
      ) {
        Spacer(modifier = Modifier.height(24.dp))
        var now by remember { mutableStateOf(LocalDateTime.now()) }
        LaunchedEffect(Unit) {
          while (true) {
            kotlinx.coroutines.delay(30_000)
            now = LocalDateTime.now()
          }
        }
        val greetingBase =
          stringResource(
            when (now.hour) {
              in 0..11 -> R.string.greeting_morning
              in 12..17 -> R.string.greeting_afternoon
              else -> R.string.greeting_evening
            },
          )
        val greetingTitle =
          if (userName.isBlank()) greetingBase else "$greetingBase,"
        val editNameDescription =
          stringResource(
            if (userName.isBlank()) R.string.set_greeting_name else R.string.edit_greeting_name,
          )
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.Top,
        ) {
          Column(
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 48.dp)
              .clickable { showNameDialog = true },
          ) {
            Text(
              text = greetingTitle,
              style = MaterialTheme.typography.headlineLarge,
            )
            if (userName.isNotBlank()) {
              Text(
                text = userName,
                style = MaterialTheme.typography.headlineLarge,
              )
            }
          }
          SettingsGearButton(onClick = onOpenSettingsScreen)
        }
        Text(
          text = remember(now) {
            now.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
          },
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (userName.isBlank()) {
          Text(
            text = stringResource(R.string.greeting_name_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
              .clickable { showNameDialog = true }
              .heightIn(min = 48.dp)
              .padding(top = 2.dp),
          )
        }
        Spacer(modifier = Modifier.height(16.dp))

        CollapsedSearchBar(onClick = { searchOpen = true })
        Spacer(modifier = Modifier.weight(1f))

        Spacer(modifier = Modifier.height(8.dp))
        MostUsedRow(mostUsedApps = mostUsedApps, onAppClick = onAppClick)
        Spacer(modifier = Modifier.height(12.dp))
      }
      if (dialOpen) {
        DialOverlay(
          apps = dialApps,
          onAppClick = { app -> if (onAppClick(app)) dialOpen = false },
          onClose = { dialOpen = false },
          focalBottomInset = dialFocalBottomInset,
        )
      }
      DialHandle(
        open = dialOpen,
        onToggle = { dialOpen = !dialOpen },
        onDragOpen = { dialOpen = true },
        modifier = Modifier
          .align(Alignment.BottomEnd)
          .padding(bottom = handleBottomPadding),
      )
    }
    } else {
      Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        SearchContent(
          apps = apps,
          query = query,
          onQueryChange = { query = it },
          onClose = closeSearch,
          onAppClick = { app -> if (onAppClick(app)) closeSearch() },
        )
      }
    }
  }

  if (showNameDialog) {
    AlertDialog(
      onDismissRequest = { showNameDialog = false },
      title = { Text(stringResource(R.string.greeting_name_title)) },
      text = {
        OutlinedTextField(
          value = nameDraft,
          onValueChange = { nameDraft = it },
          label = { Text(stringResource(R.string.greeting_name_label)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            onSaveUserName(nameDraft.trim())
            showNameDialog = false
          },
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(
            stringResource(R.string.greeting_name_save),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      },
      dismissButton = {
        TextButton(
          onClick = { showNameDialog = false },
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(
            stringResource(R.string.greeting_name_cancel),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      },
    )
  }
}

/** Large cropped coral circles behind the content, per the design mockups. */
@Composable
private fun OrboCircleBackground() {
  val secondaryColor = MaterialTheme.colorScheme.surfaceContainerHigh
  Canvas(modifier = Modifier.fillMaxSize()) {
    drawCircle(
      color = OrboCoral,
      radius = 230.dp.toPx(),
      center = Offset(x = size.width - 24.dp.toPx(), y = 430.dp.toPx()),
    )
    drawCircle(
      color = secondaryColor,
      radius = 200.dp.toPx(),
      center = Offset(x = size.width + 70.dp.toPx(), y = 580.dp.toPx()),
    )
  }
}

@Composable
private fun CollapsedSearchBar(onClick: () -> Unit) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 56.dp)
      .clip(RoundedCornerShape(8.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .clickable(onClick = onClick)
      .padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    SearchGlyph(modifier = Modifier.size(20.dp))
    Spacer(modifier = Modifier.width(12.dp))
    Text(
      text = stringResource(R.string.search_hint),
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.weight(1f),
    )
    ChevronUpGlyph(modifier = Modifier.size(20.dp))
  }
}

@Composable
private fun SearchContent(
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
  val listState = rememberLazyListState()
  LaunchedEffect(Unit) {
    // The opening swipe can momentum-scroll the fresh list; start at the top
    // once that gesture has ended.
    kotlinx.coroutines.delay(350)
    if (filtered.isNotEmpty()) listState.scrollToItem(0)
  }
  LaunchedEffect(Unit) { focusRequester.requestFocus() }
  val launchFirst = { filtered.firstOrNull()?.let(onAppClick) }
  val entryDuration = orboDurationMs(200)
  val entryProgress = remember { Animatable(0f) }
  LaunchedEffect(Unit) { entryProgress.animateTo(1f, tween(entryDuration)) }

  Column(
    modifier = modifier
      .fillMaxSize()
      .graphicsLayer {
        alpha = entryProgress.value
        translationY = (1f - entryProgress.value) * 24.dp.toPx()
      }
      .imePadding()
      .padding(horizontal = 20.dp),
  ) {
    Spacer(modifier = Modifier.height(16.dp))
    Box(
      modifier = Modifier.pointerInput(Unit) {
        var totalDrag = 0f
        val threshold = 96.dp.toPx()
        detectVerticalDragGestures(
          onVerticalDrag = { change, amount ->
            totalDrag += amount
            change.consume()
          },
          onDragEnd = {
            if (totalDrag > threshold) onClose()
            totalDrag = 0f
          },
          onDragCancel = { totalDrag = 0f },
        )
      },
    ) {
      OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
          .fillMaxWidth()
          .focusRequester(focusRequester)
          .semantics { contentDescription = searchHintText },
        placeholder = { Text(searchHintText) },
        leadingIcon = { SearchGlyph(modifier = Modifier.size(20.dp)) },
        trailingIcon = {
          val description =
            stringResource(if (query.isEmpty()) R.string.search_close else R.string.search_clear)
          IconButton(
            onClick = { if (query.isEmpty()) onClose() else onQueryChange("") },
            modifier = Modifier.semantics { contentDescription = description },
          ) {
            CloseGlyph(modifier = Modifier.size(20.dp))
          }
        },
        singleLine = true,
        shape = RoundedCornerShape(8.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions =
          KeyboardActions(onSearch = { launchFirst() }, onDone = { launchFirst() }),
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedBorderColor = MaterialTheme.colorScheme.onBackground,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
          ),
      )
    }
    Spacer(modifier = Modifier.height(12.dp))

    if (filtered.isEmpty()) {
      if (query.isBlank()) {
        Text(
          text = stringResource(R.string.no_apps_found),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
          contentAlignment = Alignment.Center,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
              text = stringResource(R.string.search_no_results, query),
              style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
              text = stringResource(R.string.search_no_results_hint),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    } else {
      LazyColumn(
        state = listState,
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        items(filtered, key = { "${it.packageName}/${it.className}" }) { app ->
          AppRow(app = app, onClick = { onAppClick(app) })
        }
      }
    }
  }
}

@Composable
private fun SearchGlyph(modifier: Modifier = Modifier) {
  val color = MaterialTheme.colorScheme.onSurfaceVariant
  Canvas(modifier = modifier) {
    val stroke = 2.dp.toPx()
    drawCircle(
      color = color,
      radius = size.minDimension * 0.30f,
      center = Offset(size.width * 0.42f, size.height * 0.42f),
      style = Stroke(stroke),
    )
    drawLine(
      color = color,
      start = Offset(size.width * 0.62f, size.height * 0.62f),
      end = Offset(size.width * 0.88f, size.height * 0.88f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
  }
}

@Composable
private fun ChevronUpGlyph(modifier: Modifier = Modifier) {
  val color = MaterialTheme.colorScheme.onSurfaceVariant
  Canvas(modifier = modifier) {
    val stroke = 2.dp.toPx()
    drawLine(
      color = color,
      start = Offset(size.width * 0.18f, size.height * 0.68f),
      end = Offset(size.width * 0.50f, size.height * 0.32f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
    drawLine(
      color = color,
      start = Offset(size.width * 0.50f, size.height * 0.32f),
      end = Offset(size.width * 0.82f, size.height * 0.68f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
  }
}

@Composable
private fun CloseGlyph(modifier: Modifier = Modifier) {
  val color = MaterialTheme.colorScheme.onSurfaceVariant
  Canvas(modifier = modifier) {
    val stroke = 2.dp.toPx()
    drawLine(
      color = color,
      start = Offset(size.width * 0.22f, size.height * 0.22f),
      end = Offset(size.width * 0.78f, size.height * 0.78f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
    drawLine(
      color = color,
      start = Offset(size.width * 0.78f, size.height * 0.22f),
      end = Offset(size.width * 0.22f, size.height * 0.78f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
  }
}

@Composable
private fun DialOverlay(
  apps: List<InstalledApp>,
  onAppClick: (InstalledApp) -> Unit,
  onClose: () -> Unit,
  focalBottomInset: Dp = 56.dp,
) {
  val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  val tileDuration = orboDurationMs(200)
  val closeDescription = stringResource(R.string.app_dial_close_desc)
  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.35f))
        .semantics { contentDescription = closeDescription }
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = null,
          onClick = onClose,
        ),
    )
    apps.forEachIndexed { index, app ->
      val fraction = if (apps.size == 1) 0.5f else index.toFloat() / (apps.size - 1)
      val angleRad = Math.toRadians(180.0 + 90.0 * fraction.toDouble())
      val radiusDp =
        minOf(190f, (maxHeight - focalBottomInset - 28.dp).value).coerceAtLeast(110f)
      val dxDp = radiusDp * kotlin.math.cos(angleRad).toFloat() - 16f
      val dyDp = radiusDp * kotlin.math.sin(angleRad).toFloat() - focalBottomInset.value + 28f
      val tileProgress = remember(index) { Animatable(0f) }
      LaunchedEffect(index) {
        tileProgress.animateTo(
          1f,
          tween(
            durationMillis = tileDuration,
            delayMillis = if (tileDuration == 0) 0 else index * 40,
          ),
        )
      }
      Box(
        modifier = Modifier
          .align(Alignment.BottomEnd)
          .offset(x = dxDp.dp, y = dyDp.dp)
          .graphicsLayer {
            val p = tileProgress.value
            scaleX = 0.7f + 0.3f * p
            scaleY = 0.7f + 0.3f * p
            alpha = p
          }
          .size(56.dp)
          .clip(RoundedCornerShape(8.dp))
          .background(
            color = if (dark) MaterialTheme.colorScheme.surfaceContainerHigh else OrboBlack,
          )
          .semantics { contentDescription = app.label }
          .clickable { onAppClick(app) },
        contentAlignment = Alignment.Center,
      ) {
        AppIcon(app = app, modifier = Modifier.size(40.dp))
      }
    }
  }
}

@Composable
private fun DialHandle(
  open: Boolean,
  onToggle: () -> Unit,
  onDragOpen: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val description =
    stringResource(if (open) R.string.app_dial_close_desc else R.string.app_dial_open_desc)
  Box(
    modifier = modifier
      .size(88.dp)
      .semantics(mergeDescendants = true) { contentDescription = description }
      .clickable(onClick = onToggle)
      .pointerInput(Unit) {
        var totalX = 0f
        var totalY = 0f
        val threshold = 48.dp.toPx()
        detectDragGestures(
          onDrag = { change, amount ->
            totalX += amount.x
            totalY += amount.y
            change.consume()
          },
          onDragEnd = {
            // Open only on an up-left drag: a horizontal edge swipe (system
            // Back) has no upward component and cannot trigger the dial.
            if (totalY < -threshold && totalX < 0f) onDragOpen()
            totalX = 0f
            totalY = 0f
          },
          onDragCancel = {
            totalX = 0f
            totalY = 0f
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
      listOf(195.0, 225.0, 255.0).forEach { degrees ->
        val rad = Math.toRadians(degrees)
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

@Composable
private fun MostUsedRow(
  mostUsedApps: List<InstalledApp>,
  onAppClick: (InstalledApp) -> Boolean,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    Text(
      text = stringResource(R.string.most_used),
      style = MaterialTheme.typography.titleMedium,
    )
    Spacer(modifier = Modifier.height(8.dp))
    if (mostUsedApps.isEmpty()) {
      Text(
        text = stringResource(R.string.most_used_empty),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    } else {
      BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val tileSize = ((maxWidth - 36.dp) / 4f).coerceIn(56.dp, 72.dp)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          mostUsedApps.take(4).forEach { app ->
            MostUsedTile(
              app = app,
              onClick = { onAppClick(app) },
              modifier = Modifier.width(tileSize),
              tileSize = tileSize,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun MostUsedTile(
  app: InstalledApp,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  tileSize: Dp = 72.dp,
) {
  val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  Column(
    modifier = modifier
      .clip(RoundedCornerShape(8.dp))
      .clickable(onClick = onClick)
      .padding(vertical = 4.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Box(
      modifier = Modifier
        .size(tileSize)
        .clip(RoundedCornerShape(8.dp))
        .background(
          color = if (dark) MaterialTheme.colorScheme.surfaceContainerHigh else OrboBlack,
        ),
      contentAlignment = Alignment.Center,
    ) {
      AppIcon(app = app, modifier = Modifier.size(48.dp))
    }
    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = app.label,
      style = MaterialTheme.typography.bodySmall,
      fontWeight = FontWeight.SemiBold,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth(),
    )
  }
}

@Composable
private fun SettingsGearButton(onClick: () -> Unit) {
  val color = MaterialTheme.colorScheme.onSurfaceVariant
  val description = stringResource(R.string.settings_open_desc)
  Box(
    modifier = Modifier
      .size(48.dp)
      .clip(RoundedCornerShape(8.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .semantics { contentDescription = description }
      .clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.size(24.dp)) {
      val stroke = 2.dp.toPx()
      val center = Offset(size.width / 2, size.height / 2)
      for (i in 0 until 8) {
        val rad = Math.toRadians(i * 45.0)
        val cos = kotlin.math.cos(rad).toFloat()
        val sin = kotlin.math.sin(rad).toFloat()
        drawLine(
          color = color,
          start = Offset(center.x + size.minDimension * 0.30f * cos, center.y + size.minDimension * 0.30f * sin),
          end = Offset(center.x + size.minDimension * 0.46f * cos, center.y + size.minDimension * 0.46f * sin),
          strokeWidth = stroke,
          cap = StrokeCap.Round,
        )
      }
      drawCircle(
        color = color,
        radius = size.minDimension * 0.28f,
        center = center,
        style = Stroke(stroke),
      )
      drawCircle(color = color, radius = size.minDimension * 0.08f, center = center)
    }
  }
}

@Composable
private fun SettingsButton(onOpenSettings: () -> Unit, endPadding: Dp = 0.dp) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(end = endPadding),
    horizontalArrangement = Arrangement.End,
  ) {
    TextButton(
      onClick = onOpenSettings,
      modifier = Modifier.heightIn(min = 48.dp),
    ) {
      Text(
        stringResource(R.string.open_phone_settings),
        color = MaterialTheme.colorScheme.onBackground,
      )
    }
  }
}

@Composable
private fun AppRow(app: InstalledApp, onClick: () -> Unit) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 48.dp)
      .clip(RoundedCornerShape(8.dp))
      .clickable(onClick = onClick)
      .padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    AppIcon(app = app, modifier = Modifier.size(40.dp))
    Spacer(modifier = Modifier.width(12.dp))
    Text(
      text = app.label,
      style = MaterialTheme.typography.titleMedium,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f),
    )
  }
}

@Composable
private fun AppIcon(app: InstalledApp, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val icon by
    produceState<ImageBitmap?>(
      initialValue = null,
      key1 = app.packageName,
      key2 = app.className,
    ) {
      value =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
          loadAppIcon(context.applicationContext, app)
        }
    }
  val currentIcon = icon
  if (currentIcon != null) {
    Image(
      bitmap = currentIcon,
      contentDescription = null,
      modifier = modifier.clip(RoundedCornerShape(8.dp)),
    )
  } else {
    Box(
      modifier = modifier
        .clip(RoundedCornerShape(8.dp))
        .background(MaterialTheme.colorScheme.primary),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = app.label.firstOrUpperCase(),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onPrimary,
        fontWeight = FontWeight.Bold,
      )
    }
  }
}

private fun String.firstOrUpperCase(): String =
  firstOrNull()?.uppercaseChar()?.toString() ?: "?"

private fun loadAppIcon(context: Context, app: InstalledApp): ImageBitmap? {
  return try {
    val drawable =
      context.packageManager.getActivityIcon(
        ComponentName(app.packageName, app.className),
      ) ?: return null
    val sizePx = 96
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, sizePx, sizePx)
    drawable.draw(canvas)
    bitmap.asImageBitmap()
  } catch (e: Exception) {
    null
  }
}

private fun launchApp(context: Context, app: InstalledApp): Boolean {
  return try {
    val intent =
      Intent().apply {
        component = ComponentName(app.packageName, app.className)
        action = Intent.ACTION_MAIN
        addCategory(Intent.CATEGORY_LAUNCHER)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
      }
    context.startActivity(intent)
    true
  } catch (e: Exception) {
    Toast.makeText(context, context.getString(R.string.could_not_open_app, app.label), Toast.LENGTH_SHORT)
      .show()
    false
  }
}

fun openPhoneSettings(context: Context) {
  try {
    context.startActivity(Intent(Settings.ACTION_SETTINGS))
  } catch (e: Exception) {
    Toast.makeText(context, R.string.could_not_open_settings, Toast.LENGTH_SHORT).show()
  }
}

private val previewApps =
  listOf(
    InstalledApp("Browser", "com.example.browser", ".BrowserActivity"),
    InstalledApp("Messages", "com.example.messages", ".MessagesActivity"),
    InstalledApp("Settings", "com.android.settings", ".Settings"),
  )

@Preview(name = "Light", showBackground = true, showSystemUi = true)
@Composable
fun MainScreenLightPreview() {
  OrboTheme(darkTheme = false) {
    HomeScreenContent(
      apps = previewApps,
      userName = "Jojin",
      mostUsedApps = previewApps,
      onAppClick = { false },
      onOpenSettingsScreen = {},
    )
  }
}

@Preview(
  name = "Dark",
  showBackground = true,
  showSystemUi = true,
  uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun MainScreenDarkPreview() {
  OrboTheme(darkTheme = true) {
    HomeScreenContent(
      apps = previewApps,
      userName = "Jojin",
      mostUsedApps = previewApps,
      onAppClick = { false },
      onOpenSettingsScreen = {},
    )
  }
}
