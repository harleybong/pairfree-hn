package io.github.omegadestroyer.pairfree.protocol.newbrands

import io.github.omegadestroyer.pairfree.protocol.huawei.HuaweiPacket
import io.github.omegadestroyer.pairfree.protocol.huawei.HuaweiTlv

/**
 * The frame codecs of the upstream-0.45 brands whose framing upstream read byte for byte
 * (PairFree v0.45.0, GPL-3.0; facts read as text, code written for Sonin). Each codec only frames
 * and unframes: no command is sent anywhere until a brand is wired with its model tables and
 * tried on hardware. HONOR needs no codec here, its frame is Sonin's Huawei MBB frame already
 * ([honorFrame] delegates); Technics (Airoha RACE) and Denon (GAIA) reuse families Sonin already
 * speaks and get no new framing until their sessions are ported with their tables.
 */
public object NewBrandFrames {

    // ---- HONOR: Huawei's frame (5A, length, control 0, op, TLVs, CRC-16/XMODEM), Sonin's core. ----

    /** One HONOR message (`service << 8 | command` plus TLV fields) in the Huawei frame Sonin already sends. */
    public fun honorFrame(op: Int, fields: List<HuaweiTlv>): ByteArray =
        HuaweiPacket(op shr 8, op and 0xFF, fields).bytes()

    // ---- Bluetrum ABmate (boAt, GOBOULT, HOCO share it): seq, command, type, fragment, length, payload. ----

    public object Bluetrum {
        public const val REQUEST: Int = 1
        public const val RESPONSE: Int = 2
        public const val NOTIFY: Int = 3
        public const val HEADER: Int = 5

        /** The payload the makers' apps assume until the earbuds say how large a packet they take. */
        public const val DEFAULT_PAYLOAD: Int = 15

        /**
         * The frames of one request, split at [maxPayload]: the sequence number's low four bits
         * count frames, the fragment byte's high nibble is the frame count minus one and its low
         * nibble this frame's index.
         */
        public fun frames(seq: Int, command: Int, payload: ByteArray, maxPayload: Int = DEFAULT_PAYLOAD): List<ByteArray> {
            val room = maxPayload.coerceIn(1, 255)
            val count = if (payload.isEmpty()) 1 else (payload.size + room - 1) / room
            require(count in 1..16) { "payload too long for one Bluetrum request" }
            return (0 until count).map { index ->
                val chunk = payload.copyOfRange(minOf(index * room, payload.size), minOf((index + 1) * room, payload.size))
                byteArrayOf(
                    ((seq + index) and 15).toByte(), command.toByte(), REQUEST.toByte(),
                    (((count - 1) shl 4) or index).toByte(), chunk.size.toByte(),
                ) + chunk
            }
        }

        public class Packet(public val command: Int, public val type: Int, public val payload: ByteArray)

        /** Cuts frames out of a stream and puts fragments back together, dropping what cannot be a frame. */
        public class Reader {
            private var buffer = ByteArray(0)
            private val parts = HashMap<Int, ByteArray>()

            public fun push(bytes: ByteArray): List<Packet> {
                buffer += bytes
                val out = ArrayList<Packet>()
                while (buffer.size >= HEADER) {
                    val type = buffer[2].u8()
                    val length = buffer[4].u8()
                    if (type !in REQUEST..NOTIFY) {
                        buffer = buffer.copyOfRange(1, buffer.size)
                        continue
                    }
                    if (buffer.size < HEADER + length) break
                    val command = buffer[1].u8()
                    val fragment = buffer[3].u8()
                    val total = (fragment shr 4) + 1
                    val index = fragment and 15
                    val chunk = buffer.copyOfRange(HEADER, HEADER + length)
                    buffer = buffer.copyOfRange(HEADER + length, buffer.size)
                    if (total == 1) {
                        out += Packet(command, type, chunk)
                    } else {
                        val joined = (parts[command] ?: ByteArray(0)) + chunk
                        if (index == total - 1) {
                            parts.remove(command)
                            out += Packet(command, type, joined)
                        } else {
                            parts[command] = joined
                        }
                    }
                }
                return out
            }
        }
    }

    // ---- Shokz TLV frame: A5 5A, lengths, CRC-16/MAXIM over the body from offset 12. ----

    public object Shokz {
        public const val SET: Int = 1
        public const val GET: Int = 2
        public const val NOTIFY: Int = 3
        public const val TEST: Int = 4
        public const val MIN_SIZE: Int = 52

        private fun crc16Maxim(data: ByteArray): Int {
            var crc = 0
            for (b in data) {
                crc = crc xor b.u8()
                repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1 }
            }
            return crc xor 0xFFFF
        }

        private fun u16(v: Int) = byteArrayOf(v.toByte(), (v ushr 8).toByte())
        private fun u32(v: Int) = byteArrayOf(v.toByte(), (v ushr 8).toByte(), (v ushr 16).toByte(), (v ushr 24).toByte())

        /** Builds a frame for [direction] (one of [SET], [GET], [TEST]) of [command] carrying [value]. */
        public fun build(direction: Int, command: Int, value: ByteArray = ByteArray(0)): ByteArray {
            val n = value.size
            val body = u32(1) + u32(n + 32) + u32(2) + u32(4) + u32(direction) + u32(3) +
                u32(4) + u32(command) + u32(4) + u32(n) + value
            val crc = crc16Maxim(body)
            return byteArrayOf(0xA5.toByte(), 0x5A.toByte()) + u16(n + 44) +
                byteArrayOf(1, 0, 0, 0) + u16(n + 40) + u16(crc) + body
        }

        /** The (direction, command, value) of a whole frame, or null when it is not one or its CRC fails. */
        public fun parse(frame: ByteArray): Triple<Int, Int, ByteArray>? {
            if (frame.size < MIN_SIZE || frame[0].u8() != 0xA5 || frame[1].u8() != 0x5A) return null
            val n = frame.size - MIN_SIZE
            if (le16(frame, 2) != n + 44 || le16(frame, 8) != n + 40) return null
            val body = frame.copyOfRange(12, frame.size)
            if (crc16Maxim(body) != le16(frame, 10)) return null
            return Triple(le32(frame, 28), le32(frame, 40), frame.copyOfRange(MIN_SIZE, frame.size))
        }
    }

    // ---- UGREEN: AA control fsn cmdType lenHi lenLo payload crcHi crcLo, CRC over the payload only. ----

    public object Ugreen {
        public const val SOF: Int = 0xAA

        /** CRC16/CCITT-FALSE (poly 0x1021, init 0xFFFF), as UGREEN's own codec computes it over the payload. */
        public fun crc16(data: ByteArray): Int {
            var crc = 0xFFFF
            for (b in data) {
                crc = crc xor (b.u8() shl 8)
                repeat(8) {
                    crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1
                    crc = crc and 0xFFFF
                }
            }
            return crc
        }

        /** One request frame; [hasTlv] sets the control byte's TLV flag (bit 7). Never fragmented, never encrypted. */
        public fun encode(cmdType: Int, payload: ByteArray, hasTlv: Boolean, fsn: Int): ByteArray {
            val header = byteArrayOf(
                SOF.toByte(), (if (hasTlv) 0x80 else 0).toByte(), fsn.toByte(), cmdType.toByte(),
                (payload.size shr 8).toByte(), payload.size.toByte(),
            )
            val crc = crc16(payload)
            return header + payload + byteArrayOf((crc shr 8).toByte(), crc.toByte())
        }

        /** One TLV entry inside a payload: 1-byte type, 1-byte length, the value. */
        public fun tlv(type: Int, value: ByteArray): ByteArray = byteArrayOf(type.toByte(), value.size.toByte()) + value

        /** The (control, fsn, cmdType, payload) of a whole frame, or null when it is not one or its CRC fails. */
        public fun parse(frame: ByteArray): List<Any>? {
            if (frame.size < 8 || frame[0].u8() != SOF) return null
            val length = (frame[4].u8() shl 8) or frame[5].u8()
            if (frame.size != 6 + length + 2) return null
            val payload = frame.copyOfRange(6, 6 + length)
            val crc = (frame[6 + length].u8() shl 8) or frame[7 + length].u8()
            if (crc16(payload) != crc) return null
            return listOf(frame[1].u8(), frame[2].u8(), frame[3].u8(), payload)
        }
    }

    // ---- Philips API Command: FF 01 LEN 04 71 CMD_HI CMD_LO data XOR, LEN counts the whole frame. ----

    public object Philips {
        public fun build(command: Int, data: ByteArray = ByteArray(0)): ByteArray {
            val frame = byteArrayOf(
                0xFF.toByte(), 0x01, (data.size + 8).toByte(), 0x04, 0x71,
                (command shr 8).toByte(), command.toByte(),
            ) + data
            var xor = 0
            for (b in frame) xor = xor xor b.u8()
            return frame + xor.toByte()
        }

        /** The (command, data) of a whole frame, or null when it is not one or its XOR fails. */
        public fun parse(frame: ByteArray): Pair<Int, ByteArray>? {
            if (frame.size < 8 || frame[0].u8() != 0xFF || frame[1].u8() != 0x01 ||
                frame[2].u8() != frame.size || frame[3].u8() != 0x04 || frame[4].u8() != 0x71
            ) return null
            var xor = 0
            for (b in frame) xor = xor xor b.u8()
            if (xor != 0) return null
            return ((frame[5].u8() shl 8) or frame[6].u8()) to frame.copyOfRange(7, frame.size - 1)
        }
    }

    // ---- Lenovo BN: 42 4E flags 01 lenLE16 cmdLE16 items sumLE32; items are typeLE16 lenLE16 value. ----

    public object LenovoBn {
        public class Item(public val type: Int, public val value: ByteArray) {
            public fun bytes(): ByteArray =
                byteArrayOf(type.toByte(), (type shr 8).toByte(), value.size.toByte(), (value.size shr 8).toByte()) + value

            /** The value as an unsigned 32-bit little-endian number, or null when it does not hold four bytes. */
            public fun u32(): Long? {
                if (value.size != 4) return null
                return (value[0].u8().toLong()) or (value[1].u8().toLong() shl 8) or
                    (value[2].u8().toLong() shl 16) or (value[3].u8().toLong() shl 24)
            }

            public companion object {
                public fun u32(type: Int, v: Long): Item =
                    Item(type, byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()))
            }
        }

        /** A whole BN frame; [len] inside it is the item bytes plus 6, the checksum the 32-bit sum of all before it. */
        public fun build(flags: Int, command: Int, items: List<Item>): ByteArray {
            val payload = items.fold(ByteArray(0)) { acc, item -> acc + item.bytes() }
            val len = payload.size + 6
            val body = byteArrayOf(
                0x42, 0x4E, flags.toByte(), 0x01,
                len.toByte(), (len shr 8).toByte(), command.toByte(), (command shr 8).toByte(),
            ) + payload
            var sum = 0L
            for (b in body) sum += b.u8()
            return body + byteArrayOf(sum.toByte(), (sum shr 8).toByte(), (sum shr 16).toByte(), (sum shr 24).toByte())
        }

        /** The (flags, command, items) of a whole frame, or null when it is not one or its sum fails. */
        public fun parse(frame: ByteArray): Triple<Int, Int, List<Item>>? {
            if (frame.size < 12 || frame[0].u8() != 0x42 || frame[1].u8() != 0x4E || frame[3].u8() != 0x01) return null
            val len = le16(frame, 4)
            if (frame.size != len + 6) return null
            var sum = 0L
            for (i in 0 until frame.size - 4) sum += frame[i].u8()
            val expected = le32(frame, frame.size - 4).toLong() and 0xFFFFFFFFL
            if (sum != expected) return null
            val items = ArrayList<Item>()
            var at = 8
            val end = frame.size - 4
            while (at < end) {
                if (at + 4 > end) return null
                val size = le16(frame, at + 2)
                if (at + 4 + size > end) return null
                items += Item(le16(frame, at), frame.copyOfRange(at + 4, at + 4 + size))
                at += 4 + size
            }
            return Triple(frame[2].u8(), le16(frame, 6), items)
        }
    }

    // ---- vivo/iQOO: vendor and command big-endian inside a GAIA envelope upstream inferred, not read. ----

    public object Vivo {
        /**
         * The inner packet (vendor, command with its ack bit in a reply, payload) is read byte for
         * byte upstream; the `FF version flags length` envelope around it is upstream's inference
         * from the other GAIA brands, unconfirmed on hardware. Kept apart so the inference is
         * never mistaken for a read fact: [inner] is the fact, [envelope] is the guess.
         */
        public fun inner(vendor: Int, command: Int, payload: ByteArray = ByteArray(0)): ByteArray =
            byteArrayOf((vendor shr 8).toByte(), vendor.toByte(), (command shr 8).toByte(), command.toByte()) + payload

        /** The inferred envelope: `FF`, version, flags 0, one-byte payload length, then [inner]. */
        public fun envelope(version: Int, vendor: Int, command: Int, payload: ByteArray = ByteArray(0)): ByteArray =
            byteArrayOf(0xFF.toByte(), version.toByte(), 0, payload.size.toByte()) + inner(vendor, command, payload)
    }

    private fun Byte.u8(): Int = toInt() and 0xFF
    private fun le16(bytes: ByteArray, at: Int): Int = bytes[at].u8() or (bytes[at + 1].u8() shl 8)
    private fun le32(bytes: ByteArray, at: Int): Int =
        bytes[at].u8() or (bytes[at + 1].u8() shl 8) or (bytes[at + 2].u8() shl 16) or (bytes[at + 3].u8() shl 24)
}
