import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
}

// Client-safe settings only. Missing configuration builds but authentication fails closed.
val backend = Properties().apply {
    val source = providers.fileContents(rootProject.layout.projectDirectory.file("secrets.properties")).asText.orElse("").get()
    load(source.reader())
}
val backendUrl = backend.getProperty("SUPABASE_URL", "").trim()
val backendKey = backend.getProperty("SUPABASE_PUBLISHABLE_KEY", "").trim()
require(backendUrl.isEmpty() || Regex("https://[a-z0-9]+[.]supabase[.]co").matches(backendUrl)) { "Invalid Supabase URL" }
require(backendKey.isEmpty() || Regex("sb_publishable_[A-Za-z0-9_-]+").matches(backendKey)) { "Use only a publishable Supabase key" }

android {
    buildFeatures { buildConfig = true }
    namespace = "com.kaporvia.android"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.kaporvia.android"
        minSdk = 26
        targetSdk = 37
        buildConfigField("String", "SUPABASE_URL", "\"$backendUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$backendKey\"")
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

ksp {
    arg("room.schemaLocation", file("schemas").path)
}

dependencies {
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.recyclerview)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.okhttp)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
