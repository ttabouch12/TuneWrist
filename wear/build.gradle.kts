import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.ttabouch12.tunewrist"
    compileSdk { version = release(37) }
    defaultConfig {
        // The Wear Data Layer only connects apps with the same id and the same signing key.
        applicationId = "io.github.ttabouch12.tunewrist"
        minSdk = 30
        targetSdk = 34
        versionCode = 1002
        versionName = "0.2.0"
    }
    // Path to a signing.properties outside the repo; without it the release APK stays unsigned.
    val signing = Properties().apply {
        providers.gradleProperty("tunewrist.signing").orNull?.let { file(it).inputStream().use(::load) }
    }
    val releaseSigning = signing.getProperty("storeFile")?.let {
        signingConfigs.create("release") {
            storeFile = file(it)
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            signingConfig = releaseSigning
            optimization { enable = true }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.wear.compose:compose-material:1.7.2")
    implementation("androidx.wear.compose:compose-foundation:1.7.2")
    implementation("androidx.wear.compose:compose-navigation:1.7.2")
    implementation("androidx.wear.tiles:tiles:1.6.2")
    implementation("androidx.wear.protolayout:protolayout:1.4.2")
    implementation("androidx.wear:wear-ongoing:1.1.1")
    implementation("androidx.wear:wear-remote-interactions:1.2.0")
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.3.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.concurrent:concurrent-futures:1.3.0")
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
}
