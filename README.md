# MIRA

**Your personal AI. Built for mobile.**

MIRA is an Android-first personal assistant focused on voice and text interaction, practical device integrations, personal memory, and permission-based automation.

## Current milestone: 0.1 — Frontend foundation

This repository contains the native Android application built with Kotlin and Jetpack Compose.

### Included in 0.1
- Premium dark mobile interface
- Home, Chat, Controls, and Memory sections
- Tap-to-speak speech recognition using Android SpeechRecognizer
- In-session message composition and message history
- Explicit status labels for integrations that are not connected yet
- Microphone permission requested only when voice input is used

### Not connected yet
- AI model/backend responses
- Text-to-speech replies
- Persistent memory and chat history
- Native device actions such as flashlight, volume, and brightness
- WhatsApp sending and third-party app actions

These are planned integrations, not simulated features.

## Requirements
- Android Studio with support for the configured Android Gradle Plugin
- JDK 17
- Android SDK 35 or newer
- Android device or emulator (API 26+)

## Run
1. Clone this repository.
2. Open the repository root in Android Studio.
3. Allow Gradle sync to finish.
4. Run the `app` configuration on a device or emulator.
5. Grant microphone access when testing voice input.

## Design direction
MIRA uses a restrained dark visual system with accessible contrast, rounded surfaces, subtle motion, and a mobile-first layout. The requested FK Grotesk typeface is not bundled; the app uses the Android sans-serif fallback until a properly licensed font file is supplied.

## Privacy and permissions
The microphone permission is requested only when the user starts voice input. MIRA does not run continuous background listening in this milestone.

## License
No license has been added. All rights reserved by the repository owner unless a license is added.
