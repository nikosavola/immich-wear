import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  // kotlin.android removed: AGP 9 built-in Kotlin (version pinned in the root buildscript
  // classpath).
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.kover)
}

// Kept identical to :wear/build.gradle.kts's copy of this block - both apps must sign with the
// same key for the Wear OS Data Layer to route messages between them at all. See that file for
// the full explanation and keystore.properties.example for the properties this reads.
val keystoreProps =
  Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.exists()) propsFile.inputStream().use { load(it) }
  }

val javaVersion = property("javaVersion").toString().toInt()

fun keystoreProp(key: String): String? = keystoreProps.getProperty(key) ?: System.getenv(key)

android {
  namespace = "fi.nikosavola.immichwear"
  compileSdk { version = release(37) { minorApiLevel = 2 } }

  defaultConfig {
    // Must exactly match :wear's applicationId - the Wear OS Data Layer API (MessageClient) only
    // delivers between apps with the same package name and signing key, regardless of which
    // physical device (phone or watch) each is installed on. See PhoneLoginContract.kt.
    applicationId = "fi.nikosavola.immichwear"
    minSdk = 26
    // Not 37: Android 17 then blocks servers on the home network until the user allows them.
    targetSdk = 36
    // See gradle.properties - kept distinct from :wear's versionCode via that module's +1000
    // offset.
    versionCode = property("releaseNumber").toString().toInt()
    versionName = "0.1.9"
  }

  signingConfigs {
    create("release") {
      val storeFilePath = keystoreProp("RELEASE_STORE_FILE")
      if (storeFilePath != null) {
        storeFile = rootProject.file(storeFilePath)
        storePassword = keystoreProp("RELEASE_STORE_PASSWORD")
        keyAlias = keystoreProp("RELEASE_KEY_ALIAS")
        keyPassword = keystoreProp("RELEASE_KEY_PASSWORD")
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig =
        if (keystoreProp("RELEASE_STORE_FILE") != null) {
          signingConfigs.getByName("release")
        } else {
          signingConfigs.getByName("debug")
        }
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.toVersion(javaVersion)
    targetCompatibility = JavaVersion.toVersion(javaVersion)
  }
  buildFeatures { compose = true }

  // Robolectric needs merged manifest/resource info to resolve the app context it fakes.
  testOptions { unitTests { isIncludeAndroidResources = true } }
}

kotlin {
  jvmToolchain(javaVersion)
  compilerOptions { allWarningsAsErrors = true }
}

dependencies {
  implementation(libs.kotlin.stdlib)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.activity.compose)

  implementation(libs.compose.ui)
  implementation(libs.compose.foundation)
  implementation(libs.compose.material3)

  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.serialization.json)

  // Signs in with a password, and makes the API key for the watch.
  implementation(project(":immich-api"))

  implementation(libs.play.services.wearable)
  implementation(libs.wear.remote.interactions)
  implementation(libs.kotlinx.coroutines.play.services)

  testImplementation(libs.junit)
  testImplementation(libs.okhttp.mockwebserver)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.test.core)
  testImplementation(libs.compose.ui.test.junit4)
  debugImplementation(libs.compose.ui.test.manifest)
}
