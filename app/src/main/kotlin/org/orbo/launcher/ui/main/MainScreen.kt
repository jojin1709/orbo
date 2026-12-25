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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.orbo.launcher.R
import org.orbo.launcher.data.DefaultLauncherAppRepository
import org.orbo.launcher.data.InstalledApp
import org.orbo.launcher.data.loadLaunchCounts
import org.orbo.launcher.data.loadUserName
import org.orbo.launcher.data.mostUsedApps
import org.orbo.launcher.data.recordLaunch
import org.orbo.launcher.data.saveUserName
import org.orbo.launcher.ui.theme.OrboBlack
import org.orbo.launcher.ui.theme.OrboCoral
import org.orbo.launcher.ui.theme.OrboDarkCard
import org.orbo.launcher.ui.theme.OrboLightSurfaceHighest
import org.orbo.launcher.ui.theme.OrboTheme
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun MainScreen(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val viewModel: MainScreenViewModel =
    viewModel {
      MainScreenViewModel(DefaultLauncherAppRepository(context.applicationContext))
    }
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var userName by remember { mutableStateOf(loadUserName(context)) }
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
        remember(state.apps, launchRefresh) {
          mostUsedApps(state.apps, loadLaunchCounts(context))
        }
      HomeScreenContent(
        apps = state.apps,
        userName = userName,
        mostUsedApps = mostUsed,
        onAppClick = { app ->
          if (launchApp(context, app)) {
            recordLaunch(context, app)
            launchRefresh++
          }
        },
        onOpenSettings = { openPhoneSettings(context) },
        onSaveUserName = { name ->
          saveUserName(context, name)
          userName = loadUserName(context)
        },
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
  onAppClick: (InstalledApp) -> Unit,
  onOpenSettings: () -> Unit,
  onSaveUserName: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var showNameDialog by rememberSaveable { mutableStateOf(false) }
  var nameDraft by rememberSaveable(userName, showNameDialog) { mutableStateOf(userName) }

  Scaffold(
    modifier = modifier,
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    Box(modifier = Modifier.fillMaxSize()) {
      OrboCircleBackground()
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(horizontal = 20.dp),
      ) {
        Spacer(modifier = Modifier.height(24.dp))
        val now = remember { LocalDateTime.now() }
        val greetingBase =
          stringResource(
            when (now.hour) {
              in 0..11 -> R.string.greeting_morning
              in 12..17 -> R.string.greeting_afternoon
              else -> R.string.greeting_evening
            },
          )
        val greeting =
          if (userName.isBlank()) greetingBase else "$greetingBase, $userName"
        val editNameDescription =
          stringResource(
            if (userName.isBlank()) R.string.set_greeting_name else R.string.edit_greeting_name,
          )
        Text(
          text = greeting,
          style = MaterialTheme.typography.headlineLarge,
          modifier = Modifier
            .semantics { contentDescription = editNameDescription }
            .clickable { showNameDialog = true },
        )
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
              .semantics { contentDescription = editNameDescription }
              .clickable { showNameDialog = true }
              .padding(top = 2.dp),
          )
        }
        Spacer(modifier = Modifier.height(16.dp))

        if (apps.isEmpty()) {
          Text(
            text = stringResource(R.string.no_apps_found),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          LazyColumn(
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            items(apps, key = { "${it.packageName}/${it.className}" }) { app ->
              AppRow(app = app, onClick = { onAppClick(app) })
            }
          }
        }

        Spacer(modifier = Modifier.height(8.dp))
        MostUsedRow(mostUsedApps = mostUsedApps, onAppClick = onAppClick)
        SettingsButton(onOpenSettings = onOpenSettings)
        Spacer(modifier = Modifier.height(12.dp))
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
        ) {
          Text(stringResource(R.string.greeting_name_save))
        }
      },
      dismissButton = {
        TextButton(onClick = { showNameDialog = false }) {
          Text(stringResource(R.string.greeting_name_cancel))
        }
      },
    )
  }
}

/** Large cropped coral circles behind the content, per the design mockups. */
@Composable
private fun OrboCircleBackground() {
  val dark = isSystemInDarkTheme()
  Canvas(modifier = Modifier.fillMaxSize()) {
    drawCircle(
      color = OrboCoral,
      radius = 230.dp.toPx(),
      center = Offset(x = size.width - 24.dp.toPx(), y = 330.dp.toPx()),
    )
    drawCircle(
      color = if (dark) OrboDarkCard else OrboLightSurfaceHighest,
      radius = 200.dp.toPx(),
      center = Offset(x = size.width + 70.dp.toPx(), y = 580.dp.toPx()),
    )
  }
}

@Composable
private fun MostUsedRow(
  mostUsedApps: List<InstalledApp>,
  onAppClick: (InstalledApp) -> Unit,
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
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        mostUsedApps.take(4).forEach { app ->
          MostUsedTile(
            app = app,
            onClick = { onAppClick(app) },
            modifier = Modifier.width(72.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun MostUsedTile(app: InstalledApp, onClick: () -> Unit, modifier: Modifier = Modifier) {
  val dark = isSystemInDarkTheme()
  Column(
    modifier = modifier
      .clip(RoundedCornerShape(8.dp))
      .clickable(onClick = onClick)
      .padding(vertical = 4.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Box(
      modifier = Modifier
        .size(72.dp)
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
private fun SettingsButton(onOpenSettings: () -> Unit) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.End,
  ) {
    TextButton(
      onClick = onOpenSettings,
      modifier = Modifier.heightIn(min = 48.dp),
    ) {
      Text(stringResource(R.string.open_phone_settings))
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
  val icon =
    remember(app.packageName, app.className) { loadAppIcon(context, app) }
  if (icon != null) {
    Image(
      bitmap = icon,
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

private fun openPhoneSettings(context: Context) {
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
      onAppClick = {},
      onOpenSettings = {},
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
      onAppClick = {},
      onOpenSettings = {},
    )
  }
}
