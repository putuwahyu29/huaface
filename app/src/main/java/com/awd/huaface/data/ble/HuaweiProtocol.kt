package com.awd.huaface.data.ble

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.io.ByteArrayInputStream
import kotlin.random.Random

/**
 * Huawei Link BLE wire protocol used by Gadgetbridge for Huawei Watch GT series.
 * References the open Gadgetbridge Huawei protocol specification (AGPL-3.0):
 *  - BLE Service: 0xFE86, Write: 0xFE01, Notify: 0xFE02
 *  - Packet Magic: 0x5A, Big-Endian length, slice flag, CRC-16/XMODEM footer
 *  - Payload Encoding: Tag + 7-bit VarInt length + Value (TLV)
 *  - Services: 0x01 DeviceConfig/Pairing, 0x27 WatchFaceService, 0x28 FileUpload
 */
object HuaweiBleUUIDs {
    val SERVICE: UUID = UUID.fromString("0000FE86-0000-1000-8000-00805F9B34FB")
    val WRITE: UUID = UUID.fromString("0000FE01-0000-1000-8000-00805F9B34FB")
    val NOTIFY: UUID = UUID.fromString("0000FE02-0000-1000-8000-00805F9B34FB")
    val HONOR_SERVICE: UUID = UUID.fromString("c5f0ad48-cc27-48fd-9f67-8dc8e8f4a9cb")
    val HONOR_WRITE: UUID = UUID.fromString("2a5fc8bd-3de4-43cb-9449-354bcdeccc70")
    val HONOR_NOTIFY: UUID = UUID.fromString("a563d757-b216-48bc-8a0f-e8dde1f916aa")
    val HUAWEI_SDP: UUID = UUID.fromString("82FF3820-8411-400C-B85A-55BDB32CF060")
    val HONOR_SDP: UUID = UUID.fromString("C9770A18-4C3D-453A-8AAF-D7EC7BBD2785")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")
}

sealed class HuaweiProtocolException(message: String) : Exception(message) {
    class BadMagic(
        val actual: Int,
        val detail: String = ""
    ) : HuaweiProtocolException(
        "Bad magic byte: 0x${actual.toString(16).uppercase()} (expected 0x5A)" +
            if (detail.isNotEmpty()) " [$detail]" else ""
    )
    class BadLength(val length: Int) : HuaweiProtocolException("Bad packet length: $length")
    class BadChecksum(val expected: Int, val actual: Int) :
        HuaweiProtocolException("Bad CRC16: expected 0x${expected.toString(16).uppercase()}, got 0x${actual.toString(16).uppercase()}")
    class MalformedTLV : HuaweiProtocolException("Malformed TLV payload")
    class SliceSequence(val detail: String) :
        HuaweiProtocolException("Slice sequence error: $detail")
}

fun ByteArray.toHexCompact(): String = joinToString("") { "%02X".format(it) }
fun ByteArray.toHexSpaced(): String = joinToString(" ") { "%02X".format(it) }

fun String.hexToBytesOrNull(): ByteArray? {
    val clean = replace(" ", "").replace(":", "").trim()
    if (clean.length % 2 != 0) return null
    return try {
        ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    } catch (_: Exception) {
        null
    }
}

fun intToBE32(value: Int): ByteArray = byteArrayOf(
    ((value ushr 24) and 0xFF).toByte(),
    ((value ushr 16) and 0xFF).toByte(),
    ((value ushr 8) and 0xFF).toByte(),
    (value and 0xFF).toByte()
)

fun longToBE64(value: Long): ByteArray = ByteArray(8) { i ->
    ((value ushr ((7 - i) * 8)) and 0xFFL).toByte()
}

fun shortToBE16(value: Int): ByteArray = byteArrayOf(
    ((value ushr 8) and 0xFF).toByte(),
    (value and 0xFF).toByte()
)

/** CRC-16/XMODEM matching Gadgetbridge CheckSums.getCRC16(seq, 0x0000). */
object HuaweiCrc16 {
    fun compute(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        var crc = 0
        for (i in offset until offset + length) {
            val b = data[i].toInt() and 0xFF
            crc = ((crc ushr 8) or (crc shl 8)) and 0xFFFF
            crc = crc xor b
            crc = crc xor ((crc and 0xFF) ushr 4)
            crc = crc xor ((crc shl 12) and 0xFFFF)
            crc = crc xor (((crc and 0xFF) shl 5) and 0xFFFF)
        }
        return crc and 0xFFFF
    }
}

/** Big-endian variable-length integer (7 bits per byte, MSB continuation bit). */
object HuaweiVarInt {
    fun encode(value: Int): ByteArray {
        require(value >= 0) { "VarInt must be non-negative: $value" }
        var size = 0
        var v = value
        do {
            size++
            v = v ushr 7
        } while (v != 0)
        val out = ByteArray(size)
        v = value
        out[size - 1] = (v and 0x7F).toByte()
        for (i in size - 2 downTo 0) {
            v = v ushr 7
            out[i] = ((v and 0x7F) or 0x80).toByte()
        }
        return out
    }

    fun decode(bytes: ByteArray, offset: Int): Pair<Int, Int>? {
        var result = 0L
        var i = offset
        var count = 0
        while (i < bytes.size) {
            if (count >= 5) return null
            val b = bytes[i].toInt() and 0xFF
            result += (b and 0x7F).toLong()
            count++
            if ((b and 0x80) == 0) {
                if (result > Int.MAX_VALUE) return null
                return result.toInt() to (i - offset + 1)
            }
            result = result shl 7
            i++
        }
        return null
    }
}

data class TlvItem(val tag: Int, val value: ByteArray)

class HuaweiTLV(initialItems: List<TlvItem> = emptyList()) {
    private val _items = initialItems.toMutableList()
    val items: List<TlvItem> get() = _items

    fun with(tag: Int, value: ByteArray = ByteArray(0)): HuaweiTLV =
        HuaweiTLV(_items + TlvItem(tag and 0xFF, value))

    fun withByte(tag: Int, byte: Int): HuaweiTLV =
        with(tag, byteArrayOf((byte and 0xFF).toByte()))

    fun withUInt32(tag: Int, value: Int): HuaweiTLV =
        with(tag, intToBE32(value))

    fun withUInt64(tag: Int, value: Long): HuaweiTLV =
        with(tag, longToBE64(value))

    fun withString(tag: Int, text: String): HuaweiTLV =
        with(tag, text.toByteArray(StandardCharsets.UTF_8))

    fun serialize(): ByteArray {
        val out = ByteArrayOutputStream()
        for (item in _items) {
            out.write(item.tag and 0xFF)
            out.write(HuaweiVarInt.encode(item.value.size))
            out.write(item.value)
        }
        return out.toByteArray()
    }

    fun value(tag: Int): ByteArray? = _items.firstOrNull { it.tag == (tag and 0xFF) }?.value

    fun int(tag: Int): Int? {
        val v = value(tag) ?: return null
        if (v.isEmpty() || v.size > 4) return null
        var acc = 0
        for (b in v) acc = (acc shl 8) or (b.toInt() and 0xFF)
        return acc
    }

    fun string(tag: Int): String? {
        val v = value(tag) ?: return null
        return String(v, StandardCharsets.UTF_8)
            .trim { it <= ' ' || it == '\u0000' }
    }

    override fun toString(): String = _items.joinToString(" ") { item ->
        val tagHex = "%02X".format(item.tag)
        if (item.value.isEmpty()) "$tagHex=∅" else "$tagHex=${item.value.size}B"
    }

    companion object {
        fun parse(bytes: ByteArray): HuaweiTLV {
            val items = mutableListOf<TlvItem>()
            var i = 0
            while (i < bytes.size) {
                val tag = bytes[i].toInt() and 0xFF
                i++
                // Encrypted payloads may end with one trailing padding 0x00 byte
                if (i == bytes.size && tag == 0) break
                val decoded = HuaweiVarInt.decode(bytes, i) ?: throw HuaweiProtocolException.MalformedTLV()
                val (len, lenSize) = decoded
                i += lenSize
                if (len < 0 || len > bytes.size - i) throw HuaweiProtocolException.MalformedTLV()
                items.add(TlvItem(tag, bytes.copyOfRange(i, i + len)))
                i += len
            }
            return HuaweiTLV(items)
        }
    }
}

data class HuaweiPacket(
    val serviceId: Int,
    val commandId: Int,
    val body: ByteArray
) {
    val tlv: HuaweiTLV? = if ((serviceId to commandId) in nonTlvCommands) {
        null
    } else {
        try {
            HuaweiTLV.parse(body)
        } catch (_: Exception) {
            null
        }
    }

    val isEncrypted: Boolean get() = tlv?.value(0x7C)?.firstOrNull()?.toInt() == 1
    val resultCode: Int? get() = tlv?.int(0x7F)

    companion object {
        const val MAGIC = 0x5A
        const val RESULT_SUCCESS = 100000 // 0x186A0

        private val nonTlvCommands = setOf(
            0x0A to 0x05,
            0x28 to 0x06,
            0x2C to 0x05,
            0x1C to 0x05
        )

        fun serialize(serviceId: Int, commandId: Int, body: ByteArray): ByteArray {
            val length = 2 + body.size + 1
            val out = ByteArrayOutputStream(3 + length + 2)
            out.write(MAGIC)
            out.write(shortToBE16(length))
            out.write(0x00) // unsliced
            out.write(serviceId and 0xFF)
            out.write(commandId and 0xFF)
            out.write(body)
            val withoutCrc = out.toByteArray()
            val crc = HuaweiCrc16.compute(withoutCrc)
            return withoutCrc + shortToBE16(crc)
        }

        fun serializeSliced(serviceId: Int, commandId: Int, body: ByteArray, sliceSize: Int): List<ByteArray> {
            val headerLength = 5
            val footerLength = 2
            val effectiveSlice = maxOf(sliceSize, 20)
            val maxBodySize = effectiveSlice - headerLength - footerLength
            val packetCount = (body.size + 2 + maxBodySize - 1) / maxBodySize
            if (packetCount <= 1) {
                return listOf(serialize(serviceId, commandId, body))
            }

            val frames = mutableListOf<ByteArray>()
            var offset = 0
            var slice = 0x01
            var seq = 0
            for (i in 0 until packetCount) {
                val isFirst = slice == 0x01
                val extraSvcCmd = if (isFirst) 2 else 0
                val isLast = i == packetCount - 1
                if (isLast) slice = 0x03

                val payloadBytes = minOf(maxBodySize - extraSvcCmd, body.size - offset)
                val packetSize = headerLength + extraSvcCmd + payloadBytes + footerLength

                val out = ByteArrayOutputStream(packetSize)
                out.write(MAGIC)
                out.write(shortToBE16(packetSize - headerLength))
                out.write(slice)
                out.write(seq and 0xFF)
                seq = (seq + 1) and 0xFF
                if (isFirst) {
                    out.write(serviceId and 0xFF)
                    out.write(commandId and 0xFF)
                    if (!isLast) slice = 0x02
                }
                out.write(body, offset, payloadBytes)
                offset += payloadBytes
                val frameNoCrc = out.toByteArray()
                val crc = HuaweiCrc16.compute(frameNoCrc)
                frames.add(frameNoCrc + shortToBE16(crc))
            }
            return frames
        }
    }
}

/**
 * Reassembles incoming BLE notification chunks into complete HuaweiPackets.
 */
class HuaweiPacketParser {
    private val pending = ByteArrayOutputStream()
    private val sliceBuffer = ByteArrayOutputStream()

    /**
     * Mode stream v1.0.6, hanya diaktifkan untuk model gerbang
     * (GT 6/GT 7/Band 11/11 Pro). Default false = perilaku v1.0.5
     * persis untuk model yang sudah kompatibel. Di mode stream:
     * buffer slice yang sedang dirakit tidak dibuang saat chunk
     * tanpa magic lewat, resync hanya menerima kandidat 0x5A yang
     * panjangnya masuk akal (dan CRC-nya cocok bila frame lengkap),
     * dan urutan slice divalidasi.
     */
    var streamMode: Boolean = false
    private var expectedSliceSeq: Int? = null

    fun reset() {
        pending.reset()
        sliceBuffer.reset()
        expectedSliceSeq = null
    }

    private fun findResyncCandidate(buffer: ByteArray, from: Int): Int {
        var i = from
        while (i < buffer.size) {
            if ((buffer[i].toInt() and 0xFF) != HuaweiPacket.MAGIC) { i++; continue }
            if (buffer.size - i < 3) return i // belum cukup byte: tunggu chunk berikut
            val len = ((buffer[i + 1].toInt() and 0xFF) shl 8) or (buffer[i + 2].toInt() and 0xFF)
            if (len < 1 || len > 0x7FFF) { i++; continue }
            val frameLen = 3 + len + 2
            if (buffer.size - i < frameLen) return i // frame belum lengkap: tunggu
            val expectedCrc = ((buffer[i + 3 + len].toInt() and 0xFF) shl 8) or
                (buffer[i + 4 + len].toInt() and 0xFF)
            if (HuaweiCrc16.compute(buffer, i, 3 + len) == expectedCrc) return i
            i++
        }
        return buffer.size
    }

    fun feed(chunk: ByteArray): List<Result<HuaweiPacket>> {
        if (pending.size() + chunk.size > MAX_PENDING_BYTES) {
            reset()
            return listOf(Result.failure(HuaweiProtocolException.BadLength(chunk.size)))
        }
        pending.write(chunk)
        var buffer = pending.toByteArray()
        pending.reset()

        val results = mutableListOf<Result<HuaweiPacket>>()
        var cursor = 0

        while (cursor < buffer.size) {
            val magic = buffer[cursor].toInt() and 0xFF
            if (magic != HuaweiPacket.MAGIC) {
                val nextMagic = if (streamMode) {
                    findResyncCandidate(buffer, cursor)
                } else {
                    (cursor until buffer.size).firstOrNull {
                        (buffer[it].toInt() and 0xFF) == HuaweiPacket.MAGIC
                    } ?: buffer.size
                }
                val skipped = nextMagic - cursor
                val previewEnd = minOf(nextMagic, cursor + 32)
                val preview = buffer.copyOfRange(cursor, previewEnd)
                val hex = preview.joinToString("") { "%02X".format(it) }
                val ascii = preview.map { b ->
                    val c = b.toInt() and 0xFF
                    if (c in 0x20..0x7E) c.toChar() else '.'
                }.joinToString("")
                val detail = "chunk=${chunk.size}B skipped=${skipped}B sliceBuf=${sliceBuffer.size()}B " +
                    "resync=${if (nextMagic < buffer.size) "0x5A@$nextMagic" else "none"} " +
                    "hex=$hex ascii=\"$ascii\""
                results.add(Result.failure(HuaweiProtocolException.BadMagic(magic, detail)))
                // Mode stream: rakitan slice yang sedang berjalan tidak
                // dibuang hanya karena chunk tanpa magic lewat di tengah.
                if (!streamMode) sliceBuffer.reset()
                cursor = nextMagic
                if (cursor >= buffer.size) return results
                continue
            }
            if (buffer.size - cursor < 3) break

            val expected = ((buffer[cursor + 1].toInt() and 0xFF) shl 8) or (buffer[cursor + 2].toInt() and 0xFF)
            if (expected < 1 || expected > 0x7FFF) {
                results.add(Result.failure(HuaweiProtocolException.BadLength(expected)))
                if (!streamMode) {
                    sliceBuffer.reset()
                    return results
                }
                // Mode stream: lewati byte magic palsu ini, cari frame berikut.
                cursor++
                continue
            }
            val frameLen = 3 + expected + 2
            if (buffer.size - cursor < frameLen) break

            val frame = buffer.copyOfRange(cursor, cursor + frameLen)
            cursor += frameLen

            val sliceFlag = frame[3].toInt() and 0xFF
            val isSliced = sliceFlag in 1..3
            val headerExtra = if (isSliced) 2 else 1
            if (expected < headerExtra) {
                results.add(Result.failure(HuaweiProtocolException.BadLength(expected)))
                continue
            }

            val expectedCrc = ((frame[3 + expected].toInt() and 0xFF) shl 8) or (frame[4 + expected].toInt() and 0xFF)
            val actualCrc = HuaweiCrc16.compute(frame, 0, 3 + expected)
            if (expectedCrc != actualCrc) {
                results.add(Result.failure(HuaweiProtocolException.BadChecksum(expectedCrc, actualCrc)))
                sliceBuffer.reset()
                continue
            }

            val slicePayload = frame.copyOfRange(3 + headerExtra, 3 + expected)
            if (streamMode && isSliced) {
                val seq = frame[4].toInt() and 0xFF
                when (sliceFlag) {
                    1 -> {
                        // Slice pertama selalu memulai rakitan baru.
                        sliceBuffer.reset()
                        expectedSliceSeq = (seq + 1) and 0xFF
                    }
                    else -> {
                        val expectedSeq = expectedSliceSeq
                        if (expectedSeq == null || seq != expectedSeq || sliceBuffer.size() == 0) {
                            results.add(
                                Result.failure(
                                    HuaweiProtocolException.SliceSequence(
                                        "flag=$sliceFlag seq=$seq expected=${expectedSeq ?: -1} buffered=${sliceBuffer.size()}B"
                                    )
                                )
                            )
                            sliceBuffer.reset()
                            expectedSliceSeq = null
                            continue
                        }
                        expectedSliceSeq = if (sliceFlag == 3) null else (seq + 1) and 0xFF
                    }
                }
            }
            val fullPayload = if (isSliced) {
                if (sliceBuffer.size() + slicePayload.size > MAX_SLICE_BUFFER_BYTES) {
                    sliceBuffer.reset()
                    results.add(Result.failure(HuaweiProtocolException.BadLength(slicePayload.size)))
                    continue
                }
                sliceBuffer.write(slicePayload)
                if (sliceFlag != 3) continue
                val assembled = sliceBuffer.toByteArray()
                sliceBuffer.reset()
                assembled
            } else {
                slicePayload
            }

            if (fullPayload.size < 2) {
                results.add(Result.failure(HuaweiProtocolException.BadLength(fullPayload.size)))
                continue
            }
            val svc = fullPayload[0].toInt() and 0xFF
            val cmd = fullPayload[1].toInt() and 0xFF
            val body = fullPayload.copyOfRange(2, fullPayload.size)
            results.add(Result.success(HuaweiPacket(svc, cmd, body)))
        }

        if (cursor < buffer.size) {
            pending.write(buffer, cursor, buffer.size - cursor)
        }
        return results
    }

    companion object {
        private const val MAX_PENDING_BYTES = 64 * 1024
        private const val MAX_SLICE_BUFFER_BYTES = 512 * 1024
    }
}

data class LinkInfo(
    val protocolVersion: Int = 0,
    val sliceSize: Int = 0xF4,
    val mtu: Int = 0x14,
    val authVersion: Int = 0,
    val deviceSupportType: Int = 0,
    val authAlgo: Int = 0,
    val bondState: Int = 0,
    val encryptMethod: Int = 0,
    val serverNonce: ByteArray = ByteArray(0)
) {
    val usesGcm: Boolean get() = encryptMethod == 1 || deviceSupportType == 4

    companion object {
        fun parse(tlv: HuaweiTLV): LinkInfo {
            val tag5 = tlv.value(0x05) ?: ByteArray(0)
            return LinkInfo(
                protocolVersion = tlv.int(0x01) ?: 0,
                sliceSize = tlv.int(0x02) ?: 0xF4,
                mtu = tlv.int(0x03) ?: 0x14,
                authVersion = if (tag5.size >= 2) tag5[1].toInt() and 0xFF else 0,
                serverNonce = if (tag5.size >= 18) tag5.copyOfRange(2, 18) else ByteArray(0),
                deviceSupportType = tlv.int(0x07) ?: 0,
                authAlgo = tlv.int(0x08) ?: 0,
                bondState = tlv.int(0x09) ?: 0,
                encryptMethod = tlv.int(0x0C) ?: 0
            )
        }
    }
}

object LinkParams {
    const val SERVICE_ID = 0x01
    const val COMMAND_ID = 0x01

    fun request(): HuaweiTLV = HuaweiTLV().with(0x01).with(0x02).with(0x03).with(0x04)
}

/**
 * Service 0x28: Chunked File Upload protocol used by Huawei watches & Gadgetbridge.
 */
object FileUploadProtocol {
    const val SERVICE_ID = 0x28
    const val CMD_INFO = 0x02
    const val CMD_HASH = 0x03
    const val CMD_CONSULT = 0x04
    const val CMD_CHUNK_PARAMS = 0x05
    const val CMD_CHUNK = 0x06
    const val CMD_RESULT = 0x07
    const val CMD_DEVICE_ERROR = 0x08

    const val FILE_TYPE_WATCHFACE = 1
    const val SUCCESS = 100000

    fun fileInfo(fileName: String, size: Int, fileType: Int = FILE_TYPE_WATCHFACE): HuaweiTLV {
        var tlv = HuaweiTLV()
            .withString(0x01, fileName)
            .withUInt32(0x02, size)
            .withByte(0x03, fileType)
        if (fileType == FILE_TYPE_WATCHFACE) {
            val parts = fileName.split('_', limit = 2)
            tlv = tlv
                .withString(0x05, parts[0])
                .withString(0x06, parts.getOrNull(1)?.ifBlank { "1.0.0" } ?: "1.0.0")
        }
        return tlv
    }

    fun hashReply(fileId: Int, sha256: ByteArray): HuaweiTLV =
        HuaweiTLV().withByte(0x01, fileId).with(0x03, sha256)

    fun consultAck(fileId: Int, noEncrypt: Boolean): HuaweiTLV {
        var tlv = HuaweiTLV().withUInt32(0x7F, SUCCESS).withByte(0x01, fileId)
        if (noEncrypt) tlv = tlv.withByte(0x09, 0x01)
        return tlv
    }

    fun completeAck(fileId: Int): HuaweiTLV =
        HuaweiTLV().withUInt32(0x7F, SUCCESS).withByte(0x01, fileId)

    /** Builds [fileId][index][offset BE32][chunkData] payloads. */
    fun buildChunkPayloads(
        data: ByteArray,
        offset: Int,
        length: Int,
        unitSize: Int,
        fileId: Int
    ): List<ByteArray> {
        val safeUnit = maxOf(unitSize, 1)
        val endTotal = minOf(offset + length, data.size)
        val list = mutableListOf<ByteArray>()
        var pos = offset
        var index = 0
        while (pos < endTotal) {
            val chunkEnd = minOf(pos + safeUnit, endTotal)
            val chunkLen = chunkEnd - pos
            val payload = ByteArray(6 + chunkLen)
            payload[0] = (fileId and 0xFF).toByte()
            payload[1] = (index and 0xFF).toByte()
            val offBytes = intToBE32(pos)
            System.arraycopy(offBytes, 0, payload, 2, 4)
            System.arraycopy(data, pos, payload, 6, chunkLen)
            list.add(payload)
            pos = chunkEnd
            index = (index + 1) and 0xFF
        }
        return list
    }

    fun describeError(code: Int, lang: String = "id"): String = when (code) {
        100004 -> if (lang == "en") "Error 100004: The watch asks for your Huawei Account ID (15–20 digits) before upload."
            else "Error 100004: Jam meminta Huawei Account ID (15–20 digit) terlebih dahulu sebelum upload."
        140004 -> if (lang == "en") "Error 140004: Watchface slots on the watch are full. Delete a watchface on the watch first."
            else "Error 140004: Memori slot watchface di jam penuh. Hapus salah satu watchface di jam terlebih dahulu."
        140008 -> if (lang == "en") "Error 140008: A watchface with that ID already exists on the watch."
            else "Error 140008: Watchface dengan ID tersebut sudah ada di jam."
        140009 -> if (lang == "en") "Error 140009: Not enough storage space on the watch."
            else "Error 140009: Ruang penyimpanan jam tidak cukup."
        else -> if (lang == "en") "Watch error code $code (0x${code.toString(16).uppercase()})"
            else "Error jam kode $code (0x${code.toString(16).uppercase()})"
    }
}

/**
 * Service 0x27: Watchface parameters, installed list, activate/delete/replace, and confirmation.
 */
object WatchFaceProtocol {
    const val SERVICE_ID = 0x27
    const val CMD_PARAMS = 0x01
    const val CMD_LIST = 0x02
    const val CMD_OPERATION = 0x03
    const val CMD_CONFIRM = 0x05
    const val CMD_NAMES = 0x06

    const val OP_ACTIVATE = 1
    const val OP_DELETE = 2

    val SCREEN_RESOLUTIONS = mapOf(
        "HWHD01" to "390*390",
        "HWHD02" to "454*454",
        "HWHD03" to "240*120",
        "HWHD04" to "160*80",
        "HWHD05" to "460*188",
        "HWHD06" to "456*280",
        "HWHD07" to "368*194",
        "HWHD08" to "320*320",
        "HWHD09" to "466*466",
        "HWHD11" to "480*336",
        "HWHD13" to "480*408",
        "HWHD14" to "482*286",
        "HNHD01" to "466*466",
        "HNHD02" to "368*194",
        "HNHD04" to "454*454"
    )

    data class DeviceParams(
        val maxVersion: String,
        val width: Int,
        val height: Int,
        val fileType: Int
    ) {
        val resolution: String get() = "${height}*${width}"
    }

    data class InstalledWatchFace(
        val name: String,
        val version: String,
        val type: Int,
        val expandType: Int = 0,
        val displayTitle: String? = null
    ) {
        val isCurrent: Boolean get() = (type and 1) == 1
        val isFactory: Boolean get() = ((type ushr 1) and 1) == 1
        val fileName: String get() = "${name}_${version}"
        val isReplaceable: Boolean
            get() = (type and 0xFF.inv()) == 0 &&
                (type and 0x04) != 0 &&
                (type and (0x02 or 0x10 or 0x20 or 0x40 or 0x80)) == 0 &&
                expandType == 0
    }

    data class ConfirmReport(
        val name: String,
        val version: String,
        val reportType: Int
    ) {
        val fileName: String get() = "${name}_${version}"
    }

    fun paramsRequest(): HuaweiTLV = listOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x0E, 0x0F)
        .fold(HuaweiTLV()) { acc, tag -> acc.with(tag) }

    fun parseParams(tlv: HuaweiTLV): DeviceParams? {
        val w = tlv.int(0x02) ?: return null
        val h = tlv.int(0x03) ?: return null
        if (w <= 0 || h <= 0) return null
        return DeviceParams(
            maxVersion = tlv.string(0x01).orEmpty(),
            width = w,
            height = h,
            fileType = tlv.int(0x04) ?: 0
        )
    }

    fun listRequest(): HuaweiTLV = HuaweiTLV().with(0x01).withByte(0x06, 0x03)

    fun parseList(tlv: HuaweiTLV): List<InstalledWatchFace> {
        val outer = tlv.value(0x81) ?: return emptyList()
        val container = try {
            HuaweiTLV.parse(outer)
        } catch (_: Exception) {
            return emptyList()
        }
        return container.items.filter { it.tag == 0x82 }.mapNotNull { item ->
            try {
                val f = HuaweiTLV.parse(item.value)
                val name = f.string(0x03).orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                InstalledWatchFace(
                    name = name,
                    version = f.string(0x04).orEmpty(),
                    type = f.int(0x05) ?: 0,
                    expandType = f.int(0x07) ?: 0
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    fun nameRequest(faces: List<InstalledWatchFace>): HuaweiTLV {
        val list = faces.fold(HuaweiTLV()) { acc, face ->
            acc.with(0x83, HuaweiTLV().withString(0x04, face.name).serialize())
        }
        return HuaweiTLV().withByte(0x01, 0x01).with(0x82, list.serialize())
    }

    fun parseNames(tlv: HuaweiTLV): Map<String, String> {
        val outer = tlv.value(0x82) ?: return emptyMap()
        val container = try {
            HuaweiTLV.parse(outer)
        } catch (_: Exception) {
            return emptyMap()
        }
        val map = mutableMapOf<String, String>()
        for (item in container.items.filter { it.tag == 0x83 }) {
            try {
                val f = HuaweiTLV.parse(item.value)
                val id = f.string(0x04).orEmpty()
                val title = f.string(0x05).orEmpty()
                if (id.isNotEmpty() && title.isNotEmpty()) map[id] = title
            } catch (_: Exception) {
            }
        }
        return map
    }

    fun splitFileName(fileName: String): Pair<String, String> {
        val parts = fileName.split('_', limit = 2)
        return parts[0] to (parts.getOrNull(1) ?: "")
    }

    fun parseConfirm(tlv: HuaweiTLV): ConfirmReport? {
        if (tlv.value(0x01) == null) return null
        return ConfirmReport(
            name = tlv.string(0x01).orEmpty(),
            version = tlv.string(0x02).orEmpty(),
            reportType = tlv.int(0x03) ?: 0
        )
    }

    fun confirmReply(fileName: String): HuaweiTLV {
        val (name, version) = splitFileName(fileName)
        return HuaweiTLV()
            .withString(0x01, name)
            .withString(0x02, version)
            .withUInt32(0x7F, HuaweiPacket.RESULT_SUCCESS)
    }

    fun operation(fileName: String, op: Int): HuaweiTLV {
        val (name, version) = splitFileName(fileName)
        return HuaweiTLV()
            .withString(0x01, name)
            .withString(0x02, version)
            .withByte(0x03, op)
    }

    fun replaceRequest(name: String, newVersion: String): HuaweiTLV =
        HuaweiTLV()
            .withString(0x01, name)
            .withString(0x02, newVersion)
            .withByte(0x03, OP_ACTIVATE)

    fun operationSucceeded(code: Int?): Boolean =
        code == null || code == 0 || code == HuaweiPacket.RESULT_SUCCESS

    /** Bumps the last numeric segment of a version string ("1.0.0" -> "1.0.1", "1.0.9" -> "1.0.10"). */
    fun nextVersion(version: String): String? {
        if (!Regex("^[0-9]+(?:\\.[0-9]+){0,3}$").matches(version)) return null
        val dot = version.lastIndexOf('.')
        val prefix = if (dot >= 0) version.substring(0, dot + 1) else ""
        val tail = if (dot >= 0) version.substring(dot + 1) else version
        val digits = tail.toCharArray()
        for (i in digits.size - 1 downTo 0) {
            if (digits[i] < '9') {
                digits[i] = digits[i] + 1
                return prefix + String(digits)
            }
            digits[i] = '0'
        }
        val bumped = prefix + "1" + String(digits)
        return if (bumped.length <= 10) bumped else null
    }

    fun generateUploadName(avoiding: Set<String>, version: String = "1.0.0"): String {
        var id: String
        do {
            val n = Random.nextInt(0, 100_000_000)
            id = "2%08d".format(n)
        } while (id in avoiding)
        val cleanVer = if (Regex("^[0-9]+(?:\\.[0-9]+){0,3}$").matches(version)) version else "1.0.0"
        return "${id}_${cleanVer}"
    }
}

/**
 * Full post-pairing setup messages sent by Gadgetbridge (PairingSetup):
 * TimeRequest -> SupportedCommands -> ExpandCapability -> AccountRelated (0x1A/0x05)
 * -> AcceptAgreement (0x01/0x30) -> SetUpDeviceStatus (0x01/0x3E).
 */
object PairingSetupBuilder {
    const val SERVICE_DEVICE_CONFIG = 0x01
    const val CMD_SUPPORTED_COMMANDS = 0x03
    const val CMD_TIME = 0x05
    const val CMD_ACCEPT_AGREEMENT = 0x30
    const val CMD_EXPAND_CAPABILITY = 0x37
    const val CMD_SETUP_DEVICE_STATUS = 0x3E

    const val SERVICE_ACCOUNT = 0x1A
    const val CMD_EXTENDED_ACCOUNT = 0x05
    const val CMD_ACCOUNT_SWITCH = 0x06

    const val CAP_MULTI_DEVICE = 109
    const val CAP_DIFF_ACCOUNT_PAIRING = 0xAC

    fun supportedCommandsRequest(): HuaweiTLV {
        val inner = HuaweiTLV()
            .withByte(0x02, SERVICE_DEVICE_CONFIG)
            .with(0x03, byteArrayOf(CMD_ACCEPT_AGREEMENT.toByte(), CMD_EXPAND_CAPABILITY.toByte(), CMD_SETUP_DEVICE_STATUS.toByte()))
            .withByte(0x02, SERVICE_ACCOUNT)
            .with(0x03, byteArrayOf(CMD_EXTENDED_ACCOUNT.toByte(), CMD_ACCOUNT_SWITCH.toByte()))
        return HuaweiTLV().with(0x81, inner.serialize())
    }

    fun parseSupportedCommands(tlv: HuaweiTLV): Map<Int, Set<Int>> {
        val outer = tlv.value(0x81) ?: return emptyMap()
        val container = try {
            HuaweiTLV.parse(outer)
        } catch (_: Exception) {
            return emptyMap()
        }
        val asked = mapOf(
            SERVICE_DEVICE_CONFIG to listOf(CMD_ACCEPT_AGREEMENT, CMD_EXPAND_CAPABILITY, CMD_SETUP_DEVICE_STATUS),
            SERVICE_ACCOUNT to listOf(CMD_EXTENDED_ACCOUNT, CMD_ACCOUNT_SWITCH)
        )
        val result = mutableMapOf<Int, MutableSet<Int>>()
        var currentService: Int? = null
        for (item in container.items) {
            if (item.tag == 0x02) {
                currentService = item.value.firstOrNull()?.toInt()?.and(0xFF)
            } else if (item.tag == 0x04 && currentService != null) {
                val cmdList = asked[currentService] ?: continue
                val set = result.getOrPut(currentService) { mutableSetOf() }
                item.value.forEachIndexed { idx, flag ->
                    if (flag.toInt() == 1 && idx < cmdList.size) set.add(cmdList[idx])
                }
            }
        }
        return result
    }

    fun hasCapability(capabilities: ByteArray, bitIndex: Int): Boolean {
        val byteIdx = bitIndex / 8
        if (byteIdx >= capabilities.size) return false
        return (capabilities[byteIdx].toInt() and (1 shl (bitIndex % 8))) != 0
    }

    fun extendedAccountTlv(accountId: String, diffAccountPairing: Boolean): HuaweiTLV {
        val clean = normalizeAccountId(accountId)
        var tlv = if (clean != null) {
            HuaweiTLV().withString(0x01, clean)
        } else {
            HuaweiTLV().withByte(0x01, 0x00)
        }
        if (diffAccountPairing) {
            tlv = tlv.withByte(0x03, 0x01)
        }
        return tlv
    }

    fun acceptAgreementsTlv(nowMillis: Long): HuaweiTLV {
        val ts = nowMillis.toString()
        val list = listOf(
            "software_update_service_statement",
            "device_information_management",
            "user_license_agreement"
        ).fold(HuaweiTLV()) { acc, name ->
            val item = HuaweiTLV()
                .withString(0x03, name)
                .withByte(0x04, 0x01)
                .withString(0x05, "20230508-20230508-0-0")
                .withString(0x06, ts)
            acc.with(0x82, item.serialize())
        }
        return HuaweiTLV().with(0x81, list.serialize())
    }

    fun setUpDeviceStatusTlv(watchName: String): HuaweiTLV =
        HuaweiTLV()
            .withByte(0x01, 0x01)
            .withString(0x02, watchName)
            .withByte(0x03, 0x00)

    fun normalizeAccountId(text: String): String? {
        val digits = text.trim()
        if (digits.length !in 6..32) return null
        if (!digits.all { it in '0'..'9' }) return null
        return digits
    }
}

object WatchFaceAdvice {
    private val REPLACE_FROM_FW = listOf(6, 0, 0, 32)

    fun isFullWatchSeries(deviceName: String?): Boolean {
        if (deviceName.isNullOrBlank()) return false
        return Regex("\\bWATCH\\s+(\\d|ULTIMATE)", RegexOption.IGNORE_CASE).containsMatchIn(deviceName)
    }

    fun prefersReplace(deviceName: String?, firmware: String?): Boolean {
        if (firmware.isNullOrBlank() || isFullWatchSeries(deviceName)) return false
        val nums = firmware.takeWhile { it.isDigit() || it == '.' }
            .split('.')
            .mapNotNull { it.toIntOrNull() }
        if (nums.isEmpty()) return false
        for (i in 0 until maxOf(nums.size, REPLACE_FROM_FW.size)) {
            val a = nums.getOrElse(i) { 0 }
            val b = REPLACE_FROM_FW.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return true
    }
}

enum class WatchFaceUploadMode(val label: String) {
    AUTO("Otomatis (Disarankan)"),
    WATCHFACE_BIN("watchface.bin (GT / LiteOS)"),
    FULL_PACKAGE("com.huawei.watchface utuh (HarmonyOS)")
}

data class WatchFaceUploadPayload(
    val bytes: ByteArray,
    val usedInnerBin: Boolean,
    val screenCode: String,
    val version: String
)

/**
 * Extracts the exact binary payload that Gadgetbridge sends via Service 0x28:
 * - On LiteOS Watch GT (GT 2/3/4/5): watchface.bin from inside com.huawei.watchface
 * - On full HarmonyOS WATCH series: com.huawei.watchface unchanged
 */
object WatchFacePayloadExtractor {
    private const val MAX_XML_BYTES = 512 * 1024
    private const val MAX_PAYLOAD_BYTES = 35 * 1024 * 1024

    fun extract(hwtFile: File, mode: WatchFaceUploadMode, lang: String = "id"): Result<WatchFaceUploadPayload> {
        return try {
            ZipFile(hwtFile).use { zip ->
                val xmlEntry = zip.getEntry("description.xml")
                    ?: return Result.failure(IllegalStateException(if (lang == "en") "The .hwt file has no description.xml" else "File .hwt tidak memiliki description.xml"))
                val xmlBytes = zip.getInputStream(xmlEntry).use { readBounded(it, MAX_XML_BYTES, "description.xml") }
                val xmlText = String(xmlBytes, StandardCharsets.UTF_8)
                val screen = Regex("<screen>\\s*(.*?)\\s*</screen>").find(xmlText)?.groupValues?.getOrNull(1)?.trim() ?: "?"
                val version = Regex("<version>\\s*(.*?)\\s*</version>").find(xmlText)?.groupValues?.getOrNull(1)?.trim() ?: "1.0.0"

                val wfEntry = zip.getEntry("com.huawei.watchface")
                    ?: zip.getEntry("com.honor.watchface")
                    ?: return Result.failure(IllegalStateException(if (lang == "en") "The .hwt file has no com.huawei.watchface" else "File .hwt tidak memiliki com.huawei.watchface"))
                val packageBytes = zip.getInputStream(wfEntry).use { readBounded(it, MAX_PAYLOAD_BYTES, wfEntry.name) }

                val innerBin = tryExtractInnerWatchfaceBin(packageBytes)
                val useBin = when (mode) {
                    WatchFaceUploadMode.AUTO -> innerBin != null
                    WatchFaceUploadMode.WATCHFACE_BIN -> innerBin != null
                    WatchFaceUploadMode.FULL_PACKAGE -> false
                }
                val payloadBytes = if (useBin && innerBin != null) innerBin else packageBytes
                if (payloadBytes.isEmpty()) {
                    return Result.failure(IllegalStateException(if (lang == "en") "Watchface payload is empty." else "Payload watchface kosong."))
                }
                Result.success(
                    WatchFaceUploadPayload(
                        bytes = payloadBytes,
                        usedInnerBin = useBin,
                        screenCode = screen,
                        version = version
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Int, label: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw IllegalStateException("Entry $label exceeds safety limit (${maxBytes / 1024} KB)")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun tryExtractInnerWatchfaceBin(packageBytes: ByteArray): ByteArray? {
        if (packageBytes.size < 4 || packageBytes[0] != 'P'.code.toByte() || packageBytes[1] != 'K'.code.toByte()) {
            return null
        }
        return try {
            ZipInputStream(ByteArrayInputStream(packageBytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (entry.name.equals("watchface.bin", ignoreCase = true) ||
                        entry.name.endsWith("/watchface.bin", ignoreCase = true)
                    ) {
                        return readBounded(zis, MAX_PAYLOAD_BYTES, entry.name)
                    }
                    entry = zis.nextEntry
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}
