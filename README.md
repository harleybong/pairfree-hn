# Sonin: open-source app for earbuds and headphones, on Android, Wear OS, Windows and Linux

**Sonin (the pairfree-hn repository, formerly PairFree-HN) is a fork of [PairFree](https://github.com/Omega-Destroyer/PairFree) by Harley Nascimento, now synced in stages with upstream v0.45.0, keeping Sonin identity and its own tested paths.** It is the same app under its own name, with a few things added: Brazilian Portuguese and Spanish, support for more earbuds, a graphite-and-orange look with a floating bar, and a Windows installer. Updates come from this fork's releases, not the original's, and the Windows program is `Sonin.exe` since 2.0.1, with the same program also published as `PairFree.exe` so a copy from before the rename keeps updating and renames itself on first start.

## Sonin x PairFree original

Sonin is a fork of the original PairFree, kept in sync with it every week. The protocols, the brand support and most screens come from the original, and credit for that work stays with its authors. What Sonin adds or changes is this:

- **Look and navigation.** A graphite and orange interface, a smart bottom bar that shows only what fits the current state and animates when the context changes, a tablet layout from 600dp, and a Windows program that mirrors the Android screens.
- **Quick access.** Quick shortcuts on the home screen, with noise cancelling (ANC) and game mode right on Home, plus profiles, automation by time and place on Android and when a game opens on Android and Windows, home screen widgets and a status notification.
- **Wear OS companion.** A watch add-on with a tile and a full app for the earbuds connected to the phone: battery by part, noise control, game mode, profiles and taking control back from the PC. It updates itself directly on the watch. See [Sonin on Wear OS](#sonin-on-wear-os).
- **Battery forecast.** A learned estimate of the time left and the time to full charge, based on real use of each device, not a fixed factor.
- **QCY firmware panel.** A Firmware panel for QCY earbuds that checks the official QCY source when you tap it and sends you to the official app to update. Sonin does not flash firmware itself.
- **Three languages from the fork.** Brazilian Portuguese, English and Spanish, following the system language with a manual choice in Settings. The other translations from the original stay available too, including French, which the original completed in v0.31.0.
- **Support button.** A Ko-fi button for anyone who wants to support the fork. It opens in your browser and only when you tap it.
- **Extra compatibility.** QCY MeloBuds A30 game mode tried on real earbuds, Soundcore P31i game mode with multipoint and LDAC at the same time, and the Edifier catalogue (269 products, with the W820NB Plus tried on Windows and the rest awaiting a hardware test). QCY H3S support is being searched for and is not ready yet. JBL soundbars and the LG XBOOM Go PK5 are planned for the Friday package and are not presented as ready here.
- **Windows installer and updates.** The original Windows program has no installer. Sonin ships `sonin-v<version>-setup.exe`, an option to start with Windows, settings in `%APPDATA%\Sonin\Sonin.toml`, and a migrated shortcut from the old name. Android and Windows check this fork's releases for updates, not the original's. On Android the check runs only when you tap it, and the new APK is handed to the system installer. On Windows a download is installed only after its signature checks against this fork's own release key.
- **Android battery and RAM.** The status notification and the device screen poll less often when nothing is changing.
- **Weekly sync.** The fork is synced with the original PairFree every week, so upstream fixes arrive here too, under the Sonin name and version. New upstream brands are staged behind hardware tests before they are offered as controlled.

### New from PairFree after v0.32.0 (unreleased 0.33.0 and 0.34.0)

These come from the original project's main branch and are now in Sonin as well:

- **Walker's.** 15 earmuffs, walkie-talkie muffs and earbuds catalogued, none tried on real hardware yet.
- **EPOS.** 22 headsets and earbuds catalogued (ADAPT, IMPACT, MB 660, C20, C50), none tried on real hardware yet.
- **Reported-bug fixes.** SOUNDPEATS settings follow each model's feature list, Wave Beam 2 other-earbud battery, HONOR Earbuds A Pro read only, Motorola Fusion dual connection and TOZO connection by advert address.

### New from PairFree v0.32.0

These come from the original project and are now in Sonin as well:

- **TOZO.** 189 models catalogued, with battery, noise control, equalizer, touch controls and switches where each model offers them. None has been tried on real earbuds yet, so support awaits a hardware test.
- **Linux AppImage packaging.** The source tree can package the Linux program as an AppImage (x86_64 or aarch64) carrying its own GTK 4 and BlueZ, beside the tarball. This fork's releases still include neither Linux build, so on Linux it is build-it-yourself for now.
- **Colombian Spanish.** A complete `es-rCO` translation of the original text joins the fork's Spanish.
- **More tried models.** Soundcore Life Note 3i, Note 3i and Motion+ tried on real earbuds.

### New from PairFree v0.31.0

These come from the original project and are now in Sonin as well:

- **Xiaomi, Redmi and POCO.** 36 models catalogued, with battery, noise control, equalizer, touch controls and switches where each model offers them. None has been tried on real earbuds yet, so support awaits a hardware test.
- **Parametric equalizer.** Jabra Gnp, Moondrop GAIA, the Sennheiser IE 80S BT and Soundcore parametric models take the user frequency and Q where the write carries them, except the Soundcore Space 2 Pro pair, whose firmware ignores the frequency it is sent.
- **Moondrop MP3 upload.** An MP3 can be uploaded to the storage of Moondrop earbuds that have it. This is built but not yet tried on earbuds, and delete and format are never sent.
- **OnePlus, OPPO and realme.** More models tried on real earbuds (OnePlus Nord Buds 3 Pro, realme Buds Air7, Buds T200 Lite and Buds T310), plus case battery fixes.
- **French.** The French translation of the original text is complete.
- **More tried models and catalogue updates.** Sony WH-1000XM4 and moto buds 2 tried on real earbuds, and Huawei and Honor up to 54 models.

PairFree is a free, open-source app that controls wireless earbuds and headphones of many brands from one place, on **Android, Windows and Linux**. It
is an alternative to the Soundcore, Bose Music, JBL Headphones, Sony | Sound Connect, Galaxy Wearable, Nothing X, PeatsAudio (SOUNDPEATS), QCY,
1MORE, EarFun, Melomania (Cambridge Audio), Sennheiser Smart Control, Jabra Sound+, Skullcandy, HUAWEI AI Life, HeyMelody and realme Link (OnePlus, OPPO and realme), Baseus,
Dell Audio, Fairbuds, Edifier Connect, Xiaomi Earbuds, TOZO Tech, Walker’s Link and EPOS Connect apps, and a way to change AirPods and Pixel Buds settings on Android: noise cancelling, the equalizer, touch controls and more,
with no account, no analytics and no server in between.

## Interface

![Sonin on Android, connected to a QCY MeloBuds A30](assets/sonin-android-a30.jpg)

Sonin on Android, connected to a QCY MeloBuds A30, showing battery by part with the learned forecast, quick shortcuts and the smart bottom bar.

## Why this project exists

- **Interoperability.** Earbuds and headphones are sold as ordinary Bluetooth devices, but the settings that make them worth buying live behind
  the maker's phone app. On a computer, or on a phone the maker did not plan for, they work as plain audio and nothing more. PairFree speaks the same
  control protocol the maker's app does, so the same settings work on Android, Windows and Linux.
- **One app for many devices.** Whoever owns earbuds from more than one maker, or a household that does, otherwise installs one app per brand, each
  with its own account, permissions, updates and look. PairFree gives every brand the same screens.
- **Your devices, your data.** No account, no analytics, no server in between. The only network use is the update check and the Ko-fi support button, both only when you tap them: the check asks GitHub for this fork's latest release and sends nothing about you or your earbuds, and Ko-fi opens in your browser. The settings of a
  device you own should not depend on a company's server or on an app that may one day be withdrawn.
- **In the open.** Every protocol is documented, the code is GPL-licensed, and the way the protocols were worked out, and why that is lawful
  interoperability work, is written down: see [Is this allowed?](#is-this-allowed).

## Now on Windows and Linux

**Almost none of these earbuds and headphones has an app for Windows.** Their settings (noise cancelling, the equalizer, touch controls) can only be
changed from a phone, and a PC is left with plain Bluetooth audio. PairFree for Windows and Linux changes that: one small program, with an installer on Windows, that
does what the Android app does for the same earbuds, in a window made for a mouse, with a tray icon for the battery and quick switches.
[Everything about the Windows program is on its page](docs/WINDOWS.md), and [the Linux one's is here](docs/LINUX.md).

## Get it

| | |
|---|---|
| **Android** 12 or later | The release APK (`pairfreehn-v<version>.apk`) from [this fork's releases](https://github.com/harleybong/pairfree-hn/releases/latest), or the debug APK (its id ends in `.dev`, so it installs next to the release app) for testers |
| **Wear OS** 3 or later | The watch add-on (`sonin-wear-v<version>.apk`) from [this fork's releases](https://github.com/harleybong/pairfree-hn/releases/latest). It works with Sonin on the paired phone. See [Sonin on Wear OS](#sonin-on-wear-os). |
| **Windows** 10 or 11, 64-bit | `sonin-v<version>-setup.exe` (installer) or portable `Sonin.exe` from [this fork's releases](https://github.com/harleybong/pairfree-hn/releases/latest) |
| **Linux**, 64-bit, with GTK 4 and BlueZ | Build it from source: this fork's releases do not include a Linux tarball or AppImage yet. See [PairFree for Linux](docs/LINUX.md). |

Latest release: v3.3.1. Your earbuds must be paired in the phone's or computer's Bluetooth settings first. A few brands need a newer Android:
AirPods need Android 17, or one of the few phones on Android 16 that already open their settings channel
([AirPods and Beats](docs/devices/apple.md)); they are not on Windows or Linux.

## Sonin on Wear OS

Sonin has a Wear OS add-on for controlling, from the watch, the earbuds connected to the phone. The phone keeps the Bluetooth control channel and does the work. The watch sends commands and receives live state through the Wear OS data layer between the paired devices, with no account and no polling.

- **Tile.** Battery for the left earbud, case and right earbud where the model reports them, plus one large button that cycles ANC on, transparency and ANC off. The tile redraws when the phone publishes new state.
- **Watch app.** Noise modes the connected model actually has, game mode where available, and the Game, Music and Street profiles.
- **Control handed to the PC.** When control is released to the computer, the watch says so and offers **Resume control** to take it back for the phone.
- **Direct update on the watch.** The watch app has a discreet **Check for updates** button. When tapped, it asks GitHub for the latest release, downloads `sonin-wear-v<version>.apk` with progress, verifies the size and opens the system installer. Internet is used only when you tap it, with no background check.
- **Languages.** Brazilian Portuguese, English and Spanish, following the watch system language.

First installation is outside the Play Store, so install `sonin-wear-v<version>.apk` once with a sideload tool such as Wear Installer 2 or with wireless debugging and ADB. After that, updates can be installed directly on the watch from the button above. Technical details are in [docs/WEAR.md](docs/WEAR.md).

## Why PairFree

- **No account, no tracking.** Nothing to sign up for. The apps contact GitHub only for the update check and open Ko-fi only when you tap it. The [privacy policy](docs/PRIVACY.md) says the same in Portuguese, English and Spanish.
- **Nothing leaves your phone or computer** unless you share it yourself, such as a device report or an equalizer profile. No ads, no analytics, no
  crash reports. (The update check asks GitHub for this fork's latest release and sends nothing about you or your earbuds.)
- **One app instead of a drawer full of them.** Every brand gets the same screens.
- **Light and quick.** About 8 MB on Android and on Windows (the installer is about 6 MB to download), with no login and no server to wait for.
- **Open source** (GPL-3.0), with every protocol documented and tested, and reproducible Android builds.
- **Your look.** Six are built in, Sonin and Sonin OLED first, and they follow through the screens, the device drawings and the widget (below).
- **Your equalizer, as files.** Save your own curves, and export and share them.

## What it controls

Each model shows only what it has:

- Battery for each earbud and the case.
- Noise control: off, noise cancelling, transparency or ambient sound, with their scenes and levels.
- The equalizer: the brand's presets, your own curves and saved profiles, and on many models each band's frequency and Q.
- Touch controls: what each tap and hold does on each earbud, and turning touch off.
- Game mode, two devices at once, LDAC and LE Audio.
- The ear tip fit test and a seal check, find my earbuds, voice prompts and water drain.
- Hearing tests that turn what you hear into an equalizer curve, and an A/B sound finder that tunes a curve by asking which of two sounds you prefer.
- Settings only one brand has, such as Sony's speak-to-chat, Bose's listening modes, JBL's TalkThru or the AirPods' Conversation Awareness.

## On Android

<p>
  <img src="docs/screenshots/android-home.png" width="250" alt="Home: battery for each earbud and the case, noise control and scenes, the sound profile and quick switches">
  <img src="docs/screenshots/android-sound.png" width="250" alt="Sound: the equalizer with a saved profile">
</p>

Home shows the battery and the quick switches; Sound is the equalizer. Controls (touch controls) and Device (the earbuds' own settings, the tests and the
report) are the other two tabs. Screenshots with a SOUNDPEATS H3, using replies recorded from real earbuds.

Outside the app, a **home screen widget** and a **status notification** switch noise control and equalizer profiles without opening it:

<p>
  <img src="docs/screenshots/widget.png" width="400" alt="The home screen widget: the battery and buttons for noise control and equalizer profiles">
  <img src="docs/screenshots/notification.png" width="400" alt="The status notification: the battery and buttons for noise control and game mode">
</p>

## On Windows

<p>
  <img src="docs/screenshots/windows-home.png" width="420" alt="PairFree on Windows, Home: battery, noise control and quick switches">
  <img src="docs/screenshots/windows-sound.png" width="420" alt="PairFree on Windows, Sound: the equalizer with its graph and profiles">
</p>

The same screens and the same earbuds' settings, laid out for a window: a sidebar for the tabs, a draggable equalizer graph, and a tray icon with the
battery and a menu for noise control and equalizer profiles. Settings live in one readable file, `%APPDATA%\Sonin\Sonin.toml` (a settings file left beside the program by a portable copy, or from before the rename, moves there on the first run). It needs Windows 10
(version 1809) or 11 and the earbuds paired in Windows' Bluetooth settings; every brand is there except AirPods and the Beats on Apple's chips, which
Windows gives programs no way to reach. See [PairFree for Windows](docs/WINDOWS.md). The installer adds a Start menu entry and an option to start Sonin with Windows, also in Settings.
On Windows, the Bose QuietComfort Ultra Headphones (2nd Gen) can also be set over their USB-C cable.

## On Linux

This fork's releases do not include the Linux tarball or AppImage yet; on Linux, build this fork from source (see [PairFree for Linux](docs/LINUX.md)).

New in 0.23.0, contributed by [@YoannDev90](https://github.com/YoannDev90) ([pull request #94](https://github.com/Omega-Destroyer/PairFree/pull/94)): the same
screens and the same earbuds' settings, drawn with GTK 4, on X11 and Wayland, with a tray icon on desktops that show one and the settings in one readable file
under `~/.config/pairfree/`. The source tree can also package it as an AppImage carrying its own GTK 4, BlueZ and Cairo, or as the tarball
with `install.sh`; this fork does not publish either Linux build yet, so both are build-it-yourself for now
(see [PairFree for Linux](docs/LINUX.md)).

The tarball needs GTK 4 and BlueZ, which every mainstream desktop has; the AppImage brings both with it. The earbuds must be paired in the system's Bluetooth settings.
It talks to the earbuds over BlueZ, both the classic serial channel most brands use and Bluetooth LE command services.

**Left out for now:** QCY (its protocol is read one characteristic at a time, which the Linux build does not do yet), AirPods and the Beats on
Apple's chips, Bose over USB-C. The Bluetooth LE scan is there, so JBL, Sennheiser and Baseus models that need it and Skullcandy's
Qualcomm models can be found. Stock GNOME shows no tray icons without an extension, and without a tray, closing the window ends
PairFree. A JBL Endurance Peak 4 has been tried on real earbuds with an earlier build; the release builds were checked to start on Ubuntu 24.04, Debian 13 and
Fedora 44. [PairFree for Linux](docs/LINUX.md) has the details.

## Looks

The screens, the device drawings and the widget follow the look you choose: Studio (dark, the default), Studio Light, **Material You** (your phone's own
colours; on Windows, its accent colour; on Linux, its light or dark setting) and **Sketchbook** (hand-drawn). A new look is one file added by pull request ([docs/LOOKS.md](docs/LOOKS.md)).

<p>
  <img src="docs/screenshots/look-studio-light.png" width="250" alt="The Studio Light look">
  <img src="docs/screenshots/look-material-you.png" width="250" alt="The Material You look">
  <img src="docs/screenshots/look-sketchbook.png" width="250" alt="The Sketchbook look">
</p>

## Supported brands

Each brand has a page listing every model PairFree knows and what works on each. Most models have not been tried on real earbuds yet: their support
comes from the brands' own apps, other open-source projects and the reports of people who own them, and each page says which ones have been tried.

<!-- devices-summary:start (generated by tools/device_pages.py; do not edit) -->
| Brand | Models | Tried on real earbuds |
|-------|--------|-----------------------|
| [SOUNDPEATS](docs/devices/soundpeats.md) | 88 | Air4 Pro, Air5 Pro+, Aura Nebula, C30, Clip1, H3, POP Clip2, T3 Pro, TRUEFREE Clip C10 |
| [Soundcore (Anker)](docs/devices/soundcore.md) | 83 | AeroClip, Liberty 4 NC, Life Note 3i, Note 3i, Life Tune, Tune, Life Tune XR, Motion+, P30i, R50i NC, Q20I, Sleep A20, Space A40, soundcore H30i, soundcore P42i |
| [Samsung Galaxy Buds](docs/devices/samsung.md) | 16 | Buds3 Pro |
| [Sony](docs/devices/sony.md) | 24 | WF-1000XM5, WF-1000XM6, WF-C500, WH-1000XM4 |
| [Bose](docs/devices/bose.md) | 22 | QC Ultra 2 HP, QuietComfort Headphones |
| [JBL](docs/devices/jbl.md) | 112 | Endurance Peak 4, Live Buds 3, TUNE BUDS, Tour Pro 3, Wave Beam 2, Wave Buds 2 |
| [AirPods and Beats](docs/devices/apple.md) | 30 | AirPods Max 2, AirPods Pro 2 (USB-C), AirPods Pro 3 |
| [Nothing and CMF](docs/devices/nothing.md) | 26 | CMF Buds 2a, CMF Buds Neo, CMF Buds Pro 2, Nothing Ear, Nothing Ear (3) (B201), Nothing Ear (open), Nothing Headphone (1), Nothing Headphone (a) |
| [Google Pixel Buds](docs/devices/pixel.md) | 5 | Pixel Buds Pro |
| [QCY](docs/devices/qcy.md) | 194 | QCY H3 Pro, QCY MeloBuds N30, QCY MeloBuds N65, QCY MeloBuds Pro, QCY T13 ANC2, QCY T18 |
| [1MORE](docs/devices/1more.md) | 48 | — |
| [EarFun](docs/devices/earfun.md) | 27 | — |
| [Cambridge Audio](docs/devices/cambridge.md) | 8 | — |
| [OnePlus, OPPO and realme](docs/devices/oneplus.md) | 119 | OPPO Enco Buds2 Pro, OnePlus Buds 4, OnePlus Nord Buds 3 Pro, realme Buds Air7, realme Buds T200 Lite, realme Buds T300, realme Buds T310 |
| [Sennheiser](docs/devices/sennheiser.md) | 29 | Momentum 4 Wireless, Momentum 5 Wireless |
| [Jabra](docs/devices/jabra.md) | 34 | Jabra Elite 7 Active, Jabra Elite Active 75t |
| [Skullcandy](docs/devices/skullcandy.md) | 56 | — |
| [Huawei and Honor](docs/devices/huawei.md) | 55 | HUAWEI Eyewear 2 |
| [Baseus](docs/devices/baseus.md) | 140 | — |
| [Dell Audio](docs/devices/dell.md) | 9 | EB525 |
| [Fairphone](docs/devices/fairbuds.md) | 5 | — |
| [Moondrop](docs/devices/moondrop.md) | 80 | Space Travel 2, MOONDROP PILL |
| [Yandex](docs/devices/yandex.md) | 1 | — |
| [Beyerdynamic](docs/devices/beyerdynamic.md) | 22 | — |
| [Teufel](docs/devices/teufel.md) | 24 | — |
| [Motorola](docs/devices/motorola.md) | 8 | moto buds 2 |
| [KZ](docs/devices/kz.md) | 2 | — |
| [Edifier](docs/devices/edifier.md) | 269 | W820NB Plus |
| [Xiaomi](docs/devices/xiaomi.md) | 36 | — |
| [TOZO](docs/devices/tozo.md) | 189 | — |
| [Walker's](docs/devices/walkers.md) | 15 | — |
| [EPOS](docs/devices/epos.md) | 22 | — |
| **Total: 32 brands** | **1798** | **68 tried** |
<!-- devices-summary:end -->

## Coming next

Brands PairFree does not support yet, in the order they are planned:

1. Technics
2. EPOS
3. AUKEY

If you own a pair and want to help test one, [open an issue](https://github.com/harleybong/pairfree-hn/issues).

## Help add your model

Own earbuds or headphones that are not marked as tried? One report from you adds your model for everyone. A **device report** is a short text listing what your
earbuds say they can do and what they answered, with serial numbers and addresses hidden. It lets the project confirm your model works, correct settings that
differ, and credit you in [CONTRIBUTORS.md](CONTRIBUTORS.md).

**To send one:**

1. Connect your earbuds in PairFree and open the **Device** tab.
2. Tap **Copy device report**.
3. [Open a new issue](https://github.com/harleybong/pairfree-hn/issues/new) and paste it. Say what worked and what did not.

If PairFree cannot connect, the connect screen has **Copy connection report**: paste that instead. If your earbuds are paired but PairFree does not list them
at all, the same screen has **Missing your earbuds?**: pick the device and it copies what Android says about it (the address and your name masked) for the issue.

### Record from the official app

Want to help more? If the brand's own app works with your earbuds, PairFree can record what that app sends when you change a setting, which shows exactly how
to set it. In PairFree, open the Device tab and tap **Record from the official app**; it walks you through it in about ten minutes, with no computer. It reads
the Bluetooth log only on your phone and the report it makes has no names or addresses. **Do not attach the Android bug report itself to the issue**: issues
are public, and a bug report holds far more than Bluetooth messages.

## Translating PairFree

PairFree's text is in one file, and a translation is a copy of it with the texts changed; the app then offers the language by itself. A partial translation works:
what it lacks shows in English. See [docs/TRANSLATING.md](docs/TRANSLATING.md).

## For developers

How it is built, what is in the repository, running the tests and the PC probe: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md). The design is in
[docs/DESIGN.md](docs/DESIGN.md) and each brand's protocol in `docs/<brand>/PROTOCOL.md`.

## Brand websites

<!-- site-links:start (generated by tools/gen_site.py; do not edit) -->
Each brand also has a page on the [web site](https://omega-destroyer.github.io/PairFree/):

- [Open-source SOUNDPEATS app (a PeatsAudio alternative)](https://omega-destroyer.github.io/PairFree/open-source-soundpeats-app/)
- [Open-source Soundcore app (for Anker Soundcore earbuds)](https://omega-destroyer.github.io/PairFree/open-source-soundcore-app/)
- [Open-source Bose app (a Bose Music alternative)](https://omega-destroyer.github.io/PairFree/open-source-bose-app/)
- [Open-source JBL Headphones app alternative](https://omega-destroyer.github.io/PairFree/open-source-jbl-app/)
- [Open-source Sony headphones app (a Sound Connect alternative)](https://omega-destroyer.github.io/PairFree/open-source-sony-app/)
- [Open-source Galaxy Buds app (without Galaxy Wearable)](https://omega-destroyer.github.io/PairFree/open-source-galaxy-buds-app/)
- [Open-source AirPods app for Android (noise control and settings)](https://omega-destroyer.github.io/PairFree/open-source-airpods-beats-app/)
- [Open-source Nothing X app alternative (Nothing Ear and CMF Buds)](https://omega-destroyer.github.io/PairFree/open-source-nothing-app/)
- [Open-source Pixel Buds app (for Android phones that are not Pixels)](https://omega-destroyer.github.io/PairFree/open-source-pixel-buds-app/)
- [Open-source QCY app alternative](https://omega-destroyer.github.io/PairFree/open-source-qcy-app/)
- [Open-source 1MORE app alternative](https://omega-destroyer.github.io/PairFree/open-source-1more-app/)
- [Open-source EarFun app alternative (EarFun Audio)](https://omega-destroyer.github.io/PairFree/open-source-earfun-app/)
- [Open-source Cambridge Audio Melomania app alternative](https://omega-destroyer.github.io/PairFree/open-source-cambridge-app/)
- [Open-source Sennheiser Smart Control alternative](https://omega-destroyer.github.io/PairFree/open-source-sennheiser-app/)
- [Open-source Jabra Sound+ alternative](https://omega-destroyer.github.io/PairFree/open-source-jabra-app/)
- [Open-source Skullcandy app alternative](https://omega-destroyer.github.io/PairFree/open-source-skullcandy-app/)
- [Open-source Baseus app alternative](https://omega-destroyer.github.io/PairFree/open-source-baseus-app/)
- [Open-source Dell Audio app alternative](https://omega-destroyer.github.io/PairFree/open-source-dell-app/)
- [Open-source Fairbuds app alternative](https://omega-destroyer.github.io/PairFree/open-source-fairbuds-app/)
- [Open-source Moondrop app alternative](https://omega-destroyer.github.io/PairFree/open-source-moondrop-app/)
- [Open-source HUAWEI AI Life alternative for FreeBuds](https://omega-destroyer.github.io/PairFree/open-source-huawei-app/)
- [HeyMelody and realme Link alternative for earbuds](https://omega-destroyer.github.io/PairFree/open-source-oneplus-app/)
- [Open-source Alice AI alternative](https://omega-destroyer.github.io/PairFree/open-source-yandex-app/)
- [Open-source Beyerdynamic app alternative](https://omega-destroyer.github.io/PairFree/open-source-beyerdynamic-app/)
- [Open-source Teufel Go alternative](https://omega-destroyer.github.io/PairFree/open-source-teufel-app/)
- [Open-source Moto Buds alternative](https://omega-destroyer.github.io/PairFree/open-source-motorola-app/)
- [Open-source KZ Audio alternative](https://omega-destroyer.github.io/PairFree/open-source-kz-app/)
- [Open-source Edifier Connect alternative](https://omega-destroyer.github.io/PairFree/open-source-edifier-app/)
- [Open-source Xiaomi Earbuds alternative](https://omega-destroyer.github.io/PairFree/open-source-xiaomi-app/)
- [Open-source TOZO Tech alternative](https://omega-destroyer.github.io/PairFree/open-source-tozo-app/)
- [Open-source Walker's Link alternative](https://omega-destroyer.github.io/PairFree/open-source-walkers-app/)
- [Open-source EPOS Connect alternative](https://omega-destroyer.github.io/PairFree/open-source-epos-app/)
<!-- site-links:end -->

## Is this allowed?

PairFree exists so that devices you own work with the systems you use, and so that one app can replace many. To do that it speaks the same Bluetooth
protocol each maker's own app speaks, which the project learns by studying how those devices and apps behave. The project believes this is lawful, and
says why in the open, because the law recognises it:

- **Reverse engineering for interoperability is lawful in the places most of its users and authors live.** In the European Union the Software
  Directive (2009/24/EC, Articles 5(3), 6 and 8) lets a lawful user study a program and decompile it where that is needed to make an independent program
  work with it, and makes contract terms that say otherwise void. Canada's Copyright Act (section 30.61) has an interoperability exception, and in the United States
  courts have held that studying software to build compatible products is fair use (*Sega v. Accolade*, *Sony v. Connectix*), a view the Supreme
  Court's *Google v. Oracle* decision supports for reusing an interface so that others can work with a platform.
- **Facts about how a device works are not owned.** A command number, or which byte means which noise mode, is a fact. PairFree publishes facts about
  protocols and writes its own code from them; it does not copy anyone's expression.
- **Nothing that belongs to a maker is in this repository.** No app code, libraries, firmware images, keys or credentials. Apps are read on the authors' own
  computers, outside the repository. PairFree's programs call no maker's servers and need no account, and they never send firmware-update or
  factory-reset traffic without your explicit confirmation in that moment.
- **Names identify, they do not endorse.**

[docs/LEGAL.md](docs/LEGAL.md) says what the project does and does not do; it is not legal advice, and
laws differ by country. **If you represent a maker and think something here is yours to protect, please open an issue and say what and where**: it will
be read promptly and anything that is your protected material will be removed. And if you publish official documentation or an open control protocol,
PairFree will use it and credit you.

PairFree is an independent project. It is not affiliated with or endorsed by SOUNDPEATS, Anker, Samsung, Sony, Bose, Harman (JBL), Apple, Nothing (and its
CMF brand), Google, QCY, 1MORE, EarFun, Cambridge Audio, Sennheiser, Jabra, Skullcandy, Huawei, Honor, OnePlus, OPPO, Baseus, Dell, Fairphone, Moondrop, Yandex, Beyerdynamic, Teufel, Motorola, KZ, Edifier, Xiaomi, TOZO, Walker’s or EPOS.

## Credits

- [LibreBuds](https://github.com/librebuds/librebuds), [HuaweiPods](https://github.com/Nshpiter/HuaweiPods) (both GPL-3.0-or-later) and
  [OpenFreebuds](https://github.com/melianmiko/OpenFreebuds) by MelianMiko (GPL-3.0; facts only): the settings of the newer Huawei earbuds.
- [OpenSCQ30](https://github.com/Oppzippy/OpenSCQ30) by Kyle Scheuing (GPL-3.0-or-later): the
  Soundcore protocol, model list and per-model features that PairFree's Soundcore support is
  ported from. Code ported from it says so where it is.
- [FFmpeg](https://ffmpeg.org) (LGPL-2.1-or-later), whose SBC encoder (from BlueZ's SBC codec) PairFree's
  mono SBC encoder for the Soundcore Sleep A30's sounds is ported from (`SbcEncoder.kt`).
- [GalaxyBudsClient](https://github.com/timschneeb/GalaxyBudsClient) by Tim Schneeberger (GPLv3):
  the Galaxy Buds protocol, model list, per-model features and state layouts that PairFree's
  Samsung support is ported from. Code ported from it says so where it is.
- [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) (AGPL-3.0): its Sony support,
  used with real headphones, confirms the Sony messages PairFree reads from Sony's app, and its
  notes give the Sony model names and table sets. Facts only; none of its code is in PairFree.
- [bosectl](https://github.com/aaronsb/bosectl) by aaronsb (MIT): what works on Bose headphones
  without Bose's cloud, the payload layouts and real replies from seven Bose models, which PairFree's
  Bose support checks against Bose's own app.
- [JblTray](https://github.com/emperorbug46/JblTray) by emperorbug46 (MIT): the noise control,
  battery and feature frames it recorded from a JBL Tune Flex 2, and that its Bluetooth LE side
  answers on the classic address, which PairFree's JBL support checks against JBL's own app.
- [JBL-Headphones-App](https://github.com/FajkPes/JBL-Headphones-App) by FajkPes: the replies it
  recorded from a JBL Tune 720BT. Facts only; it has no licence, and none of its code is in PairFree.
- [LibrePods](https://github.com/kavishdevar/librepods) by LibrePods contributors (GPL-3.0-or-later):
  Apple's accessory protocol, the AirPods models and how to open their channel on Android, which
  PairFree's AirPods support is ported from. Code ported from it says so where it is.
- [MagicPodsCore](https://github.com/steam3d/MagicPodsCore) by Aleksandr Maslov and Andrei Litvintsev
  (GPL-3.0): the AirPods setting values it confirms, and the Beats and AirPods Max models. Facts only;
  none of its code is in PairFree.
- [nada](https://github.com/chukfinley/nada) by chukfinley and [nadamas](https://github.com/ezvk/nadamas)
  by ezvk, a fork of [something-x](https://github.com/SoaOaoS/something-x) by SoaOaoS (all MIT): the
  Nothing and CMF protocol as they read it from Nothing X and tried it on real earbuds, which PairFree's
  Nothing support checks against Nothing X itself.
- [pbpctrl](https://github.com/qzed/pbpctrl) by Maximilian Luz (MIT or Apache-2.0): the Pixel Buds Pro's
  Maestro service, its framing and channels, as used with a Pixel Buds Pro. PairFree's HDLC framing
  follows its code.
- [OpenControl for Pixel Buds Pro 2](https://github.com/tedsluis/opencontrolpixelbudspro2) by tedsluis
  (AGPL-3.0): what recordings of a Pixel Buds Pro 2 show, such as the EQ write and the RPC ids. Facts
  only; none of its code is in PairFree.
- [OpenQCY-Desktop](https://github.com/GiorgioRafael/OpenQCY-Desktop) by GiorgioRafael (MIT): the
  messages it recorded from a QCY MeloBuds N70, which PairFree's QCY support checks against QCY's own
  app.
- [Quicky](https://github.com/hui1601/Quicky) by hui1601: QCY's product list and the features of each
  model, and its protocol notes. Facts only; it has no licence, and none of its code is in PairFree.
- [IBM Plex](https://github.com/IBM/plex) fonts, and for the Sketchbook look [Fredoka](https://github.com/hafontia/Fredoka-One) and [Nunito](https://github.com/googlefonts/nunito) (all SIL Open Font License 1.1).

## License

GNU General Public License, version 3 or (at your option) any later version
(GPL-3.0-or-later). See `LICENSE`.

The Galaxy Buds code in `android/protocol/src/main/kotlin/io/github/omegadestroyer/pairfree/protocol/samsung/`
is ported from GalaxyBudsClient, which is licensed under version 3 of the GPL only, so those
files are GPL-3.0-only. The app built with them is shared under version 3.

The Linux tarball links to GTK 4, GLib, Cairo, Pango and BlueZ's library, which your system provides; PairFree does not ship them. The AppImage
bundles those libraries, each under its own license.

The Android app uses one library besides AndroidX and Kotlin: [hiddenapibypass](https://github.com/LSPosed/AndroidHiddenApiBypass) by LSPosed (Apache-2.0),
which lets it open the AirPods' Bluetooth channel on phones where Android hides the needed socket (see the note under the
[AirPods and Beats table](docs/devices/apple.md)).
