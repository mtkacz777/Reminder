# Reminder

Offline-first Android task and reminder application built with **Java 17**, **XML Views**, and **Material 3**, featuring flexible recurrence rules, exact alarm notifications, CSV backup/import, and optional **Google Drive (`appDataFolder`)** cloud synchronization.

## Features

- **Multiple Calendar Views:** Agenda (Schedule), Day, Week, and Month views with horizontal swipe navigation and bulk completion editing.
- **Flexible Recurrence Rules:** Daily, weekly (multi-weekday selection), monthly, and yearly schedules with *Forever*, *Until date*, or *After N occurrences* end policies, plus per-occurrence completion and exclusion tracking.
- **Exact & Early Reminders:** Main due-time notifications and configurable early alerts (5m, 10m, 15m, 30m, 1h, 1 day, 1 week, or custom interval) via `AlarmManager`, with automatic recovery after device reboot (`BootReceiver`).
- **Offline-First + Optional Google Drive Sync:** Works 100% locally in `LOCAL_ONLY` mode, or synchronizes across devices via the hidden Google Drive `appDataFolder` using AndroidX `CredentialManager`, Google Identity `AuthorizationClient`, `WorkManager`, and last-write-wins merge with conflict detection.
- **CSV Export & Import:** Semicolon-delimited backup export and deduplicated import (merge or replace).
- **Material 3 & Personalization:** Dynamic Colors (Material You), custom accent and task card color picker (swatches + HSV), 3-way theme mode (System / Light / Dark), Edge-to-Edge UI, and per-app language selection (EN, PL, DE, ES, FR).

## Building the Project

1. Clone the repository and open it in **Android Studio** (JDK 17+ required).
2. Build the debug APK:
   ```bash
   ./gradlew assembleDebug
   ```
3. Run the unit test suite (JUnit 6):
   ```bash
   ./gradlew testDebugUnitTest
   ```

### Optional: Configuring Google Drive Sync

The app works out of the box in `LOCAL_ONLY` mode. To enable Google Drive synchronization in your own build:

1. Create a project in [Google Cloud Console](https://console.cloud.google.com/) and enable the **Google Drive API**.
2. Configure the OAuth consent screen with the `https://www.googleapis.com/auth/drive.appdata` scope.
3. Create an Android OAuth 2.0 Client ID matching your application ID (`app.mtkacz.reminder`) and signing certificate SHA-1, and (optionally) a Web Client ID for `CredentialManager`.
4. Optionally provide your Web Client ID in `local.properties` (or via the `GOOGLE_WEB_CLIENT_ID` environment variable) if using `CredentialManager` account selection:
   ```properties
   GOOGLE_WEB_CLIENT_ID=your-web-client-id.apps.googleusercontent.com
   ```
   When omitted, the app automatically falls back to `AuthorizationClient` using the Android OAuth Client ID.

## Third-Party Libraries

- **AndroidX AppCompat, Room, WorkManager, Credentials, SwipeRefreshLayout** — Apache License 2.0
- **Material Components for Android** — Apache License 2.0
- **Retrofit, OkHttp, Gson** — Apache License 2.0
- **Google Play Services Auth** — Android Software Development Kit License

## License

This project is licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see the [LICENSE](LICENSE) file for details.
