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
        versionCode = 3
        versionName = "0.3.0"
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
        debug {
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") } // x86_64 for the emulator
        }
        release {
            ndk { abiFilters += "arm64-v8a" }
            signingConfig = releaseSigning
            optimization { enable = true }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

/** Puts the watch app inside the phone app, which installs it on the watch. */
abstract class EmbedWatchApp : DefaultTask() {
    @get:InputDirectory abstract val built: DirectoryProperty
    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction
    fun copy() {
        built.get().asFile.listFiles()!!.single { it.extension == "apk" }.copyTo(assets.get().file("watch.apk").asFile, overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        val embed = tasks.register<EmbedWatchApp>("embedWatchApp" + variant.name.replaceFirstChar(Char::uppercase)) {
            dependsOn(":wear:assembleRelease")
            built.set(rootProject.layout.projectDirectory.dir("wear/build/outputs/apk/release"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(embed, EmbedWatchApp::assets)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.media:media:1.8.0")
    implementation("androidx.wear:wear-remote-interactions:1.2.0")
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
}
