package com.mbazed.budgify

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.util.Locale
import java.util.UUID
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal const val MAX_PDF_BYTES = 10 * 1024 * 1024
internal const val MAX_STREAM_BYTES = 15 * 1024 * 1024
internal const val MAX_TOTAL_DECOMPRESSED_BYTES = 30 * 1024 * 1024
internal const val MAX_PAGES = 120

internal sealed interface PdfExtractResult {
    data class Success(val text: String, val pageCount: Int) : PdfExtractResult
    data object PasswordRequired : PdfExtractResult
    data object WrongPassword : PdfExtractResult
    data class UnsupportedEncryption(val version: Int, val revision: Int) : PdfExtractResult
    data object ScannedOrImageOnly : PdfExtractResult
    data object TooLarge : PdfExtractResult
    data class Malformed(val reason: String) : PdfExtractResult
}

internal data class StatementTxLine(
    val tx: MailTx,
    val displayName: String,
    val category: String,
    val isRepayment: Boolean = false,
    val isRefund: Boolean = false,
)

internal data class StatementParseResult(
    val issuer: String?,
    val cardSuffix: String?,
    val statementDate: LocalDate?,
    val totalDuePaise: Long?,
    val minDuePaise: Long?,
    val transactions: List<StatementTxLine>,
    val totalRowsExcluded: Int,
    val fxLineCount: Int,
)

private val PDF_PADDING = byteArrayOf(
    0x28, 0xBF.toByte(), 0x4E, 0x5E, 0x4E, 0x75, 0x8A.toByte(), 0x41,
    0x64, 0x00, 0x4E, 0x56, 0xFF.toByte(), 0xFA.toByte(), 0x01, 0x08,
    0x2E, 0x2E, 0x00, 0xB6.toByte(), 0xD0.toByte(), 0x68, 0x3E, 0x80.toByte(),
    0x2F, 0x0C, 0xA9.toByte(), 0xFE.toByte(), 0x64, 0x53, 0x69, 0x7A,
)

private data class PdfEncryptInfo(
    val objectNumber: Int?,
    val version: Int,
    val revision: Int,
    val keyLengthBits: Int,
    val ownerBytes: ByteArray,
    val userBytes: ByteArray,
    val permissions: Int,
    val fileId: ByteArray,
    val isAes128: Boolean,
    val encryptMetadata: Boolean = true,
)

// ISO 32000-2, standard security handler, user password only.
private fun userDigest(password: ByteArray, salt: ByteArray, revision: Int): ByteArray {
    var digest = MessageDigest.getInstance("SHA-256").digest(password + salt)
    if (revision == 5) return digest
    var round = 0
    var last: Int
    val aes = Cipher.getInstance("AES/CBC/NoPadding")
    val hashes = listOf("SHA-256", "SHA-384", "SHA-512").map { MessageDigest.getInstance(it) }
    do {
        val unit = password + digest
        val block = ByteArray(unit.size * 64)
        repeat(64) { unit.copyInto(block, it * unit.size) }
        aes.init(Cipher.ENCRYPT_MODE, SecretKeySpec(digest, 0, 16, "AES"), IvParameterSpec(digest, 16, 16))
        val encrypted = aes.doFinal(block)
        block.fill(0)
        unit.fill(0)
        // 256 mod 3 = 1, so the first 128 bits mod 3 equal the byte sum mod 3.
        val index = (0 until 16).sumOf { encrypted[it].toInt() and 255 } % 3
        digest = hashes[index].digest(encrypted)
        last = encrypted.last().toInt() and 255
        round++
    } while (round < 64 || last > round - 32)
    return digest.copyOf(32)
}

private fun openStandardKey(input: String, revision: Int, user: ByteArray, wrapped: ByteArray): ByteArray? {
    val normalized = if (revision == 6) java.text.Normalizer.normalize(input, java.text.Normalizer.Form.NFKC) else input
    val bytes = normalized.toByteArray(Charsets.UTF_8)
    val pw = bytes.copyOf(minOf(bytes.size, 127))
    bytes.fill(0)
    try {
        val check = userDigest(pw, user.copyOfRange(32, 40), revision)
        if (!MessageDigest.isEqual(check, user.copyOf(32))) return null
        val key = userDigest(pw, user.copyOfRange(40, 48), revision)
        return try {
            Cipher.getInstance("AES/CBC/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(ByteArray(16)))
                doFinal(wrapped)
            }
        } finally { key.fill(0) }
    } finally { pw.fill(0) }
}

private fun inspectR56Permissions(key: ByteArray, perms: ByteArray, permissions: Int, fallbackMetadata: Boolean): Boolean {
    val data = runCatching {
        Cipher.getInstance("AES/ECB/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
            doFinal(perms)
        }
    }.getOrNull() ?: run {
        logPdfDiag("r56 perms=DecryptFail p=$permissions fallbackMeta=$fallbackMetadata")
        return fallbackMetadata
    }
    if (data.size < 12) return fallbackMetadata
    val magic = String(data, 9, 3, Charsets.US_ASCII) == "adb"
    val permMatch = java.nio.ByteBuffer.wrap(data, 0, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int == permissions
    val metaFlag = data[8].toInt() == 'T'.code
    if (magic) {
        if (!permMatch || metaFlag != fallbackMetadata) {
            logPdfDiag("r56 perms=Relaxed permMatch=$permMatch metaFlag=$metaFlag headerMeta=$fallbackMetadata")
        }
        return metaFlag
    }
    logPdfDiag("r56 perms=MagicMismatch permMatch=$permMatch fallbackMeta=$fallbackMetadata")
    return fallbackMetadata
}

private fun logPdfDiag(message: String) {
    runCatching { android.util.Log.w("BudgifyPdf", message) }
}

internal fun extractPdfText(pdfBytes: ByteArray, password: String? = null): PdfExtractResult {
    var fileKey: ByteArray? = null
    return try {
        if (pdfBytes.size > MAX_PDF_BYTES) return PdfExtractResult.TooLarge
        if (pdfBytes.size < 8) return PdfExtractResult.Malformed("Empty or truncated PDF")
        val header = String(pdfBytes, 0, minOf(1024, pdfBytes.size), StandardCharsets.ISO_8859_1)
        if (!header.contains("%PDF-")) return PdfExtractResult.Malformed("Missing %PDF- header")

        val latin1 = String(pdfBytes, StandardCharsets.ISO_8859_1)
        val objRegex = Regex("""(\d+)\s+(\d+)\s+obj\b([\s\S]*?)endobj""")
        val objects = objRegex.findAll(latin1).toList()
        val objBodyByNum = objects.associate { (it.groupValues[1].toIntOrNull() ?: -1) to it.groupValues[3] }

        // Detect /Encrypt dictionary if present (use last occurrence for incremental updates)
        var metadata = true
        var encryptInfo: PdfEncryptInfo? = null
        val encryptRefMatch = Regex("""/Encrypt\s+(\d+)\s+\d+\s+R\b""").findAll(latin1).lastOrNull()
        val encryptDictRaw: String? = when {
            encryptRefMatch != null -> {
                val targetObjNum = encryptRefMatch.groupValues[1].toIntOrNull()
                objects.lastOrNull { it.groupValues[1].toIntOrNull() == targetObjNum }?.groupValues?.get(3)
            }
            latin1.contains("/Encrypt") -> {
                Regex("""/Encrypt\s*<<""").findAll(latin1).lastOrNull()?.let { m ->
                    extractBalancedPdfDict(latin1, m.range.last - 1)
                }
            }
            else -> null
        }

        if (encryptDictRaw != null) {
            val v = Regex("""/V\s+(\d+)""").find(encryptDictRaw)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val r = Regex("""/R\s+(\d+)""").find(encryptDictRaw)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val encryptMetadata = !Regex("""/EncryptMetadata\s+false\b""").containsMatchIn(encryptDictRaw)
            metadata = encryptMetadata
            if (r >= 5 || v >= 5) {
                val user = extractPdfDictBinaryValue(encryptDictRaw, "/U")
                val wrapped = extractPdfDictBinaryValue(encryptDictRaw, "/UE")
                val perms = extractPdfDictBinaryValue(encryptDictRaw, "/Perms")
                val permissions = Regex("""/P\s+(-?\d+)""").find(encryptDictRaw)?.groupValues?.get(1)?.toLongOrNull()?.toInt()
                val hasStd = Regex("""/Filter\s*/Standard\b""").containsMatchIn(encryptDictRaw)
                val hasAesV3 = Regex("""/CFM\s*/AESV3\b""").containsMatchIn(encryptDictRaw)
                if (v != 5 || r !in 5..6 || user?.size != 48 || wrapped?.size != 32 ||
                    perms?.size != 16 || permissions == null || !hasStd || !hasAesV3) {
                    logPdfDiag("r56 result=UnsupportedEncryption v=$v r=$r meta=$encryptMetadata hasStd=$hasStd hasAesV3=$hasAesV3 uLen=${user?.size} ueLen=${wrapped?.size} permsLen=${perms?.size} p=$permissions pwSet=${!password.isNullOrEmpty()}")
                    return PdfExtractResult.UnsupportedEncryption(v, r)
                }
                fileKey = openStandardKey(password.orEmpty(), r, user, wrapped)
                    ?: run {
                        val outcome = if (password.isNullOrEmpty()) "PasswordRequired" else "WrongPassword"
                        if (!password.isNullOrEmpty()) {
                            logPdfDiag("r56 result=$outcome v=$v r=$r meta=$encryptMetadata hasStd=$hasStd hasAesV3=$hasAesV3 uLen=${user.size} ueLen=${wrapped.size} permsLen=${perms.size} p=$permissions pwSet=true")
                        }
                        return if (password.isNullOrEmpty()) PdfExtractResult.PasswordRequired else PdfExtractResult.WrongPassword
                    }
                metadata = inspectR56Permissions(fileKey, perms, permissions, metadata)
            } else {
                val lengthBits = extractPdfKeyLengthBits(encryptDictRaw, r)
                val p = Regex("""/P\s+(-?\d+)""").find(encryptDictRaw)?.groupValues?.get(1)?.toLongOrNull()?.toInt() ?: 0
                val oBytes = extractPdfDictBinaryValue(encryptDictRaw, "/O")
                val uBytes = extractPdfDictBinaryValue(encryptDictRaw, "/U")
                val idList = extractAllTrailerFileIds(latin1)
                val isAes = r == 4 && Regex("""/CFM\s*/AESV2""").containsMatchIn(encryptDictRaw)
                val hasV2 = Regex("""/CFM\s*/V2\b""").containsMatchIn(encryptDictRaw)
                if (r !in 2..4 || oBytes == null || uBytes == null || idList.isEmpty()) {
                    logPdfDiag("r24 result=UnsupportedEncryption v=$v r=$r bits=$lengthBits meta=$encryptMetadata isAes=$isAes hasV2=$hasV2 oLen=${oBytes?.size} uLen=${uBytes?.size} idCount=${idList.size} p=$p pwSet=${!password.isNullOrEmpty()}")
                    return PdfExtractResult.UnsupportedEncryption(v, r)
                }
                val candidatePassword = password.orEmpty()
                var matchedInfo: PdfEncryptInfo? = null
                var matchedKey: ByteArray? = null
                for (candidateId in idList) {
                    val candidateInfo = PdfEncryptInfo(
                        objectNumber = encryptRefMatch?.groupValues?.get(1)?.toIntOrNull(),
                        version = v,
                        revision = r,
                        keyLengthBits = lengthBits,
                        ownerBytes = oBytes,
                        userBytes = uBytes,
                        permissions = p,
                        fileId = candidateId,
                        isAes128 = isAes,
                        encryptMetadata = encryptMetadata,
                    )
                    val derivedUser = computePdfFileKey(candidatePassword, candidateInfo)
                    if (verifyPdfUserPassword(derivedUser, candidateInfo)) {
                        matchedInfo = candidateInfo
                        matchedKey = derivedUser
                        break
                    }
                    if (candidatePassword.isNotEmpty()) {
                        val derivedOwner = tryVerifyPdfOwnerPassword(candidatePassword, candidateInfo)
                        if (derivedOwner != null) {
                            matchedInfo = candidateInfo
                            matchedKey = derivedOwner
                            break
                        }
                    }
                }
                if (matchedInfo == null || matchedKey == null) {
                    if (!password.isNullOrEmpty()) {
                        logPdfDiag("r24 result=WrongPassword v=$v r=$r bits=$lengthBits meta=$encryptMetadata isAes=$isAes hasV2=$hasV2 oLen=${oBytes.size} uLen=${uBytes.size} idLen=${idList.first().size} idCount=${idList.size} p=$p pwSet=true")
                    }
                    return if (password.isNullOrEmpty()) PdfExtractResult.PasswordRequired
                    else PdfExtractResult.WrongPassword
                }
                encryptInfo = matchedInfo
                fileKey = matchedKey
            }
        }

        // Count pages roughly from /Type /Page (excluding /Pages)
        val pageCount = Regex("""/Type\s*/Page\b(?!s)""").findAll(latin1).count().coerceAtLeast(1)
        if (pageCount > MAX_PAGES) return PdfExtractResult.TooLarge

        // Decompress streams and collect ToUnicode CMaps + content streams
        var totalDecompressed = 0L
        val cmaps = mutableMapOf<Int, String>()
        val textBlocks = mutableListOf<String>()

        for (match in objects) {
            val objNum = match.groupValues[1].toIntOrNull() ?: continue
            val genNum = match.groupValues[2].toIntOrNull() ?: 0
            if (encryptInfo?.objectNumber == objNum) continue
            val objBody = match.groupValues[3]
            val streamIdx = objBody.indexOf("stream")
            if (streamIdx < 0) continue

            val dictPart = objBody.substring(0, streamIdx)
            if (Regex("""/Subtype\s*/Image\b""").containsMatchIn(dictPart)) continue
            val afterKeyword = streamIdx + 6
            val dataStartInObj = when {
                afterKeyword + 1 < objBody.length && objBody[afterKeyword] == '\r' && objBody[afterKeyword + 1] == '\n' -> afterKeyword + 2
                afterKeyword < objBody.length && (objBody[afterKeyword] == '\n' || objBody[afterKeyword] == '\r') -> afterKeyword + 1
                else -> continue
            }
            val endStreamIdx = objBody.lastIndexOf("endstream")
            if (endStreamIdx <= dataStartInObj) continue

            val rawStartOffset = match.groups[3]!!.range.first + dataStartInObj
            var rawEndOffset = match.groups[3]!!.range.first + endStreamIdx
            // Trim trailing EOL immediately preceding endstream
            if (rawEndOffset > rawStartOffset && pdfBytes[rawEndOffset - 1] == '\n'.code.toByte()) rawEndOffset--
            if (rawEndOffset > rawStartOffset && pdfBytes[rawEndOffset - 1] == '\r'.code.toByte()) rawEndOffset--
            val length = Regex("""/Length\s+(\d+)\b(?!\s+\d+\s+R)""").find(dictPart)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""/Length\s+(\d+)\s+\d+\s+R\b""").find(dictPart)?.groupValues?.get(1)?.toIntOrNull()?.let { lenObj ->
                    objBodyByNum[lenObj]?.trim()?.toIntOrNull()
                }
            if (length != null && length in 1..(match.groups[3]!!.range.first + endStreamIdx - rawStartOffset)) {
                rawEndOffset = rawStartOffset + length
            }
            if (rawEndOffset <= rawStartOffset) continue

            var streamBytes = pdfBytes.copyOfRange(rawStartOffset, rawEndOffset)

            // Decrypt stream if PDF is encrypted (skip XRef, Identity crypt filter, and unencrypted Metadata for all revisions)
            if (fileKey != null) {
                if (Regex("""/Type\s*/XRef\b""").containsMatchIn(dictPart) ||
                    Regex("""/Name\s*/Identity\b""").containsMatchIn(dictPart) ||
                    (!metadata && Regex("""/Type\s*/Metadata\b""").containsMatchIn(dictPart))) continue
                if (encryptInfo == null) {
                    if (streamBytes.size < 32 || streamBytes.size % 16 != 0) {
                        logPdfDiag("stream skip=InvalidR56Len obj=$objNum len=${streamBytes.size}")
                        continue
                    }
                    val decrypted = runCatching {
                        Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                            init(Cipher.DECRYPT_MODE, SecretKeySpec(fileKey, "AES"), IvParameterSpec(streamBytes, 0, 16))
                            doFinal(streamBytes, 16, streamBytes.size - 16)
                        }
                    }.getOrNull()
                    if (decrypted == null) {
                        logPdfDiag("stream skip=R56DecryptFail obj=$objNum len=${streamBytes.size}")
                        continue
                    }
                    streamBytes = decrypted
                } else {
                    val decrypted = decryptPdfObject(streamBytes, fileKey, objNum, genNum, encryptInfo.isAes128)
                    if (decrypted == null) {
                        logPdfDiag("stream skip=DecryptFail obj=$objNum isAes=${encryptInfo.isAes128} len=${streamBytes.size}")
                        continue
                    }
                    streamBytes = decrypted
                }
            }

            // Decompress FlateDecode if flagged (skip broken auxiliary streams instead of aborting the whole PDF)
            val isFlate = Regex("""/Filter\b[\s\S]{0,60}/FlateDecode\b""").containsMatchIn(dictPart)
            if (isFlate) {
                val inflated = try {
                    inflateBounded(streamBytes, MAX_STREAM_BYTES)
                } catch (_: java.util.zip.DataFormatException) {
                    logPdfDiag("stream skip=FlateDataFormat obj=$objNum")
                    continue
                } catch (_: Exception) {
                    logPdfDiag("stream skip=FlateError obj=$objNum")
                    continue
                } ?: return PdfExtractResult.TooLarge
                totalDecompressed += inflated.size
                if (totalDecompressed > MAX_TOTAL_DECOMPRESSED_BYTES) return PdfExtractResult.TooLarge
                streamBytes = inflated
            } else {
                totalDecompressed += streamBytes.size
                if (totalDecompressed > MAX_TOTAL_DECOMPRESSED_BYTES) return PdfExtractResult.TooLarge
            }

            val streamText = String(streamBytes, StandardCharsets.ISO_8859_1)
            if (streamText.contains("begincmap") && (streamText.contains("beginbfchar") || streamText.contains("beginbfrange"))) {
                parseToUnicodeCMap(streamText, cmaps)
            } else if (streamText.contains("BT") && streamText.contains("ET")) {
                textBlocks += streamText
            }
        }

        val extracted = textBlocks.mapNotNull { block ->
            runCatching { extractTextFromContentStream(block, cmaps) }.getOrNull()?.takeIf { it.isNotBlank() }
        }.joinToString("\n").trim()

        if (extracted.count { !it.isWhitespace() } < 20) {
            logPdfDiag("extract result=ScannedOrImageOnly pages=$pageCount blocks=${textBlocks.size} cmaps=${cmaps.size}")
            return PdfExtractResult.ScannedOrImageOnly
        }
        PdfExtractResult.Success(extracted, pageCount)
    } catch (e: OutOfMemoryError) {
        PdfExtractResult.TooLarge
    } catch (e: Exception) {
        logPdfDiag("extract result=MalformedException type=${e.javaClass.simpleName}")
        PdfExtractResult.Malformed(e.javaClass.simpleName)
    } finally { fileKey?.fill(0) }
}

private fun inflateBounded(input: ByteArray, limit: Int): ByteArray? {
    val inflater = Inflater()
    return try {
        inflater.setInput(input)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!inflater.finished()) {
            val count = inflater.inflate(buffer)
            if (count == 0) {
                if (inflater.needsInput() || inflater.needsDictionary()) break
                break
            }
            if (out.size() + count > limit) return null
            out.write(buffer, 0, count)
        }
        out.toByteArray()
    } finally {
        inflater.end()
    }
}

private fun padPdfPassword(password: String): ByteArray {
    val raw = password.toByteArray(StandardCharsets.ISO_8859_1)
    val out = ByteArray(32)
    val copyLen = minOf(raw.size, 32)
    System.arraycopy(raw, 0, out, 0, copyLen)
    if (copyLen < 32) {
        System.arraycopy(PDF_PADDING, 0, out, copyLen, 32 - copyLen)
    }
    return out
}

private fun computePdfFileKey(password: String, info: PdfEncryptInfo): ByteArray =
    computePdfFileKeyFromPadded(padPdfPassword(password), info)

private fun computePdfFileKeyFromPadded(paddedPassword: ByteArray, info: PdfEncryptInfo): ByteArray {
    val md5 = MessageDigest.getInstance("MD5")
    md5.update(paddedPassword, 0, minOf(32, paddedPassword.size))
    md5.update(info.ownerBytes, 0, minOf(32, info.ownerBytes.size))
    val pBytes = byteArrayOf(
        (info.permissions and 0xFF).toByte(),
        ((info.permissions ushr 8) and 0xFF).toByte(),
        ((info.permissions ushr 16) and 0xFF).toByte(),
        ((info.permissions ushr 24) and 0xFF).toByte(),
    )
    md5.update(pBytes)
    md5.update(info.fileId)
    if (info.revision >= 4 && !info.encryptMetadata) {
        md5.update(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
    }
    var hash = md5.digest()
    val keyLen = info.keyLengthBits / 8
    if (info.revision >= 3) {
        repeat(50) {
            hash = md5.digest(hash.copyOf(keyLen))
        }
    }
    return hash.copyOf(keyLen)
}

// ISO 32000-1 Algorithm 7: authenticate owner password and recover the file encryption key.
private fun tryVerifyPdfOwnerPassword(password: String, info: PdfEncryptInfo): ByteArray? {
    if (info.ownerBytes.size < 32) return null
    val md5 = MessageDigest.getInstance("MD5")
    var ownerHash = md5.digest(padPdfPassword(password))
    if (info.revision >= 3) {
        repeat(50) {
            ownerHash = md5.digest(ownerHash)
        }
    }
    val ownerKey = ownerHash.copyOf(info.keyLengthBits / 8)
    val recoveredPaddedUser = if (info.revision == 2) {
        rc4Transform(ownerKey, info.ownerBytes.copyOf(32))
    } else {
        var out = info.ownerBytes.copyOf(32)
        for (i in 19 downTo 0) {
            val iterKey = ByteArray(ownerKey.size) { idx -> (ownerKey[idx].toInt() xor i).toByte() }
            out = rc4Transform(iterKey, out)
        }
        out
    }
    val derived = computePdfFileKeyFromPadded(recoveredPaddedUser, info)
    return if (verifyPdfUserPassword(derived, info)) derived else null
}

private fun rc4Transform(key: ByteArray, data: ByteArray): ByteArray {
    val s = IntArray(256) { it }
    var j = 0
    for (i in 0 until 256) {
        j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
        val tmp = s[i]; s[i] = s[j]; s[j] = tmp
    }
    val out = ByteArray(data.size)
    var i = 0; j = 0
    for (k in data.indices) {
        i = (i + 1) and 0xFF
        j = (j + s[i]) and 0xFF
        val tmp = s[i]; s[i] = s[j]; s[j] = tmp
        out[k] = (data[k].toInt() xor s[(s[i] + s[j]) and 0xFF]).toByte()
    }
    return out
}

private fun verifyPdfUserPassword(fileKey: ByteArray, info: PdfEncryptInfo): Boolean {
    return if (info.revision == 2) {
        val computed = rc4Transform(fileKey, PDF_PADDING)
        computed.contentEquals(info.userBytes.copyOf(32))
    } else {
        val md5 = MessageDigest.getInstance("MD5")
        md5.update(PDF_PADDING)
        md5.update(info.fileId)
        var out = rc4Transform(fileKey, md5.digest())
        for (i in 1..19) {
            val iterKey = ByteArray(fileKey.size) { idx -> (fileKey[idx].toInt() xor i).toByte() }
            out = rc4Transform(iterKey, out)
        }
        out.copyOf(16).contentEquals(info.userBytes.copyOf(16))
    }
}

private fun decryptPdfObject(
    data: ByteArray,
    fileKey: ByteArray,
    objNum: Int,
    genNum: Int,
    isAes128: Boolean,
): ByteArray? = runCatching {
    val md5 = MessageDigest.getInstance("MD5")
    md5.update(fileKey)
    md5.update(
        byteArrayOf(
            (objNum and 0xFF).toByte(),
            ((objNum ushr 8) and 0xFF).toByte(),
            ((objNum ushr 16) and 0xFF).toByte(),
            (genNum and 0xFF).toByte(),
            ((genNum ushr 8) and 0xFF).toByte(),
        )
    )
    if (isAes128) md5.update("sAlT".toByteArray(StandardCharsets.ISO_8859_1))
    val objKey = md5.digest().copyOf(minOf(fileKey.size + 5, 16))
    if (isAes128) {
        if (data.size < 16) return null
        val iv = data.copyOfRange(0, 16)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(objKey, "AES"), IvParameterSpec(iv))
        cipher.doFinal(data, 16, data.size - 16)
    } else {
        rc4Transform(objKey, data)
    }
}.getOrNull()

private fun extractBalancedPdfDict(text: String, openIndex: Int): String? {
    if (openIndex < 0 || openIndex + 1 >= text.length || text[openIndex] != '<' || text[openIndex + 1] != '<') return null
    var depth = 0
    var i = openIndex
    while (i < text.length) {
        when {
            text[i] == '\\' -> i += 2
            text[i] == '(' -> {
                val end = findBalancedPdfLiteralEnd(text, i) ?: return null
                i = end + 1
            }
            i + 1 < text.length && text[i] == '<' && text[i + 1] == '<' -> {
                depth++
                i += 2
            }
            i + 1 < text.length && text[i] == '>' && text[i + 1] == '>' -> {
                depth--
                if (depth == 0) return text.substring(openIndex + 2, i)
                i += 2
            }
            else -> i++
        }
    }
    return null
}

private fun stripNestedPdfDicts(dict: String): String {
    val startIdx = dict.indexOf("<<")
    if (startIdx < 0) return dict
    val sb = StringBuilder(dict.length)
    var depth = 0
    var i = 0
    while (i < dict.length) {
        when {
            dict[i] == '(' && depth == 0 -> {
                val end = findBalancedPdfLiteralEnd(dict, i)
                if (end != null) {
                    sb.append(dict, i, end + 1)
                    i = end + 1
                } else {
                    sb.append(dict[i]); i++
                }
            }
            i + 1 < dict.length && dict[i] == '<' && dict[i + 1] == '<' -> {
                depth++; i += 2; sb.append(' ')
            }
            i + 1 < dict.length && dict[i] == '>' && dict[i + 1] == '>' -> {
                if (depth > 0) depth--
                i += 2; sb.append(' ')
            }
            depth == 0 -> {
                sb.append(dict[i]); i++
            }
            else -> i++
        }
    }
    return sb.toString()
}

private fun extractPdfKeyLengthBits(encryptDictRaw: String, revision: Int): Int {
    val lengthRegex = Regex("""/Length\s+(\d+)\b""")
    val topLevel = lengthRegex.find(stripNestedPdfDicts(encryptDictRaw))?.groupValues?.get(1)?.toIntOrNull()
    val rawVal = topLevel ?: lengthRegex.find(encryptDictRaw)?.groupValues?.get(1)?.toIntOrNull()
    val bits = when {
        rawVal == null -> if (revision >= 3) 128 else 40
        rawVal <= 32 -> rawVal * 8
        else -> rawVal
    }
    return (bits.coerceIn(40, 128) / 8) * 8
}

private fun findBalancedPdfLiteralEnd(text: String, openParenIndex: Int): Int? {
    if (openParenIndex < 0 || openParenIndex >= text.length || text[openParenIndex] != '(') return null
    var depth = 1
    var i = openParenIndex + 1
    while (i < text.length) {
        when (text[i]) {
            '\\' -> i += 2
            '(' -> { depth++; i++ }
            ')' -> {
                depth--
                if (depth == 0) return i
                i++
            }
            else -> i++
        }
    }
    return null
}

private fun readPdfStringAt(text: String, startIndex: Int): ByteArray? {
    var i = startIndex
    while (i < text.length && text[i].isWhitespace()) i++
    if (i >= text.length) return null
    return when (text[i]) {
        '<' -> {
            if (i + 1 < text.length && text[i + 1] == '<') return null
            val close = text.indexOf('>', i + 1)
            if (close < 0) return null
            val hex = text.substring(i + 1, close).replace(Regex("""\s+"""), "")
            if (!Regex("""^[0-9A-Fa-f]*$""").matches(hex)) null else hexToBytes(hex)
        }
        '(' -> {
            val end = findBalancedPdfLiteralEnd(text, i) ?: return null
            unescapePdfLiteralBytes(text.substring(i + 1, end))
        }
        else -> null
    }
}

private fun extractAllTrailerFileIds(latin1: String): List<ByteArray> {
    val all = Regex("""/ID\s*\[""").findAll(latin1).toList().asReversed()
    val distinct = mutableListOf<ByteArray>()
    for (match in all) {
        val id = readPdfStringAt(latin1, match.range.last + 1) ?: continue
        if (id.isNotEmpty() && distinct.none { it.contentEquals(id) }) {
            distinct += id
        }
    }
    return distinct
}

private fun extractPdfDictBinaryValue(dict: String, key: String): ByteArray? {
    val keyRegex = Regex("""${Regex.escape(key)}(?![A-Za-z0-9])""")
    for (match in keyRegex.findAll(dict)) {
        val value = readPdfStringAt(dict, match.range.last + 1)
        if (value != null) return value
    }
    return null
}

private fun hexToBytes(hex: String): ByteArray {
    val clean = if (hex.length % 2 == 1) hex + "0" else hex
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

private fun unescapePdfLiteralBytes(raw: String): ByteArray {
    val out = ByteArrayOutputStream(raw.length)
    var i = 0
    while (i < raw.length) {
        val c = raw[i]
        if (c == '\\' && i + 1 < raw.length) {
            val next = raw[i + 1]
            when (next) {
                'n' -> { out.write('\n'.code); i += 2 }
                'r' -> { out.write('\r'.code); i += 2 }
                't' -> { out.write('\t'.code); i += 2 }
                'b' -> { out.write('\b'.code); i += 2 }
                'f' -> { out.write(0x0C); i += 2 }
                '(', ')', '\\' -> { out.write(next.code); i += 2 }
                '\r' -> { i += if (i + 2 < raw.length && raw[i + 2] == '\n') 3 else 2 }
                '\n' -> { i += 2 }
                in '0'..'7' -> {
                    var oct = ""
                    var k = 0
                    while (k < 3 && i + 1 + k < raw.length && raw[i + 1 + k] in '0'..'7') {
                        oct += raw[i + 1 + k]
                        k++
                    }
                    out.write(oct.toInt(8) and 0xFF)
                    i += 1 + k
                }
                else -> { out.write(next.code); i += 2 }
            }
        } else {
            out.write(c.code and 0xFF)
            i++
        }
    }
    return out.toByteArray()
}

private fun parseToUnicodeCMap(cmapText: String, target: MutableMap<Int, String>) {
    val bfCharBlock = Regex("""beginbfchar([\s\S]*?)endbfchar""")
    val pairRegex = Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>""")
    for (block in bfCharBlock.findAll(cmapText)) {
        for (pair in pairRegex.findAll(block.groupValues[1])) {
            val src = pair.groupValues[1].toIntOrNull(16) ?: continue
            target[src] = decodeUtf16OrAsciiHex(pair.groupValues[2])
        }
    }
    val bfRangeBlock = Regex("""beginbfrange([\s\S]*?)endbfrange""")
    val rangeRegex = Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>""")
    for (block in bfRangeBlock.findAll(cmapText)) {
        for (m in rangeRegex.findAll(block.groupValues[1])) {
            val start = m.groupValues[1].toIntOrNull(16) ?: continue
            val end = m.groupValues[2].toIntOrNull(16) ?: continue
            var dst = m.groupValues[3].toIntOrNull(16) ?: continue
            if (end - start > 512) continue
            for (code in start..end) {
                if (Character.isValidCodePoint(dst)) {
                    target[code] = String(Character.toChars(dst))
                }
                dst++
            }
        }
    }
}

private fun decodeUtf16OrAsciiHex(hex: String): String {
    val bytes = hexToBytes(hex)
    return if (bytes.size >= 2 && bytes.size % 2 == 0) {
        String(bytes, StandardCharsets.UTF_16BE)
    } else {
        String(bytes, StandardCharsets.ISO_8859_1)
    }
}

private fun decodeHexPdfString(hex: String, cmap: Map<Int, String>): String {
    val clean = hex.replace(Regex("""\s+"""), "")
    if (clean.isEmpty()) return ""
    if (cmap.isNotEmpty()) {
        val sb = StringBuilder()
        // Try 2-byte codes first if any key > 255
        val twoByte = cmap.keys.any { it > 0xFF }
        val step = if (twoByte && clean.length % 4 == 0) 4 else 2
        var i = 0
        while (i + step <= clean.length) {
            val code = clean.substring(i, i + step).toIntOrNull(16)
            if (code != null && cmap.containsKey(code)) {
                sb.append(cmap[code])
            } else if (code != null && code in 0x20..0x7E) {
                sb.append(code.toChar())
            }
            i += step
        }
        if (sb.isNotEmpty()) return sb.toString()
    }
    val bytes = hexToBytes(clean)
    return if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
        String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
    } else {
        String(bytes, StandardCharsets.ISO_8859_1)
    }
}

private data class PdfTextFragment(
    val x: Double,
    val y: Double,
    val seq: Int,
    val text: String,
    val positioned: Boolean,
)

private val pdfTmRegex = Regex("""^(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)\s+Tm\b""")
private val pdfTdRegex = Regex("""^(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)\s+(T[dD])\b""")
private val pdfTlRegex = Regex("""^(-?\d+(?:\.\d+)?)\s+TL\b""")

private fun extractTextFromContentStream(stream: String, cmap: Map<Int, String>): String {
    val btBlocks = Regex("""\bBT\b([\s\S]*?)\bET\b""")
    val fragments = mutableListOf<PdfTextFragment>()
    var seq = 0
    var hasPositioning = false
    var leading = 12.0

    for (bt in btBlocks.findAll(stream)) {
        val body = bt.groupValues[1]
        var lineX = 0.0
        var lineY = 0.0
        var curX = 0.0
        var curY = 0.0
        var blockPositioned = false
        val blockBuf = StringBuilder()

        fun flushBuf() {
            val txt = blockBuf.toString()
            blockBuf.setLength(0)
            if (txt.isNotBlank()) {
                fragments += PdfTextFragment(curX, curY, seq++, txt, blockPositioned)
                // Advance heuristic X for subsequent inline draws without explicit Tm/Td
                curX += txt.length * 4.5
            }
        }

        var i = 0
        while (i < body.length) {
            val c = body[i]
            if (c.isWhitespace()) { i++; continue }

            val rest = body.substring(i, minOf(body.length, i + 80))
            val tlMatch = pdfTlRegex.find(rest)
            if (tlMatch != null) {
                leading = tlMatch.groupValues[1].toDoubleOrNull()?.takeIf { it > 0.0 } ?: leading
                i += tlMatch.value.length
                continue
            }
            val tmMatch = pdfTmRegex.find(rest)
            if (tmMatch != null) {
                flushBuf()
                val tx = tmMatch.groupValues[5].toDoubleOrNull() ?: curX
                val ty = tmMatch.groupValues[6].toDoubleOrNull() ?: curY
                lineX = tx; lineY = ty; curX = tx; curY = ty
                blockPositioned = true
                hasPositioning = true
                i += tmMatch.value.length
                continue
            }
            val tdMatch = pdfTdRegex.find(rest)
            if (tdMatch != null) {
                flushBuf()
                val dx = tdMatch.groupValues[1].toDoubleOrNull() ?: 0.0
                val dy = tdMatch.groupValues[2].toDoubleOrNull() ?: 0.0
                if (tdMatch.groupValues[3] == "TD" && dy != 0.0) leading = kotlin.math.abs(dy)
                lineX += dx; lineY += dy; curX = lineX; curY = lineY
                blockPositioned = true
                hasPositioning = true
                i += tdMatch.value.length
                continue
            }
            if (rest.startsWith("T*") && (rest.length == 2 || !rest[2].isLetter())) {
                flushBuf()
                lineY -= leading; curX = lineX; curY = lineY
                blockPositioned = true
                hasPositioning = true
                i += 2
                continue
            }
            if (c == '(') {
                var depth = 1
                var j = i + 1
                val sb = StringBuilder()
                while (j < body.length && depth > 0) {
                    val ch = body[j]
                    if (ch == '\\' && j + 1 < body.length) {
                        sb.append(ch).append(body[j + 1])
                        j += 2
                    } else if (ch == '(') {
                        depth++; sb.append(ch); j++
                    } else if (ch == ')') {
                        depth--
                        if (depth > 0) sb.append(ch)
                        j++
                    } else {
                        sb.append(ch); j++
                    }
                }
                val txt = String(unescapePdfLiteralBytes(sb.toString()), StandardCharsets.ISO_8859_1)
                val after = body.substring(j, minOf(body.length, j + 16)).trimStart()
                if (after.startsWith("Tj") || after.startsWith("'") || after.startsWith("\"")) {
                    blockBuf.append(txt)
                    if (after.startsWith("'") || after.startsWith("\"")) {
                        flushBuf()
                        lineY -= leading; curX = lineX; curY = lineY
                    }
                }
                i = j
                continue
            }
            if (c == '<' && i + 1 < body.length && body[i + 1] != '<') {
                val close = body.indexOf('>', i + 1)
                if (close > i) {
                    val txt = decodeHexPdfString(body.substring(i + 1, close), cmap)
                    val after = body.substring(close + 1, minOf(body.length, close + 16)).trimStart()
                    if (after.startsWith("Tj") || after.startsWith("'")) {
                        blockBuf.append(txt)
                        if (after.startsWith("'")) {
                            flushBuf()
                            lineY -= leading; curX = lineX; curY = lineY
                        }
                    }
                    i = close + 1
                    continue
                }
            }
            if (c == '[') {
                val close = findArrayEnd(body, i)
                if (close > i) {
                    val arrText = body.substring(i + 1, close)
                    val after = body.substring(close + 1, minOf(body.length, close + 16)).trimStart()
                    if (after.startsWith("TJ")) {
                        blockBuf.append(decodeTjArray(arrText, cmap))
                    }
                    i = close + 1
                    continue
                }
            }
            i++
        }
        flushBuf()
    }

    if (fragments.isEmpty()) return ""
    // If the content stream uses explicit Tm/Td coordinates, reconstruct visual rows (Y desc, X asc)
    // so multi-column Indian bank statement tables merge cleanly into single lines.
    if (!hasPositioning || fragments.any { !it.positioned }) {
        val rows = mutableListOf<String>()
        var currentY: Double? = null
        val rowBuf = mutableListOf<String>()
        for (f in fragments) {
            if (currentY != null && kotlin.math.abs(f.y - currentY) > 2.5 && rowBuf.isNotEmpty()) {
                rows += rowBuf.joinToString(" ")
                rowBuf.clear()
            }
            rowBuf += f.text
            currentY = f.y
        }
        if (rowBuf.isNotEmpty()) rows += rowBuf.joinToString(" ")
        return rows.map { it.replace(Regex("""[ \t]+"""), " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    val sortedByY = fragments.sortedWith(compareByDescending<PdfTextFragment> { it.y }.thenBy { it.x }.thenBy { it.seq })
    val groupedRows = mutableListOf<MutableList<PdfTextFragment>>()
    val rowYs = mutableListOf<Double>()
    for (frag in sortedByY) {
        val rowIdx = rowYs.indexOfFirst { kotlin.math.abs(it - frag.y) <= 3.0 }
        if (rowIdx >= 0) {
            groupedRows[rowIdx] += frag
        } else {
            rowYs += frag.y
            groupedRows += mutableListOf(frag)
        }
    }
    return groupedRows
        .map { row ->
            row.sortedWith(compareBy<PdfTextFragment> { it.x }.thenBy { it.seq })
                .joinToString(" ") { it.text }
                .replace(Regex("""[ \t]+"""), " ")
                .trim()
        }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
}

private fun findArrayEnd(s: String, start: Int): Int {
    var i = start + 1
    var inParen = false
    while (i < s.length) {
        val c = s[i]
        if (inParen) {
            if (c == '\\') i += 2
            else {
                if (c == ')') inParen = false
                i++
            }
        } else {
            when (c) {
                '(' -> { inParen = true; i++ }
                ']' -> return i
                else -> i++
            }
        }
    }
    return -1
}

private fun decodeTjArray(arr: String, cmap: Map<Int, String>): String {
    val sb = StringBuilder()
    var i = 0
    while (i < arr.length) {
        val c = arr[i]
        when {
            c == '(' -> {
                var depth = 1
                var j = i + 1
                val raw = StringBuilder()
                while (j < arr.length && depth > 0) {
                    val ch = arr[j]
                    if (ch == '\\' && j + 1 < arr.length) {
                        raw.append(ch).append(arr[j + 1]); j += 2
                    } else if (ch == '(') {
                        depth++; raw.append(ch); j++
                    } else if (ch == ')') {
                        depth--; if (depth > 0) raw.append(ch); j++
                    } else { raw.append(ch); j++ }
                }
                sb.append(String(unescapePdfLiteralBytes(raw.toString()), StandardCharsets.ISO_8859_1))
                i = j
            }
            c == '<' -> {
                val close = arr.indexOf('>', i + 1)
                if (close > i) {
                    sb.append(decodeHexPdfString(arr.substring(i + 1, close), cmap))
                    i = close + 1
                } else i++
            }
            c == '-' || c.isDigit() -> {
                var j = i
                while (j < arr.length && (arr[j] == '-' || arr[j] == '.' || arr[j].isDigit())) j++
                val num = arr.substring(i, j).toDoubleOrNull() ?: 0.0
                if (num < -120.0 && sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                i = j
            }
            else -> i++
        }
    }
    return sb.toString()
}

private val stmtDateRegex = Regex(
    """^(?:\d{1,3}\s+)?(\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}|\d{1,2}[-\s][A-Za-z]{3},?[-\s]\d{2,4})\s+(.+)$"""
)
private val stmtSummaryExcludeRegex = Regex(
    """\b(?:total\s+(?:amount|amt\.?)\s+due|total\s+dues?|min(?:imum)?\.?\s+(?:amount|amt\.?)\s+due|opening\s+balance|previous\s+(?:statement\s+)?balance|new\s+balance|closing\s+balance|credit\s+limit|available\s+(?:credit\s+)?limit|finance\s+charges?\s+summary|payments?(?:\s*/\s*credits?)?\s+received\s+total|total\s+purchases|statement\s+summary|account\s+summary|reward\s+points\s+summary|page\s+\d+\s+of\s+\d+|transaction\s+date\s+description)\b""",
    RegexOption.IGNORE_CASE
)
private val stmtRepaymentRegex = Regex(
    """\b(?:payment\s+received|payment\s*-\s*thank\s+you|thank\s+you\s+for\s+(?:your\s+)?payment|bbps\s+payment|bharat\s+bill\s*pay|autopay\s+payment|imps\s+payment|neft\s+payment|upi\s+payment|billdesk\s+payment|netbanking\s+payment|credit\s+card\s+payment\s+received)\b""",
    RegexOption.IGNORE_CASE
)
private val stmtRefundRegex = Regex(
    """\b(?:refund|reversal|cashback|credit\s+adjustment|merchant\s+credit)\b""",
    RegexOption.IGNORE_CASE
)
private val stmtTrailingAmountRegex = Regex(
    """(?:₹|\bINR\b|\bRs\.?\s*)?([0-9][0-9,]*(?:\.[0-9]{1,2}))\s*(?:\(?\s*(Cr|CR|Dr|DR)\s*\)?)?\s*$"""
)
private val stmtFxInlineRegex = Regex(
    """\b(USD|EUR|GBP|AED|SGD|AUD|CAD|JPY)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
    RegexOption.IGNORE_CASE
)
private val stmtTotalDueRegex = Regex(
    """\btotal\s+(?:amount|amt\.?)?\s*dues?\s*[:=-]?\s*(?:₹|\bINR\b|\bRs\.?)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
    RegexOption.IGNORE_CASE
)
private val stmtMinDueRegex = Regex(
    """\bmin(?:imum)?\.?\s+(?:amount|amt\.?)?\s*due\s*[:=-]?\s*(?:₹|\bINR\b|\bRs\.?)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
    RegexOption.IGNORE_CASE
)
private val stmtDateHeaderRegex = Regex(
    """\bstatement\s+date\s*[:=-]?\s*(\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}|\d{1,2}[-\s][A-Za-z]{3}[-\s]\d{2,4})""",
    RegexOption.IGNORE_CASE
)
private val stmtCardSuffixRegex = Regex(
    """\b(?:card\s*(?:no\.?|number|ending|statement)?|ending\s+in)\s*[:# -]*(?:[X*•]+\s*[- ]*\s*)*(\d{4})\b""",
    RegexOption.IGNORE_CASE
)

private val stmtDateSlash4 = DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT)
private val stmtDateSlash2 = DateTimeFormatter.ofPattern("d/M/uu").withResolverStyle(ResolverStyle.STRICT)
private val stmtDateMon4 = DateTimeFormatterBuilder().parseCaseInsensitive()
    .appendPattern("d MMM uuuu").toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
private val stmtDateMon2 = DateTimeFormatterBuilder().parseCaseInsensitive()
    .appendPattern("d MMM uu").toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)

private fun parseStatementDate(raw: String): LocalDate? {
    val t = raw.replace(",", "").trim()
    return when {
        Regex("""^\d{1,2}[/.-]\d{1,2}[/.-]\d{4}$""").matches(t) ->
            runCatching { LocalDate.parse(t.replace('-', '/').replace('.', '/'), stmtDateSlash4) }.getOrNull()
        Regex("""^\d{1,2}[/.-]\d{1,2}[/.-]\d{2}$""").matches(t) ->
            runCatching { LocalDate.parse(t.replace('-', '/').replace('.', '/'), stmtDateSlash2) }.getOrNull()
        Regex("""^\d{1,2}[-\s][A-Za-z]{3}[-\s]\d{4}$""").matches(t) ->
            runCatching { LocalDate.parse(t.replace('-', ' '), stmtDateMon4) }.getOrNull()
        Regex("""^\d{1,2}[-\s][A-Za-z]{3}[-\s]\d{2}$""").matches(t) ->
            runCatching { LocalDate.parse(t.replace('-', ' '), stmtDateMon2) }.getOrNull()
        else -> null
    }
}

internal fun parseStatementText(
    text: String,
    fallbackDate: LocalDate = LocalDate.now(),
    sourcePrefix: String = "stmt",
): StatementParseResult {
    val issuer = detectBankBrand(text)?.label ?: when {
        Regex("""\bamex|american\s+express\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Amex"
        Regex("""\bidfc\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "IDFC"
        else -> null
    }
    val cardSuffix = stmtCardSuffixRegex.find(text)?.groupValues?.get(1)
    val statementDate = stmtDateHeaderRegex.find(text)?.groupValues?.get(1)?.let(::parseStatementDate)
    val totalDuePaise = stmtTotalDueRegex.find(text)?.groupValues?.get(1)?.let { parseAmount(it.replace(",", "")) }
    val minDuePaise = stmtMinDueRegex.find(text)?.groupValues?.get(1)?.let { parseAmount(it.replace(",", "")) }

    var excluded = 0
    var fxCount = 0
    val occurrences = mutableMapOf<String, Int>()
    val lines = mutableListOf<StatementTxLine>()

    for (rawLine in text.lines()) {
        val line = rawLine.replace(Regex("""\s+"""), " ").trim()
        if (line.length < 10) continue
        if (stmtSummaryExcludeRegex.containsMatchIn(line)) {
            excluded++
            continue
        }
        val dateMatch = stmtDateRegex.find(line) ?: continue
        val txDate = parseStatementDate(dateMatch.groupValues[1]) ?: continue
        val rest = dateMatch.groupValues[2].trim()

        val amtMatch = stmtTrailingAmountRegex.find(rest) ?: continue
        val paise = parseAmount(amtMatch.groupValues[1].replace(",", "")) ?: continue
        if (paise <= 0L) continue
        val crDr = amtMatch.groupValues[2].uppercase(Locale.ROOT)
        var desc = rest.substring(0, amtMatch.range.first).trim()
            .replace(Regex("""\b\d{2}:\d{2}(?::\d{2})?\b"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (desc.length < 2) continue

        val fxMatch = stmtFxInlineRegex.find(desc)
        val origCurrency = fxMatch?.groupValues?.get(1)?.uppercase(Locale.ROOT)
        val origMinor = fxMatch?.groupValues?.get(2)?.let { parseAmount(it.replace(",", "")) }
        if (fxMatch != null && origMinor != null) {
            fxCount++
            desc = desc.removeRange(fxMatch.range).replace(Regex("""\s+"""), " ").trim()
        }

        val isCredit = crDr == "CR"
        val isRepayment = stmtRepaymentRegex.containsMatchIn(desc)
        val isRefund = !isRepayment && (isCredit || stmtRefundRegex.containsMatchIn(desc))
        val kind = when {
            isRepayment -> MailTxKind.TRANSFER
            isRefund -> MailTxKind.REFUND
            else -> MailTxKind.DEBIT
        }
        val cleaned = cleanMerchantDisplayName(desc).ifBlank { desc }.take(80)
        val displayName = when {
            isRepayment -> "${issuer ?: "Card"} payment".take(80)
            isRefund && !cleaned.startsWith("Refund:", ignoreCase = true) -> "Refund: $cleaned".take(80)
            else -> cleaned
        }
        val category = if (kind == MailTxKind.DEBIT) {
            inferExpenseCategory(displayName, desc)
        } else if (kind == MailTxKind.TRANSFER) "Transfer" else "Income"

        val baseKey = "$txDate|$paise|$kind|${cleaned.lowercase(Locale.ROOT)}"
        val occIdx = occurrences.getOrDefault(baseKey, 0)
        occurrences[baseKey] = occIdx + 1
        val sourceId = UUID.nameUUIDFromBytes("$sourcePrefix|$baseKey|$occIdx".toByteArray(Charsets.UTF_8)).toString()

        lines += StatementTxLine(
            tx = MailTx(
                reference = null,
                date = txDate,
                paise = paise,
                currency = "INR",
                kind = kind,
                merchant = cleaned,
                sourceId = sourceId,
                accountSuffix = cardSuffix,
                originalCurrency = origCurrency,
                originalMinorUnits = origMinor,
                sourceType = MailSourceType.STATEMENT_PDF,
            ),
            displayName = displayName,
            category = category,
            isRepayment = isRepayment,
            isRefund = isRefund,
        )
    }

    return StatementParseResult(
        issuer = issuer,
        cardSuffix = cardSuffix,
        statementDate = statementDate,
        totalDuePaise = totalDuePaise,
        minDuePaise = minDuePaise,
        transactions = lines,
        totalRowsExcluded = excluded,
        fxLineCount = fxCount,
    )
}
