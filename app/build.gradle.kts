import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

/**
 * Release signing details never live in this repository.
 *
 * Gradle reads them from local.properties, which git ignores, or from the
 * environment on a build machine. When they are missing the release build stays
 * unsigned on purpose. Signing a public release with the debug key, which every
 * Android install shares, is worse than shipping nothing.
 *
 * See the "Release signing" section of the README for how to make the keystore.
 */
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingDetail(property: String, environment: String): String? =
    (localProperties.getProperty(property) ?: System.getenv(environment))?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingDetail("paisa.storeFile", "PAISA_STORE_FILE")
val releaseStorePassword = signingDetail("paisa.storePassword", "PAISA_STORE_PASSWORD")
val releaseKeyAlias = signingDetail("paisa.keyAlias", "PAISA_KEY_ALIAS")
val releaseKeyPassword = signingDetail("paisa.keyPassword", "PAISA_KEY_PASSWORD")
val canSignRelease = releaseStoreFile != null && releaseStorePassword != null &&
        releaseKeyAlias != null && releaseKeyPassword != null

android {
    namespace = "dev.piyush.paisa"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.piyush.paisa"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "2.8"
    }
    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (canSignRelease) signingConfigs.getByName("release") else null
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

// Room writes the schema of each database version here, so a version step can be
// diffed in review and a migration test can replay it.
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

if (!canSignRelease) {
    gradle.projectsEvaluated {
        logger.lifecycle(
            "Paisa: no release signing details found, so assembleRelease will be unsigned. " +
                    "See the README section \"Release signing\"."
        )
    }
}

dependencies {
    val room = "2.7.1"
    val lifecycle = "2.8.6"
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:$lifecycle")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:$lifecycle")
    // Tells the app when it moves to the background, so the lock can close behind it.
    implementation("androidx.lifecycle:lifecycle-process:$lifecycle")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.biometric:biometric:1.1.0")
    // Biometric 1.1.0 is the newest stable release, and it still asks for
    // androidx.fragment 1.2.5. Nothing else here pulls fragment, so 1.2.5 would
    // win - and its FragmentActivity still rejects any request code that uses
    // the upper 16 bits. Every launcher from rememberLauncherForActivityResult
    // draws one of exactly those, so asking for a permission threw
    // "Can only use lower 16 bits for requestCode" and killed the app on the
    // onboarding screen it cannot get past. Fragment 1.3.0 dropped that check;
    // 1.8.4 is the release that matches activity 1.9.2 and this Compose BOM.
    implementation("androidx.fragment:fragment-ktx:1.8.4")
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.2")
    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    // Encrypts the database file. Pinned to 4.13.0: it is the newest release that
    // still asks for androidx.sqlite 2.2.0, which resolves cleanly against the
    // version Room 2.7.1 brings. Later releases pull an androidx.sqlite and a
    // Kotlin standard library newer than this project builds against.
    implementation("net.zetetic:sqlcipher-android:4.13.0")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")
    ksp("androidx.room:room-compiler:$room")
    testImplementation("junit:junit:4.13.2")
    // The parser is pure and needs none of this, but the transfer reconciliation and
    // the balance rollup are only wrong in ways a real database shows: a duplicate
    // that a unique index catches, a conditional UPDATE that changes no rows, two
    // coroutines racing for one pending transfer. Robolectric runs those on the JVM.
    // PaisaDb.buildInMemoryForTest opens without SQLCipher, whose native library a
    // plain JVM cannot load.
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.room:room-testing:$room")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
