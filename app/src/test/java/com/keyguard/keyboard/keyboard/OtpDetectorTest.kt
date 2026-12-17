package com.keyguard.keyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Finding the code in a notification, and - the harder half - finding nothing
 * in the messages that are not codes.
 */
class OtpDetectorTest {

    @Test
    fun aSixDigitCodeAfterTheWordOtp() {
        assertEquals("123456", OtpDetector.extract("123456 is your OTP for Acme Bank"))
    }

    @Test
    fun aCodeAtTheEndOfTheMessage() {
        assertEquals("4821", OtpDetector.extract("Your verification code is 4821"))
    }

    @Test
    fun aCodeInTheMiddle() {
        assertEquals("837221", OtpDetector.extract("G-837221 is your Google verification code"))
    }

    @Test
    fun aCodeSplitByASpace() {
        assertEquals("837221", OtpDetector.extract("Use 837 221 as your login code"))
    }

    @Test
    fun theDurationIsNotTheCode() {
        assertEquals("445566", OtpDetector.extract("Your OTP expires in 10 mins: 445566"))
    }

    @Test
    fun theAmountIsNotTheCode() {
        assertEquals("552211", OtpDetector.extract("Rs 4500 debited. Use OTP 552211 to confirm"))
    }

    @Test
    fun aDeliveryMessageIsNotACode() {
        assertNull(OtpDetector.extract("Your order 4821 has shipped"))
    }

    @Test
    fun aDebitMessageWithNoCodeIsNotACode() {
        assertNull(OtpDetector.extract("Rs 4500 debited from a/c XX1234 on 17-12"))
    }

    @Test
    fun aPromoCodeIsNotAOneTimeCode() {
        assertNull(OtpDetector.extract("You have 20% off today, use code SAVE20 at checkout"))
    }

    @Test
    fun aLongNumberIsNotACode() {
        assertNull(OtpDetector.extract("Call us on 9876543210 about your verification"))
    }

    @Test
    fun aPhoneNumberIsNotACode() {
        assertNull(OtpDetector.extract("Your OTP was requested from 9876543210"))
    }

    @Test
    fun nothingToFindInEmptyText() {
        assertNull(OtpDetector.extract(null))
        assertNull(OtpDetector.extract(""))
        assertNull(OtpDetector.extract("   "))
    }

    @Test
    fun aCodeOnItsOwnLooksLikeACode() {
        assertTrue(OtpDetector.looksLikeCode("123456"))
        assertTrue(OtpDetector.looksLikeCode(" 4821 "))
        assertFalse(OtpDetector.looksLikeCode("hello"))
        assertFalse(OtpDetector.looksLikeCode("12"))
        assertFalse(OtpDetector.looksLikeCode(null))
    }
}
