package com.mbazed.budgify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.Deflater

class StatementPdfTest {
    private val pdfPadding = byteArrayOf(
        0x28, 0xBF.toByte(), 0x4E, 0x5E, 0x4E, 0x75, 0x8A.toByte(), 0x41,
        0x64, 0x00, 0x4E, 0x56, 0xFF.toByte(), 0xFA.toByte(), 0x01, 0x08,
        0x2E, 0x2E, 0x00, 0xB6.toByte(), 0xD0.toByte(), 0x68, 0x3E, 0x80.toByte(),
        0x2F, 0x0C, 0xA9.toByte(), 0xFE.toByte(), 0x64, 0x53, 0x69, 0x7A,
    )

    private fun deflate(input: ByteArray): ByteArray {
        val d = Deflater()
        d.setInput(input)
        d.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!d.finished()) {
            val n = d.deflate(buf)
            out.write(buf, 0, n)
        }
        d.end()
        return out.toByteArray()
    }

    private fun rc4(key: ByteArray, data: ByteArray): ByteArray {
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
            val t = s[i]; s[i] = s[j]; s[j] = t
        }
        val out = ByteArray(data.size)
        var i = 0; j = 0
        for (k in data.indices) {
            i = (i + 1) and 0xFF
            j = (j + s[i]) and 0xFF
            val t = s[i]; s[i] = s[j]; s[j] = t
            out[k] = (data[k].toInt() xor s[(s[i] + s[j]) and 0xFF]).toByte()
        }
        return out
    }

    private fun padPw(pw: String): ByteArray {
        val raw = pw.toByteArray(StandardCharsets.ISO_8859_1)
        val out = ByteArray(32)
        val len = minOf(raw.size, 32)
        System.arraycopy(raw, 0, out, 0, len)
        if (len < 32) System.arraycopy(pdfPadding, 0, out, len, 32 - len)
        return out
    }

    private fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02X".format(it) }

    private fun buildPdfWithStream(
        contentStream: ByteArray,
        flate: Boolean = true,
        cmapStream: ByteArray? = null,
        extraDictTrailer: String = "",
        encryptObj: String? = null,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(StandardCharsets.ISO_8859_1))

        writeAscii("%PDF-1.4\n")
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n")
        writeAscii("3 0 obj\n<< /Type /Page /Parent 2 0 R /Contents 4 0 R >>\nendobj\n")

        val bodyBytes = if (flate) deflate(contentStream) else contentStream
        val filter = if (flate) "/Filter /FlateDecode " else ""
        writeAscii("4 0 obj\n<< ${filter}/Length ${bodyBytes.size} >>\nstream\n")
        out.write(bodyBytes)
        writeAscii("\nendstream\nendobj\n")

        if (cmapStream != null) {
            val cb = if (flate) deflate(cmapStream) else cmapStream
            writeAscii("5 0 obj\n<< ${filter}/Length ${cb.size} >>\nstream\n")
            out.write(cb)
            writeAscii("\nendstream\nendobj\n")
        }
        if (encryptObj != null) {
            writeAscii(encryptObj)
        }
        writeAscii("trailer\n<< /Root 1 0 R $extraDictTrailer >>\n%%EOF\n")
        return out.toByteArray()
    }

    @Test fun extractsFlateCompressedContentStreamWithPositioning() {
        val content = """
            BT
            1 0 0 1 40 700 Tm (HDFC Bank Credit Card Statement XX4321) Tj
            0 -14 Td (18/12/2026 SWIGGY BANGALORE 450.00) Tj
            T* [(19/12/2026) -200 (AMAZON) -150 (1,299.00)] TJ
            ET
        """.trimIndent().toByteArray(StandardCharsets.ISO_8859_1)
        val pdf = buildPdfWithStream(content, flate = true)
        val res = extractPdfText(pdf)
        assertTrue(res is PdfExtractResult.Success)
        val success = res as PdfExtractResult.Success
        assertEquals(1, success.pageCount)
        assertTrue(success.text.contains("HDFC Bank Credit Card Statement XX4321"))
        assertTrue(success.text.contains("18/12/2026 SWIGGY BANGALORE 450.00"))
        assertTrue(success.text.contains("19/12/2026 AMAZON 1,299.00"))
    }

    @Test fun decryptsR3Rc4128EncryptedPdfWithInMemoryPasswordOnly() {
        val userPw = "testpass"
        val ownerPw = "ownerpass"
        val fileId = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
        val permissions = -3904

        // Compute /O per PDF 1.7 Algorithm 3 (R=3, 128-bit)
        val md5 = MessageDigest.getInstance("MD5")
        var ownerHash = md5.digest(padPw(ownerPw))
        repeat(50) { ownerHash = md5.digest(ownerHash) }
        val ownerKey = ownerHash.copyOf(16)
        var ownerBytes = rc4(ownerKey, padPw(userPw))
        for (i in 1..19) {
            val k = ByteArray(16) { idx -> (ownerKey[idx].toInt() xor i).toByte() }
            ownerBytes = rc4(k, ownerBytes)
        }

        // Compute fileKey per Algorithm 2 (R=3, 128-bit)
        md5.reset()
        md5.update(padPw(userPw))
        md5.update(ownerBytes)
        md5.update(
            byteArrayOf(
                (permissions and 0xFF).toByte(),
                ((permissions ushr 8) and 0xFF).toByte(),
                ((permissions ushr 16) and 0xFF).toByte(),
                ((permissions ushr 24) and 0xFF).toByte(),
            )
        )
        md5.update(fileId)
        var hash = md5.digest()
        repeat(50) { hash = md5.digest(hash.copyOf(16)) }
        val fileKey = hash.copyOf(16)

        // Compute /U per Algorithm 5 (R=3)
        md5.reset()
        md5.update(pdfPadding)
        md5.update(fileId)
        var u16 = rc4(fileKey, md5.digest())
        for (i in 1..19) {
            val k = ByteArray(16) { idx -> (fileKey[idx].toInt() xor i).toByte() }
            u16 = rc4(k, u16)
        }
        val userBytes = u16 + ByteArray(16)

        // Encrypt object 4 stream (4 0 obj)
        val plainContent = "BT 0 -14 Td (20/12/2026 ENCRYPTED TEST MERCHANT 980.00) Tj ET"
            .toByteArray(StandardCharsets.ISO_8859_1)
        val compressed = deflate(plainContent)
        md5.reset()
        md5.update(fileKey)
        md5.update(byteArrayOf(4, 0, 0, 0, 0))
        val objKey = md5.digest().copyOf(16)
        val encryptedStream = rc4(objKey, compressed)

        val encObj = "6 0 obj\n<< /Filter /Standard /V 2 /R 3 /Length 128 /P $permissions /O <${toHex(ownerBytes)}> /U <${toHex(userBytes)}> >>\nendobj\n"
        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(StandardCharsets.ISO_8859_1))
        writeAscii("%PDF-1.4\n")
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n")
        writeAscii("3 0 obj\n<< /Type /Page /Parent 2 0 R /Contents 4 0 R >>\nendobj\n")
        writeAscii("4 0 obj\n<< /Filter /FlateDecode /Length ${encryptedStream.size} >>\nstream\n")
        out.write(encryptedStream)
        writeAscii("\nendstream\nendobj\n")
        writeAscii(encObj)
        writeAscii("trailer\n<< /Root 1 0 R /Encrypt 6 0 R /ID [<${toHex(fileId)}> <${toHex(fileId)}>] >>\n%%EOF\n")
        val pdfBytes = out.toByteArray()

        assertEquals(PdfExtractResult.PasswordRequired, extractPdfText(pdfBytes, null))
        assertEquals(PdfExtractResult.WrongPassword, extractPdfText(pdfBytes, "wrong"))
        val ok = extractPdfText(pdfBytes, userPw)
        assertTrue(ok is PdfExtractResult.Success)
        assertTrue((ok as PdfExtractResult.Success).text.contains("ENCRYPTED TEST MERCHANT 980.00"))
    }

    @Test fun decodesToUnicodeCMapHexStrings() {
        val cmap = """
            begincmap
            beginbfchar
            <01> <005A>
            <02> <004F>
            <03> <004D>
            <04> <0041>
            <05> <0054>
            endbfchar
            endcmap
        """.trimIndent().toByteArray(StandardCharsets.ISO_8859_1)
        val content = "BT (21/12/2026 ) Tj <010203040502> Tj ( 499.00) Tj ET"
            .toByteArray(StandardCharsets.ISO_8859_1)
        val pdf = buildPdfWithStream(content, flate = true, cmapStream = cmap)
        val res = extractPdfText(pdf)
        assertTrue(res is PdfExtractResult.Success)
        assertTrue((res as PdfExtractResult.Success).text.contains("ZOMATO"))
    }

    @Test fun returnsTypedResultsForScannedMalformedTooLargeAndAes256() {
        val scanned = buildPdfWithStream("BT (hi) Tj ET".toByteArray(StandardCharsets.ISO_8859_1), flate = false)
        assertEquals(PdfExtractResult.ScannedOrImageOnly, extractPdfText(scanned))

        val malformed = "not a pdf document at all".toByteArray(StandardCharsets.ISO_8859_1)
        assertTrue(extractPdfText(malformed) is PdfExtractResult.Malformed)

        val tooLarge = ByteArray(MAX_PDF_BYTES + 1)
        assertEquals(PdfExtractResult.TooLarge, extractPdfText(tooLarge))

        val aes256 = buildPdfWithStream(
            "BT (21/12/2026 TEST MERCHANT 100.00) Tj ET".toByteArray(StandardCharsets.ISO_8859_1),
            flate = false,
            encryptObj = "6 0 obj\n<< /Filter /Standard /V 5 /R 6 /Length 256 >>\nendobj\n",
            extraDictTrailer = "/Encrypt 6 0 R",
        )
        val encRes = extractPdfText(aes256)
        assertTrue(encRes is PdfExtractResult.UnsupportedEncryption)
        assertEquals(6, (encRes as PdfExtractResult.UnsupportedEncryption).revision)
    }

    @Test fun parsesIndianCreditCardStatementAndExcludesSummaryTotals() {
        val statement = """
            HDFC Bank Credit Card Statement
            Card No: XXXX XXXX XXXX 4321
            Statement Date: 20/12/2026
            Total Amount Due: Rs. 19,240.20
            Minimum Amount Due: Rs. 965.00
            Opening Balance 5,000.00
            15/12/2026 PAYMENT RECEIVED - THANK YOU 5,000.00 Cr
            16/12/2026 SWIGGY BANGALORE 450.00
            17/12/2026 UBER INDIA 285.00
            18/12/2026 AMAZON REFUND 320.00 Cr
            19/12/2026 CLOUDHOST USD 12.50 1,054.20
            Total Purchases 1,789.20
        """.trimIndent()
        val parsed = parseStatementText(statement, fallbackDate = LocalDate.of(2026, 12, 20), sourcePrefix = "stmt:m1")
        assertEquals("HDFC", parsed.issuer)
        assertEquals("4321", parsed.cardSuffix)
        assertEquals(LocalDate.of(2026, 12, 20), parsed.statementDate)
        assertEquals(1924020L, parsed.totalDuePaise)
        assertEquals(96500L, parsed.minDuePaise)
        assertTrue(parsed.totalRowsExcluded >= 4)
        assertEquals(1, parsed.fxLineCount)
        assertEquals(5, parsed.transactions.size)

        val repayment = parsed.transactions[0]
        assertTrue(repayment.isRepayment)
        assertEquals(MailTxKind.TRANSFER, repayment.tx.kind)
        assertEquals(500000L, repayment.tx.paise)

        val swiggy = parsed.transactions[1]
        assertEquals(MailTxKind.DEBIT, swiggy.tx.kind)
        assertEquals("Food", swiggy.category)

        val uber = parsed.transactions[2]
        assertEquals("Travel", uber.category)

        val refund = parsed.transactions[3]
        assertTrue(refund.isRefund)
        assertEquals(MailTxKind.REFUND, refund.tx.kind)
        assertEquals(32000L, refund.tx.paise)

        val fx = parsed.transactions[4]
        assertEquals(105420L, fx.tx.paise)
        assertEquals("INR", fx.tx.currency)
        assertEquals("USD", fx.tx.originalCurrency)
        assertEquals(1250L, fx.tx.originalMinorUnits)

        // Deterministic UUID dedup across re-parses
        val reparsed = parseStatementText(statement, fallbackDate = LocalDate.of(2026, 12, 20), sourcePrefix = "stmt:m1")
        assertEquals(parsed.transactions.map { it.tx.sourceId }, reparsed.transactions.map { it.tx.sourceId })
    }

    @Test fun parsesSbiAndAxisShortMonthDateLayouts() {
        val statement = """
            SBI Card Statement
            Card ending in 9988
            10 Dec 2026 ZOMATO ORDER 380.00
            11-Dec-26 NETFLIX INDIA 649.00
            12 Dec 2026 BBPS PAYMENT RECEIVED 1,029.00 Cr
        """.trimIndent()
        val parsed = parseStatementText(statement, sourcePrefix = "stmt:sbi1")
        assertEquals("SBI", parsed.issuer)
        assertEquals("9988", parsed.cardSuffix)
        assertEquals(3, parsed.transactions.size)
        assertEquals(LocalDate.of(2026, 12, 10), parsed.transactions[0].tx.date)
        assertEquals("Food", parsed.transactions[0].category)
        assertEquals("Entertainment", parsed.transactions[1].category)
        assertEquals(MailTxKind.TRANSFER, parsed.transactions[2].tx.kind)
    }
}
