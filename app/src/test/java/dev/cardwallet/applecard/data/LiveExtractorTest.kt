package dev.cardwallet.applecard.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Samples follow the field names in card.apple.com's own response validators. */
class LiveExtractorTest {
    private val api = "https://servicing-api-card.apple.com/ccs/v1/web/"
    private fun day(ms: Long?) = Instant.ofEpochMilli(ms!!).atZone(ZoneId.systemDefault()).toLocalDate()

    @Test fun creditAccount() {
        val body = """{"accountId":"A1","lastUpdatedDate":"2026-12-05T10:00:00Z","productTimeZone":"America/New_York","status":"active",
          "paymentSummary":{"autoPay":false},
          "accountDetails":{"createdDate":"2019-08-20","paymentDueDate":"2027-01-31","purchaseAPR":"0.2624","creditLimit":"15500.00",
          "availableCredit":"13635.68","currentBalance":"1833.38","adjustedBalance":"188.79","remainingBalanceDue":"0.00","remainingMinDue":"0.00","currencyCode":"USD",
          "purchases":"280.72","pendingPurchases":"30.94","balanceStatus":"current","installmentBalance":"1644.59","rewardsBalance":"0.00",
          "requiresDebtCollectionNotices":false,"cyclesPastDue":0,"paymentsAndCredits":"250.28","remainingMinimumPaymentExcludedFromInterestCalculation":"0"}}"""
        val r = LiveExtractor.extract(api + "users/accounts/A1", body)!!
        val s = r.summary
        // Wallet: Card Balance $219.73 = adjustedBalance + pending; Total $1,864.32 = currentBalance + pending
        assertEquals(219.73, s.cardBalance!!, 0.001)
        assertEquals(13635.68, s.availableCredit!!, 0.001)
        assertEquals(15500.0, s.creditLimit!!, 0.001)
        assertEquals(26.24, s.apr!!, 0.001)
        assertEquals(0.0, s.remainingStatementBalance!!, 0.001)
        assertEquals(1644.59, s.installmentBalance!!, 0.001)
        assertEquals(1864.32, s.totalBalance!!, 0.001)
        assertEquals(311.66, s.cyclePurchases!! + s.pendingPurchases!!, 0.001)
        assertEquals(250.28, s.cyclePaymentsAndCredits!!, 0.001)
        assertEquals(LocalDate.of(2027, 1, 31), day(s.paymentDueEpoch))
        assertEquals(false, s.autoPay)
    }

    @Test fun cardBalanceFallsBackToCurrentWhenNoAdjusted() {
        val body = """{"accountId":"A1","accountDetails":{"currentBalance":"100.00","pendingPurchases":"5.00","availableCredit":"1","creditLimit":"2"}}"""
        assertEquals(105.0, LiveExtractor.extract(api + "users/accounts/A1", body)!!.summary.cardBalance!!, 0.001)
    }

    @Test fun installmentPlans() {
        val body = """{"accountId":"A1","accountDetails":{"currentBalance":"1","adjustedBalance":"1"},"installmentPlans":[
          {"transactionReferenceIdentifier":"T1","identifier":"P1","state":"active","lastUpdated":"x","apr":"0","duration":12,"currencyCode":"USD",
           "totalAmount":"599.00","totalProduct":"599.00","totalInterest":"0",
           "summary":{"startDate":"2026-04-04","originalEndDate":"2027-03-04","currentEndDate":"2027-03-04","currentBalance":"349.44",
                      "currencyCode":"USD","minimumDue":"49.92","minimumDueDate":"2026-12-31","interestCharged":"0","paymentsToDateAmount":"249.56"},
           "merchant":{"identifier":"m","name":"Apple Store","categoryCode":"5732","city":"","state":"","postalCode":"","country":"US"},
           "product":{"identifier":"p","model":"Mac mini","upgradeEligible":false,"features":[],"icon":{"2x":"","3x":""},"splashImage":{"3x":""}},
           "periodType":"monthly","lineItems":[],"rewards":[],
           "payments":[{"identifier":"x1","currencyCode":"USD","originalAmountDue":"49.92","amountDue":"49.92","amountPaid":"49.92","dueDate":"2026-11-30","lineItems":[]},
                       {"identifier":"x2","currencyCode":"USD","originalAmountDue":"49.92","amountDue":"49.92","amountPaid":"0.00","dueDate":"2026-12-31","lineItems":[]}]},
          {"transactionReferenceIdentifier":"T2","identifier":"P2","state":"closed","lastUpdated":"x","apr":"0","duration":6,"currencyCode":"USD",
           "totalAmount":"300.00","totalProduct":"300","totalInterest":"0","summary":{"startDate":"2025-01-01"},
           "merchant":{"identifier":"m","name":"Apple Store","categoryCode":"","city":"","state":"","postalCode":"","country":""},
           "product":{"identifier":"p","model":"AirPods Pro","upgradeEligible":false,"features":[],"icon":{"2x":"","3x":""},"splashImage":{"3x":""}},
           "periodType":"monthly","lineItems":[],"rewards":[]}]}"""
        val plans = LiveExtractor.extract(api + "users/accounts/A1", body)!!.installments!!
        assertEquals(2, plans.size)
        val mac = plans.first { it.name == "Mac mini" }
        assertTrue(mac.active); assertEquals(349.44, mac.remaining!!, 0.001); assertEquals(49.92, mac.monthly!!, 0.001)
        assertEquals(12, mac.months); assertEquals(LocalDate.of(2026, 12, 31), day(mac.nextDueEpoch))
        assertTrue(!plans.first { it.name == "AirPods Pro" }.active)
    }

    @Test fun monthlyPaymentIsNotZeroWhenThisMonthIsPaid() {
        val body = """{"accountId":"A1","accountDetails":{"currentBalance":"1","adjustedBalance":"1"},"installmentPlans":[
          {"identifier":"P9","state":"active","apr":"0","duration":12,"totalAmount":"999.00",
           "summary":{"startDate":"2026-09-01","currentBalance":"749.25","minimumDue":"0.00","minimumDueDate":"2026-12-31","paymentsToDateAmount":"249.75"},
           "product":{"model":"iPhone","icon":{"2x":"https://example.apple.com/a.png","3x":"https://example.apple.com/b.png"}},
           "payments":[{"originalAmountDue":"83.25","amountDue":"0.00","amountPaid":"83.25","dueDate":"2026-10-31"},
                       {"originalAmountDue":"83.25","amountDue":"0.00","amountPaid":"83.25","dueDate":"2026-11-30"},
                       {"originalAmountDue":"83.25","amountDue":"0.00","amountPaid":"83.25","dueDate":"2026-12-31"},
                       {"originalAmountDue":"83.25","amountDue":"83.25","amountPaid":"0.00","dueDate":"2027-01-31"}]}]}"""
        val p = LiveExtractor.extract(api + "users/accounts/A1", body)!!.installments!!.single()
        assertEquals(83.25, p.monthly!!, 0.001)      // not the $0 minimumDue
        assertEquals(0.0, p.dueNow!!, 0.001)
        assertEquals(LocalDate.of(2027, 1, 31), day(p.nextDueEpoch))
        assertEquals(4, p.schedule.size); assertEquals(3, p.schedule.count { it.isPaid })
        assertEquals("https://example.apple.com/b.png", p.imageUrl)
        assertEquals(0.0, p.aprPercent!!, 0.001)
    }

    @Test fun csvVariants() {
        // date with time, separate debit/credit columns, a title line above the header
        val csv = "Apple Card Transactions\nDate,Description,Debit,Credit\n12/05/2026 10:31 AM,Coffee,4.50,\n12/04/2026 09:00 AM,Payment,,100.00\n"
        val tx = CsvImporter.parse(csv)
        assertEquals(2, tx.size)
        assertEquals(4.50, tx.first { it.merchant == "Coffee" }.amount, 0.001)
        assertEquals(-100.0, tx.first { it.merchant == "Payment" }.amount, 0.001)
    }

    @Test fun csvWordyDatesAndShapeReport() {
        val ok = CsvImporter.parse("Date,Merchant,Amount\n\"Dec 5, 2026\",Coffee,4.50\n\"December 4, 2026 10:31 AM\",Tea,3.00\n")
        assertEquals(listOf(LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 4)), ok.map { it.date })
        val err = runCatching { CsvImporter.parse("Date,Merchant,Amount\nyesterday,Coffee Shop,4.50\n") }.exceptionOrNull()!!
        assertTrue(err.message!!.contains("First row looks like: aaaaaaaaa,aaaaaa aaaa,9.99"))
    }

    @Test fun accountListGivesFirstName() {
        val body = """{"userInfo":{"firstName":"Sam","lastName":"Lee","fullName":"Sam Lee"},"accounts":[{"account":{"accountId":"A1","lastUpdatedDate":"2026-12-05","status":"active"},"iosDeviceProvisioned":true}]}"""
        assertEquals("Sam", LiveExtractor.extract(api + "users/accounts/", body)!!.summary.holderName)
    }

    @Test fun creditStatements() {
        val body = """{"statements":[
          {"statementId":"S11","statementBalance":"158.35","minimumDue":"25.00","currencyCode":"USD","purchases":"1802.94","paymentsAndCredits":"1900.00",
           "paymentDueDate":"2026-12-31","openingDate":"2026-11-01","closingDate":"2026-11-30","rewardsBalance":"0","rewardsEarned":"29.31","rewardsRedeemed":"29.31"},
          {"statementId":"S10","statementBalance":"1945.52","minimumDue":"40.00","currencyCode":"USD","purchases":"1945.52","paymentsAndCredits":"700.00",
           "paymentDueDate":"2026-11-30","openingDate":"2026-10-01","closingDate":"2026-10-31","rewardsBalance":"0","rewardsEarned":"31.02","rewardsRedeemed":"31.02"}]}"""
        val r = LiveExtractor.extract(api + "users/accounts/A1/statements", body)!!
        assertEquals(2, r.statements.size)
        val nov = r.statements.first { it.month == 11 }
        assertEquals(2026, nov.year); assertEquals(158.35, nov.balance, 0.001); assertEquals(29.31, nov.rewardsEarned!!, 0.001)
        assertEquals("2026-11-01", nov.openingDay)
        assertEquals(158.35, r.summary.statementBalance!!, 0.001) // latest statement
    }

    @Test fun savingsAccountAndDocuments() {
        val acct = """{"accountId":"SV1","accountNumber":"x","routingNumber":"y","status":"active","lastUpdatedDate":"2026-12-05","countryCode":"US",
          "productTimeZone":"America/New_York","privacyPolicyUrl":"u","customerAgreementTermsId":"t",
          "accountDetails":{"currencyCode":"USD","createdDate":"2023-04-21","currentBalance":"3230.79","availableBalance":"3230.79","pendingBalance":"0",
          "interestYTD":"110.20","apy":"3.50","interestRate":"3.44","interestTotal":"400.00"}}"""
        val a = LiveExtractor.extract(api + "savings/users/accounts/SV1", acct)!!
        assertEquals(3230.79, a.savingsBalance!!, 0.001); assertEquals(3.50, a.savingsApy!!, 0.001)
        assertEquals(110.20, a.savingsInterestYtd!!, 0.001); assertEquals(400.00, a.savingsInterestTotal!!, 0.001)

        val docs = """{"statements":[{"statementId":"x","openingBalance":"3100","closingBalance":"3221.50","currencyCode":"USD","openingDate":"2026-11-01",
          "closingDate":"2026-11-30","statementPeriodDays":30,"interestEarned":"9.10","totalDeposits":"12.3","totalDailyCashDeposits":"12.30","totalWithdrawn":"0","apy":"3.50"}],"taxForms":[]}"""
        val d = LiveExtractor.extract(api + "savings/users/accounts/SV1/documents", docs)!!
        assertEquals(1, d.savingsHistory.size); assertEquals(3221.50, d.savingsHistory[0].second, 0.001)
        assertTrue(d.savingsTx.any { it.title == "Interest Paid" && it.amount == 9.10 })
        assertTrue(d.savingsTx.any { it.subtitle.startsWith("Daily Cash") && it.amount == 12.30 })
    }

    @Test fun scheduledPaymentsAndBanks() {
        val bank = """{"fundingSourceId":"F1","type":"ACH","accountSuffix":"6185","name":"Test Bank"}"""
        val body = """{"payments":[
          {"paymentReferenceIdentifier":"p1","clientReferenceIdentifier":"c1","state":"scheduled","fundingSource":$bank,
           "paymentDetails":{"frequency":"once","preset":"fixedAmount","currencyCode":"USD","amount":"105.00","scheduledDate":"2026-12-20"}},
          {"paymentReferenceIdentifier":"p2","clientReferenceIdentifier":"c2","state":"scheduled","fundingSource":$bank,
           "paymentDetails":{"frequency":"paymentDueDate","preset":"statementBalance"}},
          {"paymentReferenceIdentifier":"p3","clientReferenceIdentifier":"c3","state":"posted","fundingSource":$bank,
           "paymentDetails":{"frequency":"once","preset":"fixedAmount","amount":"1.00","scheduledDate":"2026-11-01"}}]}"""
        val r = LiveExtractor.extract(api + "users/accounts/A1/payments", body)!!
        val list = r.scheduledPayments!!
        assertEquals(2, list.size) // posted ones come from transactions
        assertEquals(PayFrequency.ONCE, list[0].frequency); assertEquals(105.0, list[0].amount!!, 0.001)
        assertEquals(LocalDate.of(2026, 12, 20), day(list[0].scheduledEpoch)); assertEquals("Test Bank ••6185", list[0].bank!!.label)
        assertEquals(PayFrequency.DUE_DATE, list[1].frequency); assertEquals(PayPreset.STATEMENT, list[1].preset); assertNull(list[1].amount)

        val f = LiveExtractor.extract(api + "users/accounts/A1/fundingSources", """{"fundingSources":[$bank]}""")!!
        assertEquals(listOf(BankAccount("F1", "Test Bank", "6185", "ACH")), f.bankAccounts)
        assertEquals(emptyList<ScheduledPayment>(), LiveExtractor.extract(api + "users/accounts/A1/payments", """{"payments":[]}""")!!.scheduledPayments)
    }

    @Test fun ignoresEverythingElse() {
        // the old guessing parser's traps
        assertNull(LiveExtractor.extract(api + "users/accounts/A1/userInformation", """{"email":"x@example.com"}"""))
        assertNull(LiveExtractor.extract(api + "keepAlive", "{}"))
    }

    @Test fun compactOffsetDates() {
        assertNotNull(LiveExtractor.parseDate("2026-01-01T00:00:00-0500"))
        assertEquals(LocalDate.of(2026, 12, 31), day(LiveExtractor.parseDate("2026-12-31")))
    }

    @Test fun csvExport() {
        val csv = "Transaction Date,Clearing Date,Description,Merchant,Category,Type,Amount (USD),Purchased By\n" +
            "12/05/2026,,\"PIZZA PLACE 123 MAIN ST\",Pizza Place,Restaurants,Purchase,28.00,Sam Lee\n" +
            "12/04/2026,12/04/2026,\"GAME STORE\",Game Store,Other,Purchase,2.54,Sam Lee\n" +
            "12/04/2026,12/04/2026,\"GAME STORE\",Game Store,Other,Purchase,2.54,Sam Lee\n" +
            "12/03/2026,12/03/2026,\"ACH DEPOSIT\",Payment,Payment,Payment,-55.14,Sam Lee\n"
        val tx = CsvImporter.parse(csv)
        assertEquals(4, tx.size) // two identical same-day purchases are both kept
        assertTrue(tx.first { it.merchant == "Pizza Place" }.pending)
        assertEquals(TxType.PAYMENT, tx.first { it.amount < 0 }.type)
    }
}
