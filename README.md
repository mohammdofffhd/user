# WAHUNT — Android username candidate manager

WAHUNT is an Android utility for generating and organizing WhatsApp username candidates.

## Included in this build
- Candidate generation for lengths 3–35.
- Patterns: mixed characters, letters only, leading underscore, internal underscore, and internal period.
- Local queue with saved progress.
- Pause/resume session timer.
- Manual status labels: pending, available, and taken.
- Copy a candidate and export the candidate list as TXT.
- No account login, pairing code, WhatsApp session, or network probing.

## Important limitation
WhatsApp's official username guidance describes usernames as unique and says there is no public directory to browse. Availability must be confirmed in the official WhatsApp app by entering the exact candidate in the username settings. WAHUNT does not claim to query WhatsApp or automatically label candidates as available.

Official rules currently documented by WhatsApp:
- 3–35 characters.
- Lowercase letters, digits, underscores, and periods.
- A username cannot consist only of numbers.
- Some names may be reserved or restricted.

## Build
A GitHub Actions workflow builds a debug APK on every push to \`main\`.
Open the repository's **Actions** tab, select **Build Android APK**, and download the \`wahunt-debug-apk\` artifact after a successful run.

The APK is a debug build for testing and direct installation. A Play Store release requires a separately signed release build and store review.
