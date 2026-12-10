# Google Play: what to enter

The listing text, icon, feature graphic and screenshots are in `metadata/android/en-US/` (the same layout F-Droid
and fastlane `supply` read). This file covers the forms Play Console asks for that are not files.

## App details

- App name: Getaway Guide
- Default language: English (United States)
- App or game: App. Category: Books & Reference (Entertainment also fits).
- Contact email: a support address of Sovereign Edge Inc. (Play shows it publicly). Website:
  https://github.com/sovereign-edge/getaway-guide
- Privacy policy URL: https://github.com/sovereign-edge/getaway-guide/blob/main/PRIVACY.md
- Price: free. No ads. No in-app purchases.

## Release

- Upload `app-release.aab` (built by `./gradlew :app:bundleRelease`).
- Play App Signing: Google holds the app signing key; the key in `~/.android-keys/pocketguide-release.jks` becomes the
  upload key. Note that the F-Droid and GitHub builds are signed with that same key, so they will not update a copy
  installed from Play (different signature), and the other way round. Tell players to pick one source.
- Release notes: `metadata/android/en-US/changelogs/<versionCode>.txt`.

## Data safety

Answers below match PRIVACY.md and the code.

- Does the app collect or share any of the required user data types? **Yes — optional collection only** (nothing is
  received by Sovereign Edge Inc., and there is no analytics, advertising or tracking). Under Google Play's Data safety
  policy, transmitting user-entered data off the device to a third-party API still counts as **collection** even when
  the developer receives nothing:
  - **Claude API key (optional):** when the user supplies their own key and uses built-in chat or AI drafts, their
    questions and the guide/playthrough context are sent to Anthropic. Declare the applicable data types (such as
    **Messages / Other in-app messages** or **App activity / Other user-generated content**, per Play Console's prompts)
    as **collected**, **optional** (user-chosen), used only for **App functionality**, and not used for ads or
    analytics. Assess **sharing** separately under Google Play's user-initiated transfer exception.
  - **Xbox sync (optional, only if built with `getawayguide.xboxClientId`):** when the user signs in with Microsoft to
    read their unlocked achievements, declare any applicable account/app-activity data as optional collection for **App
    functionality** if enabled in the Play build.
- Is all data encrypted in transit? **Yes** (HTTPS only; cleartext is blocked).
- Can users request deletion? **Distinguish device storage from Android cloud backups:**
  - `Settings > Erase all guide data`, or uninstalling the app, deletes data stored on the device.
  - Because playthroughs, ticks, notes and pins are included in Android Auto Backup (settings and the API key are
    excluded; see `PRIVACY.md` and `changelogs/3.txt`), erasing data on the device or uninstalling does **not**
    immediately remove copies stored in the user's own Google Drive / Android Backup. Users can delete those backups in
    their Android/Google account backup settings.
  - Sovereign Edge Inc. holds no user data on developer servers; any requests sent via the user's own Claude API key
    are governed by Anthropic's retention and deletion terms.

## Content rating (IARC questionnaire)

- Category: Reference, news or educational.
- The app is a text guide. It describes, in plain words, missions from a game rated M/PEGI 18 that include crime and
  violence, and names drugs where the game's missions do. No images of violence, no gambling, no user-to-user
  interaction, no location sharing, no purchases. Answer the violence/drug-reference questions honestly as
  "references in text"; expect a Teen to Mature rating.

## Policy notes

- Unofficial-guide apps are allowed when they don't impersonate the publisher. The app and listing say "unofficial" and
  carry the not-affiliated notice; the icon and graphics are original; no game art, logos or trademarks are used as
  branding. Do not add the game's logo or box art to the listing.
- Target audience: 18 and over (the game's audience). Not designed for children.
- Ads declaration: no ads. Government/financial/health declarations: not applicable.
