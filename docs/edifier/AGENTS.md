# Edifier — local-only notes

Not for the user-facing docs. The research that built this brand lives outside the repo, at `~/workspace/pairfree-work/edifier/` (the W820NB Plus protocol map, the Edifier Connect 8.4.28 APK, the jadx/apktool outputs, the decrypted product table, the mEDIFIER clone). The repo holds only the curated data (`data/edifier/`), the code and the protocol doc.

## What is proven vs. assumed

- **Proven by the mEDIFIER capture** (W820NB Double Gold, 117 frames, 0 checksum failures): v1 framing, the command set, the read sequence, the D8 query shape, LDAC and game mode on a real device.
- **Proven by the app** (Edifier Connect 8.4.28, decompiled): the Plus in the product table (id 224, service `4809a501-…`), the v1/v2 framing code, the advertisement negotiation, the D8 byte map, the English labels.
- **Assumed, never verified:** the Plus's own framing version and encryption, its D8 bytes, its advertised Bluetooth name (`EDIFIER W820NB Plus` is a guess). The session reads all three from the device at connect; nothing is hard-coded.
- **Not in the app:** pt-BR labels for these rows (written by us).

## Do not do

- Never send `07` (factory reset), `CE` (power off), `CF` (re-pair), `CD` (disconnect), `C2` (playback). LDAC set (`49`) only behind the confirmation row — it re-pairs the headphones.
- Do not hard-code a feature set for the Plus (or any model): features come from the D8 flags read at connect.
- Do not hard-code v1 as the only framing: the session negotiates by trial (v1 → v2 plaintext → v2 XOR).
- Do not invent a Bluetooth name. The guessed names are flagged as guesses in `data/edifier/commands.json` and in `docs/edifier/PROTOCOL.md` §7.
- Do not push anything to GitHub without Harley's approval (standing rule for this fork).

## Open items (all in `data/completeness.json`)

The Plus's framing/encryption, its D8 bytes, the ConneX protocol, battery charging-bit semantics, the firmware-update flow, the 68 empty-query `00` reply, EQ types 2–6 preset order, the long-rename MTU risk, other Edifier products. All need the real W820NB Plus (Harley owns one) or further app research.

## Tests

- `python -m unittest tools.test_edifier_table` — vectors re-framed, commands/models/services cross-checked. Runs locally.
- `EdifierWireTest.kt` — build/parse, v1 + v2, split reads, bad-checksum resync, the battery/XOR discriminator, the never-send list. Runs on GitHub Actions after push; it cannot be run locally (no Android build here).
