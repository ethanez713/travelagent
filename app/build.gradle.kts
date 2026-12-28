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
        // The app over an invented ledger, installed beside the real one: no account, no scan, nothing sent.
        create("sample") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".sample"
            matchingFallbacks += "debug"
            buildConfigField("String", "GOOGLE_CLIENT_ID", "\"\"")
            manifestPlaceholders["appAuthRedirectScheme"] = "com.ezhou.travelagent.sample"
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

androidComponents {
    beforeVariants(selector().withBuildType("sample")) {
        (it as com.android.build.api.variant.HasUnitTestBuilder).enableUnitTest = false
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
