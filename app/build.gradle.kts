plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.sovereignedge.waypoint"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.sovereignedge.pocketguide"
        minSdk = 31
        targetSdk = 37
        versionCode = 10
        versionName = "0.2.7"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Xbox sync needs a Microsoft app registration (see the README). Without the property the feature is switched off.
        val xboxClientId = providers.gradleProperty("getawayguide.xboxClientId").orNull.orEmpty().trim()
        buildConfigField("String", "XBOX_CLIENT_ID", "\"$xboxClientId\"")
        manifestPlaceholders["xboxRedirectScheme"] = if (xboxClientId.isEmpty()) "getawayguide-xbox-off" else "msal$xboxClientId"
    }

    // Release signing reads from ~/.gradle/gradle.properties so keys and passwords never live in this repo:
    // getawayguide.storeFile, getawayguide.storePassword, getawayguide.keyAlias, getawayguide.keyPassword
    val releaseKeystore = providers.gradleProperty("getawayguide.storeFile").orNull
    if (releaseKeystore != null) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = providers.gradleProperty("getawayguide.storePassword").get()
                keyAlias = providers.gradleProperty("getawayguide.keyAlias").get()
                keyPassword = providers.gradleProperty("getawayguide.keyPassword").get()
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/INDEX.LIST",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            )
        }
    }
}

dependencies {
    // Claude API (official Java SDK; Kotlin uses it directly).
    implementation("com.anthropic:anthropic-java:2.62.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    // Custom Tabs: the AI button opens an assistant's website in the phone's own browser, signed in as the player.
    implementation("androidx.browser:browser:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
