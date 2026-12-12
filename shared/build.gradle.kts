plugins {
  alias(libs.plugins.kotlin.multiplatform)
  alias(libs.plugins.android.kmp.library)
  alias(libs.plugins.compose.multiplatform)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.sqldelight)
}

kotlin {
  android {
    namespace = "com.aimit.shared"
    compileSdk = 36
    minSdk = 24
  }

  jvm("desktop")

  sourceSets {
    val desktopMain by getting

    commonMain.dependencies {
      implementation(compose.runtime)
      implementation(compose.foundation)
      implementation(compose.material3)
      implementation(compose.materialIconsExtended)
      implementation(compose.ui)
      implementation(libs.kotlinx.coroutines.core)
      implementation(libs.sqldelight.runtime)
      implementation(libs.sqldelight.coroutines.extensions)
      implementation(libs.kotlinx.serialization.json)
      implementation(libs.ktor.client.core)
      implementation(libs.ktor.client.content.negotiation)
      implementation(libs.ktor.serialization.kotlinx.json)
      implementation(libs.ktor.client.logging)
      implementation(libs.ktor.client.websockets)
    }

    androidMain.dependencies {
      implementation(libs.kotlinx.coroutines.android)
      implementation(libs.sqldelight.android.driver)
      implementation(libs.ktor.client.okhttp)
    }

    desktopMain.dependencies {
      implementation(compose.desktop.currentOs)
      implementation(libs.kotlinx.coroutines.swing)
      implementation(libs.sqldelight.sqlite.driver)
      implementation(libs.ktor.client.okhttp)
    }

    val desktopTest by getting {
      dependencies {
        implementation(libs.junit)
        implementation(libs.ktor.client.mock)
      }
    }
  }
}

sqldelight {
  databases {
    create("AimitDatabase") {
      packageName.set("com.aimit.db")
    }
  }
}
