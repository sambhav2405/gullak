package com.sambhavjain.kharcha

import org.junit.Assert.*
import org.junit.Test

/* सारे SMS बनावटी हैं */
class CoreTest {
    private val debit = "Rs.20.00 Dr. from A/C XXXXXX1234 and Cr. to name.abc12@pty. Ref:000000000000. AvlBal:Rs1000.00(2026:12:12 04:22:39). Not you? Call 18005700/5000-BOB"

    @Test fun bobDebit() = assertEquals(Sms(-2000, "1234", "name.abc12@pty", "000000000000", 100000), parseSms("XX-BOBSMS-S", debit))

    @Test fun credits() {
        val a = parseSms("XX-BOBSMS-S", "Rs.500.00 Credited to A/c ...1234 thru UPI/000000000001 by abc@ybl. Total Bal:Rs.1500.00CR. -BOB")!!
        assertEquals(50000L, a.amount); assertEquals(150000L, a.balance); assertEquals("abc@ybl", a.party)
        val b = parseSms("XX-BOBSMS-S", "Rs.100.00 Dr. from abc@ybl and Cr. to A/C XXXXXX1234. Ref:000000000002. AvlBal:Rs1,600.00")!!
        assertEquals(10000L, b.amount); assertEquals(160000L, b.balance)
    }

    @Test fun ignores() {
        assertNull(parseSms("XX-BOBSMS-S", "123456 is OTP for Rs.20.00 debit from A/C XX1234"))
        assertNull(parseSms("XX-ADVERT", "Get a loan of Rs.50000 credited to your account XX1234"))
        assertNull(parseSms("XX-BOBSMS-S", "Rs.99 will be debited from A/C XX1234 tomorrow"))
        assertNull(parseSms("+919999999999", debit))
    }

    private fun tx(time: Long, amt: Long, bal: Long?) = Tx(time, time, amt, "1234", balance = bal)

    @Test fun gap() {
        // 990 था, 20 दिए, SMS कहता है 950
        assertEquals(2000L, findGaps(listOf(tx(1, -100, 99000), tx(2, -2000, 95000))).single().missing)
        assertTrue(findGaps(listOf(tx(1, -100, 99000), tx(2, -2000, 97000))).isEmpty())
        // छूटा हुआ हाथ से जोड़ दिया तो gap बंद
        assertTrue(findGaps(listOf(tx(1, -100, 99000), tx(2, -2000, null), tx(3, -2000, 95000))).isEmpty())
    }

    @Test fun rulesAndNotes() {
        val rules = listOf(Rule(1, 1000, note = "chai", category = "Chai"), Rule(2, 1000, "tapri", note = "cutting", category = "Chai"))
        assertEquals("cutting", matchRule(rules, Tx(time = 1, amount = -1000, account = "1", party = "tapri@pty"))!!.note)
        assertEquals("chai", matchRule(rules, Tx(time = 1, amount = -1000, account = "1", party = "x@pty"))!!.note)
        assertNull(matchRule(rules, Tx(time = 1, amount = 1000, account = "1")))
        val cats = listOf("Nashta", "Chai")
        assertEquals("Nashta" to "chole bhature", readNote("nashta chole bhature", cats, emptyList()))
        assertEquals("Chai" to "chai", readNote("c", cats, emptyList()))
        assertEquals("poha", suggest("p", "", emptyList()).first())
    }

    @Test fun usualName() {
        val old = listOf(Tx(1, 1, -2000, "1", party = "a@x", note = "Chai", category = "Chai"))
        assertEquals("Chai", usual(old, Tx(time = 2, amount = -2000, account = "1", party = "a@x"))!!.note)
        assertNull(usual(old, Tx(time = 2, amount = -5000, account = "1", party = "a@x")))
        assertNull(usual(old, Tx(time = 2, amount = -2000, account = "1")))
    }

    @Test fun mostUsedFirstAndReminderTime() {
        val h = listOf(Tx(1, 1, -1, "1", category = "Chai"), Tx(2, 2, -1, "1", category = "Chai"), Tx(3, 3, -1, "1", category = "Food"))
        assertEquals(listOf("Chai", "Food", "Nashta"), ranked(listOf("Nashta", "Food", "Chai"), h))
        val now = 1_700_000_000_000L
        val next = nextAt(now, 20, 45)
        assertTrue(next > now && next - now <= 86_400_000L)
        assertEquals(next + 86_400_000L, nextAt(next, 20, 45))
    }

    @Test fun upiQrAndNames() {
        assertEquals(Payee("shop@okbizaxis", "Gupta Sweets", "5812"), parseUpiQr("upi://pay?pa=shop@okbizaxis&pn=Gupta%20Sweets&mc=5812"))
        assertNull(parseUpiQr("https://example.com"))
        assertEquals("Raju", findName(mapOf("raju.tea@ptyes" to "Raju"), "Raju.tea@pty"))
        assertNull(findName(mapOf("raju.tea@ptyes" to "Raju"), "raju@pty"))
    }

    @Test fun statementAndAlerts() {
        val text = "Date Transaction Details Type Amount\nDec 12, 2026\n06:23 pm\nPaid to Sharma Store DEBIT \u20b920\nTransaction ID T1\nUTR No. 111111111111\nPaid by XX1234\nSept 1, 2026\n09:00 am\nReceived from Amit CREDIT \u20b91,050\nTransaction ID T2\nUTR No. 222222222222\nCredited to XX1234"
        val e = parseStatement(text)
        assertEquals(listOf("Sharma Store", "Amit"), e.map { it.name })
        assertEquals(listOf(-2000L, 105000L), e.map { it.amount })
        assertEquals("1234", e[0].account)
        assertEquals(listOf("Amit"), notInApp(e, listOf(Tx(1, e[0].time + 60_000, -2000, "1234"))).map { it.name })
        assertEquals(listOf("Amit"), notInApp(e, listOf(Tx(1, 5, -2000, "1234", ref = "111111111111"))).map { it.name })
        assertEquals("Very Long Shop Name", parseStatement("Nov 2, 2026\n01:00 pm\nPaid to DEBIT \u20b95\nVery Long Shop\nName\nTransaction ID T3\nUTR No. 333333333333").single().name)
        assertEquals("Friends", readNote("dost", listOf("Nashta", "Friends"), emptyList()).first)
        assertEquals(-15000L to "Sharma General Store", parseAppAlert("Paid \u20b9150 to Sharma General Store successfully"))
        assertNull(parseAppAlert("Get \u20b9150 cashback today"))
        val a = Tx(1, 1000, -15000, "1", party = "q1@ybl")
        assertEquals(a, matchAlert(listOf(a), emptyMap(), -15000, 2000))
        assertNull(matchAlert(listOf(a, a.copy(id = 2)), emptyMap(), -15000, 2000))
    }

    @Test fun shopNames() {
        assertEquals("Grocery", nameCategory("SHARMA KIRANA STORE"))
        assertEquals("Sehat", nameCategory("Gupta Medical Store"))
        assertEquals("Food", nameCategory("Shree Ram Restaurant"))
        assertEquals("Petrol", nameCategory("Jaipur Filling Station"))
        assertEquals("Chai", nameCategory("raju.tea.stall@ybl"))
        assertEquals("", nameCategory("Amit Kumar"))
        assertEquals("", nameCategory("Steave Martin"))
    }

    @Test fun moreShopsAndPacking() {
        assertEquals("Food", nameCategory("Er SCafe"))
        assertEquals("Grocery", nameCategory("AVENUE SUPERMARTS LTD"))
        assertEquals("Chai", nameCategory("PANDHARPURI CHAY"))
        assertEquals("Petrol", nameCategory("G LAL PETRO POINT"))
        val c = packCircles(listOf(100f, 60f, 50f, 40f, 36f, 36f, 36f), 5f)
        assertEquals(7, c.size)
        for (i in c.indices) for (j in i + 1 until c.size) assertTrue(kotlin.math.hypot(c[i].x - c[j].x, c[i].y - c[j].y) >= c[i].r + c[j].r + 4.9f)
    }

    @Test fun quickWordSuggestions() {
        val h = listOf(Tx(1, 1, -1, "1", party = "x@y", note = "", category = "Food"), Tx(2, 2, -1, "1", note = "Uber India", source = "statement"))
        assertEquals("dost", suggest("", "x@y", h).first())
        assertTrue(suggest("d", "", h, 30).containsAll(listOf("dost", "dinner", "doodh", "dawai")))
        assertTrue("uber india" !in suggest("", "", h, 100))
        assertEquals("Loan" to "udhaar", readNote("udhaar", listOf("Loan"), h))
        assertTrue(!h[0].open && Tx(time = 1, amount = -1, account = "1").open)
    }

    @Test fun loanAndRefundTotals() {
        val l = listOf(Tx(1, 1, -200000, "1", category = "Shopping"), Tx(2, 2, -159900, "1", category = "Loan"),
            Tx(3, 3, 156900, "1", category = "Refund"), Tx(4, 4, 500000, "1", category = "Income"))
        assertEquals(43100L, spent(l))
        assertEquals(500000L, earned(l))
        assertEquals("Refund", readNote("refund", listOf("Refund"), emptyList()).first)
    }

    @Test fun savings() {
        val l = parseLimits("Chai=400:1W;bad;Food=0;Nashta=1500")
        assertEquals(mapOf("Chai" to Limit(40000, "1W"), "Nashta" to Limit(150000, "1M")), l)
        assertEquals("Chai=400:1W;Nashta=1500:1M", writeLimits(l))
        assertEquals(Forecast(310000, 3500, 20), forecast(120000, 190000, 12, 31))
        assertNull(forecast(100, 0, 1, 30).perDay)
        val day = 86_400_000L
        val now = 100 * day
        fun tx(ago: Long, rupees: Long, cat: String) = Tx(time = now - ago * day, amount = -rupees * 100, account = "1", category = cat)
        val w = weekly(listOf(tx(1, 140, "Nashta"), tx(2, 70, "Chai"), tx(3, 900, "Bill"), tx(9, 100, "Nashta"), tx(10, 200, "Chai")), now)
        assertEquals("Nashta", w.rose)
        assertEquals(4000L, w.roseBy)
        assertEquals("Nashta", w.cut)
        assertEquals(14000L * 30 / 7 / 2, w.cutSaves)
        assertTrue(nextSunday(now, 20) > now && nextSunday(now, 20) - now <= 7 * day)
    }

    @Test fun periodsAndPlan() {
        fun at(m: Int, d: Int) = java.util.Calendar.getInstance().apply { clear(); set(2026, m - 1, d, 10, 0) }.timeInMillis
        fun day(t: Long) = java.text.SimpleDateFormat("M-d").format(t)
        assertEquals("12-7", day(periodStart("1W", at(12, 12))))
        assertEquals("12-1", day(periodStart("15D", at(12, 12))))
        assertEquals("12-16", day(periodStart("15D", at(12, 20))))
        assertEquals("10-1", day(periodStart("3M", at(12, 12))))
        assertEquals("7-1", day(periodStart("6M", at(12, 12))))
        assertEquals("1-1", day(periodStart("1Y", at(12, 12))))
        val plan = makePlan(mapOf("Bill" to 100000L, "Chai" to 100000L), 160000)
        assertEquals(listOf(100000L, 60000L), plan.map { it.plan })
        assertEquals(5, monthWeeks(emptyList(), at(12, 1), at(13, 1)).size)
    }

    @Test fun skippedOutsideLimit() {
        val l = listOf(Tx(1, 10, -500000, "1", category = "Bill", skip = true), Tx(2, 20, -10000, "1", category = "Bill"))
        assertEquals(10000L, spent(l))
        assertEquals(10000L, spentIn(l, "Bill", 0))
        assertEquals(mapOf("Bill" to 10000L), categorySpend(l, 0, 100))
    }

    @Test fun moneyTrail() {
        val got = Tx(1, 10, 1000000, "1")
        val l = listOf(Tx(4, 40, -900000, "1"), got, Tx(2, 20, -200000, "1"), Tx(3, 30, -5, "2"), Tx(0, 5, -100, "1"))
        assertEquals(listOf(800000L, 0L), trail(l, got).map { it.left })
    }

    @Test fun googlePayStatement() {
        val gpayText = """
            Transaction statement
            7412063543, jainsambhav877@gmail.com
            Note: This statement reflects payments made by you on the Google Pay app. Self transfer payments are not included in the total money paid and
            received. Any payments transactions and activity deleted from your Google Account will not show up in this statement.
            Page 1 of 2
            Transaction statement period
            01 September 2026 - 30 November 2026
            Sent
            ₹15,364.81
            Received
            ₹2,949
            Date & time Transaction details Amount
            14 Sep, 2026
            10:34 PM
            Paid to Indian Institute of
            UPI Transaction ID: 625736834323
            Paid by Bank of Baroda 8612
            ₹2,000
            21 Sep, 2026
            10:14 PM
            Paid to BSNL Prepaid
            UPI Transaction ID: 663021241563
            Paid by Bank of Baroda 8612
            ₹147
            28 Sep, 2026
            07:15 PM
            Paid to Aayushi  Gupta
            UPI Transaction ID: 627149860168
            Paid by Bank of Baroda 8612
            ₹1,000.99
            02 Oct, 2026
            11:37 AM
            Paid to Aayushi  Gupta
            UPI Transaction ID: 627553308235
            Paid by Bank of Baroda 8612
            ₹8,000
            06 Oct, 2026
            04:33 PM
            Paid to Technocrats & Managers Society of Advanced Learning & Gramotham
            UPI Transaction ID: 664569284753
            Paid by Bank of Baroda 8612
            ₹503.83
            10 Oct, 2026
            12:28 AM
            Paid to Google Play
            UPI Transaction ID: 664967580885
            Paid by Bank of Baroda 8612
            ₹10
            10 Oct, 2026
            09:16 PM
            Paid to Khandelwal Dhaba
            UPI Transaction ID: 628395074125
            Paid by Bank of Baroda 8612
            ₹634
            18 Oct, 2026
            12:09 AM
            Paid to DELIGHT TADKA
            UPI Transaction ID: 629177431880
            Paid by Bank of Baroda 8612
            ₹1,382
            Transaction statement
            7412063543, jainsambhav877@gmail.com
            Page 2 of 2
            Date & time Transaction details Amount
            24 Oct, 2026
            09:59 AM
            Received from KHEMCHAND SAINI
            UPI Transaction ID: 016386228783
            Paid to Bank of Baroda 8612
            ₹1
            24 Oct, 2026
            03:07 PM
            Paid to Kanishk Athak
            UPI Transaction ID: 629773192510
            Paid by Bank of Baroda 8612
            ₹110
            24 Oct, 2026
            03:08 PM
            Paid to Mansi  Verma
            UPI Transaction ID: 629796998114
            Paid by Bank of Baroda 8612
            ₹399.99
            27 Oct, 2026
            05:11 PM
            Received from AAYUSHI GUPTA
            UPI Transaction ID: 001106157019
            Paid to Bank of Baroda 8612
            ₹1,000
            06 Nov, 2026
            10:26 PM
            Paid to Vi Prepaid
            UPI Transaction ID: 631095881424
            Paid by Bank of Baroda 8612
            ₹22
            12 Nov, 2026
            09:11 PM
            Received from KHUSHBU  AATHIYA
            UPI Transaction ID: 346831371268
            Paid to Bank of Baroda 8612
            ₹400
            16 Nov, 2026
            07:43 PM
            Paid to Airbnb Payments India Private Limited
            UPI Transaction ID: 632020343159
            Paid by Bank of Baroda 8612
            ₹1,155
            24 Nov, 2026
            12:28 PM
            Received from RAVI KUMAR GOYAL
            UPI Transaction ID: 050991017265
            Paid to Bank of Baroda 8612
            ₹1,548
        """.trimIndent()
        val entries = parseStatement(gpayText)
        assertEquals(16, entries.size)
        assertEquals(-1536481L, entries.filter { it.amount < 0 }.sumOf { it.amount })
        assertEquals(294900L, entries.filter { it.amount > 0 }.sumOf { it.amount })
        assertTrue(entries.all { it.account == "8612" })
        assertEquals("Indian Institute of", entries[0].name)
        assertEquals("Aayushi Gupta", entries[2].name)
        assertEquals("KHEMCHAND SAINI", entries[8].name)
        assertEquals(100L, entries[8].amount)
        assertEquals("RAVI KUMAR GOYAL", entries[15].name)
        assertEquals(154800L, entries[15].amount)

        val wrapped = parseStatement("15 Sep, 2026\n08:05 PM\nPaid to Very Long\nMerchant Name\nUPI Transaction ID:\n998877665544\nPaid by HDFC Bank 4321\n₹250.50").single()
        assertEquals("Very Long Merchant Name", wrapped.name)
        assertEquals("998877665544", wrapped.ref)
        assertEquals(-25050L, wrapped.amount)
        assertEquals("4321", wrapped.account)
    }

    @Test fun paytmStatement() {
        val paytmText = """
            Page 1 of 3
            For any queries,
            Contact Us
            Paytm User
            ******3543, null
            Paytm Statement for
            12 NOV'26 - 11 DEC'26
            Total Money Paid
            - Rs.0
            0 Payment made
            Total Money Received
            + Rs.15,548
            14 Payments received
            Accounts Payment made Payment received
            Bank Of Baroda - 12 Rs.0
            (0 Payment)
            Rs.15,548
            (14 Payments)
            Passbook Payments History
            All payments done by you on Paytm App are reflected in this statement
            Date & 
            Time
            Transaction Details Notes & Tags Your Account Amount
            11 Dec
            10:25 AM
            Received from Khemchand Saini
            UPI ID: 9784141617.wallet@phonepe
            UPI Ref No: 557823272926
            Note: Payment 
            from PhonePe
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.9
            06 Dec
            4:05 PM
            Received from Bhavishya Kumar 
            Sharma
            UPI ID: ******9831@axl on
            UPI Ref No: 544777667071
            Note: Payment 
            from PhonePe
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.10,000
            04 Dec
            9:57 PM
            Received from Deepanshu Jain So Ajit 
            Kumar Jain
            UPI ID: ******7915@axl on
            UPI Ref No: 630058198425
            Note: Payment 
            from PhonePe
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.600
            Page 2 of 3
            Passbook Payments History
            All payments done by you on Paytm App are reflected in this statement
            01 Dec
            12:06 PM
            Received from Diya Agarwal
            UPI ID: ******3352@axl on
            UPI Ref No: 853971238252
            Note: Payment 
            from PhonePe
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.57
            30 Nov
            3:42 PM
            Received from Diya Agarwal
            UPI ID: ******3352@axl on
            UPI Ref No: 910411808365
            Note: Payment 
            from PhonePe
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.40
            29 Nov
            7:05 PM
            Received from Khem Chand Saini
            UPI ID: ******1617@naviaxis on
            UPI Ref No: 669915260951
            Note: Paid super 
            fast with Navi UPI
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.20
            23 Nov
            10:55 AM
            Received from Shubham Kumar
            UPI ID: shubhamkr2910@okaxis on
            Google Pay
            UPI Ref No: 669359707878
            Note: UPI
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.300
            22 Nov
            10:00 PM
            Received from Dablesh Gupta
            UPI ID: ********8935@waicici
            UPI Ref No: 111261002228
            Note: na
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.1,000
            22 Nov
            7:59 PM
            Received from Shubham Kumar
            UPI ID: shubhamkr2910@okaxis on
            UPI Ref No: 632650257241
            Note: UPI
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.1,000
            Page 3 of 3
            Passbook Payments History
            All payments done by you on Paytm App are reflected in this statement
            21 Nov
            11:04 AM
            Received from Shubham Kumar
            UPI ID: shubhamkr2910@okaxis on
            UPI Ref No: 632533297237
            Note: UPI
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.12
            20 Nov
            8:48 PM
            Received from Diya Agarwal
            UPI ID: ******3352@axl on
            UPI Ref No: 638711720495
            Note: Payment 
            from PhonePe
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.100
            19 Nov
            11:31 AM
            Received from Shubham Kumar
            UPI ID: shubhamkr2910@okaxis on
            UPI Ref No: 632341346090
            Note: UPI
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.10
            19 Nov
            8:10 AM
            Received from Mansi Verma
            UPI ID: ******2532@ybl on
            UPI Ref No: 986978717343
            Note: Payment 
            from PhonePe
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.400
            14 Nov
            5:45 PM
            Received from Santosh Jain
            UPI ID: ******4876@ybl on
            UPI Ref No: 048934307963
            Note: Payment 
            from PhonePe
            Tag:
            # Money Received
            Bank Of 
            Baroda - 12
            + Rs.2,000
        """.trimIndent()
        val entries = parseStatement(paytmText)
        assertEquals(14, entries.size)
        assertEquals(1554800L, entries.sumOf { it.amount })
        assertTrue(entries.all { it.account == "12" })
        assertEquals("Khemchand Saini", entries[0].name)
        assertEquals("Bhavishya Kumar Sharma", entries[1].name)
        assertEquals("Deepanshu Jain So Ajit Kumar Jain", entries[2].name)
        assertEquals("Shubham Kumar", entries[6].name)
        assertEquals("Santosh Jain", entries[13].name)
        assertEquals(200000L, entries[13].amount)
        assertEquals("2026-12-11", java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(entries[0].time))

        val crossYear = parseStatement("""
            Paytm Statement for
            15 DEC'25 - 14 JAN'26
            Passbook Payments History
            10 Jan
            09:15 AM
            Paid to Metro Rail
            UPI ID: metro@okaxis
            UPI Ref No:
            112233445566
            Note: Paid Rs.100 ticket
            Tag:
            # Travel
            HDFC Bank - 34
            - Rs.45.50
            28 Dec
            08:00 PM
            Paid to Chai Point
            UPI Ref No: 665544332211
            HDFC Bank - 34
            - Rs.25
        """.trimIndent())
        assertEquals(2, crossYear.size)
        val df = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        assertEquals("2026-01-10", df.format(crossYear[0].time))
        assertEquals(-4550L, crossYear[0].amount)
        assertEquals("34", crossYear[0].account)
        assertEquals("2025-12-28", df.format(crossYear[1].time))
        assertEquals(-2500L, crossYear[1].amount)
    }

    @Test fun atmCashWithdrawalSms() {
        val sms = """
            Rs.8000.00 withdrawn from A/
            c ...8612 at ATM TID 6NVJJGPU01
            Ref.2830 Avlbal
            Amt:Rs.1847.68(07-12-2026
            14:43:21).In case your a/c is
            debited but cash is not
            dispensed from the ATM, the
            transaction will be automatically
            reversed within 48 hours. TC
            apply. If not used by you, call
            18005700-BOB
        """.trimIndent()
        val parsed = parseSms("JX-BOBSMS-S", sms)
        assertNotNull(parsed)
        assertEquals(-800000L, parsed!!.amount)
        assertEquals("8612", parsed.account)
        assertEquals(184768L, parsed.balance)
        assertEquals("ATM TID 6NVJJGPU01", parsed.party)
    }

    @Test fun trailSummaryAndExclusion() {
        val start = Tx(1, 1000, 1000000, "8612", note = "Received")
        val after = listOf(
            Tx(2, 2000, -150000, "8612", party = "Khandelwal Dhaba", category = "Food"),
            Tx(3, 3000, 50000, "8612", party = "Amit", category = "Income"),
            Tx(4, 4000, -250000, "8612", party = "Metro", category = "Travel"),
            Tx(5, 5000, -50000, "8612", party = "Sharma Dhaba")
        )
        val full = summarizeTrail(start, after, emptySet())
        assertEquals(50000L, full.added)
        assertEquals(1, full.addedCount)
        assertEquals(450000L, full.deducted)
        assertEquals(3, full.deductedCount)
        assertEquals(-400000L, full.net)
        assertEquals(600000L, full.poolLeft)
        assertEquals(listOf("Travel" to 250000L, "Food" to 200000L), full.categories.map { it.category to it.amount })

        val withoutTravel = summarizeTrail(start, after, setOf(4L))
        assertEquals(50000L, withoutTravel.added)
        assertEquals(200000L, withoutTravel.deducted)
        assertEquals(2, withoutTravel.deductedCount)
        assertEquals(-150000L, withoutTravel.net)
        assertEquals(850000L, withoutTravel.poolLeft)
        assertEquals(listOf("Food" to 200000L), withoutTravel.categories.map { it.category to it.amount })

        val withPrev = summarizeTrail(start, after, emptySet(), openingBalance = 240000L)
        assertEquals(840000L, withPrev.poolLeft)
    }

    @Test fun bobUpiCreditAndPreviousBalance() {
        val sms = """
            Dear BOB UPI User: Your account
            is credited with INR 57.00 on
            2026-12-01 12:06:04 PM by UPI
            Ref No 853971238252; AvlBal:
            Rs325.68 - BOB
        """.trimIndent()
        val parsed = parseSms("JX-BOBSMS-S", sms)
        assertNotNull(parsed)
        assertEquals(5700L, parsed!!.amount)
        assertEquals("", parsed.account)
        assertEquals("", parsed.party)
        assertEquals("853971238252", parsed.ref)
        assertEquals(32568L, parsed.balance)

        assertTrue(sameAccount("12", "8612"))
        assertTrue(sameAccount("8612", "12"))
        assertFalse(sameAccount("34", "8612"))

        val t1 = Tx(1, 1000, -10000, "8612", balance = 240000L)
        val t2 = Tx(2, 2000, 1000000, "12")
        val t3 = Tx(3, 3000, -200000, "8612", balance = 1040000L)
        assertEquals(240000L, previousBalance(listOf(t1, t2, t3), t2))
        assertEquals(240000L, previousBalance(listOf(t2, t3), t2))
        assertEquals(1240000L, previousBalance(listOf(t2, t3), t3))

        // 40.88 before + 10000 in - 8150 rent + 1569 in - 1599 out = 1860.88; bank says 710.00 -> 1150.88 gap between t30 and t50
        val t0 = Tx(10, 1000, -100, "8612", balance = 4088L)
        val tStart = Tx(20, 2000, 1000000L, "12")
        val tRent = Tx(30, 3000, -815000L, "8612", balance = 189088L)
        val tFriendIn = Tx(40, 4000, 156900L, "8612")
        val tFriendOut = Tx(50, 5000, -159900L, "8612", balance = 71000L)
        val all = listOf(t0, tStart, tRent, tFriendIn, tFriendOut)
        assertEquals(4088L, previousBalance(all, tStart))
        val gaps = findTrailGaps(all, tStart)
        assertEquals(1, gaps.size)
        assertEquals(3000L, gaps[0].fromTime)
        assertEquals(5000L, gaps[0].toTime)
        assertEquals(115088L, gaps[0].missing)
        assertEquals(71000L to 5000L, latestAccountBalance(all, tStart))
    }

    @Test fun otherBankSmsAndUdhaarAndRecurring() {
        val hdfc = parseSms("AD-HDFCBK", "Sent Rs.250.00 From HDFC Bank A/C *1234 To Zomato On 13-12-26 Ref 612345678901")!!
        assertEquals(Sms(-25000L, "1234", "Zomato", "612345678901", null), hdfc)

        val hdfcCr = parseSms("AD-HDFCBK", "Rs.500.00 credited to HDFC Bank A/c XX1234 on 13-12-26 from VPA rahul@okaxis (UPI Ref No 612345678902)")!!
        assertEquals(Sms(50000L, "1234", "rahul@okaxis", "612345678902", null), hdfcCr)

        val sbi = parseSms("JX-SBIUPI", "Dear UPI user A/C X1234 debited by 150.0 on date 13Dec26 trf to SHARMA STORE Refno 612345678903. If not u? call1800111109 -SBI")!!
        assertEquals(Sms(-15000L, "1234", "SHARMA STORE", "612345678903", null), sbi)

        val icici = parseSms("AX-ICICIB", "ICICI Bank Acct XX1234 debited for Rs 320.00 on 13-Dec-26; SWIGGY credited. UPI:612345678904. Avl Bal Rs 5,400.00.")!!
        assertEquals(Sms(-32000L, "1234", "SWIGGY", "612345678904", 540000L), icici)

        val kotak = parseSms("VM-KOTAKB", "Sent Rs.120.00 from Kotak Bank AC X1234 to chai@ybl on 13-12-26.UPI Ref 612345678905")!!
        assertEquals(Sms(-12000L, "1234", "chai@ybl", "612345678905", null), kotak)

        val axis = parseSms("AX-AXISBK", "INR 450.00 debited from A/c no. XX1234 on 13-12-26 at UBER INDIA. Avl Bal: INR 9,200.50 - Axis Bank")!!
        assertEquals(Sms(-45000L, "1234", "UBER INDIA", "", 920050L), axis)

        val names = mapOf("dost@ybl" to "Rahul")
        val uList = udhaarLedger(listOf(
            Tx(1, 1000, -159900L, "8612", party = "dost@ybl", category = "Loan"),
            Tx(2, 2000, 156900L, "8612", party = "dost@ybl", category = "Income"),
            Tx(3, 3000, -50000L, "8612", party = "other@ybl", category = "Food")
        ), names)
        assertEquals(1, uList.size)
        assertEquals("Rahul", uList[0].title)
        assertEquals(159900L, uList[0].given)
        assertEquals(156900L, uList[0].gotBack)
        assertEquals(3000L, uList[0].netDue)

        val day = 86_400_000L
        val now = 100 * day
        val rec = detectRecurring(listOf(
            Tx(10, now - 60 * day, -815000L, "8612", note = "Rent", category = "Bill"),
            Tx(11, now - 30 * day, -815000L, "8612", note = "Rent", category = "Bill"),
            Tx(12, now - 15 * day, -5000L, "8612", note = "Chai", category = "Chai")
        ), emptyMap(), now)
        assertEquals(1, rec.size)
        assertEquals("Rent", rec[0].title)
        assertEquals(30, rec[0].intervalDays)
        assertEquals(815000L, rec[0].amount)
    }

    @Test fun alertsRecurringChaiSavingsAndRangeHisab() {
        // Multi-app alerts (Telegram / PhonePe / Paytm) credits + debits
        assertEquals(-5000L to "Sharma Tea", parseAppAlert("You paid ₹50.00 to Sharma Tea via PhonePe"))
        assertEquals(-15000L to "Rahul", parseAppAlert("Paid to Rahul ₹150"))
        assertEquals(50000L to "Amazon", parseAppAlert("Refund of ₹500.00 from Amazon credited"))
        assertEquals(100000L to "Papa", parseAppAlert("Received INR 1,000.00 from Papa"))

        // Recurring: Rs 20 Chai repeated 7 days apart MUST NOT appear; Rent (Rs 8,152, 1-7 tarikh) MUST appear
        val cal = java.util.Calendar.getInstance().apply { set(2026, 10, 3, 10, 0, 0) }
        val nov3 = cal.timeInMillis
        cal.set(2026, 11, 5, 10, 0, 0)
        val dec5 = cal.timeInMillis
        val rec = detectRecurring(listOf(
            Tx(1, nov3, -815200L, "8612", note = "Aunty Rent", category = "Bill"),
            Tx(2, dec5, -815200L, "8612", note = "Aunty Rent", category = "Bill"),
            Tx(3, dec5 - 7 * 86_400_000L, -2000L, "8612", note = "Chai", category = "Chai"),
            Tx(4, dec5, -2000L, "8612", note = "Chai", category = "Chai")
        ), emptyMap(), dec5 + 86_400_000L)
        assertEquals(1, rec.size)
        assertEquals("Aunty Rent", rec[0].title)
        assertEquals("3–5 tarikh", rec[0].dayWindow)

        // Savings & safe daily allowance
        val sp = savingsPlan(available = 250000L, saveTarget = 50000L, days = 20, todaySpent = 4000L)
        assertEquals(200000L, sp.spendable)
        assertEquals(10000L, sp.safePerDay)
        assertEquals(6000L, sp.leftToday)
        assertEquals(2500L, sp.savePerDay)

        // Smart old payment guess
        assertEquals("Chai", guessOldPayment(-2000L, dec5, "").first)
        assertEquals("Food", guessOldPayment(-25000L, dec5, "").first)

        // Date range hisab (40 opening + 10000 in - 8152 rent - 1188 food = 700 bank)
        val tPrev = Tx(1, nov3, -1000L, "8612", balance = 4000L)
        val tDep = Tx(2, dec5, 1000000L, "8612", category = "Income")
        val tRent = Tx(3, dec5 + 1000, -815200L, "8612", note = "Rent", category = "Bill", skip = true)
        val tFood = Tx(4, dec5 + 2000, -118800L, "8612", note = "Khana", category = "Food", balance = 70000L)
        val rep = summarizeRange(listOf(tPrev, tDep, tRent, tFood), dec5, dec5 + 5000, "8612")
        assertEquals(4000L, rep.opening)
        assertEquals(1000000L, rep.received)
        assertEquals(815200L, rep.rentOrFixed)
        assertEquals(118800L, rep.otherSpent)
        assertEquals(70000L, rep.expectedClosing)
        assertEquals(70000L, rep.bankClosing)
        assertEquals(0L, rep.gap)
    }

    @Test fun bobStatementAndMerge() {
        val bobMultiLine = """
            MR. RAHUL SHARMA
            CUSTOMER ID - CUST12345
            SAVINGS ACCOUNT
            INR
            751.20
            0.00
            RAHUL SHARMA
            SAVINGS ACCOUNT - 01000100008612
            DATE
            NARRATION
            CHQ.NO.
            WITHDRAWAL (DR)
            DEPOSIT (CR)
            BALANCE
            13-09-2026
            Opening Balance
            289.70 Cr
            14-09-2026
            UPI/752439354887/16:36:19/UPI/shop-83879562
            67@okbi
            24.00
            265.70 Cr
            14-09-2026
            UPI/659282346497/22:33:46/UPI/9999911111-2
            @ybl/Pa
            2000.00
            2265.70 Cr
            14-09-2026
            UPI/625736834323/22:34:23/UPI/4459447.cca@
            mairtel
            2000.00
            265.70 Cr
            21-09-2026
            NEFT-000547548483-ACME CSR 
            FOUNDATION
            15000.00
            15265.70 Cr
            Page  1  |  2
            https://www.bankofbaroda.bank.in
            Customer Care
            1800 5700
            DATE
            NARRATION
            CHQ.NO.
            WITHDRAWAL (DR)
            DEPOSIT (CR)
            BALANCE
            01-10-2026
            UPI/872382260480/19:33:51/UPI/amitkumar29
            10@oksbi
            40.00
            15225.70 Cr
            01-10-2026
            UPI/872382260480/19:33:51/REVERSAL
            40.00
            15265.70 Cr
            01-11-2026
            01000100008612:Int.Pd:01-08-2026 to 
            31-10-2026
            23.00
            15288.70 Cr
            07-12-2026
            ATM/CASH/2830/XXXXXXXXXXXX1238
            8000.00
            7288.70 Cr
            07-12-2026
            Closing Balance
            7288.70 Cr
        """.trimIndent()
        val entries = parseStatement(bobMultiLine)
        assertEquals(8, entries.size)
        assertTrue(entries.all { it.account == "8612" })
        assertEquals("shop-8387956267@okbi", entries[0].name)
        assertEquals(-2400L, entries[0].amount)
        assertEquals(26570L, entries[0].balance)
        assertEquals(200000L, entries[1].amount)
        assertEquals("9999911111-2@ybl", entries[1].name)
        assertEquals(-200000L, entries[2].amount)
        assertEquals(1500000L, entries[3].amount)
        assertEquals("ACME CSR FOUNDATION", entries[3].name)
        assertEquals(-4000L, entries[4].amount)
        assertEquals("872382260480", entries[4].ref)
        assertEquals(4000L, entries[5].amount)
        assertEquals("UPI Reversal", entries[5].name)
        assertTrue(entries[5].time > entries[4].time)
        assertEquals(2300L, entries[6].amount)
        assertEquals("Bank Interest", entries[6].name)
        assertEquals(-800000L, entries[7].amount)
        assertEquals("ATM Cash", entries[7].name)
        assertEquals(728870L, entries[7].balance)

        val bobInline = """
            SAVINGS ACCOUNT - 01000100008612
            DATE NARRATION CHQ.NO. WITHDRAWAL (DR) DEPOSIT (CR) BALANCE
            29-09-2026 Opening Balance 100.00 Cr
            29-09-2026 UPI/627213598393/13:42:19/UPI/crunchyrollind
            i5181 1.00 99.00 Cr
            30-09-2026 CRA/627213598393/29-09-2026 1.00 100.00 Cr
        """.trimIndent()
        val inlineEntries = parseStatement(bobInline)
        assertEquals(2, inlineEntries.size)
        assertEquals(-100L, inlineEntries[0].amount)
        assertEquals("crunchyrollindi5181", inlineEntries[0].name)
        assertEquals(100L, inlineEntries[1].amount)
        assertEquals("CRA-627213598393", inlineEntries[1].ref)

        val atmSmsTime = java.text.SimpleDateFormat("dd-MM-yyyy HH:mm:ss", java.util.Locale.ENGLISH).parse("07-12-2026 14:43:21")!!.time
        val appTxs = listOf(
            Tx(1, entries[4].time, -4000L, "8612", ref = "872382260480", balance = 1522570L),
            Tx(2, atmSmsTime, -800000L, "8612", party = "ATM TID 6NVJJGPU01", ref = "", balance = 728870L)
        )
        val missing = notInApp(entries, appTxs)
        assertFalse(entries[4] in missing)
        assertTrue(entries[5] in missing)
        assertFalse(entries[7] in missing)

        val asTxs = entries.mapIndexed { idx, e -> Tx(idx + 1L, e.time, e.amount, e.account, e.name, e.ref, e.balance) }
        assertTrue(findGaps(asTxs).isEmpty())
    }

    @Test fun anyBankAtmCardAndReceiptPdfs() {
        val sbi = """
            STATE BANK OF INDIA
            Account No : 0000001234567890
            Statement Period : 01-10-2026 to 31-10-2026
            Txn Date Value Date Description Ref No Debit Credit Balance
            15-10-2026 15-10-2026 TO TRANSFER-UPI/DR/628491023456/ZOMATO 245.00 0.00 12,450.50
            16-10-2026 16-10-2026 BY TRANSFER-NEFT-SBIN0001234-ACME SALARY 000998877665 0.00 25,000.00 37,450.50
            17-10-2026 17-10-2026 ATM WDL-ATM CASH 441122 2,000.00 0.00 35,450.50
        """.trimIndent()
        val sbiEntries = parseStatement(sbi)
        assertEquals(3, sbiEntries.size)
        assertTrue(sbiEntries.all { it.account == "7890" })
        assertEquals(listOf(-24500L, 2500000L, -200000L), sbiEntries.map { it.amount })
        assertEquals("ACME SALARY", sbiEntries[1].name)
        assertEquals("ATM Cash", sbiEntries[2].name)
        assertEquals(3545050L, sbiEntries[2].balance)

        val reverseBank = """
            ICICI BANK STATEMENT
            Account No: XXXXXX4321
            17/10/2026 ATM CASH WDL 2,000.00 35,450.50
            16/10/2026 NEFT-00112233-FREELANCE CLIENT 25,000.00 37,450.50
            15/10/2026 POS PURCHASE APOLLO PHARMACY 245.00 12,450.50
        """.trimIndent()
        val revEntries = parseStatement(reverseBank)
        assertEquals(3, revEntries.size)
        assertEquals(listOf(-200000L, 2500000L, -24500L), revEntries.map { it.amount })
        assertEquals("4321", revEntries[0].account)

        val card = """
            HDFC CREDIT CARD STATEMENT
            Card No: XXXX XXXX XXXX 9876
            12/11/2026 SWIGGY BANGALORE 450.00
            14/11/2026 AMAZON PAY INDIA 1,299.00
            16/11/2026 PAYMENT RECEIVED THANK YOU 1,749.00 Cr
        """.trimIndent()
        val cardEntries = parseStatement(card)
        assertEquals(3, cardEntries.size)
        assertEquals(listOf(-45000L, -129900L, 174900L), cardEntries.map { it.amount })
        assertEquals("9876", cardEntries[0].account)

        val mini = """
            STATE BANK OF INDIA ATM MINI STATEMENT
            CARD: XXXXXXXX1234
            10/12/26 ATM WDL DR 2000.00
            11/12/26 POS PUR DR 350.00
            12/12/26 CASH DEPOSIT CR 500.00
            AVAIL BAL: RS 4150.00
        """.trimIndent()
        val miniEntries = parseStatement(mini)
        assertEquals(3, miniEntries.size)
        assertEquals(listOf(-200000L, -35000L, 50000L), miniEntries.map { it.amount })

        val atmSlip = """
            BANK OF BARODA
            ATM CASH WITHDRAWAL
            DATE: 07/12/2026  TIME: 14:43:21
            CARD NO: XXXXXXXXXXXX1238
            TXN NO: 2830
            AMOUNT: RS. 8,000.00
            AVAIL BAL: RS. 1,847.68
        """.trimIndent()
        val slip = parseStatement(atmSlip).single()
        assertEquals(-800000L, slip.amount)
        assertEquals("ATM Cash", slip.name)
        assertEquals("1238", slip.account)
        assertEquals(184768L, slip.balance)

        val invoice = """
            Tax Invoice
            Merchant: Apollo Pharmacy
            Date: 10 Dec 2026
            Subtotal: ₹400.00
            CGST: ₹25.00
            Total Paid: ₹450.00
            Txn ID: TXN99887766
        """.trimIndent()
        val inv = parseStatement(invoice).single()
        assertEquals(-45000L, inv.amount)
        assertEquals("Apollo Pharmacy", inv.name)
        assertEquals("TXN99887766", inv.ref)

        val otherUpi = """
            BHIM UPI History
            12 Dec 2026
            Paid to Metro Station
            UTR: 634712345678
            - ₹40.00
        """.trimIndent()
        val bhim = parseStatement(otherUpi).single()
        assertEquals(-4000L, bhim.amount)
        assertEquals("Metro Station", bhim.name)
        assertEquals("634712345678", bhim.ref)

        assertTrue(parseStatement("12-12-2026\nLecture at 10.00 AM\nChapter 1.00 Introduction\nPin 322230").isEmpty())
    }

    @Test fun autopilotHabitsForecastAndBriefing() {
        val cal = java.util.Calendar.getInstance()
        cal.set(2026, java.util.Calendar.DECEMBER, 10, 17, 15, 0)
        val now = cal.timeInMillis
        val day = 86_400_000L

        fun atDayHour(dom: Int, hr: Int, id: Long, amt: Long, party: String, note: String, cat: String, skip: Boolean = false): Tx {
            val c = java.util.Calendar.getInstance().apply {
                set(2026, java.util.Calendar.DECEMBER, dom, hr, 10, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            return Tx(id, c.timeInMillis, -amt, "8612", party = party, note = note, category = cat, skip = skip)
        }

        // 1. Learn exact shop+amount rule after 2 confirmations, then promote to party rule on 3rd similar amount
        val h1 = atDayHour(7, 17, 1, 2000L, "sharmatea@okicici", "chai", "Chai")
        val h2 = atDayHour(8, 17, 2, 2000L, "sharmatea@okicici", "chai", "Chai")
        val exactLearned = learnHabitRule(listOf(h1), emptyList(), h2)
        assertNotNull(exactLearned)
        assertEquals("Chai", exactLearned!!.category)
        assertEquals(2000L, exactLearned.amount)

        val h3 = atDayHour(9, 17, 3, 2500L, "sharmatea@okicici", "chai", "Chai")
        val bandLearned = learnHabitRule(listOf(h1, h2), listOf(exactLearned), h3)
        assertNotNull(bandLearned)
        assertNull(bandLearned!!.amount)
        assertEquals("sharmatea@okicici", bandLearned.party)

        // New payment of ₹25 at same shop auto-matches Chai; new ₹20 around 5 PM auto-matches Chai via time-of-day
        val incomingShop = atDayHour(10, 18, 4, 2500L, "sharmatea@okicici", "", "")
        assertEquals("chai" to "Chai", smartHabitMatch(listOf(h1, h2, h3), listOf(bandLearned), emptyMap(), incomingShop))

        val incomingTime = atDayHour(10, 17, 5, 2000L, "newtapri@ybl", "", "")
        val exactTimeHistory = listOf(
            atDayHour(5, 17, 11, 2000L, "a@ybl", "chai", "Chai"),
            atDayHour(6, 17, 12, 2000L, "b@ybl", "chai", "Chai"),
            atDayHour(8, 16, 13, 2000L, "c@ybl", "chai", "Chai"),
            atDayHour(9, 18, 14, 2000L, "d@ybl", "chai", "Chai")
        )
        assertEquals("chai" to "Chai", smartHabitMatch(exactTimeHistory, emptyList(), emptyMap(), incomingTime))

        // 2. Forgotten daily habit detection (seen 4 days, not logged yet today at 5:15 PM)
        val txsForHabit = listOf(
            atDayHour(2, 17, 20, 1500000L, "landlord@sbi", "Rent", "Bill", skip = true),
            atDayHour(4, 17, 21, 2000L, "sharmatea@okicici", "chai", "Chai"),
            atDayHour(5, 17, 22, 2000L, "sharmatea@okicici", "chai", "Chai"),
            atDayHour(6, 17, 23, 2000L, "sharmatea@okicici", "chai", "Chai"),
            atDayHour(8, 17, 24, 2000L, "sharmatea@okicici", "chai", "Chai"),
            atDayHour(9, 22, 25, 25000L, "zomato@ybl", "Dinner", "Food")
        )
        val forgotten = detectForgottenHabits(txsForHabit, now)
        assertEquals(1, forgotten.size)
        assertEquals("Chai", forgotten[0].category)
        assertEquals(2000L, forgotten[0].amount)

        // 3. Smart forecast excludes one-off Rent from daily multiplier & tracks time buckets
        val f = smartMonthForecast(txsForHabit, emptyMap(), budget = 500000L, now = now)
        assertEquals(33000L, f.spentSoFar) // skips skip=true Rent
        assertTrue(f.projectedMonthEnd in 33000L..250000L)

        val limits = mapOf("Chai" to Limit(5000L, "1M"), "Food" to Limit(20000L, "1M"))
        val report = buildAutopilotReport(txsForHabit, mapOf("sharmatea@okicici" to "Sharma Chai"), listOf(bandLearned), 500000L, limits, now)
        assertEquals("night", report.timeBuckets.maxByOrNull { it.amount }?.id)
        assertEquals("evening", report.timeBuckets.maxByOrNull { it.count }?.id)
        assertEquals(8000L, report.timeBuckets.first { it.id == "evening" }.amount)
        val brief = formatAgentBrief(report, "10 Dec 2026")
        assertTrue(brief.contains("GULLAK AUTOPILOT BRIEF"))
        assertTrue(brief.contains("Evening"))
        assertTrue(brief.contains("Chai"))
    }

    @Test fun pocketAllocationShiftingAndCyclePace() {
        val c = java.util.Calendar.getInstance()
        c.set(2026, java.util.Calendar.DECEMBER, 10, 12, 0, 0)
        val now = c.timeInMillis
        val day = 86_400_000L

        val history = listOf(
            Tx(1, now - 6 * day, -2000L, "8612", note = "chai", category = "Chai"),
            Tx(2, now - 5 * day, -2000L, "8612", note = "chai", category = "Chai"),
            Tx(3, now - 4 * day, -6000L, "8612", note = "khana", category = "Food"),
            Tx(4, now - 3 * day, -5000L, "8612", note = "nashta", category = "Nashta"),
            Tx(5, now - 2 * day, -2000L, "8612", note = "chai", category = "Chai"),
            Tx(6, now - 20 * day, -20000L, "8612", note = "petrol", category = "Petrol") // rare 1x
        )
        val rares = detectRareCategories(history, Store.builtIn, now)
        assertTrue("Petrol" in rares)

        // ₹500 arrived -> allocate across 10 days, keeping Petrol allocation small
        val plan = allocatePocketPlan(50_000L, 0L, 10, history, Store.builtIn, rares, now)
        assertEquals(5_000L, plan.dailySafe) // ₹50/day
        assertEquals(50_000L, plan.allocations.sumOf { it.allocated })
        val petrolAlloc = plan.allocations.firstOrNull { it.category == "Petrol" }?.allocated ?: 0L
        val chaiAlloc = plan.allocations.first { it.category == "Chai" }.allocated
        assertTrue(petrolAlloc < chaiAlloc)

        // Shift ₹50 from Shopping/Petrol to Food when Food spikes
        val initialLimits = mapOf("Petrol" to Limit(10_000L, "1W"), "Food" to Limit(20_000L, "1W"))
        val shifted = shiftCategoryBudget(initialLimits, "Petrol", "Food", 5_000L)
        assertEquals(5_000L, shifted["Petrol"]!!.amount)
        assertEquals(25_000L, shifted["Food"]!!.amount)

        // Suggest shifts when Food crossed limit while Petrol untouched
        val currentMonthTxs = listOf(
            Tx(10, now - 1 * day, -22_000L, "8612", note = "lunch", category = "Food")
        )
        val shifts = suggestBudgetShifts(currentMonthTxs, initialLimits, now)
        assertTrue(shifts.any { it.fromCategory == "Petrol" && it.toCategory == "Food" })

        // Dynamic daily pace adjusts when yesterday spent less than ₹50
        val cycleTxs = listOf(
            Tx(20, now - day, -3_000L, "8612", note = "chai", category = "Chai"), // spent ₹30 on Day 1
            Tx(21, now, -1_000L, "8612", note = "chai", category = "Chai")        // spent ₹10 today (Day 2)
        )
        val pace = cycleDailyPace(cycleTxs, 50_000L, now - day, 10, now)
        assertEquals(2, pace.dayNumber)
        assertEquals((50_000L - 3_000L) / 9, pace.dailyLimitToday) // ₹52.22/day left for remaining 9 days
        assertEquals(pace.dailyLimitToday - 1_000L, pace.leftToday)

        // Fresh deposit detection (₹500 credit)
        val depTx = Tx(30, now, 50_000L, "8612", party = "Dad", category = "Income")
        assertEquals(30L, detectFreshDeposit(listOf(depTx), now - 3600_000L, 0L, now)?.id)
        assertNull(detectFreshDeposit(listOf(depTx), now - 3600_000L, 30L, now))
    }

    private val bobMini = """
        Balance for Savings Account ending
        with 8612 is
        Available Balance: ₹ 95.71/-
        Effective Balance: ₹ 95.71/-
        Lien Amount: ₹ 0.00/-
        Recent Transactions are as follows :
        1. ₹ 28.00 Credited for
        , UPI/793099434528/18:13:57/UPI/7413913352 2026-
        12-13
        2. ₹ 25.00 Debited for
        , UPI/331560671138/14:36:38/UPI/parkplus.p 2026-12-
        13
        3. ₹ 1240.00 Debited for
        , UPI/452329884683/14:21:25/UPI/8058274945 2026-
        12-13
        4. ₹ 580.51 Credited for
        , UPI/116728353345/13:30:18/UPI/9783070631 2026-12-
        13
        5. ₹ 150.00 Credited for
        , UPI/138377094682/13:12:21/UPI/8058274945 2026-
        12-13
    """.trimIndent()

    @Test fun bobMiniStatementFromScreenshot() {
        assertTrue(looksLikeMiniStatement(bobMini))
        val e = parseStatement(bobMini)
        assertEquals(5, e.size)
        assertEquals(listOf(2800L, -2500L, -124000L, 58051L, 15000L), e.map { it.amount })
        assertEquals("793099434528", e[0].ref)
        assertEquals("7413913352", e[0].name)
        assertEquals("parkplus.p", e[1].name)
        assertEquals("8612", e[0].account)
        // बाक़ी balance ऊपर से पीछे की ओर निकलता है
        assertEquals(9571L, e[0].balance)
        assertEquals(9571L - 2800L, e[1].balance)
        assertEquals(9571L - 2800L + 2500L, e[2].balance)
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = e[0].time }
        assertEquals(18, cal.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(13, cal.get(java.util.Calendar.DAY_OF_MONTH))
        assertTrue(e.zipWithNext().all { (a, b) -> a.time > b.time })
    }

    @Test fun miniStatementWithOcrNoise() {
        // OCR ने ₹ को "T" या "?" पढ़ा और लाइन अलग तरह तोड़ीं
        val ocr = "Available Balance: T 95.71/-\n1. T 28.00 Credited for , UPI/793099434528/18:13:57/UPI/7413913352 2026-12-13 2. ? 25.00 Debited for , UPI/331560671138/14:36:38/UPI/parkplus.p 2026-12-13"
        val e = parseStatement(ocr)
        assertEquals(listOf(2800L, -2500L), e.map { it.amount })
        assertEquals(9571L, e[0].balance)
    }

    @Test fun miniStatementMergesWithSmsByRef() {
        val e = parseStatement(bobMini)
        val sms = Tx(1, e[0].time, 2800, "8612", "7413913352", "793099434528", 9571)
        val missing = notInApp(e, listOf(sms))
        assertEquals(4, missing.size)
        assertFalse(missing.any { it.ref == "793099434528" })
    }

    @Test fun moreAppAlerts() {
        assertEquals(15000L to "Rahul Sharma", parseAppAlert("Rahul Sharma paid you \u20b9150"))
        assertEquals(2800L to "Money received", parseAppAlert("Payment of \u20b928 received"))
        assertEquals(2800L to "Money received", parseAppAlert("\u20b928.00 credited to your account"))
        assertEquals(-2500L to "parkplus", parseAppAlert("Payment of \u20b925 to parkplus successful"))
        assertEquals(-2500L to "Payment", parseAppAlert("You paid \u20b925"))
        assertEquals(2800L to "Papa", parseAppAlert("Payment\nPapa has sent you \u20b928"))
        assertNull(parseAppAlert("Rahul requested \u20b9150 from you"))
        assertNull(parseAppAlert("Payment of \u20b9150 failed"))
        assertNull(parseAppAlert("Win \u20b9500 cashback, offer ends today"))
    }
}
