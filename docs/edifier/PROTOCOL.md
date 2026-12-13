# Edifier protocol (whole Edifier Connect catalogue)

Implemented in the fork (`EdifierTalk`, `EdifierSpec`, `data/edifier/`). Only the W820NB Plus has been tried on hardware (the Windows program). The decompiled Edifier Connect 8.4.28 has one command stack for all 269 products in its table, whatever chip a model carries: ProductScheme is a chip label, not a protocol. Framing is v1 legacy or v2, negotiated per device, and features are gated by the D8 fingerprint. The W820NB family speaks the v1 framing. One frame is `AA | LEN | CMD | PAYLOAD | CHK_H | CHK_L`, `LEN = 1 + payload`, total `LEN + 4`, 16-bit big-endian checksum `(0x2019 + sum of all preceding bytes) & 0xFFFF`. There is no XOR and no `EC` app code. Evidence: the mEDIFIER capture of the W820NB Double Gold (117 frames, 0 checksum failures) and the Edifier Connect 8.4.28 app's own code. Status: recorded for the framing, read for the app's code.

## 1. Scope and family boundaries

This covers every product in the app's table: 269 products, earbuds, headphones, neckband models and speakers, catalogued in `data/edifier/commands.json` with their search, service, read, write and SPP UUIDs. Three USB-C products have no Bluetooth control link in the table. Identification is by search or service UUID first; Bluetooth names are guesses and a shared or generic name never decides the model alone. Evidence: the app's `assets/products_release.json` (decrypted, 269 products), the decompiled command stack, the mEDIFIER capture. Status: read.

"Double Gold" is mEDIFIER's name for the LDAC variant it captured. It is **not** the Plus: the app lists `W820NB 双金标版` (id 187) as a separate model with search UUID `00007900-…` and service `48097901-…` — exactly the UUIDs in mEDIFIER's capture — while the Plus is id 224 with search `0000a500-…` and service `4809a501-…`. Treat "Double Gold = Plus" as disproved, not a hypothesis. Evidence: the app's product table; the mEDIFIER capture. Status: read.

## 2. The device

| | W820NB (base) | W820NB Plus | W820NB "Double Gold" |
|---|---|---|---|
| Edifier model | EDF200046 | **EDF200118** | unknown (variant of the W820NB) |
| Bluetooth | 5.0 | **5.2** | 5.0 (assumed, same shell) |
| Codecs | SBC | **LDAC, SBC** | LDAC (captured) |
| Playtime | ANC on 29 h / off 49 h | ANC on 33 h / off 49 h (SBC) | as base (assumed) |
| Driver | 40 mm dynamic, titanium diaphragm | 40 mm dynamic, titanium-coated | as base |
| ANC | hybrid, up to 38 dB | hybrid | hybrid |
| Game mode | marketed ("low latency for game mode") | marketed | **confirmed by capture** |
| Multipoint | not advertised | not advertised | no command found |

Sources: Edifier's software-update page (W820NB Plus = EDF200118, support until 2029-12-31, "via Edifier ConneX App"), retailer spec pages, mEDIFIER README ("Tested on W820NB, W820NB Double Gold and W200BT Plus only (Maybe works for W820NB Plus and W820NB somehow)").

Edifier's page says the Plus gets extra features "via Edifier ConneX App", its newer app. The Plus is supported by both Connect and ConneX; whether ConneX speaks the same protocol is unknown. blocked: ConneX is a separate app with no references in the decompiled Connect code; checked: the decompiled `classes.dex`/`classes2.dex`/`classes3.dex` were searched for "connex"/"connectmagic" (no matches); the manifest only lists package `com.edifier.connectmagic` in `<queries>`.

## 3. Transports

Two transports carry the same frames.

### 3.1 Classic Bluetooth SPP (RFCOMM)

- Service UUID: `EDF00000-EDFE-DFED-FEDF-EDFEDFEDFEDF` (mEDIFIER `commrfcomm.h`; also the HyperEars doc and the fork's own `data/wishlist.json` entry `edifier-wh700nb-pro`).
- Fallback: RFCOMM channel 1 (`createRfcommSocket(1)`), per the HyperEars doc. mEDIFIER's Qt code connects by service UUID only.
- mEDIFIER on Windows uses RFCOMM; on Android it prefers BLE. Evidence: mEDIFIER `commrfcomm.h`, `Qt/devices/basedevice.cpp`. Status: read.

### 3.2 Bluetooth LE (GATT)

- Service UUID is **per model**, pattern `4809????-1a48-11e9-ab14-d663bd873d93`:
  - W820NB: `48093801-1a48-11e9-ab14-d663bd873d93`
  - W820NB Double Gold: `48097901-1a48-11e9-ab14-d663bd873d93`
  - W820NB Plus: **`4809a501-1a48-11e9-ab14-d663bd873d93`** (Edifier Connect 8.4.28 product table, id 224; search UUID `0000a500-0000-1000-8000-00805f9b34fb`).
- mEDIFIER accepts any service whose UUID contains `-1a48-11e9-ab14-d663bd873d93`.
- RX characteristic: Notify property, UUID containing `2-1a48-11e9-ab14-d663bd873d93` (i.e. 3rd group ends in `2`), or the specials `00001000-0000-1000-8992-00805f9b34fb`, `48090001-1a48-11e9-ab14-d663bd873d93`.
- TX characteristic: Write property, UUID containing `3-1a48-11e9-ab14-d663bd873d93`, or the specials `00001000-0000-1000-8993-00805f9b34fb`, `48090002-1a48-11e9-ab14-d663bd873d93`. (In practice: service `…01`, RX `…02`, TX `…03` of the same `4809????` prefix.)
- Notifications enabled with CCCD `0100`; writes chunked to **20 bytes** with **50 ms** between chunks (`commble.h`: `maxPacketLen = 20`, `packetDelayMs = 50`).
- Same frame format and checksum as SPP; packets are reassembled from notifications and dropped after a 5 s timeout (`packetTimeoutMs = 5000`). Evidence: mEDIFIER `commble.h`, `commble.cpp`; the app's product table. Status: read.

For PairFree on Android the BLE path is implemented first (as mEDIFIER does on Android); SPP/RFCOMM is the fallback on Android and the Windows/Linux path.

## 4. Frame format

### 4.1 Legacy (v1) — the confirmed path for the family

```
App -> device:  AA LEN CMD PAYLOAD... CHK_H CHK_L
Device -> app:  BB LEN CMD PAYLOAD... CHK_H CHK_L   (or CC as head, see below)
```

| Field | Size | Meaning |
|---|---|---|
| Head | 1 | `0xAA` send, `0xBB` or `0xCC` receive |
| LEN | 1 | `1 + payload length` (CMD byte + payload) |
| CMD | 1 | command (table in §5) |
| PAYLOAD | 0..N | command data, **plaintext, no XOR** |
| CHK | 2 | big-endian `(0x2019 + sum of all preceding bytes) & 0xFFFF` |

Total frame length is `LEN + 4`. The receiver accepts heads `0xBB` and `0xCC` (`comm.cpp: getPacketLenInBuffer`); `0xCC` appears as the response head for the EQ-preset set (`C4`), rename (`CA`) and shutdown-timer (`D1`/`D2`) replies, while most other replies use `0xBB`. A 2-byte checksum that starts with `0x21` for short frames is the checksum's high byte, not a field: e.g. `AA 02 C1 01 21 87` is `0x2019 + (AA+02+C1+01) = 0x2187`.

Verified: a script checked every frame in `medifier/doc/KnownCommands/W820NB_Double_Gold.txt` (117 frames, both directions): head in `{AA, BB, CC}`, length `== LEN + 4`, checksum matches. **0 failures.** Evidence: the capture; the re-framing script (see `tools/test_edifier_table.py`, which re-frames the vectors in `data/edifier/vectors.json`). Status: recorded.

Worked examples (from the capture):

- Set ANC mode 02: `AA 02 C1 02 21 88` (plaintext `C1 02`, checksum `0x2188`).
- Battery query: `AA 01 D0 21 94`; reply `BB 02 D0 4D 21 F3` = 0x4D = 77%.

### 4.2 BES (v2) — the other generation, negotiated, not assumed

The app supports two protocol versions and negotiates them per device from the BLE advertisement (`BLEManager.java`, manufacturer ID 2016 = 0x07E0): `encryption = manufacturerData[last byte]` (0 = plaintext, 16 = XOR 0xA5) and `bleVersion = manufacturerData[second-to-last byte]` (1 = legacy v1, 2 = BES v2); fallback is encryption 0, version 1. v2 frames are `AA EC CMD LEN_H LEN_L PAYLOAD CRC8` (app code 236 = 0xEC, 1-byte checksum, total `LEN + 6`, payload XOR 0xA5 when encryption is on). The `ProductScheme = 'BES'` label in the product table does **not** by itself mean v2 framing. The Plus's actual framing is decided by its own advertisement bytes — the mEDIFIER capture proves v1 for the Double Gold only. Evidence: `CommandManager.java`, `CommandBean.java`, `ECCommand.java` (`SendHeader = 170`, receive heads 187/204, `BleV1CRCCode = 8217`); `BLEManager.java`; the HyperEars BES doc's worked examples (`AA EC D8 00 00 6E`; `BB EC D0 00 01 99 11`). Status: read.

The transport API exposes no advertisement manufacturer data, so the session negotiates by trial instead: v1, then v2 plaintext, then v2 XOR; the first valid reply locks the framing, and the battery reply tells v2 plaintext from v2 XOR (a percent over 100 that decrypts with XOR 0xA5 to one at or under 100 flips encryption on). See §10. Evidence: `brands/Transport.kt` was read and holds no generic advertisement manufacturer-data accessor (only QCY's `findQcy` returns an advert). Status: read.

## 5. Command table (W820NB family)

From `medifier/doc/KnownCommands/W820NB_Double_Gold.txt` (captured traffic) and `medifier/Qt/devices/basedevice.cpp` (implementation). "R" = response head seen in the capture.

| CMD | Name | Send payload | Reply payload |
|---|---|---|---|
| `05` | Prompt volume query | — | 1 byte, 0–15 (seen 01, 03, 05, 06, 07, 0F) |
| `06` | Prompt volume set | 1 byte, 0–15 | (none captured) |
| `07` | Factory reset | — | (none; device resets) |
| `08` | Game mode query | — | 1 byte: `00` off / `01` on |
| `09` | Game mode set | 1 byte: `00` off / `01` on | `BB 02 09 <v>` echo |
| `48` | LDAC query | — | 1 byte: `00` off / `01` 48 kHz / `02` 96 kHz |
| `49` | LDAC set | 1 byte: `00` off / `01` 48 kHz / `02` 96 kHz | `BB 02 49 <v>` echo. **Triggers re-pairing** (mEDIFIER: lowest priority) |
| `68` | Custom EQ set / query | 6-byte per-band payload when setting (app's `setSingalEq`/`setSingleCustomEq`); **empty payload in the app's read-settings sequence** | 1 byte `00` to the empty-payload query (meaning open); in the app's table 68 is `custom_eq_set` (`CommandIndex.java`) |
| `C1` | Noise mode set | `01` normal / `02` ANC / `03 <vol+6>` ambient | `BB 03 C1 <mode> <vol+6>` (ambient vol echoed, `06` = level 0) |
| `C2` | Playback control | `00` play / `01` pause / `02` vol up / `03` vol down / `05` prev / `04` next | (none captured) |
| `C3` | A2DP / playback status query | — | 1 byte `03` (app name: `a2dp_query`, `CommandIndex.java`; meaning of `03` unknown) |
| `C4` | EQ preset set | `00` Classic / `01` Pop / `02` Classical / `03` Rock | `CC 02 C4 <v>` echo |
| `C6` | Firmware version query | — | 3 bytes, shown as hex dotted, e.g. `03 00 02` → "3.0.2" |
| `C8` | MAC address query | — | 6 bytes MAC |
| `C9` | Device name query | — | UTF-8 name |
| `CA` | Rename | UTF-8 name (max 24 chars W820NB, 30 Double Gold) | `CC 02 CA 01` |
| `CC` | Noise + ambient query | — | 2 bytes: `<mode 01/02/03> <vol+6>` |
| `CD` | Disconnect Bluetooth | — | (none) |
| `CE` | Power off | — | (none) |
| `CF` | Re-pair (enter pairing) | — | (none) |
| `D0` | Battery query | — | 1 byte percent (single battery; this is a headphone, not TWS) |
| `D1` | Shutdown timer set | `00 <minutes>`: 05/0F/1E/3C/B4 = 5/15/30/60/180 min | `CC 02 D1 01` |
| `D2` | Shutdown timer off | — | `CC 02 D2 01` |
| `D3` | Shutdown timer query | — | `BB 02 D3 00` (off) or `BB 03 D3 00 <minutes>` (on) |
| `D5` | EQ preset query | — | 1 byte: `00` Classic / `01` Pop / `02` Classical / `03` Rock |
| `D6` | Auto power-off set | `00` off / `01` on | (none captured) |
| `D7` | Auto power-off query | — | 1 byte `00`/`01` |
| `D8` | Device fingerprint query | — | 21-byte capability bitmap (content masked in the public capture as `xxxxyyyy`); fully decoded from the app's `D8Bean.java` — see §5.1. The Plus's own D8 bytes are still unknown. |
| `F0` | Button modes query | `0A` | `BB 03 F0 0A <mask>` |
| `F1` | Button modes set | `0A <mask>`: bit 0 (1) normal, bit 1 (2) ANC, bit 2 (4) ambient — which modes the physical button cycles through | `BB 03 F1 0A <mask>` echo |

Ambient volume: level −3…+3 maps to byte `03…09` (byte = level + 6); setting it also switches to ambient mode. mEDIFIER's read-settings sequence, 150 ms apart: `D0, C8, C6, CC, C9, D5, 08, F0 0A, 48, 05, D3, D7` (each only if its UI group is visible for the model). Evidence: the capture; `basedevice.cpp`. Status: recorded.

Never send: `07` factory reset, `CE` power off, `CF` re-pair, `CD` disconnect Bluetooth (it would drop the connection PairFree is using), `C2` playback control (the phone's media keys handle play/pause/volume; PairFree has no player). `49` (LDAC set) only behind a confirmation, because it re-pairs the headphones. Firmware update is a separate flow and is not in this table. Evidence: the app's `CommandIndex.java`; mEDIFIER's danger list. Status: read.

### 5.1 D8 fingerprint — capability bitmap (decoded from the APK)

From `product_connect/command/bean/base/D8Bean.java` (Edifier Connect 8.4.28). The D8 reply payload is byte-indexed (byte 24 unused; up to 28 bytes). The mEDIFIER capture's D8 reply was 21 bytes (bytes 0–20 only). The app builds the device's feature list and settings list from these flags (`CommandParserHelper.java`: `parseD8`, `getEarphoneSettings`).

| Byte | Meaning |
|---|---|
| [0] B0 | bit 7 TWS, bit 6 peer, bit 5 R-channel, bits 0–3 `ancValue` (ANC supported iff `ancValue > 0` on v1) |
| [1] | battery display flag |
| [2] | query name |
| [3] | rename support + name limit: 1→24, 2→30, 3→29, 4→35, 5→30, 6→24 chars (mEDIFIER's W820NB 24 / Gold 30 fit values 1 and 2) |
| [4] | query MAC |
| [5] | query firmware |
| [6] | disconnect A2DP |
| [7] | re-pair |
| [8] | auto-shutdown-no-audio |
| [9] | shutdown timer (value = max minutes; supported if > 0) |
| [10] | power off |
| [11] | show manual |
| [12] B12 | OTA bits (Android SPP/BLE, iOS SPP/BLE), ShareMe, tap reset, step count, voice switch |
| [13] | EQ type — drives the preset list: 1 = Classic/Pop/Classical/Rock, 2 = +Dance/Blues, 3 = Classic/Pop/Rock, 4 = +Custom, 5/6 = Surround/Game presets |
| [14] | skin (UI theme/skin id; feeds the tap-layout choice) |
| [15] B15 | shake bits |
| [16] | tap/button config type (tap settings shown if > 0, or B20 "btn") |
| [17] B17 | bit 0 LED, bit 1 beep switch, bit 2 in-ear detection, bit 3 tap sensitivity, bit 4 beep volume, bit 5 device reset, **bit 6 game mode**, bit 7 show box battery |
| [18] B18 | bit 0 fit detection, bit 1 LHDC, **bit 2 LDAC**, bit 3 earmuffs switch, bit 4 wind noise, bit 5 leak detection, bit 6 clear pairing record, bit 7 light color |
| [19] B19 | input source, volume, dragon sound, ambient-light timer, show music info, pressure, touch, ambient light |
| [20] B20 | bit 0 sound space, bit 1 prompt tone, bit 2 HiRes, bit 3 button, bit 4 hearing protection, bit 5 time calibration, bit 6 recovery, **bit 7 one-drag-two (multipoint)** |
| [21] B21 | time calibration, fast charge, denoise mode, study, smart light, beep set, data upload, night run light |
| [22] B22 | HD audio codec, sound pickup light, healthy tip, Bluetooth pair record, ultra audio res |
| [23] B23 | saving mode, mic, heart rate, line HiRes, sound channel setting |
| [25] B25 | dongle, bass, headset state, blood oxygen, EQ tips, text, smart no-take-off, pixel screen |
| [26] B26 | HWA, translate, BLE of box, time calibration, headset recording, power-on vol memory, TF setting, pickup mic |
| [27] B27 | bit 0 linkage power switch |

Implication for the Plus: whether it gets game mode, LDAC, multipoint, EQ presets, timer, tap settings etc. in the official app is decided by **its own D8 bytes** — none of which are known until the real device is queried. The Double Gold's D8 bytes are also unknown (masked in the capture); only its *behavior* (LDAC, game mode, 4 EQ presets, timer, rename max 30) is proven. Evidence: `D8Bean.java`, `CommandParserHelper.java`. Status: read.

### What is NOT in this protocol

- **No custom/parametric EQ.** Only the 4 presets above. There is no EQ-bands command; PairFree's `BandEq` does not apply. The 68 write format (6-byte per-band payload) was not decoded. blocked: the app's `setSingalEq`/`setSingleCustomEq` writes were not captured and the per-band layout is not in the decompiled code in a form PairFree can use; checked: the capture shows only the empty-payload 68 query (reply `00`); `CommandIndex.java` names 68 `custom_eq_set`; the research table `data/edifier/research/commands.json` records the write as unknown.
- **No multipoint command.** Nothing in the capture or in mEDIFIER switches a second-device connection; the model does not advertise multipoint. D8 byte 20 bit 7 is a capability flag only. blocked: no command for it exists in the capture, in `basedevice.cpp` or in the app's `CommandIndex.java`; checked: the capture's command list (§5), `basedevice.cpp`'s read sequence, and `CommandIndex.java` were all read and hold no multipoint write.
- **No touch controls** (this is a headphone with physical buttons; `F1` configures which modes the button cycles).
- **No per-ear battery / case battery** (single battery, `D0`).
- **No in-ear detection, no wear detection.**

## 6. Feature matrix by variant (mEDIFIER UI visibility)

`deviceinfo.json` `HiddenFeatures` — what mEDIFIER hides per model:

| Feature | W820NB | Double Gold (≈ Plus?) |
|---|---|---|
| Noise modes + ambient volume | yes | yes |
| EQ presets (C4/D5) | **hidden** | yes |
| Button modes (F1/F0) | **hidden** | yes |
| LDAC (48/49) | shown in UI, hardware unconfirmed (SBC-only specs) | **confirmed by capture** |
| Game mode (08/09) | shown in UI, unconfirmed | **confirmed by capture** |
| Prompt volume (05/06) | yes | yes |
| Shutdown timer (D1/D2/D3) | yes | yes |
| Auto power-off (D6/D7) | yes | **hidden** |
| Rename (CA, max 24) | yes | yes (max 30) |

Visibility in mEDIFIER's UI is not proof of hardware support: the base W820NB shows LDAC/game-mode controls in the UI but is SBC-only on paper. Only the Double Gold capture proves LDAC and game mode on a real device. **The official app does it differently:** it builds the feature/settings lists from the device's own D8 fingerprint (`CommandParserHelper.java`, `parseD8`/`getEarphoneSettings`) — so for the Plus, the D8 bytes are the authority, and mEDIFIER's `HiddenFeatures` are only a hint about what the Gold reports. Evidence: `deviceinfo.json`; the capture. Status: read.

## 7. Model identification (for PairFree)

What is known:

- Bluetooth names: `EDIFIER W820NB` (base; the Plus is presumably `EDIFIER W820NB Plus` — **not confirmed from the app**; the product table has no Bluetooth name field). The name is a guess; the service UUID is the reliable identifier.
- SPP service UUID (whole family): `EDF00000-EDFE-DFED-FEDF-EDFEDFEDFEDF`.
- BLE service UUIDs: `48093801-…` (W820NB), `48097901-…` (Double Gold), **`4809a501-…` (Plus — confirmed from the app's product table, id 224)**; search UUIDs `00003800-…`, `00007900-…`, `0000a500-…` respectively (`ProductConstant.java`: `W820NB`, `W820NB_GOLD`, `W820NB_PLUS`).
- Fingerprint query `D8` returns 21 bytes (content unknown for the Plus; the byte map is decoded in §5.1).
- Edifier model numbers: W820NB `EDF200046`, W820NB Plus `EDF200118` (Edifier's software-update page).

For PairFree's `data/identify.json`: the brand word is `edifier`; the Plus's service UUID `4809a501-…` is in the corpus with the guessed name `EDIFIER W820NB Plus`; the SPP service UUID is already recorded in the fork's wishlist (`edifier-wh700nb-pro`, issue #243). A generic fallback on the brand word plus the service UUID is the sane identification. Evidence: the app's product table; `ProductConstant.java`. Status: read.

## 8. Legacy protocol vs. HyperEars BES v2 (W860NB Pro)

The HyperEars document (`hyperears-bes-protocol.md`) describes a **different generation**:

| | W820NB family (legacy, this file) | W860NB Pro / Evo Pro / FitBuds Turbo (BES v2) |
|---|---|---|
| Frame | `AA LEN CMD PAYLOAD CHK16` | `AA EC CMD LEN_H LEN_L PAYLOAD CRC8` |
| App code | none | `0xEC` |
| Payload | plaintext | XOR `0xA5` (except FitBuds Turbo, plaintext) |
| Checksum | 16-bit `(0x2019 + sum) & 0xFFFF`, big-endian | 1 byte, sum of preceding bytes `& 0xFF` |
| Battery | `D0` → 1 byte % | `D0` → 1 byte % (same code, different framing) |
| ANC query/set | `CC` / `C1 [slot][value]` | `CC` / `C1 [slot][value]` (same codes; slots differ: `0x10` on W860NB Pro, `0x1B` on Evo Pro) |
| Function query | `D8` fingerprint, 21-byte reply | `D8` capabilities bitmap |
| Game mode | `08` query / `09` set, 1 byte | `08` query / `09` set, 1 byte (FitBuds Turbo, plaintext) |
| Device state | — | `F2` (TWS left/right/case) |
| Verified on | W820NB Double Gold (mEDIFIER capture) | W860NB Pro (live), Evo Pro, FitBuds Turbo |

Shared across both generations: the SPP UUID, the command codes `D0`/`CC`/`C1`/`D8`/`08`/`09`, and the idea of a capabilities query. The HyperEars doc itself says the W820NB is "based on BES/Edifier family protocol speculation, not verified on real hardware" — that speculation is **wrong about the framing** for the W820NB: no `EC` app code, no XOR, no 1-byte CRC. Do not reuse the BES v2 framing for the W820NB family. Evidence: the HyperEars doc; the capture; the app's code. Status: read.

## 9. The PairFree implementation

- **Session** (`android/protocol/.../protocol/edifier/EdifierTalk.kt`): a `SessionTalk<EdifierMessage>` over BLE GATT first, classic SPP as fallback. Opening reads, 150 ms apart as mEDIFIER does: D0 (battery first — its reply discriminates v2 plaintext from v2 XOR), D8 (fingerprint, gates everything), C8, C6, CC, C9, D5, 08, F0 0A, 48, 05, D3, D7, 68 (empty-payload query, as the app sends it). `poll()` asks D0 every 30 s.
- **Framing negotiation by trial** (the transport API exposes no advertisement manufacturer data): v1 → v2 plaintext → v2 XOR, driven by `unanswered()` re-queueing the opening reads; the first valid reply locks the framing in `feed()` (the parser is version-agnostic: second byte `0xEC` = v2, else the v1 length); the battery reply discriminates v2 plaintext from v2 XOR. `resends = 0`, `closeWhenUnanswered = false`.
- **Strict D8 gating:** a row appears only when its read answered AND the D8 flag allows it; before D8 arrives nothing D8-gated is offered. `publishShared()` re-evaluates after every read.
- **State mapping:** battery D0 → single percent; noise CC → mode + ambient level; game 08 → `Command.GAME_MODE`; LDAC 48 → a 3-option brand Choice (off/48 kHz/96 kHz, behind a confirmation — it re-pairs); EQ presets D5 → a 4-option list (no `BandEq`); button modes F0 → 3 toggles; prompt volume 05 → level 0–15; shutdown timer D3 → off/5/15/30/60/180 min; auto power-off D7 → toggle; rename CA → text row (max from D8 byte 3, 24 by default).
- **EQ preset option order by D8 byte 13:** 1 = [classic, pop, classical, rock]; 2 = +[dance, blues]; 3 = [classic, pop, rock]; 4 = type 1 + [custom]; 5/6 = [surround, game] (order assumed: Surround then Game). Only type 1 is proven by the capture; the rest are the app's decoding. "custom" is shown when the earbuds hold it but cannot be picked (the 68 write format is unknown).
- **Rows** (`data/edifier/rows.json`, generated `EdifierRows.kt`): 10 rows — ambient level, auto power-off, three button-mode toggles, EQ preset, LDAC (with confirm), prompt volume, rename, timer. Groups: `noise` (HOME), `sound_effects` (SOUND), `connection` (DEVICE), `function_buttons` (CONTROLS).
- **MTU:** the GATT spec asks for 64, covering the longest frame (a 30-character rename at 35 bytes); the app chunks to 20 bytes, so a smaller negotiated MTU would need session-level chunking. blocked: the session has no chunking yet; checked: `EdifierSpec.open()` asks for MTU 64 in `GattSpec`, and the longest frame the session builds is the 30-char rename (35 bytes).
- **Write echoes are read as reads:** 09 → game mode, 49 → LDAC, C1 → noise mode, C4 → EQ preset, F1 → button mask (same payload layouts as the reads). D1/D2/CA/06/D6 replies are bare acks; their read-backs confirm.
- **Remembered name and button modes:** the earbuds forget both on power-off, and the official app never re-applies them, so PairFree remembers what the user set (`EdifierDesired`, backed by the app's settings under keys of the device's address) and re-applies each once per connect when the earbuds report something else — only when different, since renaming may reboot the earbuds. The Bluetooth name the phone shows is the pairing's, not the earbuds', so it only changes on re-pairing.
- **Reply timeouts:** `replyMs = 0` for the 06 (prompt volume set) and D6 (auto power-off set) writes (no reply captured); their read-backs confirm them.
- **Labels:** the exact English labels come from the app's `res/values/strings.xml`; the pt-BR labels were written by us (`values-pt-rBR/strings.xml` has only 101 Material-library strings, none of these). Evidence: `apktool-out/res/values/strings.xml`, `res/values-pt-rBR/strings.xml`. Status: read.
- **Tests:** `android/protocol/.../protocol/edifier/EdifierWireTest.kt` (build/parse, v1 + v2, split reads, bad-checksum resync, the battery/XOR discriminator, the never-send list) and `tools/test_edifier_table.py` (vectors re-framed, commands/models/services cross-checked). The Kotlin test runs on GitHub Actions after push; the Python test runs locally.

## 10. Open items (needs the real W820NB Plus)

These are settled only by connecting a real W820NB Plus. Each is also an item in `data/completeness.json`.

- **The Plus's framing version and encryption.** blocked: only the real device's advertisement bytes (manufacturer ID 2016, last byte = encryption, second-to-last = version) or a live capture settles it; checked: `BLEManager.java` was read and the negotiation is implemented by trial in the session, but no Plus has ever been connected.
- **The Plus's own D8 bytes.** blocked: the D8 reply comes only from the device; checked: `D8Bean.java` fully decodes the bitmap (§5.1) and the session gates every row on it, but the Plus's bytes were never read (the capture's D8 reply was masked).
- **Whether the Plus exposes anything the Double Gold does not** (e.g. auto power-off, which Double Gold hides) — decided by the Plus's D8 bytes (byte 8 = auto-shutdown-no-audio, byte 9 = timer, byte 20 bit 7 = multipoint).
- **Whether the ConneX app speaks the same protocol for the Plus.** blocked: ConneX is a separate app; checked: no ConneX references in the decompiled Connect code (see §2).
- **Battery percent semantics.** blocked: the charging flag in the high bit is suspected in the BES doc and unconfirmed here; checked: the BES doc's battery note was read; the capture's D0 reply (0x4D = 77%) shows no charging bit in use.
- **Any firmware-update flow.** blocked: out of scope for the first pass; checked: the app's table says `IsFirmwareUpdate = False` for the Plus, and the session never sends a firmware command.
- **The Plus's Bluetooth name as advertised** (presumably `EDIFIER W820NB Plus`) **and its advertisement manufacturer-data bytes.** blocked: the app's product table has no Bluetooth name field; checked: the table was read (id 224, no name field) and the name is recorded as a guess in `data/edifier/commands.json` and `data/identify.json`.
- **What the `00` reply to the empty-payload 68 query means.** blocked: the app sends it as a query and the device answers `00`; checked: the capture shows the empty-payload 68 query and the `00` reply, and `CommandIndex.java` names 68 `custom_eq_set`.
- **EQ types 2–6 preset order.** blocked: only type 1 (Classic/Pop/Classical/Rock) is proven by the capture; checked: the order for types 2–6 comes from the app's `CommandParserHelper.java` decoding, untested on this family.
- **Other Edifier products.** blocked: the app's table holds 269 products across several protocols; checked: only the W820NB family was researched (this file, §1).
- **The long-rename MTU risk.** blocked: a smaller negotiated MTU would need session-level chunking; checked: see §9 (MTU 64 asked for; longest frame 35 bytes).

## 11. Sources

- mEDIFIER (wh201906/mEDIFIER, MIT), cloned to `medifier/` in the research folder: `doc/KnownCommands/W820NB_Double_Gold.txt` (captured frames), `Qt/comms/comm.cpp` (frame + checksum), `Qt/comms/commble.cpp` (BLE discovery + chunking), `Qt/comms/commrfcomm.h` (SPP UUID), `Qt/devices/basedevice.cpp` (command implementations), `Qt/devices/deviceinfo.json` (model variants), `README.md` ("Tested on W820NB, W820NB Double Gold and W200BT Plus only").
- HyperEars BES protocol doc, saved as `hyperears-bes-protocol.md` (source: chenran0408/Ears-for-mi, `docs/edifier-bes-protocol.md`).
- Edifier UK software-update page (W820NB Plus = EDF200118).
- Edifier Connect 8.4.28 APK (`edifier-connect.apk`, decompiled 2026-12-09, user-authorized decompilation): `jadx-out1`/`jadx-out2`/`jadx-out3` (classes.dex, classes2.dex, classes3.dex), `apktool-out` (manifest + resources), `products_release-decrypted.json` (269 products). Key files: `product_connect/command/CommandManager.java`, `CommandBean.java`, `ECCommand.java`, `CommandIndex.java`, `product_connect/command/bean/base/D8Bean.java`, `lib_base/handler/CommandParserHelper.java`, `product_connect/connect/ble/BLEManager.java`, `product_connect/product/ProductConstant.java`, `page/common/controlsetting/ControlSettingAc.java`, `res/layout/ac_tap_w820nb_plus.xml`, `res/values/strings.xml`, `res/values-pt-rBR/strings.xml`.
- APKMirror (Edifier Connect 8.3.43 v244 / 8.4.28 v272, `com.edifier.edifierconnect`) — pages read, files not downloaded from this machine.
- PairFree fork: `docs/ADDING_A_VENDOR.md`, `data/wishlist.json` (`edifier-wh700nb-pro`, issue #243), `data/soundcore/commands.json`, `protocol/baseus/`.

## 11. The whole catalogue (2026-12-13)

The 269-product catalogue is generated from the app table. The session reads battery (D0, or F2 left/right/case for TWS), the D8 fingerprint, firmware, noise mode with the ancIndex option table, EQ presets for every eqIndex the app defines, game mode, LDAC, LHDC, multipoint where the indexed form answers, in-ear detection, LED, voice prompts, wind noise, prompt volume, shutdown timer, auto power-off, rename, scene modes, the HD codec LHDC indexes, tap sensitivity and the simple button gestures of every productIndex. Gestures with a multi-select bitmask, class2 suboptions or external data are left out. Multi-select bitmask gestures, external-data gestures, custom EQ band writes and the case screen stay unbuilt: blocked: their payloads need a device report to confirm; checked: the decompiled getControlSettingOptions and custom EQ code were read and the simple gestures were separated from the complex ones. Firmware update is never offered. Never sent: 07, C2, C7, CD, CE, CF and the OTA commands.
