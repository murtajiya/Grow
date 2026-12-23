<div align="center">
<img width="1200" height="475" alt="GHBanner" src="https://ai.google.dev/static/site-assets/images/share-ais-513315318.png" />
</div>

# Run and deploy your AI Studio app

This contains everything you need to run your app locally.

View your app in AI Studio: https://ai.studio/apps/07d5bf88-af92-4be8-845d-dce25388243e

## Run Locally

**Prerequisites:**  [Android Studio](https://developer.android.com/studio)


1. Open Android Studio
2. Select **Open** and choose the directory containing this project
3. Allow Android Studio to fix any incompatibilities as it imports the project.
4. Create a file named `.env` in the project directory and set `GEMINI_API_KEY` in that file to your Gemini API key (see `.env.example` for an example)
5. Remove this line from the app's `build.gradle.kts` file: `signingConfig = signingConfigs.getByName("debugConfig")`
6. Run the app on an emulator or physical device
7. If you have already published your app in AI Studio, please [request upload key reset](https://support.google.com/googleplay/android-developer/answer/9842756#zippy=%2Crequest-an-upload-key-reset) in Google Play Console.

## Firestore Cloud Sync Rules

To resolve `PERMISSION_DENIED` across devices signed into the same Google account, paste the full contents of [`firestore.rules`](./firestore.rules) into **Firebase Console → Firestore Database → Rules** and click **Publish**.

All synced data is strictly scoped to the authenticated user's UID:

- `users/{uid}/screeners/{screenerId}` — custom screeners (including per-screener `timeframe`)
- `users/{uid}/tabs/{tabId}` — built-in tab configs (including per-tab `timeframe`)
- `users/{uid}/watchlist/{symbol}` — pinned watchlist symbols
- `users/{uid}/meta/syncState` — sync metadata (`seededFromLocal`)
- `users/{uid}/alerts/{alertId}` — price alerts
- `users/{uid}/portfolio/{symbol}` — portfolio holdings

```text
rules_version = '2';

service cloud.firestore {
  match /databases/{database}/documents {
    match /{document=**} {
      allow read, write: if false;
    }

    function isOwner(userId) {
      return request.auth != null && request.auth.uid == userId;
    }

    // Full schema-validated rules live in ./firestore.rules.
    // Publish ./firestore.rules verbatim for strict field & createdAt validation across:
    //   /users/{userId}/screeners/{screenerId}
    //   /users/{userId}/tabs/{tabId}
    //   /users/{userId}/watchlist/{itemId}
    //   /users/{userId}/meta/{docId}
    //   /users/{userId}/alerts/{alertId}
    //   /users/{userId}/portfolio/{itemId}
    //   /users/{userId}/sync_state/{docId}
    //   /users/{userId}/chartink_watchlist/{itemId}
    //   /users/{userId}/custom_scanners/{scannerId}
  }
}
```

