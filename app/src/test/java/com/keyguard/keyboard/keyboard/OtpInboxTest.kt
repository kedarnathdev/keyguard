package com.keyguard.keyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The code the keyboard holds, and when it lets go of it. */
class OtpInboxTest {

    @Before
    fun setUp() {
        OtpInbox.clear()
    }

    @Test
    fun anOfferedCodeIsAvailable() {
        assertTrue(OtpInbox.offer("123456", "Messages", now = 1_000L))
        assertEquals("123456", OtpInbox.peek(now = 1_000L)?.value)
        assertEquals("Messages", OtpInbox.peek(now = 1_000L)?.source)
    }

    @Test
    fun aCodeExpiresAfterFiveMinutes() {
        OtpInbox.offer("123456", "Messages", now = 1_000L)
        assertNull(OtpInbox.peek(now = 1_000L + OtpInbox.TTL_MILLIS + 1))
    }

    @Test
    fun theSameCodeIsNotOfferedTwice() {
        assertTrue(OtpInbox.offer("123456", "Messages", now = 1_000L))
        assertFalse(OtpInbox.offer("123456", "Messages", now = 2_000L))
    }

    @Test
    fun clearingForgetsTheCode() {
        OtpInbox.offer("123456", "Messages", now = 1_000L)
        OtpInbox.clear()
        assertNull(OtpInbox.peek(now = 1_000L))
    }

    @Test
    fun theHeldCodeIsRecognisedSoItNeverReachesTheClipboardHistory() {
        OtpInbox.offer("778899", "Messages", now = 1_000L)
        assertTrue(OtpInbox.isHeldCode("778899"))
        assertTrue(OtpInbox.isHeldCode(" 778899 "))
        assertFalse(OtpInbox.isHeldCode("something else"))
        assertFalse(OtpInbox.isHeldCode(null))
    }

    @Test
    fun aListenerHearsAboutANewCode() {
        var calls = 0
        val listener: () -> Unit = { calls++ }
        OtpInbox.addListener(listener)
        try {
            OtpInbox.offer("123456", "Messages", now = 1_000L)
            OtpInbox.clear()
        } finally {
            OtpInbox.removeListener(listener)
        }
        assertEquals(2, calls)
    }

    @Test
    fun somethingTooShortIsNotACode() {
        assertFalse(OtpInbox.offer("12", "Messages", now = 1_000L))
        assertNull(OtpInbox.peek(now = 1_000L))
    }
}
