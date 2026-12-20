import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = "com.vidox.android"
    minSdk = 25
    targetSdk = 37
    versionCode = 1002
    versionName = "1.0.2"

    // Configurable AdMob settings (override in gradle.properties or environment variables after Play launch).
    // Defaults keep ads disabled (ADMOB_ENABLED=false) and test mode active (ADMOB_TEST_MODE=true)
    // using Google's official sample App ID so the app works without any AdMob account.
    val admobEnabled = providers.gradleProperty("ADMOB_ENABLED").orNull
      ?: System.getenv("ADMOB_ENABLED")
      ?: "false"
    val admobTestMode = providers.gradleProperty("ADMOB_TEST_MODE").orNull
      ?: System.getenv("ADMOB_TEST_MODE")
      ?: "true"
    val admobAppId = (providers.gradleProperty("ADMOB_APP_ID").orNull
      ?: System.getenv("ADMOB_APP_ID"))
      ?.takeIf { it.isNotBlank() }
      ?: "ca-app-pub-3940256099942544~3347511713"
    val admobBannerId = providers.gradleProperty("ADMOB_BANNER_AD_UNIT_ID").orNull
      ?: System.getenv("ADMOB_BANNER_AD_UNIT_ID")
      ?: ""
    val admobInterstitialId = providers.gradleProperty("ADMOB_INTERSTITIAL_AD_UNIT_ID").orNull
      ?: System.getenv("ADMOB_INTERSTITIAL_AD_UNIT_ID")
      ?: ""
    val admobRewardedId = providers.gradleProperty("ADMOB_REWARDED_AD_UNIT_ID").orNull
      ?: System.getenv("ADMOB_REWARDED_AD_UNIT_ID")
      ?: ""
    val admobNativeId = providers.gradleProperty("ADMOB_NATIVE_AD_UNIT_ID").orNull
      ?: System.getenv("ADMOB_NATIVE_AD_UNIT_ID")
      ?: ""

    manifestPlaceholders["admobAppId"] = admobAppId
    buildConfigField("boolean", "ADMOB_ENABLED", admobEnabled.toBooleanStrictOrNull()?.toString() ?: "false")
    buildConfigField("boolean", "ADMOB_TEST_MODE", admobTestMode.toBooleanStrictOrNull()?.toString() ?: "true")
    buildConfigField("String", "ADMOB_APP_ID", "\"${admobAppId.replace("\"", "\\\"")}\"")
    buildConfigField("String", "ADMOB_BANNER_AD_UNIT_ID", "\"${admobBannerId.replace("\"", "\\\"")}\"")
    buildConfigField("String", "ADMOB_INTERSTITIAL_AD_UNIT_ID", "\"${admobInterstitialId.replace("\"", "\\\"")}\"")
    buildConfigField("String", "ADMOB_REWARDED_AD_UNIT_ID", "\"${admobRewardedId.replace("\"", "\\\"")}\"")
    buildConfigField("String", "ADMOB_NATIVE_AD_UNIT_ID", "\"${admobNativeId.replace("\"", "\\\"")}\"")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = System.getenv("KEY_ALIAS") ?: "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.biometric)
  implementation(libs.coil.compose)
  implementation(libs.mlkit.text.recognition)
  implementation(libs.play.app.update)
  implementation(libs.play.app.update.ktx)
  implementation(libs.play.review)
  implementation(libs.play.review.ktx)
  implementation(libs.play.services.ads)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}
