plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.application) apply false
}

subprojects {
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        val catalog = rootProject.extensions
            .getByType<VersionCatalogsExtension>()
            .named("libs")

        extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
            jvmToolchain(17)
        }

        dependencies {
            add("testImplementation", catalog.findLibrary("junit-jupiter").get())
            add("testRuntimeOnly", catalog.findLibrary("junit-platform-launcher").get())
            add("testImplementation", kotlin("test"))
        }

        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            testLogging { events("failed") }
        }
    }
}
