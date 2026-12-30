# Appium Kotlin Test Framework

A framework for mobile UI tests on Android and iOS, written in Kotlin on top of
Appium and JUnit 6. It takes care of everything around a test: devices,
Appium servers, sessions, parallel runs, retries and reports, so a test only
describes what the user does in the app.

- **Android and iOS** in one framework: UiAutomator2 and XCUITest, emulators,
  simulators and real devices.
- **Parallel runs** on several devices: each test gets a free device from a pool
  and gives it back when done.
- **Clean devices**: emulators and simulators boot fresh for every run, the app
  is installed anew, animations are off.
- **One Appium server per device**, started and stopped by the framework, with a
  log file per device. A server that dies during a run is restarted.
- **Retries** of failed tests on freshly booted devices.
- **Allure report** with the platform and the device of every test, and a
  screenshot and the page source (element tree) taken at the moment a test fails.
- **App language** (EN, RU, KK) for the whole run or per test.
- **Page Objects** with waits, scrolling, swipes and keyboard handling that work
  the same on both platforms.
- **Unit tests** of the framework itself: run in seconds, without any device.

## Stack

Kotlin, JUnit 6 (Jupiter and Platform Suite), Appium java-client, Selenium,
Allure, Gradle, log4j2.

## How it works

```
@BeforeSuite  MobileSuite.start(device ids)
              ├─ boot emulators / simulators
              └─ start one Appium server per device
every test    MobileTestExtension
              ├─ take a free device from the pool
              ├─ start an Appium session (app in the chosen language)
              ├─ run the test; pages use the session of their thread
              ├─ on failure: screenshot and page source into the Allure report
              └─ quit the session, give the device back
@AfterSuite   MobileSuite.stop(): sessions, servers and devices are shut down
```

| Package | What it does |
|---|---|
| `command` | Runs `adb`, `emulator` and `xcrun` with timeouts |
| `config` | Settings from `config.properties`, environment variables or `-D` |
| `device` | `devices.yml`, the device pool, emulator and simulator control |
| `server` | Appium servers: start, health check, restart, logs |
| `driver` | Session options per platform and session start with retries |
| `session` | The session of the current test thread |
| `runtime` | Starts and stops everything for a suite |
| `junit` | The JUnit extension that gives every test a device and a session |
| `page` | `PageBase`, the base class for Page Objects |

## Requirements

- JDK 25
- Node.js and Appium 2 or later with its drivers:
  ```bash
  npm install -g appium
  appium driver install uiautomator2
  appium driver install xcuitest
  ```
- Android: the Android SDK with `adb` and `emulator` on `PATH`, and an emulator
  (AVD) for every emulator in `devices.yml`.
- iOS: Xcode with simulators. Real iPhones also need WebDriverAgent signing, see
  the Appium XCUITest driver documentation.
- To view the report: the Allure command line tool.

## Setup

### Devices: `src/main/resources/devices.yml`

```yaml
devices:
  - id: "android-emulator-1"
    platformName: "Android"        # Android or iOS
    deviceName: "Pixel_9"          # for an emulator: the AVD name
    platformVersion: "15"
    isEmulator: true
    avdPort: 5554                  # emulators only: even, 5554-5584
    udid: "emulator-5554"
    serverPort: 4723               # Appium server of this device
    systemPort: 8200
    chromedriverPort: 9515
    appPackage: "com.example.app"
    appActivity: "com.example.app.MainActivity"

  - id: "ios-simulator-1"
    platformName: "iOS"
    deviceName: "iPhone 16 Pro"
    platformVersion: "18.0"
    isEmulator: true
    udid: "SIMULATOR-UDID"         # xcrun simctl list devices
    serverPort: 4724
    wdaLocalPort: 8100
    bundleId: "com.example.app"
```

Devices that run in parallel need their own ports. The file is checked before a
run starts: a typo is reported with its line, and all other mistakes are listed
at once.

### Settings: `src/main/resources/config.properties`

| Setting | Meaning | Default |
|---|---|---|
| `APPIUM_JS_PATH` | Path to Appium's `index.js` | required |
| `ANDROID_APP_PATH` | `.apk` for Android runs | required for Android |
| `IOS_SIMULATOR_APP_PATH` | `.app` for simulators | required for simulators |
| `IOS_REAL_DEVICE_APP_PATH` | `.app` for real iPhones | required for real iPhones |
| `FRAMEWORK_LANGUAGE` | App language: `EN`, `RU` or `KK` | `RU` |
| `DEVICE_WAIT_TIMEOUT` | How long a test waits for a free device | `15m` |
| `EMULATOR_HEADLESS` | Android emulator and iOS simulator without a window | `true` |

Every setting can also be given as an environment variable with the same name,
or as `-D` on the command line, for example
`./gradlew mobileTest -Dframework.language=KK`. The `-D` names are listed in
`config.properties`.

## Writing tests

Pages live in `src/main/kotlin`, tests and suites in `src/mobileTest/kotlin`.

### A page

```kotlin
class LoginPage : PageBase() {

    @AndroidFindBy(id = "com.example.app:id/email")
    @iOSXCUITFindBy(accessibility = "email")
    private lateinit var email: WebElement

    @AndroidFindBy(id = "com.example.app:id/password")
    @iOSXCUITFindBy(accessibility = "password")
    private lateinit var password: WebElement

    @AndroidFindBy(id = "com.example.app:id/log_in")
    @iOSXCUITFindBy(accessibility = "logIn")
    private lateinit var logInButton: WebElement

    fun logInStep(user: String, secret: String) = step("Log in as \"$user\"") {
        type(email, user)
        type(password, secret)
        hideKeyboard()
        click(logInButton)
    }
}
```

`PageBase` finds the session of the current test by itself: a page is simply
created inside a test. It offers waits (`waitForVisible`, `waitForClickable`,
`waitForAttribute`, ...), `click`, `type`, `scrollTo`, `swipe`, `isChecked` and
`hideKeyboard`. `step` shows an action as a step in the Allure report. The name of
a page method that is a step ends with `Step`.

### A test

```kotlin
class LoginTest {

    @Test
    fun `user logs in`() {
        LoginPage().logInStep("user@example.com", "secret")
        HomePage().waitForGreetingStep()
    }

    // The session starts with the app in the language of the argument.
    @ParameterizedTest
    @EnumSource(AppLanguage::class)
    fun `login screen opens in every language`(language: AppLanguage) {
        LoginPage().waitForTitleStep(language)
    }
}
```

Test classes need no annotations: the framework's JUnit extension is registered
automatically and gives every test a device and a session. `@DisplayName` on a
class is its name in the Allure report; without it the report shows the full
class name.

### A suite

Tests run through suites. A suite names its devices; all of them must be of one
platform.

```kotlin
@Suite
@SelectPackages("tests.login")
class LoginAndroidSuite {
    companion object {
        @JvmStatic
        @BeforeSuite
        fun start() = MobileSuite.start("android-emulator-1", "android-emulator-2")

        @JvmStatic
        @AfterSuite
        fun stop() = MobileSuite.stop()
    }
}
```

Test classes run in parallel, two at a time by default
(`src/main/resources/junit-platform.properties`): keep this equal to the number
of devices in a suite. A test that runs longer than 10 minutes is stopped;
the limit is in the same file, and `@Timeout` changes it for one test.
After a test, the screenshot, the page source and the session quit get a minute
each: an Appium that stopped answering does not hold the device.

## Running

```bash
./gradlew build                      # framework and its unit tests, no devices
./gradlew mobileTest                 # mobile tests on devices
allure serve build/allure-results    # report of the last mobile run
```

`./gradlew mobileTest -Psuite=DemoIosSuite` runs one suite, for example one
platform. `--tests` cannot do it: it filters the test classes inside every suite.

A failed mobile test is retried up to two times; the whole suite starts again on
freshly booted devices. Logs of a run are in `build/appium-logs` and
`build/emulator-logs`: `<id>.log` is the last round, `<id>.earlier-<n>.log` the
rounds before it, `<id>.failed-<n>.log` an Appium server that died and was restarted.

## Example

The example tests the
[WebdriverIO native demo app](https://github.com/webdriverio/native-demo-app),
one React Native app for both platforms: three pages in
`src/main/kotlin/demo/pages`, tests of its Forms and Login tabs and a suite per
platform in `src/mobileTest/kotlin/demo`.

1. Download `android.wdio.native.app.v2.2.0.apk` and
   `ios.simulator.wdio.native.app.v2.2.0.zip` from the
   [v2.2.0 release](https://github.com/webdriverio/native-demo-app/releases/tag/v2.2.0)
   and unzip the second one.
2. Point `ANDROID_APP_PATH` and `IOS_SIMULATOR_APP_PATH` at them.
3. In `devices.yml` set the AVD name for Android, and the simulator name,
   iOS version and UDID for iOS. The app ids there already belong to the demo app.
4. Run `./gradlew mobileTest -Psuite=DemoAndroidSuite` or
   `./gradlew mobileTest -Psuite=DemoIosSuite`.

The Android emulator starts with `-wipe-data`: keep a separate AVD for tests.

## Tests of the framework

`src/test` checks the framework without devices. Appium is replaced by a small
fake server on Node.js that records every request, and `adb`, `emulator` and
`xcrun` are replaced by fake command runners. The tests cover device
configuration and the pool, emulator and simulator control, Appium servers,
session start and retries, the JUnit extension and `PageBase`. Tests that need
the fake Appium are skipped where Node.js is not installed.

The fakes and ready-made test devices (`androidPhone`, `androidEmulator`,
`iosSimulator`, `iosPhone`) are in the `testing` package of `src/test`: a new
test changes only what it cares about, e.g. `androidEmulator.copy(avdPort = 5556)`.
