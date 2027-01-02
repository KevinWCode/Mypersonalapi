# Moving from the Rework test app to SpecMe

SpecMe 1.0 is a new app (package `com.kevinwcode.specme`), so it installs next to "Personal API Rework" with empty
data. A backup file carries everything across: history, meals, your activities and targets, reminders, theme and
focus. It never carries GitHub or Alpaca keys or the PC server token.

1. On the phone, open the **rework-latest** release
   (https://github.com/KevinWCode/Mypersonalapi/releases/tag/rework-latest).
2. Download **personal-api-rework.apk** and install it. It updates your existing Rework app in place, with nothing lost.
   (The Rework app you have now can't save settings in a backup. This update can.)
3. Open the Rework app: **Settings > Backup > Back up to a file**. Save it somewhere easy to find, such as Downloads.
4. Download **specme.apk** from the same page and install it.
5. Open SpecMe. On the first screen, tap **Already have a backup? Restore it** and pick the file. (Or later:
   Settings > Backup > Restore from a file.) The app restarts with your history and settings, and skips the welcome.
6. Set up what a backup can't carry, because Android ties it to each app:
   - Allow **Health Connect** (Settings, or the prompt) and **usage access** (find "SpecMe" in the list).
   - Allow **background sync** (battery: Unrestricted) and notifications.
   - Re-enter GitHub or Alpaca keys if you use them.
   - Add the home screen widgets again from SpecMe.
7. When SpecMe looks right, uninstall "Personal API Rework". Keep the backup file for a while.

Your level and XP come from the history, so they match after the restore. Health Connect lets a newly allowed app
read about the last 30 days; older days come from the backup.
