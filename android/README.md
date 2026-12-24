# Android app

Kotlin + Jetpack Compose. Four tabs from the approved mockup: Today, Dinner,
Chores, Memos.

It reads and writes the **Family** calendar through the phone's own calendar
storage (the one Google Calendar syncs), so there's no Google sign-in or API
key to set up. Events follow [../docs/calendar-conventions.md](../docs/calendar-conventions.md).

## Install

1. On the phone, open https://github.com/aeonhem/family-hub/releases/latest
   (signed in to GitHub) and download `FamilyHub.apk`.
2. Open it and allow installing from this source when Android asks.
3. On first launch: allow calendar access and notifications, pick your name,
   and it finds the Family calendar by itself.

## Memo notifications

Google keeps calendar reminders per person, so the app itself notifies you
when a memo arrives for you (or for everyone) from someone else. It checks
whenever the phone's calendar changes, and every 15 minutes as a backup,
including after a restart. If you said no to notifications, everything else
still works; turn them on later from the "Memo alerts are off" card on Today and
Memos ("Not now" hides it for 30 days) or in Android Settings > Apps > Family Hub.
The first check after installing only notes the memos already there, so
older ones don't all pop up at once.

Android pauses that check while the phone sits idle, so the family server
also pushes each memo through Firebase Cloud Messaging, which wakes the
phone. That starts once `app/google-services.json` is in the repo (see
[../web/README.md](../web/README.md#memo-alerts-on-the-android-app-firebase))
and you've entered the parents' passcode in the school emails card. Either
way a memo only buzzes once.

CI publishes a shrunk release build. Every build is signed with the same
committed key and has a higher version number, so new versions install over
the old one.

## Automatic updates with Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) watches the repo's
releases and offers each new build with one tap.

1. Install Obtainium from its GitHub releases page (`app-arm64-v8a-release.apk`
   suits almost every modern phone).
2. Because this repo is private, Obtainium needs a read-only GitHub token:
   on GitHub go to Settings > Developer settings > Personal access tokens >
   Fine-grained tokens > Generate new token. Repository access: only
   `aeonhem/family-hub`. Permissions: Contents, read-only. Copy the token.
3. In Obtainium: Settings > GitHub, paste the token.
4. Add App, paste `https://github.com/aeonhem/family-hub`, then Add.
   Obtainium links it to the already-installed Family Hub.
5. Obtainium checks in the background and notifies you when there's an
   update; tap Update, then Install.

## Build locally

```
cd android
./gradlew assembleDebug        # or assembleRelease, as CI does
./gradlew testDebugUnitTest    # unit tests for the title/description parsing
```

Needs JDK 17 and the Android SDK (Android Studio installs both).
