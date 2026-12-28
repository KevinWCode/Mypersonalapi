# Privacy policy

_Last updated: 28 December 2026_

This policy covers the Personal API phone app (the "app") for Android. In short: **your data stays on your phone.** There is no account, no server run by us, no advertising and no analytics. Nothing is sold or shared.

## What the app reads, and why

| Data | Where it comes from | What it's used for |
| --- | --- | --- |
| Sleep, steps, heart rate, resting heart rate, heart rate variability, blood oxygen (SpO2), exercise sessions | Health Connect, **read only**, and only the types you allow | Filling your daily quests, attributes (such as Constitution and Strength) and vital bars |
| Minutes spent in social media apps, YouTube and calling or messaging apps | Android's usage access (UsageStatsManager), counted on the phone | Screen time quests, Charisma and Perception. The app sees how long an app was open, never what you did in it |
| Meals, water, coffee, reading, study, journal, workouts, sets and other entries | What you type or tap in the app | Your quests, Fuel card and character |
| Settings (training, targets, reminders, theme) | What you choose in the app | Running the app the way you set it up |

The app never writes to Health Connect and never changes data in other apps.

## Where it's stored

Everything above is stored only in the app's private storage on your phone. Android's own device backup may include the app's history and settings if you have it turned on; keys for GitHub and Alpaca are left out of that backup.

## When anything leaves your phone

Only when you choose:

- **Backup to a file.** You pick where the file goes (for example Downloads or a cloud drive). The app never uploads it anywhere itself.
- **GitHub (optional).** If you add a GitHub token, the app asks GitHub's API for your contribution count. Nothing else is sent.
- **Alpaca (optional).** If you add Alpaca keys, the app reads your account's positions and trades from Alpaca.
- **Your own PC server (optional, advanced).** If you turn on "Also send my data to my PC server", the app sends your data to the address you enter, which is a server you run yourself.
- **Feedback.** The Feedback button opens your own email app with a message you can read and edit before sending.
- **Fonts.** Some themes load their typeface from Google Fonts, which means your phone asks Google's font servers for it. No personal data is sent.

## Deleting your data

Settings → Backup → Advanced → **Delete all my data** removes everything the app stores on your phone and closes the app. Uninstalling the app does the same. To stop the app reading Health Connect, remove its access in Health Connect's settings. To stop usage access, turn it off in Android's Settings → Apps → Special app access → Usage access.

## Children

The app is not directed at children under 13.

## Changes

If this policy changes, the new version will be posted here with a new date.

## Contact

Questions about privacy: use the app's Feedback button, or open an issue at https://github.com/KevinWCode/Mypersonalapi/issues.
