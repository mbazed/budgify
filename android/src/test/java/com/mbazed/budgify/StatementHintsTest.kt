package com.mbazed.budgify

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.Deflater

class StatementHintsTest {
    @Test fun issuerUsesSenderFirst() = assertEquals("HDFC", statementIssuer("notice@hdfcbank.test", "Axis offers"))
    @Test fun unknownIssuerIsManual() = assertNull(statementIssuer("unknown", "statement"))
    @Test fun ambiguousIssuerIsManual() = assertNull(statementIssuer("", "Kotak or Amex"))
    @Test fun detectsInstructions() = assertTrue(hasStatementInstructions("Your PDF passcode is described below"))

    @Test fun derivesIssuerSpecificPasswordsWithoutDuplicates() {
        val profile = UnlockHintsProfile(cardName = "Mr. Rahul Sharma", dobDdMmYyyy = "15/08/1995", cardLast4 = "4321")

        assertEquals(listOf("rahu1508", "RAHU1508", "RAHU4321", "rahu4321"), deriveStatementPasswords("HDFC", profile))
        assertEquals(listOf("rahu1508", "RAHU1508", "9988"), deriveStatementPasswords("ICICI", profile, statementSuffix = "9988"))
        assertEquals(listOf("150819954321", "RAHU1508", "rahu1508"), deriveStatementPasswords("SBI Card", profile))
        assertEquals(listOf("RAHU1508", "rahu1508"), deriveStatementPasswords("Axis", profile))
        assertEquals(listOf("rahu1508", "RAHU1508"), deriveStatementPasswords("Kotak", profile))
        assertEquals(listOf("RAHU1508", "rahu1508"), deriveStatementPasswords("Bank of Baroda", profile))
        assertEquals(listOf("1508", "RAHU1508", "rahu1508"), deriveStatementPasswords("IDFC FIRST", profile))

        val unknown = deriveStatementPasswords(null, profile)
        assertTrue(unknown.contains("RAHU1508"))
        assertTrue(unknown.contains("150819954321"))
        assertTrue(unknown.size <= 8)
        assertEquals(unknown.size, unknown.toSet().size)

        assertTrue(deriveStatementPasswords("HDFC", null).isEmpty())
        assertTrue(deriveStatementPasswords("HDFC", UnlockHintsProfile()).isEmpty())
    }

    @Test fun extractsConcisePasswordInstructionHintOnly() {
        val body = """
            Dear Customer,
            Thank you for banking with us.
            Your statement PDF is password protected.
            Use the first 4 letters of your name in uppercase followed by DDMM of birth.
            Please ignore this promotional offer.
        """.trimIndent()
        val hint = extractPasswordInstructionHint(body)
        assertNotNull(hint)
        assertTrue(hint!!.contains("password protected"))
        assertTrue(hint.contains("first 4 letters"))
        assertFalse(hint.contains("promotional"))
        assertNull(extractPasswordInstructionHint("Monthly summary attached.\nHave a great day."))
    }

    @Test fun candidatePasswordsUnlockOnceWithoutRedownloading() = runBlocking {
        val pdfBytes = buildR3TestPdf("RAHU1508")
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(pdfBytes)
        var fetchCount = 0
        val transport = GmailTransport { path ->
            if (path.contains("/attachments/")) {
                fetchCount++
                GmailHttpResponse(200, """{"data":"$encoded"}""")
            } else GmailHttpResponse(404, "{}")
        }
        val att = EmailAttachmentRef(
            messageId = "msg1",
            attachmentId = "att1",
            inlineData = null,
            filename = "HDFC_Statement.pdf",
            mimeType = "application/pdf",
            sizeBytes = pdfBytes.size,
            issuer = "HDFC",
        )
        val ok = processStatementAttachment(
            transport = transport,
            attachment = att,
            emailDateMs = 1766500000000L,
            password = null,
            candidatePasswords = listOf("wrong1", "RAHU1508", "wrong2"),
            sleeper = {},
        )
        assertEquals(1, fetchCount)
        assertEquals(StatementAttachmentState.PARSED, ok.item.state)
        assertEquals("RAHU1508", ok.matchedPassword)

        val fail = processStatementAttachment(
            transport = transport,
            attachment = att,
            emailDateMs = 1766500000000L,
            password = null,
            candidatePasswords = listOf("wrong1", "wrong2"),
            sleeper = {},
        )
        assertEquals(2, fetchCount)
        assertEquals(StatementAttachmentState.PASSWORD_REQUIRED, fail.item.state)
        assertNull(fail.matchedPassword)
    }

    @Test fun derivesPasswordsFromEmailBodyInstructions() {
        val profile = UnlockHintsProfile(cardName = "Mr. Rahul Sharma", dobDdMmYyyy = "15/08/1995", cardLast4 = "4321")

        val axisBody = "To open your statement, enter the first 4 letters of your name in uppercase followed by DDMM of your birth date."
        val axis = derivePasswordsFromEmailHint(axisBody, profile)
        assertEquals("RAHU1508", axis.first())
        assertTrue(axis.contains("rahu1508"))

        val sbiBody = "Password format: Date of birth in DDMMYYYY followed by last 4 digits of your card number."
        val sbi = derivePasswordsFromEmailHint(sbiBody, profile, statementSuffix = "9988")
        assertTrue(sbi.contains("150819959988"))

        val emailCue = "Use the first 4 characters of your email ID in lowercase followed by DDMM."
        val fromEmail = derivePasswordsFromEmailHint(emailCue, profile, emailAddress = "alex.kumar@example.com")
        assertTrue(fromEmail.contains("alex1508"))

        assertTrue(derivePasswordsFromEmailHint("No formula in this message.", profile).isEmpty())
    }

    @Test fun derivesReverseLast4AndBirthYearFromEmailHint() {
        val profile = UnlockHintsProfile(cardName = "Rahul Sharma", dobDdMmYyyy = "15/08/1995", cardLast4 = "4321")
        val body = "Password is last 4 digits of card number + DDMM of DOB or first 4 letters of name + YYYY."
        val candidates = derivePasswordsFromEmailHint(body, profile, statementSuffix = "9988")
        assertTrue(candidates.contains("15089988"))
        assertTrue(candidates.contains("99881508"))
        assertTrue(candidates.contains("RAHU1995"))
        assertTrue(candidates.contains("Rahu1995"))
    }

    @Test fun fetchStatementEmailTextReadsHtmlEvenWhenPlainStubExists() = runBlocking {
        val plainStub = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("View in HTML".toByteArray(StandardCharsets.UTF_8))
        val htmlBody = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("<p>Password is first 4 letters of your name in uppercase followed by DDMM of your date of birth.</p>".toByteArray(StandardCharsets.UTF_8))
        val json = """
            {"id":"m-alt","snippet":"View in HTML","payload":{"mimeType":"multipart/alternative","parts":[
              {"mimeType":"text/plain","body":{"data":"$plainStub"}},
              {"mimeType":"text/html","body":{"data":"$htmlBody"}}
            ]}}
        """.trimIndent()
        val transport = GmailTransport { GmailHttpResponse(200, json) }
        val text = fetchStatementEmailText(transport, "m-alt", sleeper = {})
        assertNotNull(text)
        assertTrue(text!!.contains("first 4 letters"))
        val profile = UnlockHintsProfile(cardName = "Rahul Sharma", dobDdMmYyyy = "15/08/1995")
        val derived = derivePasswordsFromEmailHint(text, profile)
        assertEquals("RAHU1508", derived.first())
    }

    @Test fun derivesDobFormatsWhenEmailMentionsDateOfBirthWithoutFormatCode() {
        val profile = UnlockHintsProfile(cardName = "Rahul Sharma", dobDdMmYyyy = "15/08/1995")
        val body = "Enter the first 4 letters of your name and date of birth to open the statement."
        val derived = derivePasswordsFromEmailHint(body, profile)
        assertTrue(derived.contains("RAHU1508"))
        assertTrue(derived.contains("RAHU15081995"))
    }

    @Test fun fallbackCandidatesUnlockPdfWithoutRedownloading() = runBlocking {
        val pdfBytes = buildR3TestPdf("RAHU1508")
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(pdfBytes)
        var attachmentFetches = 0
        var fallbackCalls = 0
        val transport = GmailTransport { path ->
            if (path.contains("/attachments/")) {
                attachmentFetches++
                GmailHttpResponse(200, """{"data":"$encoded"}""")
            } else GmailHttpResponse(404, "{}")
        }
        val att = EmailAttachmentRef(
            messageId = "msg2",
            attachmentId = "att2",
            inlineData = null,
            filename = "Statement.pdf",
            mimeType = "application/pdf",
            sizeBytes = pdfBytes.size,
            issuer = "Axis",
        )
        val result = processStatementAttachment(
            transport = transport,
            attachment = att,
            emailDateMs = 1766500000000L,
            password = null,
            candidatePasswords = listOf("wrong1"),
            fallbackCandidatesProvider = {
                fallbackCalls++
                listOf("RAHU1508") to "First 4 letters uppercase + DDMM"
            },
            sleeper = {},
        )
        assertEquals(1, attachmentFetches)
        assertEquals(1, fallbackCalls)
        assertEquals(StatementAttachmentState.PARSED, result.item.state)
        assertEquals("RAHU1508", result.matchedPassword)
        assertEquals("First 4 letters uppercase + DDMM", result.emailHint)
    }

    private fun buildR3TestPdf(userPw: String): ByteArray {
        val pdfPadding = byteArrayOf(
            0x28, 0xBF.toByte(), 0x4E, 0x5E, 0x4E, 0x75, 0x8A.toByte(), 0x41,
            0x64, 0x00, 0x4E, 0x56, 0xFF.toByte(), 0xFA.toByte(), 0x01, 0x08,
            0x2E, 0x2E, 0x00, 0xB6.toByte(), 0xD0.toByte(), 0x68, 0x3E, 0x80.toByte(),
            0x2F, 0x0C, 0xA9.toByte(), 0xFE.toByte(), 0x64, 0x53, 0x69, 0x7A,
        )
        fun rc4(key: ByteArray, data: ByteArray): ByteArray {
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
        fun padPw(pw: String): ByteArray {
            val raw = pw.toByteArray(StandardCharsets.ISO_8859_1)
            val out = ByteArray(32)
            val len = minOf(raw.size, 32)
            System.arraycopy(raw, 0, out, 0, len)
            if (len < 32) System.arraycopy(pdfPadding, 0, out, len, 32 - len)
            return out
        }
        val fileId = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
        val permissions = -3904
        val md5 = MessageDigest.getInstance("MD5")
        var ownerHash = md5.digest(padPw("owner"))
        repeat(50) { ownerHash = md5.digest(ownerHash) }
        val ownerKey = ownerHash.copyOf(16)
        var ownerBytes = rc4(ownerKey, padPw(userPw))
        for (i in 1..19) ownerBytes = rc4(ByteArray(16) { idx -> (ownerKey[idx].toInt() xor i).toByte() }, ownerBytes)
        md5.reset()
        md5.update(padPw(userPw))
        md5.update(ownerBytes)
        md5.update(byteArrayOf((permissions and 0xFF).toByte(), ((permissions ushr 8) and 0xFF).toByte(), ((permissions ushr 16) and 0xFF).toByte(), ((permissions ushr 24) and 0xFF).toByte()))
        md5.update(fileId)
        var hash = md5.digest()
        repeat(50) { hash = md5.digest(hash.copyOf(16)) }
        val fileKey = hash.copyOf(16)
        md5.reset()
        md5.update(pdfPadding)
        md5.update(fileId)
        var u16 = rc4(fileKey, md5.digest())
        for (i in 1..19) u16 = rc4(ByteArray(16) { idx -> (fileKey[idx].toInt() xor i).toByte() }, u16)
        val userBytes = u16 + ByteArray(16)
        val d = Deflater().apply { setInput("BT 0 -14 Td (20/12/2026 TEST MERCHANT 550.00) Tj ET".toByteArray(StandardCharsets.ISO_8859_1)); finish() }
        val compOut = ByteArrayOutputStream()
        val buf = ByteArray(256)
        while (!d.finished()) compOut.write(buf, 0, d.deflate(buf))
        d.end()
        md5.reset(); md5.update(fileKey); md5.update(byteArrayOf(4, 0, 0, 0, 0))
        val encStream = rc4(md5.digest().copyOf(16), compOut.toByteArray())
        fun hex(b: ByteArray) = b.joinToString("") { "%02X".format(it) }
        val out = ByteArrayOutputStream()
        fun w(s: String) = out.write(s.toByteArray(StandardCharsets.ISO_8859_1))
        w("%PDF-1.4\n1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n3 0 obj\n<< /Type /Page /Parent 2 0 R /Contents 4 0 R >>\nendobj\n4 0 obj\n<< /Filter /FlateDecode /Length ${encStream.size} >>\nstream\n")
        out.write(encStream)
        w("\nendstream\nendobj\n6 0 obj\n<< /Filter /Standard /V 2 /R 3 /Length 128 /P $permissions /O <${hex(ownerBytes)}> /U <${hex(userBytes)}> >>\nendobj\ntrailer\n<< /Root 1 0 R /Encrypt 6 0 R /ID [<${hex(fileId)}> <${hex(fileId)}>] >>\n%%EOF\n")
        return out.toByteArray()
    }

    @Test fun decideStatementMetadataSyncPreventsResurrectingClearedDetails() {
        val remoteOld = UnlockHintsProfile(cardName = "Alex Kumar", dobDdMmYyyy = "15081995", cardLast4 = "4321")
        val localNew = UnlockHintsProfile(cardName = "Alex K", dobDdMmYyyy = "15081995", cardLast4 = "9999")

        // Pending CLEAR must push clear and NEVER resurrect remoteOld
        val clearDecision = decideStatementMetadataSync(StatementSyncPending.CLEAR, local = null, remote = remoteOld)
        assertTrue(clearDecision.pushClear)
        assertNull(clearDecision.pushProfile)
        assertNull(clearDecision.applyRemote)

        // Pending UPSERT must push localNew and NEVER overwrite with remoteOld
        val upsertDecision = decideStatementMetadataSync(StatementSyncPending.UPSERT, local = localNew, remote = remoteOld)
        assertFalse(upsertDecision.pushClear)
        assertEquals(localNew, upsertDecision.pushProfile)
        assertNull(upsertDecision.applyRemote)

        // Pending NONE with empty local pulls remoteOld for cross-device sync
        val pullDecision = decideStatementMetadataSync(StatementSyncPending.NONE, local = null, remote = remoteOld)
        assertFalse(pullDecision.pushClear)
        assertNull(pullDecision.pushProfile)
        assertEquals(remoteOld, pullDecision.applyRemote)

        // Pending NONE with existing local leaves both untouched
        val noopDecision = decideStatementMetadataSync(StatementSyncPending.NONE, local = localNew, remote = remoteOld)
        assertFalse(noopDecision.pushClear)
        assertNull(noopDecision.pushProfile)
        assertNull(noopDecision.applyRemote)
    }

    @Test fun statementAttachmentFilterExcludesWeeklyAndNonBankStatements() {
        assertTrue(GmailQueryBuilder.isLikelyStatementAttachment("Axis_CreditCard_Statement_Dec2026.pdf", "Axis"))
        assertTrue(GmailQueryBuilder.isLikelyStatementAttachment("HDFC_eStmt_122026.pdf", "HDFC"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Weekly-Statement_Dec2026.pdf", "HDFC"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Weekly_Summary_Card.pdf", "ICICI"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("NSDL_CAS_Statement_2026.pdf", null))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("CAMS_Consolidated_Account_Statement.pdf", null))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Demat_Holding_Statement.pdf", "Axis"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Interest_Certificate_FY26.pdf", "SBI"))
        assertFalse(GmailQueryBuilder.isLikelyStatementAttachment("Welcome_Letter_Card.pdf", "Kotak"))
    }

    @Test fun derivesPasswordsForAdditionalIndianIssuers() {
        val profile = UnlockHintsProfile(cardName = "Rahul Sharma", dobDdMmYyyy = "15081995", cardLast4 = "4321")
        assertTrue(deriveStatementPasswords("Federal Bank", profile).containsAll(listOf("RAHU1508", "rahu1508", "15081995")))
        assertTrue(deriveStatementPasswords("IndusInd", profile).containsAll(listOf("rahu1508", "RAHU1508", "rahu4321")))
        assertTrue(deriveStatementPasswords("HSBC", profile).containsAll(listOf("rahu1508", "15084321")))
        assertTrue(deriveStatementPasswords("OneCard", profile).containsAll(listOf("rahu1508", "15081995")))
    }
}
