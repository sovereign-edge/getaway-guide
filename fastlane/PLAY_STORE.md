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

Answers below match PRIVACY.md and the code as of 0.2.0.

- Does the app collect or share any of the required user data types? **No.** The developer receives nothing.
  Requests to Anthropic (the user's own API key) and Microsoft (Xbox sync) go straight from the phone to those
  services at the user's request, which Play treats as not collected by the developer; neither is used for
  advertising, analytics or anything beyond answering the request.
- Is all data encrypted in transit? **Yes** (HTTPS only; cleartext is blocked).
- Can users request deletion? **Yes**: Settings > Erase all guide data, or uninstall. Nothing is held off the phone.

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
