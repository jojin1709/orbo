package org.orbo.launcher.ui.main

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.orbo.launcher.R
import org.orbo.launcher.data.DefaultLauncherAppRepository
import org.orbo.launcher.data.InstalledApp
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
      HomeScreenContent(
        apps = state.apps,
        onAppClick = { app -> launchApp(context, app) },
        onOpenSettings = { openPhoneSettings(context) },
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
  onAppClick: (InstalledApp) -> Unit,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Scaffold(
    modifier = modifier,
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .padding(horizontal = 20.dp),
    ) {
      Spacer(modifier = Modifier.height(24.dp))
      val now = remember { LocalDateTime.now() }
      val greeting =
        stringResource(
          when (now.hour) {
            in 0..11 -> R.string.greeting_morning
            in 12..17 -> R.string.greeting_afternoon
            else -> R.string.greeting_evening
          },
        )
      Text(
        text = greeting,
        style = MaterialTheme.typography.headlineLarge,
      )
      Text(
        text = remember(now) {
          now.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
        },
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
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

      SettingsButton(onOpenSettings = onOpenSettings)
      Spacer(modifier = Modifier.height(16.dp))
    }
  }
}

@Composable
private fun SettingsButton(onOpenSettings: () -> Unit) {
  Button(
    onClick = onOpenSettings,
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 48.dp),
    shape = RoundedCornerShape(8.dp),
  ) {
    Text(stringResource(R.string.open_phone_settings))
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

private fun launchApp(context: Context, app: InstalledApp) {
  try {
    val intent =
      Intent().apply {
        component = ComponentName(app.packageName, app.className)
        action = Intent.ACTION_MAIN
        addCategory(Intent.CATEGORY_LAUNCHER)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
      }
    context.startActivity(intent)
  } catch (e: Exception) {
    Toast.makeText(context, context.getString(R.string.could_not_open_app, app.label), Toast.LENGTH_SHORT)
      .show()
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
    HomeScreenContent(previewApps, onAppClick = {}, onOpenSettings = {})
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
    HomeScreenContent(previewApps, onAppClick = {}, onOpenSettings = {})
  }
}
