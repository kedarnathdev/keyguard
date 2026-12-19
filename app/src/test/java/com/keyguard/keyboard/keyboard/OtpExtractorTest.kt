package com.keyguard.keyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The two messages that actually arrived on his phone, plus the numbers that
 * must never be mistaken for a code.
 */
class OtpExtractorTest {

    /** ZEE5, 18 Dec 2:07 pm: four digits, glued to a domain, repeated later. */
    private val zee5 = "Your OTP is: 5675.@www.zee5.com 5675 - ZEE5"

    /** Jio, 18 Dec 1:58 pm: six digits leading, hyphenated phrase, hashtag repeat. */
    private val jio = "902591 is your One time pass-word (OTP) to sign-in to your account " +
        "on www.jio.com. Please enter the OTP to proceed. @www.jio.com #902591"

    @Test
    fun theZee5Message() {
        assertEquals("5675", OtpExtractor.extract(zee5))
        assertEquals("5675", OtpExtractor.extract(zee5, "VA-ZEEOTT-S"))
    }

    @Test
    fun theJioMessage() {
        assertEquals("902591", OtpExtractor.extract(jio))
        assertEquals("902591", OtpExtractor.extract(jio, "JK-JIONET-S"))
    }

    @Test
    fun theCodeIsTheOneWithTheKeywordBesideIt() {
        assertEquals("4821", OtpExtractor.extract("Your verification code is 4821"))
        assertEquals("123456", OtpExtractor.extract("123456 is your OTP for Acme"))
        assertEquals("998877", OtpExtractor.extract("Rs 4500 debited, use code 998877"))
        assertEquals("G-837221", OtpExtractor.extract("G-837221 is your Google verification code"))
    }

    @Test
    fun numbersThatAreNotCodes() {
        assertNull(OtpExtractor.extract("Your order 4821 has shipped"))
        assertNull(OtpExtractor.extract("Rs 4500 debited from your account"))
        assertNull(OtpExtractor.extract("Meeting at 1030 tomorrow"))
        assertNull(OtpExtractor.extract("Call me on 9876543210"))
        assertNull(OtpExtractor.extract("Your appointment is on 12/02/2026"))
        assertNull(OtpExtractor.extract("Use coupon FLAT30 for 20% off"))
        assertNull(OtpExtractor.extract("Ticket #778899 confirmed for tonight"))
    }

    @Test
    fun aCouponCodeIsNotAOneTimeCode() {
        // "code" alone is weak language, and a coupon word nearby sinks it.
        assertNull(OtpExtractor.extract("Use coupon code SAVE20 at checkout"))
    }

    @Test
    fun arabicIndicDigitsAreRead() {
        assertEquals("5675", OtpExtractor.extract("Your OTP is \u0665\u0666\u0667\u0665"))
    }
}
