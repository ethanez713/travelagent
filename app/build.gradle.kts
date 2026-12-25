plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.ezhou.travelagent"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ezhou.travelagent"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"

        val clientId = rootProject.file(".secrets/android_client_id")
            .takeIf { it.isFile }
            ?.readText()
            ?.trim()
            .orEmpty()
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$clientId\"")
        val prefix = clientId.removeSuffix(".apps.googleusercontent.com")
        manifestPlaceholders["appAuthRedirectScheme"] = "com.googleusercontent.apps.$prefix"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    // The extractor's Apache mime4j jars each carry a build-metadata file of this name.
    packaging {
        resources.excludes += "META-INF/DEPENDENCIES"
    }
}

dependencies {
    implementation(project(":google"))
    implementation(project(":scan"))
    implementation(project(":extractor"))
    implementation(libs.okhttp)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)

    implementation(libs.appauth)
    implementation(libs.tink.android)
    implementation(libs.androidx.datastore.preferences)

    // Robolectric runs on JUnit 4.
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
}
