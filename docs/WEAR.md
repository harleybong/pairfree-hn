# Sonin on the watch

Companion Wear OS app (`android/wear`), same package and signature as the phone
app. The watch never talks to the earbuds: the phone publishes the live state
(name, battery left/case/right or single, noise mode and the modes the model
has, game mode, active profile, control owner) on the Wear OS data layer
whenever it changes, and the watch sends commands back. The phone executes
them through the same short channel as the widget and notification buttons
(`WidgetService`), with optimistic state on the watch that reverts if the phone
does not confirm. No polling on either side. On the watch, a data layer
listener (`SoninDataListenerService`) asks the system to re-render the tile
the moment a new state arrives, and the tile also carries a one minute
freshness interval as a safety net, so it never keeps showing the first
state it was drawn with.

Screens, identical to the approved preview: a tile (brand, name, left, case
and right battery with orange bars, one button that cycles noise), the app
(connected on phone, the three noise modes the model has, game mode when the
earbuds have it, Game/Music/Street profiles) and the PC control screen with
Resume control. Only what the connected earbuds have is shown. Portuguese,
English and Spanish, following the system. No account and no telemetry.

Direct update in the watch app: a discreet Update button at the bottom of
the app screen. Internet is used only when the user taps it. It asks GitHub
for the latest release, downloads that release's exact `sonin-wear-vX.Y.Z.apk`
asset with progress, verifies the downloaded size, and hands the file to
Android's installer. If Android has not allowed Sonin to install packages,
the watch opens the unknown-sources screen and resumes with the same
downloaded APK when the user returns and allows it. Failure shows an error
with Try again. No polling and no background check.

## Google services and F-Droid

The data layer is `play-services-wearable`, part of Google Play services: state
and commands between watch and phone pass through Google's services on the
paired devices. That is a proprietary dependency. For the F-Droid submission
this must be declared honestly: as built today the phone app links the
Play services wearable client, so an F-Droid build either carries the
NonFreeDep anti-feature or needs a build flavor without the watch bridge
(stubbed no-op) before submitting. That decision is pending with the owner;
the watch APK itself cannot be distributed by F-Droid for Wear OS. A future
alternative is a direct Bluetooth link between watch and phone, which would
remove the Google dependency.

## Battery measurement plan

No economy is promised before measuring on the owner's Watch6 Classic: install
the watch APK, use the tile and app normally for a full day with the earbuds
connected, and compare the watch battery graph (Settings, Battery) against a
similar day without the tile added. The design avoids polling: the tile reads
the last published state, and the phone publishes only on change.
