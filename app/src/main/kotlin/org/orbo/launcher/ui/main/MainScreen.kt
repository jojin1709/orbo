package org.orbo.launcher.ui.main

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.orbo.designkit.theme.OrboBlack
import org.orbo.designkit.theme.OrboCoral
import org.orbo.designkit.theme.OrboTheme
import org.orbo.designkit.theme.orboAnimationsEnabled
import org.orbo.designkit.theme.orboDurationMs
import org.orbo.designkit.ui.OrboCircleBackground
import org.orbo.launcher.R
import org.orbo.launcher.data.DefaultLauncherAppRepository
import org.orbo.launcher.data.InstalledApp
import org.orbo.launcher.data.loadLaunchCounts
import org.orbo.launcher.data.mostUsedApps
import org.orbo.launcher.data.recordLaunch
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
        modifier =
          modifier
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
  var dialOpen by rememberSaveable { mutableStateOf(false) }
  var enteredOnce by rememberSaveable { mutableStateOf(false) }
  val focusManager = LocalFocusManager.current
  val keyboard = LocalSoftwareKeyboardController.current
  val closeSearch = {
    focusManager.clearFocus()
    keyboard?.hide()
    searchOpen = false
    query = ""
  }
  BackHandler(enabled = searchOpen) { closeSearch() }
  BackHandler(enabled = dialOpen) { dialOpen = false }
  LaunchedEffect(homeResetSignal) {
    if (homeResetSignal > 0) {
      focusManager.clearFocus()
      keyboard?.hide()
      searchOpen = false
      query = ""
      dialOpen = false
    }
  }
  val dialItems = remember(apps, mostUsedApps) { dialApps(apps, mostUsedApps, limit = 6) }
  val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
  // Keep the whole handle (and the dial's west tile) clear of the navigation
  // bar even in gesture-nav mode, where the reported inset undershoots the
  // visible gesture strip height.
  val handleBottomPadding = maxOf(navigationBottom + 12.dp, 72.dp)
  val dialFocalBottomInset = maxOf(navigationBottom + 56.dp, 104.dp)
  val transitionDuration = orboDurationMs(240)

  Scaffold(
    modifier = modifier,
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    AnimatedContent(
      targetState = searchOpen,
      transitionSpec = {
        val enter =
          fadeIn(tween(transitionDuration)) +
            slideInVertically(tween(transitionDuration)) { h -> (h * 0.16f).toInt() }
        val exit =
          fadeOut(tween(transitionDuration)) +
            slideOutVertically(tween(transitionDuration)) { h -> -(h * 0.05f).toInt() } +
            scaleOut(tween(transitionDuration), targetScale = 0.97f)
        val backEnter =
          fadeIn(tween(transitionDuration)) +
            slideInVertically(tween(transitionDuration)) { h -> -(h * 0.05f).toInt() } +
            scaleIn(tween(transitionDuration), initialScale = 0.97f)
        val backExit =
          fadeOut(tween(transitionDuration)) +
            slideOutVertically(tween(transitionDuration)) { h -> (h * 0.16f).toInt() }
        if (targetState) enter togetherWith exit else backEnter togetherWith backExit
      },
      label = "homeSearch",
    ) { showingSearch ->
      if (showingSearch) {
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
          SearchContent(
            apps = apps,
            query = query,
            onQueryChange = { query = it },
            onClose = closeSearch,
            onAppClick = { app -> if (onAppClick(app)) closeSearch() },
          )
        }
      } else {
        HomeBody(
          dialApps = dialItems,
          userName = userName,
          mostUsedApps = mostUsedApps,
          innerPadding = innerPadding,
          dialOpen = dialOpen,
          onDialOpenChange = { dialOpen = it },
          dialFocalBottomInset = dialFocalBottomInset,
          handleBottomPadding = handleBottomPadding,
          onOpenSettingsScreen = onOpenSettingsScreen,
          onOpenNameDialog = { showNameDialog = true },
          onAppClick = { app ->
            if (onAppClick(app) && dialOpen) dialOpen = false
          },
          onOpenSearch = {
            // Search never starts with focus, so no keyboard appears on entry.
            focusManager.clearFocus()
            searchOpen = true
          },
          playEntrance = !enteredOnce,
        )
      }
    }
  }
  LaunchedEffect(Unit) { enteredOnce = true }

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

@Composable
private fun HomeBody(
  dialApps: List<InstalledApp>,
  userName: String,
  mostUsedApps: List<InstalledApp>,
  innerPadding: PaddingValues,
  dialOpen: Boolean,
  onDialOpenChange: (Boolean) -> Unit,
  dialFocalBottomInset: Dp,
  handleBottomPadding: Dp,
  onOpenSettingsScreen: () -> Unit,
  onOpenNameDialog: () -> Unit,
  onAppClick: (InstalledApp) -> Unit,
  onOpenSearch: () -> Unit,
  playEntrance: Boolean,
) {
  val scope = rememberCoroutineScope()
  val dragLift = remember { Animatable(0f) }
  val motion = orboAnimationsEnabled()
  val currentOpenSearch by rememberUpdatedState(onOpenSearch)
  Box(modifier = Modifier.fillMaxSize()) {
    OrboCircleBackground()
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(horizontal = 20.dp)
          .graphicsLayer {
            translationY = dragLift.value
            val p = (-dragLift.value / 140.dp.toPx()).coerceIn(0f, 1f)
            alpha = 1f - 0.18f * p
          }
          .pointerInput(Unit) {
            var totalDrag = 0f
            val threshold = 96.dp.toPx()
            val maxLift = 72.dp.toPx()
            detectVerticalDragGestures(
              onVerticalDrag = { change, amount ->
                totalDrag += amount
                change.consume()
                val lift = (totalDrag * 0.35f).coerceIn(-maxLift, 0f)
                scope.launch(start = CoroutineStart.UNDISPATCHED) { dragLift.snapTo(lift) }
              },
              onDragEnd = {
                val open = totalDrag < -threshold
                totalDrag = 0f
                if (open) {
                  scope.launch(start = CoroutineStart.UNDISPATCHED) { dragLift.snapTo(0f) }
                  currentOpenSearch()
                } else {
                  scope.launch {
                    if (motion) {
                      dragLift.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                    } else {
                      dragLift.snapTo(0f)
                    }
                  }
                }
              },
              onDragCancel = {
                totalDrag = 0f
                scope.launch {
                  if (motion) dragLift.animateTo(0f, spring()) else dragLift.snapTo(0f)
                }
              },
            )
          }
          .testTag("homeContent"),
    ) {
      Spacer(Modifier.height(18.dp))
      var now by remember { mutableStateOf(LocalDateTime.now()) }
      LaunchedEffect(Unit) {
        while (true) {
          delay(30_000)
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
      val greetingTitle = if (userName.isBlank()) greetingBase else "$greetingBase,"
      val greetingInteraction = remember { MutableInteractionSource() }
      Column(
        modifier = Modifier.enterMotion(enabled = playEntrance, delayMs = 0, slideUpDp = 16),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          OrboMark(modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
          )
        }
        Spacer(Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.Top,
        ) {
          Column(
            modifier =
              Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .pressScale(greetingInteraction, pressedScale = 0.98f)
                .clip(RoundedCornerShape(8.dp))
                .clickable(
                  interactionSource = greetingInteraction,
                  indication = null,
                  onClick = onOpenNameDialog,
                ),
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
          val hintInteraction = remember { MutableInteractionSource() }
          Text(
            text = stringResource(R.string.greeting_name_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier =
              Modifier
                .clickable(
                  interactionSource = hintInteraction,
                  indication = null,
                  onClick = onOpenNameDialog,
                )
                .heightIn(min = 48.dp)
                .padding(top = 2.dp),
          )
        }
      }
      Spacer(Modifier.height(16.dp))
      CollapsedSearchBar(
        onClick = onOpenSearch,
        modifier = Modifier.enterMotion(enabled = playEntrance, delayMs = 55, slideUpDp = 18),
      )
      Spacer(Modifier.weight(1f))
      Spacer(Modifier.height(8.dp))
      MostUsedRow(
        mostUsedApps = mostUsedApps,
        onAppClick = onAppClick,
        playEntrance = playEntrance,
      )
      Spacer(Modifier.height(12.dp))
    }
    AnimatedVisibility(
      visible = dialOpen,
      enter = EnterTransition.None,
      exit = fadeOut(tween(orboDurationMs(140))),
    ) {
      DialOverlay(
        apps = dialApps,
        interactive = dialOpen,
        onAppClick = onAppClick,
        onClose = { onDialOpenChange(false) },
        focalBottomInset = dialFocalBottomInset,
      )
    }
    DialHandle(
      open = dialOpen,
      onToggle = { onDialOpenChange(!dialOpen) },
      onDragOpen = { onDialOpenChange(true) },
      modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = handleBottomPadding),
    )
  }
}

@Composable
private fun CollapsedSearchBar(onClick: () -> Unit, modifier: Modifier = Modifier) {
  val interactionSource = remember { MutableInteractionSource() }
  val bob: State<Float>? =
    if (orboAnimationsEnabled()) {
      val transition = rememberInfiniteTransition(label = "searchBarHint")
      transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
          ),
        label = "chevronBob",
      )
    } else {
      null
    }
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .pressScale(interactionSource, pressedScale = 0.98f)
        .clip(RoundedCornerShape(8.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant)
        .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
        .padding(start = 10.dp, end = 16.dp),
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
    Text(
      text = stringResource(R.string.search_hint),
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.weight(1f),
    )
    ChevronUpGlyph(
      modifier =
        Modifier
          .size(20.dp)
          .graphicsLayer { translationY = -2.dp.toPx() * (bob?.value ?: 0f) },
    )
  }
}

@Composable
private fun MostUsedRow(
  mostUsedApps: List<InstalledApp>,
  onAppClick: (InstalledApp) -> Unit,
  playEntrance: Boolean,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    Text(
      text = stringResource(R.string.most_used),
      style = MaterialTheme.typography.titleMedium,
      modifier = Modifier.enterMotion(enabled = playEntrance, delayMs = 100, slideUpDp = 14),
    )
    Spacer(Modifier.height(8.dp))
    if (mostUsedApps.isEmpty()) {
      Text(
        text = stringResource(R.string.most_used_empty),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
          Modifier
            .padding(end = 100.dp)
            .enterMotion(enabled = playEntrance, delayMs = 130, slideUpDp = 12),
      )
    } else {
      BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val tileSize = ((maxWidth - 36.dp) / 4f).coerceIn(56.dp, 72.dp)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          mostUsedApps.take(4).forEachIndexed { index, app ->
            MostUsedTile(
              app = app,
              onClick = { onAppClick(app) },
              modifier =
                Modifier
                  .width(tileSize)
                  .enterMotion(
                    enabled = playEntrance,
                    delayMs = 130 + index * 40,
                    slideUpDp = 14,
                  ),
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
  val interactionSource = remember { MutableInteractionSource() }
  Column(
    modifier =
      modifier
        .pressScale(interactionSource, pressedScale = 0.93f)
        .clip(RoundedCornerShape(8.dp))
        .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
        .padding(vertical = 4.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Box(
      modifier =
        Modifier
          .size(tileSize)
          .clip(RoundedCornerShape(8.dp))
          .background(
            color = if (dark) MaterialTheme.colorScheme.surfaceContainerHigh else OrboBlack,
          ),
      contentAlignment = Alignment.Center,
    ) {
      AppIcon(app = app, modifier = Modifier.size(48.dp))
    }
    Spacer(Modifier.height(6.dp))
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
  val description = stringResource(R.string.settings_open_desc)
  val interactionSource = remember { MutableInteractionSource() }
  Box(
    modifier =
      Modifier
        .size(48.dp)
        .pressScale(interactionSource, pressedScale = 0.9f)
        .clip(RoundedCornerShape(8.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant)
        .semantics { contentDescription = description }
        .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    SettingsGlyph(modifier = Modifier.size(24.dp))
  }
}

@Composable
private fun SettingsButton(onOpenSettings: () -> Unit, endPadding: Dp = 0.dp) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(end = endPadding),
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
internal fun AppIcon(app: InstalledApp, modifier: Modifier = Modifier) {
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
