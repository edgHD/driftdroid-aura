<p align="center">
  <img src="android/app/src/main/res/drawable-xxhdpi/driftdroid_logo.png" alt="DriftDroid Aura" width="620">
</p>

<p align="center">
  <b>Mario Kart Wii and Retro Rewind as a native Android app, with mods, live rooms, a leaderboard
  and a Mii editor built in.</b>
</p>

<p align="center">
  <a href="https://github.com/edgHD"><img src="https://github.com/edgHD.png?size=40" alt="" width="20" height="20"></a>
  Maintained by <a href="https://github.com/edgHD"><b>@edgHD</b></a>
</p>

<p align="center">
  <a href="https://github.com/edgHD/driftdroid-aura/releases/latest"><b>Download the latest APK</b></a>
  ·
  <a href="#get-started">Get started</a>
  ·
  <a href="#screenshots">Screenshots</a>
  ·
  <a href="#troubleshooting">Troubleshooting</a>
</p>

<p align="center">
  <img src="docs/screenshots/landscape-home.jpg" alt="The DriftDroid Aura home screen in landscape, with the navigation rail on the left and the Retro Rewind and Mario Kart Wii cards" width="820">
</p>

---

**DriftDroid Aura** puts what the [Wheel Wizard](https://github.com/TeamWheelWizard/WheelWizard) PC
tool does for Mario Kart Wii into one Android app. Install mods from GameBanana with a tap, see
who's racing on Retro WFC right now, check the VR leaderboard, and edit your Miis and licenses, all
on the phone. No file manager, no PC.

Underneath is [DriftDroid](https://github.com/dorPXP/driftdroid), the native Android port of
[WiiCompiled](https://github.com/patchzyy/Wiicompiled), left exactly as it is. The game runs as
statically recompiled ARM64 code - no emulator, no interpreter, no JIT - and plays with touch
controls, motion steering or a real controller.

> [!IMPORTANT]
> This project contains no Nintendo code, assets or game data, and neither do its releases or its
> build process. Nothing in it downloads Nintendo IP. You need your own legally dumped copy of the
> **PAL** version of Mario Kart Wii.

| | |
| --- | --- |
| **Latest version** | [1.4.1-aura.2](https://github.com/edgHD/driftdroid-aura/releases/tag/v1.4.1-aura.2), based on DriftDroid 1.4.1 |
| **Retro Rewind** | 6.13.5 built in, newer releases with a game pack |
| **Phone** | Android 10 or newer, 64-bit ARM (`arm64-v8a`) |
| **Game** | Your own PAL (`RMCP01`) Mario Kart Wii disc image |
| **License** | [GPL v3](LICENSE) |

## Screenshots

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/home.jpg" alt="Home: both games with their install buttons, racers online, your racer and your mods" width="260"><br><sub><b>Home</b> - both games, who's online, your racer and mods</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/mods.jpg" alt="Mods: browsing Mario Kart Wii track mods on GameBanana" width="260"><br><sub><b>Mods</b> - browse GameBanana and install with a tap</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/rooms.jpg" alt="Rooms: live public Retro WFC rooms with track, racers and average VR" width="260"><br><sub><b>Rooms</b> - every public Retro WFC room, live</sub></td>
  </tr>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/ranks.jpg" alt="Ranks: the top 100 Retro WFC players by VR with a podium" width="260"><br><sub><b>Ranks</b> - the top 100 by VR</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/profile.jpg" alt="Profile: a license with its Mii, friend code, VR, BR and wins" width="260"><br><sub><b>Profile</b> - your licenses and friends</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/mii-editor.jpg" alt="Mii editor: the Mii drawn in 3D, hair colours beside it, and hairstyles shown on blank heads" width="260"><br><sub><b>Mii editor</b> - every part of your Miis</sub></td>
  </tr>
</table>

On tablets and gaming handhelds the launcher turns sideways, with a navigation rail down the side:

<p align="center">
  <img src="docs/screenshots/landscape-rooms.jpg" alt="Rooms in landscape on a wide screen, two columns of rooms next to the navigation rail" width="820">
</p>

<sub>Screenshots of 1.4.1-aura.2. The players, licenses, friends and Miis in them are made up, and
online Mii pictures are turned on. In the app, Rooms and Ranks show live data from Retro WFC, Profile
reads your own saves, and the Mods browser shows live GameBanana listings, so what you see will differ.</sub>

## Features

### A launcher made for phones

Six pages - **Home, Mods, Rooms, Ranks, Profile and Settings** - in a dark, full-screen launcher.
It stands upright on a phone, with a tab bar at the bottom, and turns sideways on tablets and gaming
handhelds, with a rail down the side. **Settings → Launcher orientation** picks Automatic, Portrait
or Landscape. The game itself always plays in landscape.

Home shows both games with their Play and Install buttons, how many people are racing online, your
racer and your mods. Long jobs, such as installing Retro Rewind, downloading a mod or importing a
game pack, show their progress in a task bar that follows you from page to page.

### Mods, without moving files around

- **Browse GameBanana** inside the app: Mario Kart Wii mods by category (skins, tracks, UI, other)
  or by search, with screenshots, descriptions and download counts.
- **Install with one tap.** The file is downloaded and unpacked straight into the app. `.zip`,
  `.7z` and `.rar` (RAR5 too) all work.
- **Manage what's installed.** Turn mods on and off, drag them into priority order (the higher mod
  wins when two change the same file), delete them, or import an archive you already have.

Mods that are turned on load when you press Play, and a game that's already running restarts so the
change takes. They apply to both Mario Kart Wii and Retro Rewind:

- For Retro Rewind they're also laid out in its own `Patches` folder, the way Wheel Wizard does it
  on PC, so mods built on Retro Rewind's loose archive overrides (files like `Name.race.szs`) work.
- Riivolution-style mods have their options switched on.
- Menu files made for the US version (`Race_U.szs`) are used on the European disc too.
- Mods that replace Retro Rewind's own menu or race files only work on the Retro Rewind version they
  were made for.

### Rooms and Ranks

- **Rooms**: every public Retro WFC room, live. See which track is being raced, who's in the room
  with their Miis and VR/BR, the room's average VR and whether it's open. The page refreshes every
  40 seconds while you're looking, and you can search for a player by name or friend code. Tap
  anyone to copy their friend code, add them as a friend or open their profile. Joining a room
  still happens inside the game.
- **Ranks**: the top 100 players by VR, with a podium for the top three. Each player has a profile
  with their rank, their VR, how it moved over the last day, week and month, and a chart of the last
  7 days. Look up any friend code to see where its owner stands.

### Profile and Mii editor

**Licenses** come from your saves; Mario Kart Wii and Retro Rewind keep separate ones. Each shows
its Mii, friend code, VR and BR, races and wins, and the friend list with pending requests. You can
change which Mii a license races as, or remove a friend.

**The Mii editor** covers every part of every Mii on the console: face, hair, eyebrows, eyes, nose,
mouth, glasses, facial hair, mole, body and info.

- The Mii stands above the editor, drawn live in 3D on your phone from the Mii library on your own
  disc. Nothing is sent anywhere. It sways and blinks while you work, and hops for joy when you
  save.
- Each shape is picked from a picture of that part alone on a blank head. Arrows beside the Mii
  move, turn and resize it, and the colours sit right next to it.
- Height and weight use bars with words ("Very short" to "Very tall") instead of numbers, the
  birthday is picked on two wheels, and a favourite Mii wears red trousers, as on the Wii.
- A light, original tune and soft sounds play while you edit. Both can be turned off.
- Make new Miis, duplicate or delete them, and import or export single Miis (`.rcd`) or the whole
  Mii file.

Every change to a save or Mii file is checked, written with the correct checksum, and the previous
file is kept next to it as a `.bak`. If the game is still open in the background, the app warns you
first, because the game could write its own copy back over your change.

## Get started

### What you need

- **Android 10 (API 29) or newer** on a 64-bit ARM (`arm64-v8a`) phone. There is no 32-bit or x86
  build.
- A working Vulkan driver for the best experience. Phones without one can switch to OpenGL ES in
  **Settings → Graphics**.
- Free storage for the extracted game data (a few GB), plus about 2 GB for Retro Rewind.
- A clean, unmodified **PAL `RMCP01`** disc image of Mario Kart Wii (`.iso` or `.wbfs`), dumped by
  you. Other regions and modified executables are rejected.
- An internet connection for the online pages (Mods, Rooms, Ranks) and for Retro Rewind downloads.
  Everything else works offline.

> [!NOTE]
> Nobody here will tell you where to get the game. Dumping your own disc is on you, and links to
> game files won't be provided or tolerated.

### Install

Get the APK from this repository's [Releases](https://github.com/edgHD/driftdroid-aura/releases)
page. The app isn't on the Play Store.

1. Install the APK.
2. Open it, tap **Install with ISO/WBFS** on the Mario Kart Wii card and pick your disc image. The
   first time, the app extracts the game's data on the phone.
3. For Retro Rewind, tap **Install** on its card. The app downloads it from Retro Rewind's own
   server, or takes a `.zip` or folder you already have.

**Updating:** install the new APK over the old one. Your saves, the extracted game data, Retro
Rewind and your mods all stay.

> [!CAUTION]
> Only install builds from this repository's own Releases page. Don't install an APK someone shared
> on Discord or a random download site.

### Coming from the official DriftDroid

DriftDroid Aura is a separate app (`com.driftdroid.aura`), so it installs next to DriftDroid and you
can keep both. They don't share files. To bring your progress over, export your save (**Save data**
in DriftDroid) and your Miis there, then import them in Aura under **Settings → Save data** and
**Profile → Miis → Import**. Aura extracts the game from your disc image once on its own.

### Game packs (optional)

Release APKs already contain the game code. Aura doesn't change it, so it uses
[DriftDroid Builder](https://github.com/dorPXP/driftdroid/releases) from the original project. You
only need a game pack for a Retro Rewind release newer than the one built in:

1. Run the Builder of the matching DriftDroid version (1.4.1) on a Windows 10/11 or Linux (x86-64)
   PC. There is no macOS version of the Builder yet.
2. Copy the pack to your phone and import it with **Settings → Import game pack**.

The Builder is also how the original project makes its Switch version.

## Retro Rewind versions

Retro Rewind's game logic lives in `Binaries/Code.pul`. Because the game is compiled ahead of time
rather than emulated, that file has to be compiled into the app:

- An update that changes only **tracks, characters or other assets** works right away.
- An update that changes **game code** needs new game code: a new build, or a game pack made on your
  PC with DriftDroid Builder, which always takes the newest Retro Rewind. The app sees this before
  downloading anything large and leaves your working install alone.

Retro WFC turns older Retro Rewind releases away online with error 22010 ("invalid pack version").
To keep that from catching you out, the launcher looks at Retro Rewind's release list when it opens
and again before a race:

- An update it can run is installed first, and then the race starts.
- An update that needs new game code gets a warning before the race. Offline races still work;
  online ones need a new game pack, and the Retro Rewind card says so until you import one.
- After you import a game pack, Retro Rewind brings itself up to date.
- Without a connection, the game simply starts.

Each release is judged from its archive's index (a few KB), not by downloading it.

## Game features from DriftDroid

Aura keeps all of DriftDroid's game-side features:

- **Native rendering** through [aurora](https://github.com/encounter/aurora) on Vulkan (Dawn), with
  an **OpenGL ES fallback** for phones whose Vulkan driver is broken.
- **Touch controls** made for Mario Kart Wii - drag-anywhere steering, face buttons, D-Pad and L/R -
  with a layout editor (move, resize, hide, recolour), separate layouts for landscape and vertical
  mode, and optional double-tap to hold accelerate.
- **Motion controls**: tilt steering, the phone as a Wii Wheel (real tricks and wheelies by shaking),
  or stick steering with shake for tricks.
- **Real controllers**, mapped by position so one setup works for Xbox, PlayStation, Nintendo and
  generic pads, with full per-button remapping.
- **Vertical mode** (experimental): play upright, with the HUD moved to the corners.
- **Performance options**: frame interpolation for high-refresh screens, a **30 FPS races** mode for
  phones that can't hold 60, simpler computer karts, and a resolution that drops when the phone gets
  hot.
- **Phone behaviour**: pauses when backgrounded, mutes its own music while you play something else,
  and vibrates the phone for a controller without a motor.
- **An in-game settings menu** from the gear button or the Back button, saved to `Config.toml` the
  moment you change something.
- **Retro Rewind support**: install it from the official server or from a copy you have, and apply
  its small per-version updates instead of downloading 2 GB again.

## What the app connects to

Only when you use the feature that needs it:

| Service | Used for |
| --- | --- |
| `update.rwfc.net`, `cdn.update.rwfc.net` | Downloading and updating Retro Rewind, and checking its release list when the app opens and before a race |
| `rwfc.net` | Rooms and Ranks (Retro WFC's public API, read-only) |
| `gamebanana.com` and its subdomains | Browsing and downloading mods (GameBanana's public API) |
| `studio.mii.nintendo.com` | Pictures of Miis, only if you turn them on. They're off until you say yes: the app asks once on the Profile page, and **Settings → Mii pictures** changes it. When on, each Mii's looks (never names or friend codes) are sent to Nintendo's public Mii renderer; when off, simple pictures are drawn on the phone |

Online play itself goes to the Retro WFC servers from inside the game, exactly as on a Wii or in
Dolphin. This project collects nothing.

## Troubleshooting

**It won't start, or the screen stays black.** Usually a Vulkan driver that doesn't really work. Go
to **Settings → Graphics**, choose **OpenGL ES** and try again.

**It runs at 60 fps, then slows down.** That's the phone throttling as it heats up. Keep "Lower
resolution when the phone gets hot" on in the in-game settings.

**It never reaches 60 and looks like slow motion.** Turn on **30 FPS races** in the in-game
settings. Races then run at normal speed with half the frames.

**Retro Rewind crashes after an update, or when opening Retro WFC.** Most likely a mod made for an
older Retro Rewind. Turn mods off on the **Mods** page and try again.

**Error 22010, "invalid pack version", online.** Your Retro Rewind is older than the one Retro WFC
accepts. Open the launcher with a connection and press Play: it updates Retro Rewind if this build
can run the new release, or tells you that a new game pack is needed (see
[Retro Rewind versions](#retro-rewind-versions)).

**A mod didn't change anything.** Mods load when the game starts: close the game fully (from
Recents) and start it again. If two mods change the same file, the one higher in the list wins.

**A mod won't install.** Password-protected archives can't be unpacked, and some GameBanana files
aren't archives at all (those show as "not supported"). Use **Open on GameBanana** to see what the
author intended.

**Characters are stretched, or invisible.** Snapdragon GPU driver issues, with fixes in the in-game
settings (**Fix stretched graphics** and **Fix missing characters**). On Snapdragon phones you can
also try another GPU driver under **Settings → Graphics → GPU driver**; see
[`docs/android-gpu-compatibility.md`](docs/android-gpu-compatibility.md).

**My Switch Pro Controller doesn't rumble.** Android's Bluetooth driver doesn't expose that
controller's rumble motor, so it can't be fixed from an app. Most Xbox and PlayStation pads do
rumble.

**Something crashed.** Export a log with **Settings → Export diagnostics**, review it before
sharing, and open an issue.

## Building from source

Owning the game is still required even if you compile everything yourself. You'll need the Android
SDK and NDK (the app targets `arm64-v8a`), CMake and Ninja, and a JDK that suits the Gradle version
in `android/`.

```bash
# native runtime (produces libWiiCompiled.so / libGameCombined.so)
cmake --build <your-android-build-dir>

# copy the built .so files into android/app/src/main/jniLibs/arm64-v8a/, then:
cd android && ./gradlew assembleRelease
```

The launcher's own code lives in `android/app/src/main/kotlin/com/driftdroid/android/`: the pages
in `launcher/`, and the mod, online, Mii and save-file code in `mods/`, `online/`, `mii/` and
`profile/`. Its unit tests run on the desktop JVM:

```bash
cd android && ./gradlew :app:testDebugUnitTest
```

Build `assembleRelease` for anything you intend to measure; debug builds are much slower. More in
`docs/`:

- [`docs/pc-builder.md`](docs/pc-builder.md) - how game packs and DriftDroid Builder work
- [`docs/android-performance.md`](docs/android-performance.md) - performance work
- [`docs/switch.md`](docs/switch.md) - the Switch side
- [`translator/README.md`](translator/README.md) - the desktop build from upstream WiiCompiled,
  still here under `translator/` and `Launcher/`

## Contributing

Issues and pull requests for the launcher - Home, Mods, Rooms, Ranks, Profile and the Mii editor -
belong here. Changes to the recompiled game, the runtime or touch controls are better sent to
[DriftDroid](https://github.com/dorPXP/driftdroid), and changes to the recompiler itself to
[WiiCompiled](https://github.com/patchzyy/Wiicompiled), so everyone benefits. See
[CONTRIBUTING.md](CONTRIBUTING.md). Anything that touches input, rendering or audio needs a test on
a real device.

## Releases

| Version | Date | What came with it |
| --- | --- | --- |
| [1.4.1-aura.2](https://github.com/edgHD/driftdroid-aura/releases/tag/v1.4.1-aura.2) | 18 Dec 2026 | DriftDroid 1.4.1 with Retro Rewind 6.13.5, the new 3D Mii editor, and Retro Rewind kept up to date before races |
| [1.4.0-aura.1](https://github.com/edgHD/driftdroid-aura/releases/tag/v1.4.0-aura.1) | 4 Nov 2026 | The first release: DriftDroid 1.4.0 with the new launcher, Mods, Rooms, Ranks, Profile and the Mii editor |

Each release lists its APK's SHA-256 and signing certificate so you can check your download.

## Maintainer

DriftDroid Aura is made and maintained by **[@edgHD](https://github.com/edgHD)**, from the
[fork's first commit](https://github.com/edgHD/driftdroid-aura/commit/d605c4f0fa0e9e1bb9bf48443407ec16d7d23d5e) on 3 November
2026: the launcher and its pages, the Mods, Rooms, Ranks and Profile features, the Mii editor, the
Retro Rewind update check, and keeping up with DriftDroid releases.

## Credits

- **[DriftDroid](https://github.com/dorPXP/driftdroid)** by dorPXP - the Android port this fork is
  built on, and DriftDroid Builder.
- **Tomas ([TomasUribe](https://github.com/TomasUribe))** - DriftDroid's Switch work that came over
  with it: single sideways Joy-Con support, the Wii Menu banner while the game starts, and the build
  patches (sqlite3, abseil for Dawn, GCC 15 link fixes).
- **[WiiCompiled](https://github.com/patchzyy/Wiicompiled)** by patchzyy - the static recompilation
  of Mario Kart Wii underneath it all.
- **[Wheel Wizard](https://github.com/TeamWheelWizard/WheelWizard)** by Team Wheel Wizard - the PC
  tool whose features Aura brings to Android, and the reference for its Retro WFC and GameBanana API
  use, the Mii renderer encoding, the save-file and Mii-file layouts, and friend-code math.
- **[Retro Rewind](https://wiki.tockdom.com/wiki/Retro_Rewind)** by ZPL and team, and **Retro WFC**,
  whose public API powers Rooms and Ranks.
- **[GameBanana](https://gamebanana.com/games/5896)** and the mod authors whose work the Mods page
  lists.
- **[aurora](https://github.com/encounter/aurora)** by Luke Street and contributors (MIT),
  **[Dawn](https://dawn.googlesource.com/dawn)**, and
  **[Dolphin Emulator](https://github.com/dolphin-emu/dolphin)** - graphics backend, WebGPU and Wii
  hardware reference, carried over from DriftDroid.
- **[KartPad](https://github.com/chrissotraidis/kartpad)** by Chris Sotraidis - the sibling port that
  DriftDroid's settings drawer, touch controls and motion steering were modelled on.
- **[libarchive](https://www.libarchive.org/)** (BSD) through
  **[libarchive-android](https://github.com/zhanghai/libarchive-android)** (Apache 2.0) - unpacking
  `.7z` and `.rar` mods.
- **Material Design icons** by Google (Apache 2.0) in the launcher.
- **App icon and logo**: made for DriftDroid Aura. The Android robot in the icon is reproduced or
  modified from work created and shared by Google and used according to terms described in the
  [Creative Commons 3.0 Attribution License](https://creativecommons.org/licenses/by/3.0/).

Every fix taken from other projects is listed in [`docs/ported-changes.md`](docs/ported-changes.md),
and bundled third-party components and their licenses in
[`THIRD-PARTY-NOTICES.md`](THIRD-PARTY-NOTICES.md).

## AI usage

AI coding tools were used extensively in this fork, including for the launcher, its features and
this README. The changes were built, covered by unit tests where they read or write data formats
(saves, the Mii file, archives, the online APIs), and checked on an Android emulator.

## License

DriftDroid Aura, like DriftDroid and WiiCompiled, is free software: you can redistribute it and/or
modify it under the terms of the [GNU General Public License, version 3](LICENSE) as published by
the Free Software Foundation. It is distributed in the hope that it will be useful, but WITHOUT ANY
WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
See the GNU General Public License for more details. Any Mario Kart Wii distribution making use of
WiiCompiled must be licensed under GPL v3.0.

Not affiliated with, endorsed by, or associated with Nintendo, Retro Rewind, GameBanana or Team
Wheel Wizard. Mario Kart Wii and Mii are trademarks of Nintendo. No Nintendo intellectual property
is contained in or distributed with this project. Two optional features reach outside it: if you
turn on online Mii pictures, the Mii images are rendered by Nintendo's public Mii Studio service
(only a Mii's looks are sent, never names or friend codes), and the Mods page lists third-party
files hosted by GameBanana. This project does not host or provide either.
