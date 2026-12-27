package com.mbazed.budgify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategorizerTest {
    @Test fun cleansGatewayAndUppercaseMerchantNames() {
        assertEquals("Zomato", cleanMerchantDisplayName("Eternal Limited"))
        assertEquals("Zomato", cleanMerchantDisplayName("ZOMATO - PD"))
        assertEquals("District Dining", cleanMerchantDisplayName("DISTRICT DINING RZP"))
        assertEquals("BigBasket", cleanMerchantDisplayName("Innovative Retail Conc"))
        assertEquals("Blinkit", cleanMerchantDisplayName("Blink Commerce Pvt Ltd"))
        assertEquals("BookMyShow", cleanMerchantDisplayName("BIGTREEENTERTAINMENT"))
        assertEquals("BookMyShow", cleanMerchantDisplayName("PAYBOOKMYSHOW"))
        assertEquals("Indian Railways", cleanMerchantDisplayName("IIL*Indian Railways Servi"))
        assertEquals("EaseMyTrip", cleanMerchantDisplayName("Cas*easy Trip Planners"))
        assertEquals("Flipkart", cleanMerchantDisplayName("FlipkartInterne"))
        assertEquals("IKEA", cleanMerchantDisplayName("Ikea India Pvt Ltd, Hyderabad"))
        assertEquals("Sulu Cafe", cleanMerchantDisplayName("SULU CAF"))
        assertEquals("Talk At Tea", cleanMerchantDisplayName("TALK AT TEA"))
    }

    @Test fun classifiesRealCorpusExpensesIntoAccurateCategories() {
        assertEquals("Food", inferExpenseCategory("Swiggy Instamart"))
        assertEquals("Food", inferExpenseCategory("Zomato"))
        assertEquals("Food", inferExpenseCategory("Talk At Tea"))
        assertEquals("Food", inferExpenseCategory("Sulu Cafe"))
        assertEquals("Food", inferExpenseCategory("Snackery Ventures"))
        assertEquals("Food", inferExpenseCategory("Khadeeja Catering"))
        assertEquals("Food", inferExpenseCategory("Blinkit"))
        assertEquals("Food", inferExpenseCategory("BigBasket"))

        assertEquals("Travel", inferExpenseCategory("Uber"))
        assertEquals("Travel", inferExpenseCategory("Indian Railways"))
        assertEquals("Travel", inferExpenseCategory("EaseMyTrip"))
        assertEquals("Travel", inferExpenseCategory("S R Fuels"))
        assertEquals("Travel", inferExpenseCategory("AbhiBus"))

        assertEquals("Shopping", inferExpenseCategory("Flipkart"))
        assertEquals("Shopping", inferExpenseCategory("Amazon"))
        assertEquals("Shopping", inferExpenseCategory("IKEA"))
        assertEquals("Shopping", inferExpenseCategory("Nykaa"))
        assertEquals("Shopping", inferExpenseCategory("Pothys"))

        assertEquals("Entertainment", inferExpenseCategory("BookMyShow"))
        assertEquals("Entertainment", inferExpenseCategory("Cinepolis"))
        assertEquals("Entertainment", inferExpenseCategory("PVR Cinemas"))

        assertEquals("Bills", inferExpenseCategory("Google Play"))
        assertEquals("Bills", inferExpenseCategory("Adobe"))
        assertEquals("Bills", inferExpenseCategory("CRED"))
        assertEquals("Bills", inferExpenseCategory("SBI Card Bill"))
        assertEquals("Bills", inferExpenseCategory("BIL*BPAY*1234"))

        assertEquals("Health", inferExpenseCategory("Transasia"))
        assertEquals("Health", inferExpenseCategory("Apollo Pharmacy"))
        assertEquals("Health", inferExpenseCategory("Freak Beauty Clinic"))
        assertEquals("Travel", inferExpenseCategory("Coco Vytilla, Cochin", "Tank's full! Rs. 1,100.00 spent at Coco Vytilla, Cochin"))
        assertEquals("Food", inferExpenseCategory("VanauraOrganics"))
        assertEquals("Card Bill Payment", cleanMerchantDisplayName("BIL*INFT*FLP5"))
        assertEquals("CRED", cleanMerchantDisplayName("Dreamplug Technologies"))
        assertEquals("Zudio", cleanMerchantDisplayName("Zudio A Unit Of Trent"))
        assertEquals("Shopping", inferExpenseCategory("Zudio"))
        assertEquals("BookMyShow", cleanMerchantDisplayName("Big Tree Entertainment PR"))
        assertEquals("BookMyShow", cleanMerchantDisplayName("Book MY Show Smart G"))
        assertEquals("Entertainment", inferExpenseCategory("BookMyShow"))
        assertEquals("Ticketnew", cleanMerchantDisplayName("Orbgen Technologies"))
        assertEquals("Entertainment", inferExpenseCategory("Ticketnew"))
        assertEquals("Wonderla", cleanMerchantDisplayName("Wonderlaholidayslimi"))
        assertEquals("Entertainment", inferExpenseCategory("Wonderla"))
        assertEquals("Entertainment", inferExpenseCategory("Codashop"))
        assertEquals("EaseMyTrip", cleanMerchantDisplayName("EasyTripPlannersLim"))
        assertEquals("Food", inferExpenseCategory(cleanMerchantDisplayName("Zepto Marketplace Private")))
    }

    @Test fun detectsMerchantAndBankBrandsForIconography() {
        assertEquals(MerchantBrand.GROCERY, detectMerchantBrand("Swiggy Instamart"))
        assertEquals(MerchantBrand.FOOD_DELIVERY, detectMerchantBrand("Zomato"))
        assertEquals(MerchantBrand.CAFE_TEA, detectMerchantBrand("Talk At Tea"))
        assertEquals(MerchantBrand.CAB_RIDE, detectMerchantBrand("Uber"))
        assertEquals(MerchantBrand.RAIL_TRANSIT, detectMerchantBrand("Indian Railways"))
        assertEquals(MerchantBrand.FUEL, detectMerchantBrand("S R Fuels"))
        assertEquals(MerchantBrand.CINEMA_EVENT, detectMerchantBrand("BookMyShow"))
        assertEquals(MerchantBrand.DIGITAL_APP, detectMerchantBrand("Google Play"))

        assertEquals(BankBrand.HDFC, detectBankBrand("HDFCBK UPI"))
        assertEquals(BankBrand.ICICI, detectBankBrand("ICICIT card payment"))
        assertEquals(BankBrand.AXIS, detectBankBrand("AXISBK card balance transfer"))
        assertEquals(BankBrand.BOB, detectBankBrand("BOBONE refund"))
        assertEquals(BankBrand.SLICE, detectBankBrand("SLCBNK UPI"))
        assertNull(detectBankBrand("Talk At Tea"))
    }

    @Test fun classifiesNewRecurringOtherExpensesCleanly() {
        assertEquals("BookMyShow", cleanMerchantDisplayName("Bookmyshowsmartg"))
        assertEquals("Entertainment", inferExpenseCategory("Bookmyshowsmartg"))
        assertEquals("Flipkart", cleanMerchantDisplayName("Flipkartpayments"))
        assertEquals("Shopping", inferExpenseCategory("Flipkartpayments"))
        assertEquals("MediBuddy", cleanMerchantDisplayName("Medibuddy Phasorz Tec"))
        assertEquals("Health", inferExpenseCategory("Medibuddy Phasorz Tec"))
        assertEquals("Bills", inferExpenseCategory("SERVARICA* SERVARICA.C"))
        assertEquals("Bills", inferExpenseCategory("Google"))
        assertEquals("Bills", inferExpenseCategory("Gst"))
    }

    @Test fun classifiesBroadIndianUpiAndCardMerchants() {
        assertEquals("DMart", cleanMerchantDisplayName("Avenue Supermarts Ltd"))
        assertEquals("Food", inferExpenseCategory("DMart"))
        assertEquals("Food", inferExpenseCategory(cleanMerchantDisplayName("Tata Starbucks Pvt Ltd")))
        assertEquals("Food", inferExpenseCategory("Country Delight"))
        assertEquals("Food", inferExpenseCategory("Licious Fresh"))

        assertEquals("Rapido", cleanMerchantDisplayName("Roppen Transportation"))
        assertEquals("Travel", inferExpenseCategory("Rapido"))
        assertEquals("IndiGo", cleanMerchantDisplayName("InterGlobe Aviation Ltd"))
        assertEquals("Travel", inferExpenseCategory("IndiGo"))
        assertEquals("Travel", inferExpenseCategory("DMRC Metro"))
        assertEquals("Travel", inferExpenseCategory("OYO Rooms"))

        assertEquals("AJIO", cleanMerchantDisplayName("AJIO Reliance Retail"))
        assertEquals("Shopping", inferExpenseCategory("AJIO"))
        assertEquals("Meesho", cleanMerchantDisplayName("Fashnear Technologies"))
        assertEquals("Shopping", inferExpenseCategory("Meesho"))
        assertEquals("Shopping", inferExpenseCategory("Lenskart"))
        assertEquals("Shopping", inferExpenseCategory("Decathlon"))

        assertEquals("Bills", inferExpenseCategory("NoBroker Rent"))
        assertEquals("Bills", inferExpenseCategory("Urban Company"))
        assertEquals("Bills", inferExpenseCategory("Zerodha Coin"))
        assertEquals("Bills", inferExpenseCategory("BESCOM Electricity"))
        assertEquals("Bills", inferExpenseCategory("CheQ"))

        assertEquals("Entertainment", inferExpenseCategory("Playo Turf"))
        assertEquals("Entertainment", inferExpenseCategory("JioHotstar"))
        assertEquals("Health", inferExpenseCategory("cult.fit"))
        assertEquals("Health", inferExpenseCategory("Dr Lal PathLabs"))
    }
}
