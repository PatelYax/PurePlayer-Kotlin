package com.pureplayer.utils

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

data class VideoSeekCheckResult(
    val isSupportedFormat: Boolean,
    val format: String? = null,
    val isSeekable: Boolean = true,
    val needsRepair: Boolean = false,
    val canReplaceInPlace: Boolean = false,
    val cuesOffset: Long? = null,
    val missingCuesEntirely: Boolean = false,
    val error: String? = null,
)

data class VideoSeekRepairResult(
    val success: Boolean,
    val fixedUri: String,
    val replacedInPlace: Boolean = false,
    val alreadySeekable: Boolean = false,
    val error: String? = null,
)

/**
 * EBML MKV/WebM SeekHead inspector & in-place 14-byte SeekHead repair utility.
 * Ensures local/downloaded MKV/WebM files whose Cues element sits at the end of the
 * Segment without a SeekHead entry become immediately seekable in ExoPlayer.
 */
object PurePlayerMkvFixer {

    private const val EBML_HEADER_ID = 0x1A45DFA3L
    private const val SEGMENT_ID = 0x18538067L
    private const val SEEK_HEAD_ID = 0x114D9B74L
    private const val CUES_ID = 0x1C53BB6BL
    private const val VOID_ID = 0xECL
    private const val SEEK_ENTRY_ID = 0x4DBBL
    private const val SEEK_ID_TAG = 0x53ABL
    private const val SEEK_POS_TAG = 0x53ACL

    suspend fun inspectAsync(context: Context, uriString: String): VideoSeekCheckResult =
        withContext(Dispatchers.IO) {
            val file = resolveLocalFile(context, uriString)
                ?: return@withContext VideoSeekCheckResult(isSupportedFormat = false)

            if (!file.exists() || !file.canRead()) {
                return@withContext VideoSeekCheckResult(
                    isSupportedFormat = false,
                    error = "File is not readable",
                )
            }

            try {
                RandomAccessFile(file, "r").use { raf ->
                    inspectRaf(raf, file.canWrite())
                }
            } catch (e: Exception) {
                VideoSeekCheckResult(
                    isSupportedFormat = false,
                    error = e.message ?: "Failed to inspect MKV/WebM",
                )
            }
        }

    suspend fun repairAsync(
        context: Context,
        uriString: String,
        replaceInPlace: Boolean = true,
    ): VideoSeekRepairResult = withContext(Dispatchers.IO) {
        val file = resolveLocalFile(context, uriString)
            ?: return@withContext VideoSeekRepairResult(
                success = false,
                fixedUri = uriString,
                error = "Only local file:// paths can be repaired in-place.",
            )

        val check = inspectAsync(context, uriString)
        if (!check.isSupportedFormat || !check.needsRepair) {
            return@withContext VideoSeekRepairResult(
                success = true,
                fixedUri = uriString,
                alreadySeekable = true,
            )
        }

        val cuesRelativeOffset = check.cuesOffset
            ?: return@withContext VideoSeekRepairResult(
                success = false,
                fixedUri = uriString,
                error = "Cues element not found in MKV/WebM.",
            )

        val targetFile = if (replaceInPlace && file.canWrite()) {
            file
        } else {
            val ext = file.extension.ifEmpty { check.format ?: "mkv" }
            val fixed = File(file.parentFile, "${file.nameWithoutExtension}_fixed.$ext")
            file.copyTo(fixed, overwrite = true)
            fixed
        }

        try {
            val patched = RandomAccessFile(targetFile, "rw").use { raf ->
                patchSeekHead(raf, cuesRelativeOffset)
            }
            if (patched) {
                VideoSeekRepairResult(
                    success = true,
                    fixedUri = Uri.fromFile(targetFile).toString(),
                    replacedInPlace = targetFile == file,
                )
            } else {
                VideoSeekRepairResult(
                    success = false,
                    fixedUri = uriString,
                    error = "No suitable SeekHead/Void slot found to patch.",
                )
            }
        } catch (e: Exception) {
            VideoSeekRepairResult(
                success = false,
                fixedUri = uriString,
                error = e.message ?: "Repair failed",
            )
        }
    }

    private fun resolveLocalFile(context: Context, uriString: String): File? {
        val uri = Uri.parse(uriString)
        return when (uri.scheme) {
            null, "file" -> uri.path?.let { File(it) }
            else -> null
        }
    }

    private fun inspectRaf(raf: RandomAccessFile, canWrite: Boolean): VideoSeekCheckResult {
        val fileLen = raf.length()
        if (fileLen < 64) return VideoSeekCheckResult(isSupportedFormat = false)

        raf.seek(0)
        val headerId = readEbmlId(raf) ?: return VideoSeekCheckResult(isSupportedFormat = false)
        if (headerId != EBML_HEADER_ID) {
            return VideoSeekCheckResult(isSupportedFormat = false)
        }
        val headerSize = readVintSize(raf) ?: return VideoSeekCheckResult(isSupportedFormat = false)
        val headerBytes = ByteArray(headerSize.toInt().coerceAtMost(4096))
        raf.readFully(headerBytes)
        val headerText = String(headerBytes, Charsets.ISO_8859_1).lowercase()
        val format = when {
            headerText.contains("webm") -> "webm"
            headerText.contains("matroska") -> "mkv"
            else -> return VideoSeekCheckResult(isSupportedFormat = false)
        }

        // Find Segment element
        val segId = readEbmlId(raf) ?: return VideoSeekCheckResult(isSupportedFormat = true, format = format)
        if (segId != SEGMENT_ID) {
            return VideoSeekCheckResult(isSupportedFormat = true, format = format)
        }
        readVintSize(raf) ?: return VideoSeekCheckResult(isSupportedFormat = true, format = format)
        val segmentDataStart = raf.filePointer

        var hasCuesInSeekHead = false
        var hasPatchableVoid = false
        val scanLimit = (segmentDataStart + 256 * 1024).coerceAtMost(fileLen)

        while (raf.filePointer < scanLimit) {
            val elemId = readEbmlId(raf) ?: break
            val elemSize = readVintSize(raf) ?: break
            val dataPos = raf.filePointer

            if (elemId == CUES_ID) {
                return VideoSeekCheckResult(
                    isSupportedFormat = true,
                    format = format,
                    isSeekable = true,
                    needsRepair = false,
                )
            } else if (elemId == SEEK_HEAD_ID) {
                val seekEnd = (dataPos + elemSize).coerceAtMost(fileLen)
                if (seekHeadContainsCues(raf, seekEnd)) {
                    hasCuesInSeekHead = true
                }
            } else if (elemId == VOID_ID && elemSize >= 14) {
                hasPatchableVoid = true
            }

            if (elemSize <= 0 || dataPos + elemSize > fileLen) break
            raf.seek(dataPos + elemSize)
        }

        if (hasCuesInSeekHead) {
            return VideoSeekCheckResult(
                isSupportedFormat = true,
                format = format,
                isSeekable = true,
                needsRepair = false,
            )
        }

        val cuesOffset = findCuesInTail(raf, fileLen, segmentDataStart)
        return if (cuesOffset != null) {
            VideoSeekCheckResult(
                isSupportedFormat = true,
                format = format,
                isSeekable = false,
                needsRepair = hasPatchableVoid,
                canReplaceInPlace = canWrite && hasPatchableVoid,
                cuesOffset = cuesOffset,
            )
        } else {
            VideoSeekCheckResult(
                isSupportedFormat = true,
                format = format,
                isSeekable = false,
                needsRepair = false,
                missingCuesEntirely = true,
            )
        }
    }

    private fun seekHeadContainsCues(raf: RandomAccessFile, endPos: Long): Boolean {
        val buf = ByteArray((endPos - raf.filePointer).toInt().coerceIn(0, 64 * 1024))
        raf.readFully(buf)
        // Look for SeekID tag 0x53 0xAB with 4-byte Cues ID 0x1C 0x53 0xBB 0x6B
        for (i in 0 until buf.size - 6) {
            if (buf[i] == 0x53.toByte() && buf[i + 1] == 0xAB.toByte() &&
                buf[i + 2] == 0x84.toByte() &&
                buf[i + 3] == 0x1C.toByte() && buf[i + 4] == 0x53.toByte() &&
                buf[i + 5] == 0xBB.toByte() && buf[i + 6] == 0x6B.toByte()
            ) {
                return true
            }
        }
        return false
    }

    private fun findCuesInTail(raf: RandomAccessFile, fileLen: Long, segmentDataStart: Long): Long? {
        val tailSize = minOf(fileLen - segmentDataStart, 8L * 1024 * 1024).toInt()
        if (tailSize <= 4) return null
        val startOffset = fileLen - tailSize
        raf.seek(startOffset)
        val buf = ByteArray(tailSize)
        raf.readFully(buf)
        for (i in 0 until buf.size - 4) {
            if (buf[i] == 0x1C.toByte() &&
                buf[i + 1] == 0x53.toByte() &&
                buf[i + 2] == 0xBB.toByte() &&
                buf[i + 3] == 0x6B.toByte()
            ) {
                val absOffset = startOffset + i
                return absOffset - segmentDataStart
            }
        }
        return null
    }

    private fun patchSeekHead(raf: RandomAccessFile, cuesRelativeOffset: Long): Boolean {
        val fileLen = raf.length()
        raf.seek(0)
        readEbmlId(raf) ?: return false
        val headerSize = readVintSize(raf) ?: return false
        raf.seek(raf.filePointer + headerSize)
        val segId = readEbmlId(raf) ?: return false
        if (segId != SEGMENT_ID) return false
        readVintSize(raf) ?: return false
        val segmentDataStart = raf.filePointer
        val scanLimit = (segmentDataStart + 256 * 1024).coerceAtMost(fileLen)

        while (raf.filePointer < scanLimit) {
            val elemStart = raf.filePointer
            val elemId = readEbmlId(raf) ?: break
            val elemSize = readVintSize(raf) ?: break
            val dataPos = raf.filePointer
            val totalSlotSize = (dataPos - elemStart) + elemSize

            // Build a 14-byte Seek entry inside a SeekHead (if Void >= 20 bytes)
            if (elemId == VOID_ID && totalSlotSize >= 20) {
                val seekEntry = buildSeekEntry(cuesRelativeOffset) // 18 bytes
                val seekHeadHeader = byteArrayOf(0x11, 0x4D, 0x9B.toByte(), 0x74, (0x80 or seekEntry.size).toByte())
                val remainingVoid = totalSlotSize - seekHeadHeader.size - seekEntry.size
                raf.seek(elemStart)
                raf.write(seekHeadHeader)
                raf.write(seekEntry)
                if (remainingVoid >= 2) {
                    raf.write(0xEC)
                    val voidPayload = remainingVoid - 2
                    if (voidPayload <= 126) {
                        raf.write((0x80 or voidPayload.toInt()))
                    } else {
                        // 8-byte VINT
                        raf.seek(elemStart + seekHeadHeader.size + seekEntry.size + 1)
                        val payload8 = remainingVoid - 9
                        val v = ByteBuffer.allocate(8).putLong(payload8 or (1L shl 56)).array()
                        raf.write(v)
                    }
                }
                return true
            }

            if (elemSize <= 0 || dataPos + elemSize > fileLen) break
            raf.seek(dataPos + elemSize)
        }
        return false
    }

    private fun buildSeekEntry(cuesRelativeOffset: Long): ByteArray {
        val out = ByteBuffer.allocate(18)
        // Seek (0x4DBB) size = 15 (0x8F)
        out.put(0x4D).put(0xBB.toByte()).put(0x8F.toByte())
        // SeekID (0x53AB) size = 4 (0x84) + Cues ID (0x1C53BB6B)
        out.put(0x53).put(0xAB.toByte()).put(0x84.toByte())
        out.put(0x1C).put(0x53).put(0xBB.toByte()).put(0x6B)
        // SeekPosition (0x53AC) size = 8 (0x88) + 8-byte offset
        out.put(0x53).put(0xAC.toByte()).put(0x88.toByte())
        out.putLong(cuesRelativeOffset)
        return out.array()
    }

    private fun readEbmlId(raf: RandomAccessFile): Long? {
        val first = raf.read()
        if (first < 0) return null
        var mask = 0x80
        var len = 1
        while (len <= 4 && (first and mask) == 0) {
            mask = mask shr 1
            len++
        }
        if (len > 4) return null
        var value = first.toLong()
        for (i in 1 until len) {
            val b = raf.read()
            if (b < 0) return null
            value = (value shl 8) or b.toLong()
        }
        return value
    }

    private fun readVintSize(raf: RandomAccessFile): Long? {
        val first = raf.read()
        if (first < 0) return null
        var mask = 0x80
        var len = 1
        while (len <= 8 && (first and mask) == 0) {
            mask = mask shr 1
            len++
        }
        if (len > 8) return null
        var value = (first and (mask - 1)).toLong()
        for (i in 1 until len) {
            val b = raf.read()
            if (b < 0) return null
            value = (value shl 8) or b.toLong()
        }
        return value
    }
}
