plugins {
    kotlin("jvm") version "2.4.0"
    id("org.gradle.test-retry") version "1.6.2"
}

group = "io.github.january"
version = "1.0.0-SNAPSHOT"

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(24)
}

dependencies {
    // Mobile automation
    implementation("io.appium:java-client:10.1.1")
    implementation("org.seleniumhq.selenium:selenium-java:4.43.0")

    // devices.yml
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.21.0")
    implementation("com.fasterxml.jackson.dataformat:jackson-dataformat-yaml:2.21.0")

    // JUnit extensions and suite bootstrap live in src/main
    implementation(platform("org.junit:junit-bom:5.13.4"))
    implementation("org.junit.jupiter:junit-jupiter-api")
    implementation("org.junit.platform:junit-platform-suite-api")
    // ParameterInfo: lets the extension read arguments of @ParameterizedTest
    implementation("org.junit.jupiter:junit-jupiter-params")

    // Reporting: results in build/allure-results, screenshots on failure
    implementation("io.qameta.allure:allure-junit5:2.30.0")

    // Logging: log4j2 for the framework, SLF4J bridge for Appium and Selenium
    implementation("org.apache.logging.log4j:log4j-api-kotlin:1.5.0")
    implementation("org.apache.logging.log4j:log4j-core:2.24.3")
    implementation("org.apache.logging.log4j:log4j-slf4j2-impl:2.24.3")

    // Tests
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine")
    testRuntimeOnly("org.junit.platform:junit-platform-suite-engine")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
}

tasks.test {
    useJUnitPlatform()

    // Results depend on devices and the app build, not only on sources:
    // never let Gradle skip a run as UP-TO-DATE.
    outputs.upToDateWhen { false }

    // src/test holds unit tests of the framework itself: they need no
    // device, so the mobile extension must not attach to them.
    // Projects that use the framework keep autodetection on.
    systemProperty("junit.jupiter.extensions.autodetection.enabled", "false")

    // Device hiccups make mobile tests flaky: rerun failures,
    // a test that passes on retry counts as passed.
    retry {
        maxRetries.set(2)
        failOnPassedAfterRetry.set(false)
    }
}