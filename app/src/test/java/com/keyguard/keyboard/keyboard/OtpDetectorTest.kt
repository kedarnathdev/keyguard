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
        // Google's code is the whole token: typing only the digits fails, so
        // the letters stay part of what is offered.
        assertEquals("G-837221", OtpDetector.extract("G-837221 is your Google verification code"))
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
    fun theRealJioMessageThatWasMissed() {
        // The exact text of the notification that did not produce a chip:
        // hyphenated "pass-word", the code twice, and an @www.jio.com #168197
        // fragment at the end.
        val text = "168197 is your One time pass-word (OTP) to sign-in to your account " +
            "on www.jio.com. Please enter the OTP to proceed. @www.jio.com #168197"
        assertEquals("168197", OtpDetector.extract(text))
    }

    @Test
    fun aHyphenatedKeywordStillCounts() {
        assertEquals("554433", OtpDetector.extract("554433 is your one-time pass-word"))
        // "pass word" split by a space is the same phrase, and a carrier that
        // writes it that way is still talking about a password. A message with
        // no code wording at all is left alone, which is the rule that matters.
        assertEquals("554433", OtpDetector.extract("Use 554433 to sign in, it is your pass word"))
        assertNull(OtpDetector.extract("Use 554433 to sign in"))
    }

    @Test
    fun theJioMessageThatArrivedOnHisPhone() {
        // Word for word from the notification at 12:45, including the title the
        // Messages app put above it and the code repeated at the end.
        val body = "921613 is your One time pass-word (OTP) to sign-in to your account " +
            "on www.jio.com. Please enter the OTP to proceed. @www.jio.com #921613"
        assertEquals("921613", OtpDetector.extract(body))
        assertEquals("921613", OtpDetector.extract("JX-JIONET-S $body"))
    }

    @Test
    fun hisJioMessageWithTheHyphenatedPhrase() {
        // The message that got through the listener and was thrown away: the
        // code leads, the phrase is hyphenated, and the code repeats as a
        // hashtag at the end.
        val body = "902591 is your One time pass-word (OTP) to sign-in to your account " +
            "on www.jio.com. Please enter the OTP to proceed. @www.jio.com #902591"
        assertEquals("902591", OtpDetector.extract(body))
        assertEquals("902591", OtpDetector.extract("JK-JIONET-S $body"))
    }

    @Test
    fun theHyphenatedSpellingsOfThePhraseCount() {
        assertEquals("482913", OtpDetector.extract("Your one-time pass-word is 482913"))
        assertEquals("482913", OtpDetector.extract("Your one time password is 482913"))
        assertEquals("482913", OtpDetector.extract("Your pass word is 482913"))
        assertEquals("553311", OtpDetector.extract("Use pass code 553311 to sign in"))
        assertEquals("553311", OtpDetector.extract("Use your verification-code 553311"))
    }

    @Test
    fun anExplicitHashtagCodeWinsOverAnotherNumber() {
        assertEquals(
            "445566",
            OtpDetector.extract("Your OTP: enter 112233, or use #445566 to continue")
        )
    }

    @Test
    fun aHashtagNumberAloneIsNotACode() {
        // An order confirmation writes a hashtag too. A hashtag only counts
        // when the message is talking about a code.
        assertNull(OtpDetector.extract("Your order #4821 is on the way"))
        assertNull(OtpDetector.extract("Ticket #778899 confirmed for tonight"))
    }

    @Test
    fun aNumberWithNoCodeWordingIsNotACode() {
        assertNull(OtpDetector.extract("Your order 4821 has shipped"))
        assertNull(OtpDetector.extract("Rs 4500 debited from your account"))
        assertNull(OtpDetector.extract("Meeting at 1030 tomorrow"))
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
