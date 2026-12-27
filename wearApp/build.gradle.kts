plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

kotlin { jvmToolchain(21) }

android {
    namespace = "com.superchilpil.podcastplayer"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.superchilpil.podcastplayer"
        minSdk = 30
        targetSdk = 35
        versionCode = libs.versions.version.code.get().toInt()
        versionName = libs.versions.version.name.get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug { applicationIdSuffix = ".dev"; versionNameSuffix = "-dev" }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    sourceSets {
        getByName("main") { java.setSrcDirs(listOf("src/player/java")) }
        getByName("debug") { java.setSrcDirs(emptyList<String>()) }
        getByName("release") { java.setSrcDirs(emptyList<String>()) }
        getByName("test") { java.setSrcDirs(listOf("src/playerTest/java")) }
        getByName("androidTest") { java.setSrcDirs(emptyList<String>()) }
    }

    packaging {
        resources.excludes += listOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3.lib)
    implementation(libs.compose.material.icons.core)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.material3)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.media3.common)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.guava)
    implementation(libs.coil.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.core.ktx)
    implementation("androidx.documentfile:documentfile:1.1.0")

    debugImplementation(libs.ui.tooling)
    debugImplementation(libs.wear.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20250517")
}
