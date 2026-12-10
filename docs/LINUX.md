# PairFree for Linux

PairFree for Linux is the same program as PairFree for Windows, drawn with GTK 4 in a window made for a mouse. It was asked for in
[issue #59](https://github.com/Omega-Destroyer/PairFree/issues/59), was contributed by [@YoannDev90](https://github.com/YoannDev90) ([pull request #94](https://github.com/Omega-Destroyer/PairFree/pull/94)) and comes with 0.23.0. Its Bluetooth covers both kinds of
channel earbuds use — the classic serial one and Bluetooth LE's command services — but a few models and features are not there yet. This page says which,
so nothing is a surprise.

## Needs

- A Linux desktop with BlueZ, which every mainstream distribution has. Pair the earbuds in the system's own Bluetooth settings first: PairFree works with
  the devices the system already knows, and pairs nothing itself.
- GTK 4 and BlueZ's development files to build it, found with `pkg-config` under the names `gtk4`, `gio-2.0`, `gio-unix-2.0`, `cairo` and `bluez` — on Debian or Ubuntu
  `sudo apt install pkg-config libgtk-4-dev libglib2.0-dev libcairo2-dev libbluetooth-dev`, on Fedora `pkgconf gtk4-devel glib2-devel cairo-devel bluez-libs-devel`.
- Java 17 or newer to run the build. The Kotlin/Native toolchain is downloaded the first time you build.
- For the hearing, seal and fit tests' tones: `paplay`, `pw-play` or `aplay`. The hearing and seal tests also need `pactl` (version 15 or newer,
  usually in the package `pulseaudio-utils`; it works with PipeWire too): a test turns the volume to the top and puts it back after, and without
  `pactl` PairFree does not start one.
- `zenity` or `kdialog` to import and export equalizer profiles.

## Getting it

This fork's releases do not include the Linux tarball yet, so on Linux build it from source ([Building it](#building-it) below) and run the program it makes. If it will not start, say which distribution and what it printed in a [new issue](https://github.com/harleybong/pairfree-hn/issues).

## Building it

From the repository, the Android Gradle wrapper builds the program (`-p ../desktop` points it at the desktop build):

```
cd android
./gradlew -p ../desktop :app:linkDebugExecutableLinuxX64
```

Then run it from the repository root:

```
./desktop/app/build/bin/linuxX64/debugExecutable/PairFree.kexe
```

`:app:linkReleaseExecutableLinuxX64` makes the optimised one, in `releaseExecutable/` beside it.

The Linux tests need the same headers, plus the multiarch include folder on Debian and Ubuntu (Kotlin/Native's clang does not search it by itself):

```
CPATH=/usr/include/x86_64-linux-gnu:/usr/include ./gradlew -p ../desktop :linux:linuxX64Test
```

CI runs them in the `linux-native` job, on Ubuntu 22.04 with GTK 4 and BlueZ installed.

## What it does

The same screens as the Android and Windows apps: **Home** (battery and noise control), **Sound** (the equalizer with its profiles, import and export, and
the hearing test), **Controls** (touch controls), **Device** (the earbuds' own settings and the report to paste into an issue) and **Settings**, in the same
looks. The tray icon appears in the system tray (any StatusNotifier host) with the battery and a menu. Closing the window keeps PairFree in the tray,
unless Settings says to close the app. Stock GNOME shows no tray icons without an extension (AppIndicator and KStatusNotifierItem Support); without a
tray, closing the window ends PairFree. The settings are one readable file, `PairFree.toml`, in `~/.config/pairfree/` (or `$XDG_CONFIG_HOME/pairfree/`). The **System** look follows the
desktop's dark or light preference, with a blue accent.

GTK 4 draws it, so it runs on Wayland and on X11 alike.

## Bluetooth

PairFree reaches the earbuds over two kinds of channel, and Linux has both:

- **The classic serial channel**, which most brands use: BlueZ gives the service's RFCOMM channel from SDP and PairFree opens it.
- **Bluetooth LE command services (GATT)**: BlueZ connects to the device and hands PairFree the command service's notifications and writes. This is what
  JBL's gatt models speak. The JBL Endurance Peak 4 has been tried on real earbuds on Linux: batteries, noise control and the rest, live.
- **The scan for LE adverts**, through BlueZ discovery: it finds the LE side of JBL, Sennheiser and Baseus models whose classic address does not answer,
  and Skullcandy's Qualcomm models. The scan needs the Bluetooth adapter's discovery to be allowed; PairFree starts it only while it is looking.

What is not there yet:

- **QCY's channel.** QCY earbuds cannot be opened: their protocol is read one characteristic at a time, which this build does not do yet. PairFree
  says it **could not open** the earbuds.
- **AirPods and the Beats on Apple's chips**, as on Windows: their settings channel is Apple's, and PairFree has no Linux implementation of it.
- **Bose over USB-C**, which is Windows-only.

## Updates

On the first run PairFree asks once whether it may look for updates on GitHub; **Check now** in About always asks again. It reads the latest
release from `api.github.com`, downloads `PairFree-<version>-linux-x86_64.tar.gz` and its `.sig`, checks the signature against the release key
carried in the program, and replaces only the program beside the running copy. The tarball must have the release layout, `PairFree-<version>/PairFree`;
any other layout is refused. Settings in `$XDG_CONFIG_HOME/pairfree/PairFree.toml` are not touched, and the program restarts itself. This fork's releases do not include the Linux tarball yet, so the check finds nothing to download.

The swap needs write access to the program's folder. A copy in `/usr/bin` or `/usr/local/bin` owned by root cannot be replaced from the window;
use the installer or get the new version from the [releases page](https://github.com/harleybong/pairfree-hn/releases/latest) yourself. The check
needs `curl` or `wget`, `tar` and `openssl`, the same tools the installer uses. If one is missing, PairFree says why and leaves the release page
available.

The installer's own network use is only the two release files named above, from GitHub, and only when it is run without an unpacked release.
Like the other versions, the program otherwise contacts nothing: no account, no server, nothing about you or your earbuds leaves the computer.

## Checking a problem

If PairFree cannot see the earbuds, check that Bluetooth is on and that they are listed in the system's Bluetooth settings — PairFree only uses paired
devices. For the Bluetooth path itself there is a command-line check that needs no window or app:

```
./desktop/linux/build/bin/linuxX64/debugExecutable/pairfree-linux-diag.kexe
```

(built by `:linux:linkDebugExecutableLinuxX64`). It prints what BlueZ knows, and its `channel`, `connect` and `gatt` commands retry one service by hand —
`pairfree-linux-diag gatt AA:BB:CC:DD:EE:FF`, for instance, opens a JBL command service and prints what the earbuds notify.

## For developers

The Linux side lives in `desktop/linux`: `LinuxTransport` (the adapter and the paired devices), `LinuxSdp` and `LinuxRfcommLink` (the serial channel),
`LinuxGatt` (Bluetooth LE over BlueZ's `AcquireNotify` and `WriteValue`), `LinuxTray` (the StatusNotifier tray) and `AppWindow.kt` (the GTK window).
Everything a brand does is the shared code in `desktop/ui`, `desktop/shell` and `desktop/core`; a new transport detail is the only Linux-specific work.
`docs/DESKTOP.md` is the desktop plan the build follows.
