# Repository Guidelines

## Project Structure

- `app/src/main/java/io/github/minjj/oho/` contains the Kotlin Android UI, gesture overlays, preferences, and Shizuku integration. Android resources and icons live in `app/src/main/res/`; the Binder contract lives in `app/src/main/aidl/`.
- `gesture-core/src/main/kotlin/` contains Android-independent gesture recognition, angle boundaries, and edge exclusion allocation. Its JVM tests mirror the package structure under `gesture-core/src/test/kotlin/`.
- `scripts/` holds Windows setup, build, and emulator scripts plus device probes. `docs/EMULATOR.ko.md` and `docs/DEVICE_TEST.ko.md` record how to reproduce device checks.

## Build and Development

Run these commands from the repository root in PowerShell. The project uses JDK 17 and Android SDK 36, with a minimum supported API of 30.

- `.\scripts\bootstrap.ps1` prepares the local JDK and Android SDK on a new workstation.
- `.\scripts\build.ps1` runs JVM tests, assembles the debug APK, and runs Android lint. The APK is at `app/build/outputs/apk/debug/app-debug.apk`.
- `.\scripts\build.ps1 -Tasks ':gesture-core:test'` runs the fast JVM tests alone.
- `.\scripts\emulator.ps1 -Install -Deploy` provisions the Android 16 test emulator and installs the built APK and Shizuku. Add `-Visible` when starting a new session for interactive checks.

## Coding and Testing

Use four-space indentation, PascalCase types, lowerCamelCase functions and properties, and snake_case Android resource IDs. Keep Android dependencies out of `gesture-core` and put new user-facing strings in Android resources. Use Android lint for platform checks.

Name JUnit 4 test classes `*Test` and test methods after the behavior they verify. Cover gesture boundary and timing regressions in the JVM suite. Verify overlay placement, system Back conflicts, and Shizuku actions on the emulator or a named physical device. Use `adb -s <serial>` and record the tested Android version.

## Commits and Pull Requests

This checkout has no Git history to establish a commit convention. Use short imperative subjects such as `Preserve edge handle position`. In pull requests, describe the behavior change, link relevant issues, list verification, and include screenshots for visible changes. Keep `.tools/`, build output, `local.properties`, and signing keys out of commits.
