plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val versionNameNow = "0.5.0"

android {
    namespace = "com.kralnugames.filebyfile"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.kralnugames.filebyfile"
        minSdk = 30 // Android 11: the first version with a real system trash
        targetSdk = 36
        versionCode = 5
        versionName = versionNameNow
    }
    // The release key never lives in the repo. It comes from the build machine's environment; see docs/SIGNING.md.
    val keyFile = System.getenv("FBF_KEYSTORE_FILE")
    signingConfigs { if (keyFile != null) create("release") {
        storeFile = file(keyFile); storePassword = System.getenv("FBF_KEYSTORE_PASSWORD"); keyAlias = System.getenv("FBF_KEY_ALIAS"); keyPassword = System.getenv("FBF_KEYSTORE_PASSWORD")
    } }
    buildTypes {
        release { isMinifyEnabled = true; isShrinkResources = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt")); signingConfig = signingConfigs.findByName("release") }
        // Separate name, so a test build can sit beside the real one and never blocks its updates.
        debug { applicationIdSuffix = ".test"; versionNameSuffix = "-test" }
        // What goes on a phone for a try-out. Android runs debug builds much slower, so this is built like the real one, but keeps the test name and key.
        create("playtest") { initWith(getByName("release")); applicationIdSuffix = ".test"; versionNameSuffix = "-test"; signingConfig = signingConfigs.getByName("debug"); matchingFallbacks += "release" }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.systemProperty("pictures", layout.buildDirectory.dir("pictures").get().asFile.path); it.maxHeapSize = "2g"; it.maxParallelForks = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 3) } } }
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    lint { abortOnError = true; checkReleaseBuilds = false; disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi") }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
