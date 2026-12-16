# Gullak

An expense tracker for Android that reads bank SMS on the phone.

**[Download the APK](https://github.com/sambhav2405/gullak/releases/latest)**

## Features
- Debits and credits picked up from bank SMS
- Import GPay / Paytm / PhonePe statement PDFs to find missing entries
- Categories, charts, limits and reminders
- Add an expense by scanning a UPI QR

## Under the hood
- App lock with fingerprint, face or screen lock (BiometricPrompt)
- Android backup is turned off for the app's data
- Unit tests for the core logic (`CoreTest.kt`)

## Built with
Kotlin, Jetpack Compose

## Build
Needs the Android SDK and JDK 17 or newer (Android 10+ phone). Open the project in Android Studio, or see `build-release.ps1` for a signed release build (adjust the paths at the top).

This is a personal project.
