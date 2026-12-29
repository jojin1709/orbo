pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("androidx.*")
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google {
      content {
        includeGroupByRegex("androidx.*")
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
      }
    }
    mavenCentral()
  }
}

plugins {
  id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "Orbo"

include(":design-kit")
include(":app")
include(":notes")
project(":notes").projectDir = file("apps/notes")
include(":files")
project(":files").projectDir = file("apps/files")
include(":gallery")
project(":gallery").projectDir = file("apps/gallery")
include(":dialer")
project(":dialer").projectDir = file("apps/dialer")
include(":messages")
project(":messages").projectDir = file("apps/messages")
include(":store")
project(":store").projectDir = file("apps/store")
include(":link")
project(":link").projectDir = file("apps/link")
