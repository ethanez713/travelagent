plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

dependencies {
    implementation(project(":core"))
    implementation(project(":extractor"))
    implementation(project(":google"))
    implementation(project(":scan"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.okhttp)

    // The extractor's .eml corpus is the harness's corpus too; duplicating it would let the two
    // drift and hide a regression in exactly the fixtures written to catch one.
    testImplementation(testFixtures(project(":scan")))
    testRuntimeOnly(files(rootProject.file("extractor/src/test/resources")))
}

application {
    mainClass.set("cli.MainKt")
    // The scanner holds one message at a time and a few hundred small rows, so it needs very
    // little — but a JVM left to itself reserves a quarter of physical RAM, which is enough to
    // get a long scan killed on a 6 GB machine that is also running a Gradle daemon.
    applicationDefaultJvmArgs = listOf("-Xmx512m")
}
