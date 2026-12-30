plugins {
    kotlin("jvm") version "2.5.0"
    id("org.gradle.test-retry") version "1.6.6"
}

group = "io.github.january"
version = "1.0.0-SNAPSHOT"

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(25)
}

// One JUnit version for the framework and both test suites.
val junitVersion = "6.1.3"

dependencies {
    // Mobile automation
    implementation("io.appium:java-client:11.1.0")
    implementation("org.seleniumhq.selenium:selenium-java:4.55.0")

    // devices.yml
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.23.1")
    implementation("com.fasterxml.jackson.dataformat:jackson-dataformat-yaml:2.23.1")

    // JUnit extensions and suite bootstrap live in src/main
    implementation(platform("org.junit:junit-bom:$junitVersion"))
    implementation("org.junit.jupiter:junit-jupiter-api")
    implementation("org.junit.platform:junit-platform-suite-api")
    // ParameterInfo: lets the extension read arguments of @ParameterizedTest
    implementation("org.junit.jupiter:junit-jupiter-params")

    // Reporting: results in build/allure-results, screenshots on failure
    implementation("io.qameta.allure:allure-jupiter:3.2.0")

    // Logging: log4j2 for the framework, SLF4J bridge for Appium and Selenium
    implementation("org.apache.logging.log4j:log4j-api-kotlin:1.5.0")
    implementation("org.apache.logging.log4j:log4j-core:2.26.1")
    implementation("org.apache.logging.log4j:log4j-slf4j2-impl:2.26.1")

    // Unit tests
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // Runs small test classes inside a test to check the JUnit extension
    testImplementation("org.junit.platform:junit-platform-testkit")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
}

// src/test: unit tests of the framework itself, no device needed.
tasks.test {
    useJUnitPlatform()

    // The mobile extension must not attach to unit tests.
    systemProperty("junit.jupiter.extensions.autodetection.enabled", "false")

    // Unit tests of the framework stay out of the report of device tests.
    systemProperty("allure.results.directory", "build/allure-results-unit")

    // And out of their logs: fake servers and emulators write build/appium-logs
    // and build/emulator-logs of the working directory.
    val unitWorkDir = layout.buildDirectory.dir("unit-tests")
    workingDir = unitWorkDir.get().asFile
    doFirst {
        delete(unitWorkDir)
        mkdir(unitWorkDir)
    }
}

// src/mobileTest: tests that run on devices. Run with ./gradlew mobileTest;
// ./gradlew build does not run them, they need devices and an app build.
testing {
    suites {
        register<JvmTestSuite>("mobileTest") {
            useJUnitJupiter(junitVersion)

            dependencies {
                // The framework itself: pages, MobileSuite, the JUnit extension.
                implementation(project())
                // @Suite classes with @BeforeSuite / @AfterSuite.
                runtimeOnly("org.junit.platform:junit-platform-suite-engine")
            }

            targets.all {
                testTask.configure {
                    // Run tests only through @Suite classes: a test class run on its own
                    // has no @BeforeSuite, so it has no devices and always fails.
                    useJUnitPlatform {
                        includeEngines("junit-platform-suite")
                    }

                    // -Psuite=DemoIosSuite runs one suite, for example one platform.
                    // --tests cannot do it: it filters the test classes inside every suite.
                    providers.gradleProperty("suite").orNull?.let { include("**/$it.class") }

                    // Results depend on devices and the app build, not only on sources:
                    // never let Gradle skip a run as UP-TO-DATE.
                    outputs.upToDateWhen { false }

                    // Each run starts a fresh report and fresh logs: those of earlier runs
                    // would mix in. Retries run inside the same task, so theirs stay.
                    doFirst {
                        delete(
                            layout.buildDirectory.dir("allure-results"),
                            layout.buildDirectory.dir("appium-logs"),
                            layout.buildDirectory.dir("emulator-logs")
                        )
                    }

                    // -D on the ./gradlew command line stays in Gradle: pass the framework's
                    // settings on to the test JVM, as config.properties promises.
                    val frameworkSettings = listOf("framework.", "appium.js.path", "android.app.path", "ios.")
                    systemProperties(
                        System.getProperties()
                            .mapKeys { it.key.toString() }
                            .filterKeys { key -> frameworkSettings.any(key::startsWith) }
                    )

                    // Device hiccups make mobile tests flaky: rerun failures,
                    // a test that passes on retry counts as passed.
                    // Every retry round runs the @Suite again: devices boot and Appium starts
                    // anew (~2 min on Android), the failed tests rerun on clean devices.
                    retry {
                        maxRetries.set(2)
                        failOnPassedAfterRetry.set(false)
                    }
                }
            }
        }
    }
}

// Mobile tests use the framework's dependencies: Appium, Selenium, Allure.
configurations["mobileTestImplementation"].extendsFrom(configurations.implementation.get())
