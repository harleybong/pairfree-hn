---
layout: page
title: "Open-source Edifier Connect alternative"
description: "PairFree is a free, open-source Android and Windows app that controls Edifier earbuds and headphones without the Edifier Connect app: no account, no internet access."
permalink: /open-source-edifier-app/
---

PairFree is a free, open-source Android and Windows app that controls Edifier earbuds and headphones without the Edifier Connect app: no account, no internet access.

PairFree does not need Edifier Connect to run, but only one app can hold the control connection to the earbuds at a time, so close Edifier Connect first.

## What you can control

Each model shows only the settings it has:

- Battery and firmware.
- Noise modes (normal, noise cancelling, ambient sound) and ambient sound volume.
- Game mode and scene modes, LDAC and LHDC where the model offers them, and the EQ presets its fingerprint lists.
- Prompt volume, shutdown timer, auto power-off, button modes and rename.

## On Windows and Linux too

Almost none of these brands makes a Windows app, so on a PC their earbuds are plain Bluetooth audio. PairFree for Windows is one small portable program (no installer) with the same settings as the Android app, in a window made for a mouse and with a tray icon for the battery and quick switches. It needs Windows 10 (version 1809) or 11, 64-bit, with the earbuds paired in Windows' Bluetooth settings. Edifier is covered.

PairFree for Linux is the same program, drawn with GTK 4 and a system-tray icon. It needs GTK 4 and BlueZ, with the earbuds paired in the system's Bluetooth settings. The few models it cannot open yet are listed in [docs/LINUX.md](https://github.com/Omega-Destroyer/PairFree/blob/main/docs/LINUX.md).

<p><img src="https://omega-destroyer.github.io/PairFree/screenshots/android-home.png" width="250" alt="PairFree on Android: Home"> <img src="https://omega-destroyer.github.io/PairFree/screenshots/android-sound.png" width="250" alt="PairFree on Android: Sound"> <img src="https://omega-destroyer.github.io/PairFree/screenshots/windows-home.png" width="420" alt="PairFree on Windows: Home"></p>

## Edifier models

PairFree catalogues the Edifier table: 269 products are catalogued (150 earbuds, 74 headphones, 42 speakers and 3 USB-C products catalogued only); 266 have a Bluetooth control link with a unique search UUID, 237 resolve by a guessed Bluetooth name, 1 (the W820NB Plus, on Windows) has been tried on hardware and the other 265 Bluetooth models await a hardware test.

Edifier support is read from the Edifier Connect app. Of the 269 catalogued products, 266 are Bluetooth models and 3 are USB-C products catalogued only; only the W820NB Plus has been tried with PairFree on hardware, on Windows, and the other 265 Bluetooth models await a hardware test.

If your model is not marked as tried, a device report from you adds it: see [how to help](https://github.com/Omega-Destroyer/PairFree#help-add-your-model).

## What works on each Edifier model

<div style="overflow-x:auto">
<table>
<tr><th>Model</th><th>Control link</th><th>Status</th></tr>
<tr><td>Air X</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Air X 升级版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Air+</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Atom Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Atom Dot</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Atom Dot</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Atom Lace</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Atom Max</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>AtomBuds</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>ATOMBUDS A1</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Atombuds AS02</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>ATOMBUDS at03</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>AtomBuds Plus</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>AtomBuds Plus</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>B1</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>B2</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>B2SW</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>BH 8</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>BH10</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>BS 8</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Comfo CC</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Comfo CC</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Comfo CC</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Comfo CC</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Comfo Clip</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Comfo Clip Q</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Comfo Fit</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Comfo Fit Ⅱ</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Comfo Run</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Comfo SE</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Comfo Solo</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>D-Pods</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Doo Ace</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>DreamPods</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>DreamPods 2</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>DreamPods Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>e25HD</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>e25HD</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Echo Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Echo Clip</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>EdiCall TWS600</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>EDIFIER &amp; SANY S2</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Ejoy5</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Evo Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Evo Nano</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Evo Open</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Evo Play</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Evo Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Evo Soul</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Evo Soul</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Evo Space</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>FIT CAT</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Fit900NB</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>FitBuds Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>FitFree</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>FitFree</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>FitPods</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>FitPods DSP</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>FitPods 冇心版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>FitPods 冇心版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Free Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>FunBuds</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>FunBuds 冇心版</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>FUNBUDS 哆啦A梦</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>FunBuds 小黄人</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>G1200</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>G2500 BAR</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>G2无线版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>G30 BT</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>G5无线版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>GX07</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>H180 Plus (Type C)</td><td>usb</td><td>Catalogued only (USB-C, no Bluetooth control)</td></tr>
<tr><td>H230P Type-C</td><td>usb</td><td>Catalogued only (USB-C, no Bluetooth control)</td></tr>
<tr><td>Halo 2.0 SE</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Halo Buds</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Halo Nano</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Halo PixelBar</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Halo Soundbar</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Halo Soundbar Max</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Halo Space</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>K300</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>K710W</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>K750W</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>K750W Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lambo Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lambo Pro滴滴版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lark Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lark Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lolli 3</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lolli Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lolli ANC</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lolli Pods Pro</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Lolli Pro 2</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lolli Pro 2S</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lolli Pro 3</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lolli Pro 3i</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lolli Pro 5</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lolli Pro SE</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Lolli3 ANC</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>LolliClip</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>LolliClip</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>LolliClip AI</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>LolliClip Lite</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>LolliPods 2022</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>LolliPods Max</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>LS F1</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>LS820NB PRO</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>LS880NB Pro 龙吟版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>M0</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>M125</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>M203</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>M25</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>M285</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>M285绿魔黑</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>M30 Plus</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>M30SW</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>M330</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Magic Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Magic ANC</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>MG250</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>MiniBuds2</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Minions的心情</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>MP85</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>MR3BT</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>MR5BT</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>MT2 Free</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>MT6</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>MT6 Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>N300</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>NB2 Genie</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>NeoBuds Evo</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>NeoBuds Planar</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>NeoBuds Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>NeoBuds Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>NeoBuds Pro 2</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>NeoBuds Pro 2</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>NeoBuds Pro 3</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>NeoBuds S</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>NeoBuds S</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>NeoDots</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>New Play</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>NEW-X PRO</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>NewSound Buds</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>NewSound Clip</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>NewSound Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>P180 USB-C</td><td>usb</td><td>Catalogued only (USB-C, no Bluetooth control)</td></tr>
<tr><td>QD35</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>R1200BT</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>R1700BT+</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Retro pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Retro Pro 2</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>S3000MKII</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>S880 MKII</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Shiny 流光</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>STAX SPIRIT S10</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>STAX SPIRIT S3</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>STAX SPIRIT S3</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>STAX SPIRIT S5</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>TO-U3 Plus</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>TO-U7 Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS B10</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS B8</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS B9</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS NB</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS NB2</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS NB2 Pro</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS NB3</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS NBQ</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS1 Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS1 ANC</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS1 Pro 2</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS2</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS300 NB</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS330 NB</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>TWS5 Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Uni-Buds</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>V2</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>V3</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W110T</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W160T</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W200BT</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W200BT Free</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W200BT Plus</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W200BT SE</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W200BT经典版</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W200BT颈挂版</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W201BT</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W210BT</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W220T</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W240TN</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W280BT 19版</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W280NB</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W280NB International</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W280NB Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W280X 19版</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W281BT</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W281BT颈挂版</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W300BT</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W300BT Plus</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W320TN</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W350TN</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W380NB</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W380NB</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W800BT</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W800BT 19版</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W800BT FREE</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W800BT FREE降噪版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W800BT Plus</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W800BT Plus</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W800X</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W820NB</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>W820NB Plus</td><td>gatt, spp</td><td>Hardware tested</td></tr>
<tr><td>W820NB Double Gold</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W820NB三金标版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W820NB空间音频版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W820NB经典版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W820NB经典版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W820NB臻品版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W830NB</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W830NB</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>W860NB Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>WH500</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>WH700NB</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>WH950NB</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X Fit</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X1</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X1 Evo</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X2 Evo</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X2 Plus</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X200BT</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X2s</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X3 Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X3 Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X3 Lite</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X3 Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X5 Evo</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X5 Lite</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>X5 Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>XS1</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>XS3</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>XS3</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Z1 Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Z1 Air+</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Z1 Plus</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Z2 Plus</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Z3</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>Z3 Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Zero ACE</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Zero Air</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Zero Air 2025版</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Zero Air Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Zero Buds</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Zero Clip</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Zero Open</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Zero Pro</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Zero X</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Zero Zoo</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>Zero 喵系列</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>ZX3</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>光冷能量音箱 NEW-X</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>冇心 TO-U2</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>感官森林</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>我是Minions</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>拍拍盒子</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>拍拍耳夹</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>拍拍耳机</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>深渊监听音箱 Halo 2.0</td><td>gatt</td><td>Awaiting hardware test</td></tr>
<tr><td>漫步者•花再 N2</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
<tr><td>花再 LINE FRIENDS 联名款</td><td>gatt, spp</td><td>Awaiting hardware test</td></tr>
</table>
</div>

The same list is on [GitHub](https://github.com/Omega-Destroyer/PairFree/blob/main/docs/devices/edifier.md).

## Why use PairFree

- **No account and no internet.** The app has no internet permission, so it cannot go online.
- **One app for several brands.** The same screens for every brand, instead of one app per pair of earbuds.
- **Open source.** GPL-3.0; the protocol is documented in the repository with tests, so anyone can check what the app sends to the earbuds.
- **Small and quick:** about 8 MB on Android and 26 MB on Windows and Linux, and reproducible: the published APK can be rebuilt from the source.
- **On Windows and Linux as well as Android,** where most of these brands have no app at all.

## Get PairFree

On Android, PairFree is on [F-Droid](https://f-droid.org/packages/io.github.omegadestroyer.pairfree/) and on the [GitHub releases page](https://github.com/Omega-Destroyer/PairFree/releases/latest); it needs Android 12 or later. On Windows 10 or 11, download `PairFree.exe` from the same releases page and run it. On Linux, download `PairFree-<version>-linux-x86_64.tar.gz` from the releases page, unpack it and run `./install.sh` or `./PairFree`.

## Other brands

PairFree controls earbuds of other brands too:

- [SOUNDPEATS](https://omega-destroyer.github.io/PairFree/open-source-soundpeats-app/)
- [Soundcore](https://omega-destroyer.github.io/PairFree/open-source-soundcore-app/)
- [Bose](https://omega-destroyer.github.io/PairFree/open-source-bose-app/)
- [JBL](https://omega-destroyer.github.io/PairFree/open-source-jbl-app/)
- [Sony](https://omega-destroyer.github.io/PairFree/open-source-sony-app/)
- [Samsung Galaxy Buds](https://omega-destroyer.github.io/PairFree/open-source-galaxy-buds-app/)
- [AirPods and Beats](https://omega-destroyer.github.io/PairFree/open-source-airpods-beats-app/)
- [Nothing and CMF](https://omega-destroyer.github.io/PairFree/open-source-nothing-app/)
- [Google Pixel Buds](https://omega-destroyer.github.io/PairFree/open-source-pixel-buds-app/)
- [QCY](https://omega-destroyer.github.io/PairFree/open-source-qcy-app/)
- [1MORE](https://omega-destroyer.github.io/PairFree/open-source-1more-app/)
- [EarFun](https://omega-destroyer.github.io/PairFree/open-source-earfun-app/)
- [Cambridge Audio](https://omega-destroyer.github.io/PairFree/open-source-cambridge-app/)
- [Sennheiser](https://omega-destroyer.github.io/PairFree/open-source-sennheiser-app/)
- [Jabra](https://omega-destroyer.github.io/PairFree/open-source-jabra-app/)
- [Skullcandy](https://omega-destroyer.github.io/PairFree/open-source-skullcandy-app/)
- [Baseus](https://omega-destroyer.github.io/PairFree/open-source-baseus-app/)
- [Dell Audio](https://omega-destroyer.github.io/PairFree/open-source-dell-app/)
- [Fairphone](https://omega-destroyer.github.io/PairFree/open-source-fairbuds-app/)
- [Moondrop](https://omega-destroyer.github.io/PairFree/open-source-moondrop-app/)
- [Huawei and Honor](https://omega-destroyer.github.io/PairFree/open-source-huawei-app/)
- [OnePlus, OPPO and realme](https://omega-destroyer.github.io/PairFree/open-source-oneplus-app/)
- [Yandex](https://omega-destroyer.github.io/PairFree/open-source-yandex-app/)
- [Beyerdynamic](https://omega-destroyer.github.io/PairFree/open-source-beyerdynamic-app/)
- [Teufel](https://omega-destroyer.github.io/PairFree/open-source-teufel-app/)
- [Motorola](https://omega-destroyer.github.io/PairFree/open-source-motorola-app/)
- [KZ](https://omega-destroyer.github.io/PairFree/open-source-kz-app/)
- [Xiaomi](https://omega-destroyer.github.io/PairFree/open-source-xiaomi-app/)
- [TOZO](https://omega-destroyer.github.io/PairFree/open-source-tozo-app/)
- [Walker's](https://omega-destroyer.github.io/PairFree/open-source-walkers-app/)
- [EPOS](https://omega-destroyer.github.io/PairFree/open-source-epos-app/)

---

PairFree is an independent project. It is not affiliated with or endorsed by SOUNDPEATS, Anker, Samsung, Sony, Bose, Harman (JBL), Apple, Nothing, Google, QCY, 1MORE, EarFun, Cambridge Audio, Sennheiser, Jabra, Skullcandy, Huawei, Honor, OnePlus or OPPO; the names are used to say which earbuds it works with.
