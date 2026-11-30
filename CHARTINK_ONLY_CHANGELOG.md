# Chartink-only update

## What changed
- Chartink Atlas now opens the real Chartink dashboard URL first instead of the imitation Native Atlas screen.
- Chartink site requests use the ordinary Android WebView network stack and normal WebView user agent.
- Removed the Chartink-specific OkHttp page proxy path, response rewriting, custom anti-detection injection, and stock-detail URL interception from the active website path.
- Chartink's own website/account controls automatic scan and chart refresh. Manual refresh reloads the actual dashboard once.
- Chartink refresh controls are now 1, 2 and 3 minutes, with a 1-minute minimum.
- Chartink periodic polling is paused while Grow, Portfolio or Watchlist is selected and resumes when Atlas is selected.
- Chartink polling is stopped outside recognized market sessions for automatic refresh.
- Grow screens, repositories, network services, caches and ViewModels were not edited.

## Important behavior
- The app cannot unlock Premium. Sign in using an account with the appropriate Chartink subscription.
- If Chartink refuses embedded WebView access, use the Browser action. This patch deliberately does not spoof Chrome or bypass website restrictions.
- Actual data freshness and refresh cadence remain controlled by Chartink. This app does not create a tick-by-tick feed.

## Build validation
This environment did not contain a Gradle executable or Gradle wrapper script, so a full Android build/test run could not be performed here. Open the project in Android Studio, sync Gradle, run unit tests, and build a debug APK before installing.
