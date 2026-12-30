import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.GradleException
import java.io.File

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.compose.compiler) apply false
  alias(libs.plugins.kotlin.serialization) apply false
  alias(libs.plugins.ksp) apply false
}

// Offline release signing: enabled only when BOTH env vars are set. Keys stay
// outside this repository (create them with os/vendor-orbo/init-release-keys.ps1).
// With neither set, release builds stay unsigned and debug builds use the
// standard debug signing config.
val orboKeystorePath = providers.environmentVariable("ORBO_KEYSTORE_PATH").orNull
    ?.takeIf { it.isNotBlank() }
val orboKeystorePass = providers.environmentVariable("ORBO_KEYSTORE_PASS").orNull
    ?.takeIf { it.isNotEmpty() }
if ((orboKeystorePath == null) != (orboKeystorePass == null)) {
  throw GradleException(
    "Set both ORBO_KEYSTORE_PATH and ORBO_KEYSTORE_PASS to sign release APKs, " +
      "or set neither to keep release builds unsigned."
  )
}
val orboKeyAlias = providers.environmentVariable("ORBO_KEY_ALIAS").orNull
  ?.trim()?.takeIf { it.isNotEmpty() } ?: "orbo-release"
val orboKeyPassword = providers.environmentVariable("ORBO_KEY_PASSWORD").orNull
  ?.takeIf { it.isNotEmpty() } ?: orboKeystorePass
val orboRepoDir = rootProject.projectDir

subprojects {
  plugins.withId("com.android.application") {
    extensions.configure<ApplicationExtension> {
      if (orboKeystorePath != null && orboKeystorePass != null) {
        signingConfigs {
          create("release") {
            val configured = File(orboKeystorePath)
            storeFile = if (configured.isAbsolute) configured else File(orboRepoDir, orboKeystorePath)
            storePassword = orboKeystorePass
            keyAlias = orboKeyAlias
            keyPassword = orboKeyPassword
          }
        }
        buildTypes {
          getByName("release") {
            signingConfig = signingConfigs.getByName("release")
          }
        }
      }
    }
  }
}
