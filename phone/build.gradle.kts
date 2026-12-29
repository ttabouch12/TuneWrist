import java.util.Properties

plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.ttabouch12.tunewrist"
    compileSdk { version = release(37) }
    defaultConfig {
        // The Wear Data Layer only connects apps with the same id and the same signing key.
        applicationId = "io.github.ttabouch12.tunewrist"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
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
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.media:media:1.8.0")
    implementation("androidx.wear:wear-remote-interactions:1.2.0")
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
}
