// Root build file. The diagnostic app is a single module and deliberately has
// no third-party dependencies: no AndroidX, no Compose, no Kotlin plugin. That
// keeps the CI build fast and the APK small, and means a broken dependency
// cannot be mistaken for a broken device check.
plugins {
    id("com.android.application") version "8.5.2" apply false
}
