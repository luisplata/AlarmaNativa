plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

// Release signing comes only from environment variables (never from committed files).
// Without all four, debug/test keep working and release packaging fails with a clear message.
val signingEnv = listOf("KEYSTORE_PATH", "KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
    .associateWith { providers.environmentVariable(it).orNull?.takeIf(String::isNotBlank) }
val missingSigning = signingEnv.filterValues { it == null }.keys
val hasReleaseSigning = missingSigning.isEmpty()

// Version comes from -PappVersionName / -PappVersionCode (release.yml passes the
// version computed from the tags). Local builds default to 1.0.0 / 1000000.
val appVersionName = providers.gradleProperty("appVersionName").getOrElse("1.0.0")
val appVersionCode = providers.gradleProperty("appVersionCode").getOrElse("1000000")
require(Regex("""\d+\.\d+\.\d+""").matches(appVersionName)) {
  "appVersionName inválido: '$appVersionName' (se espera X.Y.Z)"
}
val parsedVersionCode = appVersionCode.toIntOrNull()?.takeIf { it > 0 }
requireNotNull(parsedVersionCode) {
  "appVersionCode inválido: '$appVersionCode' (se espera entero positivo)"
}

android {
  namespace = "com.bellseboss.alarma"
  compileSdk = 37
  defaultConfig {
    applicationId = "com.bellseboss.alarma"
    minSdk = 26
    targetSdk = 37
    versionCode = parsedVersionCode
    versionName = appVersionName
  }

  signingConfigs {
    if (hasReleaseSigning) {
      create("release") {
        storeFile = file(signingEnv.getValue("KEYSTORE_PATH")!!)
        storePassword = signingEnv.getValue("KEYSTORE_PASSWORD")
        keyAlias = signingEnv.getValue("KEY_ALIAS")
        keyPassword = signingEnv.getValue("KEY_PASSWORD")
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      if (hasReleaseSigning) {
        signingConfig = signingConfigs.getByName("release")
      }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

if (!hasReleaseSigning) {
  val reason = "Release sin firma: faltan variables de entorno " + missingSigning.joinToString() +
      " (ver README > Release)."
  tasks.matching {
    it.name in setOf(
        "bundleRelease",
        "packageReleaseBundle",
        "signReleaseBundle",
        "assembleRelease",
        "packageRelease",
        "signRelease",
    )
  }.configureEach {
    doFirst { throw GradleException(reason) }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)

  // Persistence
  implementation(libs.androidx.datastore.preferences)

  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}
