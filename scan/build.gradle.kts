plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    `java-test-fixtures`
}

dependencies {
    implementation(project(":core"))
    implementation(project(":extractor"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)

    testFixturesImplementation(project(":core"))
    testFixturesImplementation(libs.kotlinx.coroutines.core)

    testRuntimeOnly(files(rootProject.file("extractor/src/test/resources")))
}
