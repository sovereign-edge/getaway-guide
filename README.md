# Getaway Guide

An unofficial, fan-made Android companion for Grand Theft Auto VI. The guide ships inside the app and works offline:
story missions in play order, things to find by region, and reference pages, with your progress tracked per
playthrough. AI is an optional extra on top, never a requirement. The app contains no game artwork.

> Not affiliated with, endorsed by or sponsored by Rockstar Games or Take-Two Interactive. Grand Theft Auto is a
> trademark of Take-Two Interactive Software, Inc.

## Install

Download the APK from the [latest release](https://github.com/sovereign-edge/getaway-guide/releases/latest) and open
it on an Android phone (Android 12 or newer). Android will ask you to allow installing from your browser or file
manager the first time. The guide is built in, so the app works straight away with no account, key or network.

Releases are signed by Sovereign Edge Inc. with this certificate (SHA-256):
`e8c904f9fef54f2fd7e9568c3c6b828cfcbb3af94f5be15dc6165f37b6d03d1f`

## What it does

| Map | Now | Walkthrough | Setup |
| --- | --- | --- | --- |
| ![The map](docs/home.png) | ![The Now tab](docs/now.png) | ![A walkthrough with its site map](docs/walkthrough-map.png) | ![Playthrough setup](docs/setup-summary.png) |

- **Map (home).** A hand-drawn map of Leonida fills the screen. Tap a region to zoom in: the places in it are named
  and everything the guide knows there is pinned to the town or landmark its text mentions. Pins mark the area, not
  the exact spot; entries that name no positioned place sit on one pin for the region. The drawing is the app's own,
  made from the layout of the game world; it is not the in-game map artwork, which is Rockstar's. A player can import a
  picture of their own map to use instead.
- **Now.** The companion tab for the active playthrough: the next mission and how far through the chapter you are,
  progress on the goals you chose, things worth doing near your current mission, and a journal that logs what you
  tick off.
- **Play mode.** A walkthrough one objective at a time in large type, with the screen kept awake. Finishing a mission
  moves the story on to the next.
- **Site maps.** Missions and Illegal Operations hideouts carry a small map of the place the objective happens: the
  real building outlines, roads and shoreline, north up and to scale, with the route as numbered stops. Outlines are
  traced from the community map at [gtadb.org](https://gtadb.org) (CC BY 4.0); which building is which, and the
  route, are read from written guides, and each map says what is uncertain.
- **Playthroughs.** A guided setup asks how you want to play, which of the game's map groups you are going after, the
  Criminal Profile you are steering each character toward (quiet or loud), the stats to keep up, and how much the guide
  should say. Ticks are kept per playthrough.
- **Build advice.** Where a page has something different to say to a quiet character, a loud one, or one relying on
  Strength, Cardio or Focus, the player sees only the advice for the build they chose.
- **Story / Explore / Reference.** The same pages as lists: the story in play order, the map items under the game's own
  groups (Personal, Robberies, Activities, Collectibles, Collectible Cards, Vehicles, Weapons & Items, Style, Food &
  Drink, Local Places), and reference pages.
- **AI button (optional).** Opens the assistant you already pay for (Claude or ChatGPT) in a browser panel inside the
  guide, with your question and playthrough filled in. You sign in on the provider's own page with your own
  subscription; the app never sees the login or the chat and runs no script in the page. Gemini opens in its own app
  or the phone's browser, because Google refuses sign-in from browsers embedded in other apps.
- **My pins.** Drop your own pins on an imported map picture.

## How accurate it is

The guide was researched from public guides and wikis in the days after the game's release and has not been played
through against the game. Pages rest on one or two sources each, listed at the foot of the page; single-source pages
say so. Expect some steps, counts and locations to be wrong. Every page can be edited in the app.

## The built-in guide

`app/src/main/assets/content/pack.json` is loaded into the database on first run and again whenever an update carries a
newer version. An update refreshes built-in pages only: ticks, notes the player wrote and entries they added are kept.

The pack is built from the research files in `content/` with `tools/build_pack.py VERSION content/missions.json
content/explore.json content/operations.json content/reference.json`. Every row there was written for this app, in its own words, from public
guides and wikis, and carries its sources and a confidence. The build drops low-confidence rows, marks single-source
ones on the page, and lists sources under each write-up. `tools/overlap_check.py` checks that text is in the
repository's own words; `tools/site_map.py` traces the site maps in `content/sites/` from the community map (see
`content/sites/README.md`); `tools/check_maps.py` and `tools/check_builds.py` validate them and the build advice in
`content/builds/`. Nothing is filled in by guessing: a mission with no confirmed
region has none, and a mission with no confirmed walkthrough has none.

Players can add their own entries and write or edit the notes on any page.

## Xbox sync (optional)

Settings > Sync from Xbox catches a playthrough up from the player's Xbox achievements. The player signs in on
Microsoft's page in their browser; the app reads which Grand Theft Auto VI achievements are unlocked, shows the story
missions those prove finished, and ticks them once the player agrees. Achievements mark milestones, not every mission,
so it reaches the last milestone and no further. No password reaches the app and nothing from the account is stored.

It is off unless the build is given a Microsoft app registration:

1. In the [Microsoft Entra admin centre](https://entra.microsoft.com), register an app for "Personal Microsoft accounts
   only".
2. Under Authentication, add the platform "Mobile and desktop applications" with the redirect URI
   `msal<client id>://auth`, and allow public client flows. No client secret is used.
3. Put `getawayguide.xboxClientId=<client id>` in `~/.gradle/gradle.properties` and rebuild.

The table of what each achievement proves is `content/achievements.json`. Not affiliated with Microsoft or Xbox.

## AI extras (optional)

- The **AI button** opens the player's own Claude or ChatGPT subscription in a browser panel (see above).
- A **Claude API key** in Settings adds a built-in chat and AI drafts for pages the guide does not cover
  (`ai/ClaudeService.kt`, with Anthropic's web search tool). AI drafts are labelled as such. Usage is billed to the key.

## Build

Same toolchain as the other Pocket apps: JDK 21, AGP 9.4, Compose, compileSdk 37.2, minSdk 31. Storage is plain SQLite
(`data/GuideDb.kt`), with no server.

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Debug builds can be filled with obviously fake sample rows for looking at the screens:

```bash
adb shell am start -a com.sovereignedge.waypoint.SEED_DEMO -n com.sovereignedge.pocketguide.debug/com.sovereignedge.waypoint.MainActivity
```

Release signing reads `getawayguide.storeFile`, `getawayguide.storePassword`, `getawayguide.keyAlias` and
`getawayguide.keyPassword` from `~/.gradle/gradle.properties`.

## Privacy

The app collects nothing: everything stays on the phone, and the optional AI and Xbox features talk directly to those
services only when the player uses them. See [PRIVACY.md](PRIVACY.md).

## Licence

Apache License 2.0. Copyright 2026 Sovereign Edge Inc. See `LICENSE` and `NOTICE`.
