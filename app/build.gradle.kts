plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signingFile = System.getenv("EYE_SIGNING_FILE")
val signingStorePassword = System.getenv("EYE_SIGNING_STORE_PASSWORD")
val signingKeyAlias = System.getenv("EYE_SIGNING_KEY_ALIAS")
val signingKeyPassword = System.getenv("EYE_SIGNING_KEY_PASSWORD")

android {
    namespace = "io.toni618.nazieyes"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.toni618.nazieyes"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        create("release") {
            if (!signingFile.isNullOrBlank()) {
                storeFile = file(signingFile)
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        getByName("debug") { applicationIdSuffix = ".debug" }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { checkReleaseBuilds = false }
    packaging { resources { excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*") } }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation("com.google.android.gms:play-services-nearby:19.5.1")
}
