package com.mbazed.budgify

import org.junit.Assert.assertEquals
import org.junit.Test

class FinancialSmsTest {
    @Test fun extractsPaymentDespiteSeparateBalance() {
        val sms = "INR 1,23,456.05 debited from A/c XX1234 via UPI. UPI Ref 123456789012. Avl bal INR 25,000."
        assertEquals(FinancialSms.Payment(12345605, SmsDirection.DEBIT, "123456789012", "1234"),
            parseFinancialSms(sms))
    }

    @Test fun acceptsCommonCreditAndCurrencyVariants() {
        assertEquals(FinancialSms.Payment(5050, SmsDirection.CREDIT, null, null),
            parseFinancialSms("Account credited with Rs. 50.50 via IMPS"))
        assertEquals(FinancialSms.Payment(99900, SmsDirection.DEBIT, null, null),
            parseFinancialSms("You paid ₹999 via UPI"))
    }

    @Test fun refusesAmbiguousOrUnsuccessfulAlerts() {
        assertEquals(FinancialSms.Review, parseFinancialSms("UPI payment of INR 100 was debited but reversed"))
        assertEquals(FinancialSms.Review, parseFinancialSms("UPI: paid INR 100. INR 4000"))
        assertEquals(FinancialSms.Ignore, parseFinancialSms("Refund of INR 100 will be credited to your account in 5 days"))
        assertEquals(FinancialSms.Review, parseFinancialSms("Refund of INR 100 credited to your account is pending"))
        assertEquals(FinancialSms.Review, parseFinancialSms("INR 1,2 debited from your account"))
    }

    @Test fun excludesLabeledBalancesAndAcceptsUpiUtr() {
        assertEquals(FinancialSms.Payment(10000, SmsDirection.DEBIT, "123456789012", null),
            parseFinancialSms("UPI: paid INR 100. Avl bal INR 4000. UTR No: 123456789012"))
        assertEquals(FinancialSms.Review,
            parseFinancialSms("UPI: INR 100 debited and INR 4000 credited. Ref 123456789012"))
        assertEquals(FinancialSms.Review,
            parseFinancialSms("UPI: INR 100 debited. Ref 123456789012. UTR 234567890123"))
    }

    @Test fun recognizesCompactUpiReferencesAndRecipientCredit() {
        assertEquals(FinancialSms.Payment(42500, SmsDirection.CREDIT, "123456789012", "4321"),
            parseFinancialSms("Credit Alert! Rs.425.00 credited to Bank A/c XX4321 on 01-12-26 from VPA [address] (UPI 123456789012)"))
        val example = "Bank Acct XX321 debited for Rs 42.00 on 01-Dec-26; EXAMPLE STORE credited. UPI:123456789012."
        assertEquals(FinancialSms.Payment(4200, SmsDirection.DEBIT, "123456789012", null, merchant = "EXAMPLE STORE"),
            parseFinancialSms(example))
        assertEquals(FinancialSms.Review,
            parseFinancialSms(example.replace("STORE credited", "STORE credited Rs 41.00")))
    }

    @Test fun cardPurchaseUsesMerchantDateAndAmountWithoutUpiReference() {
        val example = "Rs.725.50 spent via Example Debit Card XX1234 at EXAMPLE STORE on 03/12/2026. Avl bal Rs.1000.00."
        assertEquals(FinancialSms.Payment(72550, SmsDirection.DEBIT, null, "1234",
            CardPurchase("EXAMPLE STORE", java.time.LocalDate.of(2026, 12, 3))), parseFinancialSms(example))
        assertEquals(FinancialSms.Review, parseFinancialSms(example.replace("03/12/2026", "31/02/2026")))
        assertEquals(FinancialSms.Review, parseFinancialSms(example + " Transaction reversed."))
        assertEquals(FinancialSms.Payment(72550, SmsDirection.DEBIT, null, "1234",
            CardPurchase("EXAMPLE STORE", java.time.LocalDate.of(2026, 12, 3))),
            parseFinancialSms(example.replace("Debit Card", "Credit Card")))
        assertEquals(FinancialSms.Review,
            parseFinancialSms(example.replace("Debit Card", "Credit Card") + " Reward Rs.50.00."))
    }

    @Test fun ignoresOtpAndUnrelatedText() {
        assertEquals(FinancialSms.Ignore, parseFinancialSms("Your OTP is 123456 for UPI INR 100 debited"))
        assertEquals(FinancialSms.Ignore, parseFinancialSms("Received your message, thanks"))
    }

    @Test fun classifiesCardBillRemindersWithoutDiscardingPurchasesOrRefunds() {
        val reminder1 = "Dear Cardholder outstanding of Rs 1200 on your credit card ending 1234 is due on 20-DEC-26. Min. Amount Due Rs 100. Ignore if already paid."
        val reminder2 = "Payment of INR 1000 for Bank Credit Card no. XX1234 is due on 01-01-27 with minimum amount due of INR 100. Ignore if paid."
        assertEquals(SmsClassification(FinancialSms.Ignore, isBillReminder = true), classifyFinancialSms(reminder1))
        assertEquals(SmsClassification(FinancialSms.Ignore, isBillReminder = true), classifyFinancialSms(reminder2))

        val purchaseWithDue = "Rs. 1,250.00 spent at EXAMPLE STORE on your EXAMPLE Credit Card XXXX1234. Bill due on 20-DEC-26."
        assertEquals(
            SmsClassification(
                FinancialSms.Payment(125000, SmsDirection.DEBIT, null, "1234", CardPurchase("EXAMPLE STORE", null))
            ),
            classifyFinancialSms(purchaseWithDue)
        )

        val refundWithDue = "Refund of Rs 500 on your credit card ending 1234. Total amount due Rs 1000."
        assertEquals(false, classifyFinancialSms(refundWithDue).isBillReminder)
    }

    @Test fun cardPurchaseMerchantBeforeCardWithoutDate() {
        val sms = "Rs. 1,250.00 spent at EXAMPLE STORE on your EXAMPLE Credit Card XXXX1234. Reward points added."
        assertEquals(
            FinancialSms.Payment(125000, SmsDirection.DEBIT, null, "1234", CardPurchase("EXAMPLE STORE", null)),
            parseFinancialSms(sms)
        )
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Transaction reversed."))
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Reward Rs. 50.00."))
    }

    @Test fun excludesDottedAvailableBalanceOnUpiCreditAlert() {
        val sms = "Credit Alert! Rs. 350.00 credited to Bank A/c XX4321 via UPI (Ref ID: 123456789012). Avl. Bal. Rs. 5,000.00."
        assertEquals(
            FinancialSms.Payment(35000, SmsDirection.CREDIT, "123456789012", "4321"),
            parseFinancialSms(sms)
        )
    }

    @Test fun cardPurchasePaidAtMerchantWithCardWithoutDate() {
        val sms = "Rs. 450.00 paid at EXAMPLE RIDES with your Example Credit Card xxXX1234. Reward points added."
        assertEquals(
            FinancialSms.Payment(45000, SmsDirection.DEBIT, null, "1234", CardPurchase("EXAMPLE RIDES", null)),
            parseFinancialSms(sms)
        )
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Transaction reversed."))
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Reward Rs. 50.00."))
    }

    @Test fun cardPurchaseSpentFirstWithAvailableLimit() {
        val sms = "Spent INR 500.00 using Example Bank Credit Card no. XX1234 on 03-12-26 14:30:00 IST at EXAMPLE STORE. Avl limit: INR 100000.00."
        assertEquals(
            FinancialSms.Payment(50000, SmsDirection.DEBIT, null, "1234",
                CardPurchase("EXAMPLE STORE", java.time.LocalDate.of(2026, 12, 3))),
            parseFinancialSms(sms)
        )
        assertEquals(FinancialSms.Review, parseFinancialSms(sms.replace("03-12-26", "31-02-26")))
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Transaction reversed."))
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Cashback INR 25.00."))
    }

    @Test fun cardPurchaseShortMonthWithAvailableLimit() {
        val sms = "INR 1,250.00 spent using Example Bank Card XX1234 on 03-Dec-26 on EXAMPLE STORE. Avl Limit: Rs. 50,000."
        assertEquals(
            FinancialSms.Payment(125000, SmsDirection.DEBIT, null, "1234",
                CardPurchase("EXAMPLE STORE", java.time.LocalDate.of(2026, 12, 3))),
            parseFinancialSms(sms)
        )
        assertEquals(FinancialSms.Review, parseFinancialSms(sms.replace("03-Dec-26", "31-Feb-26")))
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Transaction reversed."))
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Reward INR 50.00."))
    }

    @Test fun cardPurchaseEndingDigitsWithShortSlashDate() {
        val sms = "Rs. 849.50 spent on your Example Bank Credit Card ending 1234 at EXAMPLE STORE on 03/12/26. Avl Limit: Rs. 40,000.00."
        assertEquals(
            FinancialSms.Payment(84950, SmsDirection.DEBIT, null, "1234",
                CardPurchase("EXAMPLE STORE", java.time.LocalDate.of(2026, 12, 3))),
            parseFinancialSms(sms)
        )
        assertEquals(FinancialSms.Review, parseFinancialSms(sms.replace("03/12/26", "31/02/26")))
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Transaction reversed."))
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Reward Rs. 25.00."))
        assertEquals(FinancialSms.Payment(500000, SmsDirection.TRANSFER, null, null, merchant = "card payment"),
            parseFinancialSms("Payment of Rs. 5,000.00 received on your Example Bank Credit Card ending 1234 on 03/12/26."))
    }

    @Test fun cardPurchaseVerbBeforeAmountAtMerchantWithCard() {
        val sms = "You've paid Rs. 649.00 at Example Software Co with your Example One Credit Card xxXX1234 and earned reward points. To dispute, click: [link]"
        assertEquals(
            FinancialSms.Payment(64900, SmsDirection.DEBIT, null, "1234", CardPurchase("Example Software Co", null)),
            parseFinancialSms(sms)
        )
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Transaction reversed."))
        assertEquals(FinancialSms.Review, parseFinancialSms(sms + " Cashback Rs. 50.00."))
    }

    @Test fun suggestsReviewDraftsForCardBillPaymentsRefundsAndLoyalty() {
        val day = java.time.LocalDate.of(2026, 12, 24)
        val bill = suggestReviewDraft(
            "EXBANK", day,
            "Dear Customer, Payment of INR 10,000.00 has been received on your Example Bank Credit Card Account XX1234 on 24-DEC-26."
        )
        assertEquals(ReviewDraft("EXBANK card payment", 1000000L, "Transfer", "Transfer", day), bill)

        val refund = suggestReviewDraft(
            "EXBANK", day,
            "Refund of Rs. 500.00 from EXAMPLE STORE received on your Example Credit Card."
        )
        assertEquals(ReviewDraft("Refund: EXAMPLE STORE", 50000L, "Income", "Income", day), refund)

        val foreign = suggestReviewDraft(
            "EXCARD", day,
            "That's a hit! USD 5.00 spent at Google*svcs1234 with your Example One Credit Card xxXX1234."
        )
        assertEquals(ReviewDraft("Google*svcs1234", 0L, "Expense", "Bills", day), foreign)

        val loyalty = suggestReviewDraft(
            "LOYALTY", day,
            "Your club account is credited with 50 points. Balance: 100 points."
        )
        assertEquals(0L, loyalty.paise)
    }

    @Test fun importsSettledRefundsCardBillTransfersAndIgnoresLoyaltyPoints() {
        val cardRefund = "Refund of Rs.1250.00 from Example Travel Services received on your Example One Credit Card. This will be adjusted against your outstanding dues. Check details: [link]"
        assertEquals(
            FinancialSms.Payment(125000, SmsDirection.CREDIT, null, null, null, isRefund = true, merchant = "Example Travel Services"),
            parseFinancialSms(cardRefund)
        )
        val upiRefund = "UPI refund of INR 100 credited to your account. UPI Ref 123456789012."
        assertEquals(
            FinancialSms.Payment(10000, SmsDirection.CREDIT, "123456789012", null, null, isRefund = true, merchant = null),
            parseFinancialSms(upiRefund)
        )
        assertEquals(FinancialSms.Ignore, parseFinancialSms("Refund of Rs. 500.00 failed on your Example Credit Card."))
        assertEquals(FinancialSms.Ignore, parseFinancialSms("Refund of Rs. 500.00 initiated and will be credited to your Example Credit Card."))
        assertEquals(FinancialSms.Review, parseFinancialSms("Refund of Rs. 500.00 credited to your Example Credit Card is under process."))
        assertEquals(FinancialSms.Review, parseFinancialSms("Refund of Rs. 500.00 received on your Example Credit Card but reversed."))

        val billPaid = "Dear Customer, Payment of INR 10,000.00 has been received on your Example Bank Credit Card Account XX1234 on 24-DEC-26. Thank you."
        assertEquals(
            FinancialSms.Payment(1000000, SmsDirection.TRANSFER, null, "1234", merchant = "card payment"),
            parseFinancialSms(billPaid)
        )

        val loyalty = "Your Celebration Club account is credited with 50 points, redeemable after 24 hours. Balance: 100 points."
        assertEquals(SmsClassification(FinancialSms.Ignore, isLoyaltyNotice = true), classifyFinancialSms(loyalty))
    }

    @Test fun parsesSlashDelimitedUpiWithPayeeAndBankAccountInfoDebit() {
        val axis = """
            INR 450.00 debited
            A/c no. XX1234
            24-12-26, 15:30:00
            UPI/P2A/123456789012/EXAMPLE PAYEE
            Not you? SMS BLOCKUPI Cust ID to 9999999999
            Example Bank
        """.trimIndent()
        assertEquals(
            FinancialSms.Payment(45000, SmsDirection.DEBIT, "123456789012", "1234", merchant = "EXAMPLE PAYEE"),
            parseFinancialSms(axis)
        )

        val icici = "Example Bank Acc XX123 debited Rs. 15,000.00 on 21-Dec-26 InfoBIL*INFT*FLP0.Avl Bal Rs. 2,500.00.To dispute call 18001080 or SMS BLOCK 123 to 9999999999"
        assertEquals(
            FinancialSms.Payment(
                1500000, SmsDirection.TRANSFER, null, "123",
                merchant = "card payment",
                settledDay = java.time.LocalDate.of(2026, 12, 21),
                isBankInfo = true
            ),
            parseFinancialSms(icici)
        )
        assertEquals(FinancialSms.Review, parseFinancialSms(icici.replace("21-Dec-26", "31-Feb-26")))
        assertEquals(FinancialSms.Review, parseFinancialSms(icici + " Transaction reversed."))
    }

    @Test fun handlesAllRemainingQueueEdgeCasesIntelligently() {
        // 1. Standing Instruction pre-debit reminder -> Ignore & autoDismiss
        val si = "Payment of INR 199.00 towards Merchant Example Play to be debited from Example Bank Credit Card 1234, as per Standing Instruction AB1C2D3E, is due by 28/12/2026."
        val siClass = classifyFinancialSms(si)
        assertEquals(FinancialSms.Ignore, siClass.result)
        org.junit.Assert.assertTrue(siClass.autoDismiss)

        // 2. SIP pre-debit reminder -> Ignore & autoDismiss
        val sip = "The installment amount of Rs.5000 towards your SIP dated 28-12-2026 in Example Fund under folio no 12345678 will be debited from your EXAMPLE BANK account number XXXXX1234 shortly."
        val sipClass = classifyFinancialSms(sip)
        assertEquals(FinancialSms.Ignore, sipClass.result)
        org.junit.Assert.assertTrue(sipClass.autoDismiss)

        // 3. Card excess credit balance transferred to bank account -> Transfer
        val excess = "Excess amount of INR 1500.00/- on your Example Bank Credit Card no. XX1234 has been credited to A/c no. XX5678."
        assertEquals(
            FinancialSms.Payment(150000, SmsDirection.TRANSFER, null, "1234", merchant = "card balance transfer"),
            parseFinancialSms(excess)
        )

        // 4. Future credit-balance advisory -> Ignore & autoDismiss
        val futureCredit = "Your Example Bank Credit Card no. XX 1234 has a credit balance of INR 1500.0/-. The amount will be credited to your Savings Account if not used within 5 days."
        val futureClass = classifyFinancialSms(futureCredit)
        assertEquals(FinancialSms.Ignore, futureClass.result)
        org.junit.Assert.assertTrue(futureClass.autoDismiss)

        // 5. Card refund with Revised total due & minimum due footer -> settled Income refund
        val amzRefund = "EXAMPLE PAY E COMMERC refund of Rs 349.00 credited to Example Bank Credit Card XX1234 on 20-DEC-26. Revised total due Rs 12,000.00, minimum due Rs 1,000.00"
        assertEquals(
            FinancialSms.Payment(34900, SmsDirection.CREDIT, null, "1234", isRefund = true, merchant = "EXAMPLE PAY E COMMERC"),
            parseFinancialSms(amzRefund)
        )

        // 6. Settled card reversal/cashback & received reversal -> settled Income refund
        val sbiReversal = "Rs. 49 has been credited to your Example Credit Card xxxx1234, towards reversal/cashback from EXAMPLEPLAY MUMBAI MAH for trxn. dated 10/12/2026"
        assertEquals(
            FinancialSms.Payment(4900, SmsDirection.CREDIT, null, "1234", isRefund = true, merchant = "EXAMPLEPLAY MUMBAI MAH"),
            parseFinancialSms(sbiReversal)
        )
        val bobReversal = "You've received a reversal of your transaction of Rs. 210.00 done at Example Rides on 15 Oct 2026 with your EXAMPLE One Credit Card."
        assertEquals(
            FinancialSms.Payment(21000, SmsDirection.CREDIT, null, null, isRefund = true, merchant = "Example Rides"),
            parseFinancialSms(bobReversal)
        )

        // 7. Zero-value USD authorization check -> Ignore & autoDismiss; non-zero USD without INR -> Review
        val usdZero = "That's a hit! USD 0.00 spent at Google*svcs1234 with your EXAMPLE One Credit Card xxXX1234. Reward points added."
        val usdZeroClass = classifyFinancialSms(usdZero)
        assertEquals(FinancialSms.Ignore, usdZeroClass.result)
        org.junit.Assert.assertTrue(usdZeroClass.autoDismiss)
        val usdNonZero = "That's a hit! USD 5.00 spent at Google*svcs1234 with your EXAMPLE One Credit Card xxXX1234. Reward points added."
        assertEquals(FinancialSms.Review, parseFinancialSms(usdNonZero))

        // 8. Technical glitch advisory -> Ignore & autoDismiss
        val glitch = "Due to a technical glitch on 12-12-26, you may have received an SMS related to debit card changes. Pls ignore it."
        val glitchClass = classifyFinancialSms(glitch)
        assertEquals(FinancialSms.Ignore, glitchClass.result)
        org.junit.Assert.assertTrue(glitchClass.autoDismiss)

        // 9. E-statement mailed with 'If not received' & Total/Min Amt Due -> Ignore & autoDismiss
        val estatement = "E-statement of Example Credit Card ending XX12 dated 18/12/2026 has been mailed. If not received, SMS ENRS to 5676791. Total Amt Due Rs 15000; Min Amt Due Rs 1200; Payable by 05/01/2027."
        val estatementClass = classifyFinancialSms(estatement)
        assertEquals(FinancialSms.Ignore, estatementClass.result)
        org.junit.Assert.assertTrue(estatementClass.autoDismiss)
    }

    @Test fun extractsPayeesFromSentAlertsRupayCardUpiAndHandlesZeroWidthChars() {
        val hdfcSent = "Sent Rs.350.00 From Example Bank A/C *1234 To KULUKKI CAFE On 12/12/26 Ref 123456789012 Not You? Call 1800"
        assertEquals(
            FinancialSms.Payment(35000, SmsDirection.DEBIT, "123456789012", "1234", merchant = "KULUKKI CAFE"),
            parseFinancialSms(hdfcSent)
        )

        val rupayCard = "Example Bank Credit Card XX1234 debited for INR 60.00 on 05-Nov-26 for UPI-123456789012-SULU CAF. To dispute call 1800"
        assertEquals(
            FinancialSms.Payment(6000, SmsDirection.DEBIT, "123456789012", "1234", merchant = "SULU CAF"),
            parseFinancialSms(rupayCard)
        )

        val sliceSent = "Rs. 500 sent from a/c xx12 on 10-Dec-26 to EXAMPLE PERSON (UPI Ref: 123456789012). Not you?"
        assertEquals(
            FinancialSms.Payment(50000, SmsDirection.DEBIT, "123456789012", null, merchant = "EXAMPLE PERSON"),
            parseFinancialSms(sliceSent)
        )

        val sliceSelfTransfer = "You transferred Rs. 5,\u200c000 from Emergency fund to slice xx12 savings successfully."
        assertEquals(
            FinancialSms.Payment(500000, SmsDirection.TRANSFER, null, null, merchant = "savings transfer"),
            parseFinancialSms(sliceSelfTransfer)
        )

        // Must NOT treat "Statement is sent to email" as a money-sent debit
        val statementSent = "Example Bank Credit Card XX1234 Statement is sent to user@example.com. Total of Rs 15,000.00 or minimum of Rs 1,000.00 is due on 05-Jan-27."
        assertEquals(FinancialSms.Ignore, parseFinancialSms(statementSent))
    }

    @Test fun treatsCardBillReceiptsAndBillPaymentsAsTransfersNeverIncome() {
        val sbiReceiptViaUpi = "We have received payment of Rs.45,191.00 via UPI & the same has been credited to your SBI Credit Card. Your available limit is Rs.100,000.00."
        assertEquals(
            FinancialSms.Payment(4519100, SmsDirection.TRANSFER, null, null, merchant = "card payment"),
            parseFinancialSms(sbiReceiptViaUpi)
        )

        val hdfcBillSent = "Sent Rs.45191.00 From HDFC Bank A/C *1234 To SBI Cards and Payment Ser On 25/12/26 Ref 123456789012 Not You? Call 1800"
        assertEquals(
            FinancialSms.Payment(4519100, SmsDirection.TRANSFER, "123456789012", "1234", merchant = "SBI Cards and Payment Ser"),
            parseFinancialSms(hdfcBillSent)
        )

        val iciciBbps = "Payment of Rs 23,434.99 has been received on your ICICI Bank Credit Card XX1234 through Bharat Bill Payment System on 21-DEC-26."
        assertEquals(
            FinancialSms.Payment(2343499, SmsDirection.TRANSFER, null, "1234", merchant = "card payment"),
            parseFinancialSms(iciciBbps)
        )

        val iciciBilInft = "ICICI Bank Acct XX123 debited Rs. 23,434.99 on 21-Dec-26 InfoBIL*INFT*FLP5.Avl Bal Rs. 5,000.00."
        assertEquals(
            FinancialSms.Payment(
                2343499, SmsDirection.TRANSFER, null, "123",
                merchant = "card payment",
                settledDay = java.time.LocalDate.of(2026, 12, 21),
                isBankInfo = true
            ),
            parseFinancialSms(iciciBilInft)
        )

        val sliceSavings = "You transferred Rs. 18,\u200c000 from Emergency fund to slice xx12 savings successfully."
        assertEquals(
            FinancialSms.Payment(1800000, SmsDirection.TRANSFER, null, null, merchant = "savings transfer"),
            parseFinancialSms(sliceSavings)
        )
    }
}
