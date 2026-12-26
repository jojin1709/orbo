package org.orbo.launcher.ui.settings

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.orbo.launcher.R
import org.orbo.launcher.data.ThemeMode
import org.orbo.launcher.ui.theme.OrboTheme

@Composable
fun SettingsScreen(
  themeMode: ThemeMode,
  onThemeModeChange: (ThemeMode) -> Unit,
  userName: String,
  onSaveUserName: (String) -> Unit,
  onResetMostUsed: () -> Unit,
  onOpenPhoneSettings: () -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var nameDraft by rememberSaveable(userName) { mutableStateOf(userName) }
  var resetDone by remember { mutableStateOf(false) }
  var showResetConfirm by remember { mutableStateOf(false) }
  var isDefaultHome by remember { mutableStateOf(isDefaultHomeApp(context)) }
  val roleLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
      isDefaultHome = isDefaultHomeApp(context)
    }

  Scaffold(
    modifier = modifier,
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .imePadding()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp),
    ) {
      Spacer(modifier = Modifier.height(16.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(
          onClick = onBack,
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text("‹", color = MaterialTheme.colorScheme.onBackground)
          Spacer(modifier = Modifier.size(4.dp))
          Text(
            stringResource(R.string.settings_back),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
        Spacer(modifier = Modifier.size(8.dp))
        Text(
          text = stringResource(R.string.settings_open_desc),
          style = MaterialTheme.typography.headlineMedium,
        )
      }

      Spacer(modifier = Modifier.height(24.dp))
      SectionTitle(stringResource(R.string.settings_theme))
      ThemeModeRow(
        label = stringResource(R.string.theme_system),
        selected = themeMode == ThemeMode.SYSTEM,
        onClick = { onThemeModeChange(ThemeMode.SYSTEM) },
      )
      ThemeModeRow(
        label = stringResource(R.string.theme_light),
        selected = themeMode == ThemeMode.LIGHT,
        onClick = { onThemeModeChange(ThemeMode.LIGHT) },
      )
      ThemeModeRow(
        label = stringResource(R.string.theme_dark),
        selected = themeMode == ThemeMode.DARK,
        onClick = { onThemeModeChange(ThemeMode.DARK) },
      )

      Spacer(modifier = Modifier.height(20.dp))
      SectionTitle(stringResource(R.string.greeting_name_title))
      Spacer(modifier = Modifier.height(8.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedTextField(
          value = nameDraft,
          onValueChange = { nameDraft = it },
          label = { Text(stringResource(R.string.greeting_name_label)) },
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.size(8.dp))
        Button(
          onClick = { onSaveUserName(nameDraft.trim()) },
          modifier = Modifier.heightIn(min = 48.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text(stringResource(R.string.greeting_name_save))
        }
      }

      Spacer(modifier = Modifier.height(20.dp))
      SectionTitle(stringResource(R.string.settings_default_home))
      Spacer(modifier = Modifier.height(8.dp))
      if (isDefaultHome) {
        Text(
          text = stringResource(R.string.settings_is_default_home),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        Button(
          onClick = { requestDefaultHome(context, roleLauncher::launch, onOpenPhoneSettings) },
          modifier = Modifier.heightIn(min = 48.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text(stringResource(R.string.settings_set_default_home))
        }
      }

      Spacer(modifier = Modifier.height(20.dp))
      SectionTitle(stringResource(R.string.most_used))
      Spacer(modifier = Modifier.height(8.dp))
      Button(
        onClick = { showResetConfirm = true },
        modifier = Modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(8.dp),
      ) {
        Text(stringResource(R.string.settings_reset_most_used))
      }
      if (resetDone) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = stringResource(R.string.settings_reset_done),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (showResetConfirm) {
        AlertDialog(
          onDismissRequest = { showResetConfirm = false },
          title = { Text(stringResource(R.string.settings_reset_confirm_title)) },
          text = { Text(stringResource(R.string.settings_reset_confirm_body)) },
          confirmButton = {
            TextButton(
              onClick = {
                onResetMostUsed()
                resetDone = true
                showResetConfirm = false
              },
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              Text(
                stringResource(R.string.settings_reset_confirm_action),
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
          },
          dismissButton = {
            TextButton(
              onClick = { showResetConfirm = false },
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

      Spacer(modifier = Modifier.height(20.dp))
      TextButton(
        onClick = onOpenPhoneSettings,
        modifier = Modifier.heightIn(min = 48.dp),
      ) {
        Text(
          stringResource(R.string.open_phone_settings),
          color = MaterialTheme.colorScheme.onBackground,
        )
      }

      Spacer(modifier = Modifier.height(20.dp))
      SectionTitle(stringResource(R.string.settings_about))
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = stringResource(
          R.string.settings_version,
          remember(context) { appVersionName(context) },
        ),
        style = MaterialTheme.typography.bodyLarge,
      )
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = stringResource(R.string.settings_about_body),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(modifier = Modifier.height(24.dp))
    }
  }
}

@Composable
private fun SectionTitle(text: String) {
  Text(
    text = text,
    style = MaterialTheme.typography.titleMedium,
    fontWeight = FontWeight.Bold,
  )
}

@Composable
private fun ThemeModeRow(label: String, selected: Boolean, onClick: () -> Unit) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 48.dp)
      .semantics {
        role = Role.RadioButton
        this.selected = selected
      }
      .clickable(onClick = onClick),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    RadioButton(
      selected = selected,
      onClick = null,
      colors =
        RadioButtonDefaults.colors(
          selectedColor = MaterialTheme.colorScheme.onBackground,
          unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
    Spacer(modifier = Modifier.size(8.dp))
    Text(text = label, style = MaterialTheme.typography.bodyLarge)
  }
}

private fun isDefaultHomeApp(context: Context): Boolean {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
  val roleManager = context.getSystemService(RoleManager::class.java) ?: return false
  return roleManager.isRoleAvailable(RoleManager.ROLE_HOME) &&
    roleManager.isRoleHeld(RoleManager.ROLE_HOME)
}

private fun requestDefaultHome(
  context: Context,
  launch: (Intent) -> Unit,
  onOpenPhoneSettings: () -> Unit,
) {
  try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val roleManager = context.getSystemService(RoleManager::class.java)
      if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_HOME)) {
        launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME))
        return
      }
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
      return
    }
    onOpenPhoneSettings()
  } catch (e: Exception) {
    onOpenPhoneSettings()
  }
}

private fun appVersionName(context: Context): String =
  try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
  } catch (e: Exception) {
    "1.0"
  }

@Preview(name = "SettingsLight", showBackground = true, showSystemUi = true)
@Composable
private fun SettingsLightPreview() {
  OrboTheme(darkTheme = false) {
    SettingsScreen(
      themeMode = ThemeMode.SYSTEM,
      onThemeModeChange = {},
      userName = "Jojin",
      onSaveUserName = {},
      onResetMostUsed = {},
      onOpenPhoneSettings = {},
      onBack = {},
    )
  }
}

@Preview(name = "SettingsDark", showBackground = true, showSystemUi = true)
@Composable
private fun SettingsDarkPreview() {
  OrboTheme(darkTheme = true) {
    SettingsScreen(
      themeMode = ThemeMode.DARK,
      onThemeModeChange = {},
      userName = "Jojin",
      onSaveUserName = {},
      onResetMostUsed = {},
      onOpenPhoneSettings = {},
      onBack = {},
    )
  }
}
