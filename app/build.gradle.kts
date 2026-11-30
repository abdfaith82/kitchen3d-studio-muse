import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.time.Duration
import org.gradle.api.tasks.testing.Test

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.kitchendesigner.wovqp"
    minSdk = 24
    targetSdk = 36
    versionCode = 22
    versionName = "2.0"

    // Phase B Slice 3 — drop x86/x86_64 native libs: Filament ships all
    // four ABIs and the x86 ones are dead weight on Abd's phones
    // (arm64/v7a only). ~77 MB -> ~43 MB.
    ndk {
      abiFilters += listOf("arm64-v8a", "armeabi-v7a")
    }

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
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
      // v2.0 Phase A slice 2 (R8): CI builds + delivers the DEBUG apk only,
      // so minify must be on here too or R8 would never be exercised.
      isMinifyEnabled = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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

// Phase B Slice 2 — show test println() output (BVH pixel-compare and
// speedup benchmark lines) in the CI log; Gradle hides passing-test
// stdout by default.
tasks.withType<Test> {
  testLogging {
    showStandardStreams = true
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
  implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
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
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  // v1.7 — firebase.ai REMOVED: the Gemini feature no longer uses Firebase AI
  // Logic (it could never initialize without google-services.json); it calls
  // the Gemini REST API directly via GeminiDirectClient (OkHttp).
  // Uncomment to use Firestore:
  implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.firebase.appcheck.recaptcha)
  debugImplementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.okhttp)
  // Phase B Slice 1 — Filament 1.81.0 feasibility spike (prebuilt AARs from
  // Maven Central; all four artifacts pinned to one identical version).
  // AAR metadata checked 2026-11-29: minCompileSdk=37 on all four, project
  // compileSdk is 37.1 — fits. Filament ships consumer ProGuard rules.
  implementation(libs.filament.android)
  implementation(libs.filament.utils.android)
  implementation(libs.filament.gltfio.android)
  implementation(libs.filament.filamat.android)
  // implementation(libs.play.services.location)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  // Phase E step 5 — re-enable the 5 parked PDF byte tests in
  // PdfImageExporterTest: PdfDocument() throws IllegalStateException
  // under Robolectric without the nativeruntime artifact. Test-runtime
  // only — it cannot affect the APK.
  testRuntimeOnly("org.robolectric:nativeruntime:4.18.1")
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  ksp(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}

tasks.withType<Test> {
  timeout.set(Duration.ofMinutes(10))
  // Phase E step 5 (audit F-05/F-06) — two test classes are NOT part of
  // the default suite and are opt-in via a Gradle property instead:
  //  * Firestore emulator tests: -PfirestoreEmulator=true runs ONLY
  //    FirestoreKitchenRepositoryRuleTest (needs live emulators on
  //    127.0.0.1:8085/9099; see FIRESTORE_EMULATOR_TESTS.md). The base
  //    class additionally skips via Assume when no emulator answers, so
  //    a direct run without emulators stays green instead of failing.
  //  * Slow render tests: -PslowTests=true runs ONLY
  //    OffscreenRenderSlowTest (two full-HD CPU ray traces; see its
  //    KDoc). The fast 320x180 render test stays in the default suite.
  // (failFast was already removed and the timeout raised to 10 min, so
  // one slow test no longer hides the rest of the suite.)
  filter {
    when {
      project.findProperty("firestoreEmulator") == "true" ->
        includeTestsMatching("com.example.data.remote.FirestoreKitchenRepositoryRuleTest")
      project.findProperty("slowTests") == "true" ->
        includeTestsMatching("com.example.OffscreenRenderSlowTest")
      else -> {
        excludeTestsMatching("com.example.data.remote.FirestoreKitchenRepositoryRuleTest")
        excludeTestsMatching("com.example.OffscreenRenderSlowTest")
      }
    }
  }
  testLogging { events("passed", "failed", "skipped") }
}
