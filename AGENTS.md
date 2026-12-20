# Kotlin & Android Rules (`PurePlayer-Kotlin`)

- Always use **Kotlin 2.1.0+** with `org.jetbrains.kotlin.plugin.compose` (never Kotlin 1.9.x or `composeOptions { kotlinCompilerExtensionVersion }`).
- Use **Jetpack Media3 1.5+**, **Compose BOM 2025.02.00+**, and **androidx.tv:tv-material**.
- Never guess library versions or deprecated APIs from memory — use `webfetch` / `websearch` to verify latest Maven/Gradle versions and Media3/Compose TV APIs before editing `gradle/libs.versions.toml` or `build.gradle.kts`.
- Write 1–2 files per step and keep edits concise.
- Always run `.\gradlew.bat :pureplayer:assembleDebug` after edits to verify compilation.
