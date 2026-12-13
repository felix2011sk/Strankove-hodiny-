STOP BABRAK 0.22

Changes:
- Collapsed the Messenger and WhatsApp controls until opened, so the call schedule is the first visible section.
- Simplified the permissions button and SMS setting labels.
- Automatic SMS is limited globally to two sends per local calendar day, with at least three hours between sends.
- The app shows whether SMS was sent and reports permission/SIM send errors when Android returns them.
- Call rejection still happens even when SMS is throttled or fails.

Build: Gradle assembleDebug. Minimum Android version remains Android 10 (API 29).
