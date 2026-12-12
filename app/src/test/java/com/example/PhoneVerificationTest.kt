package com.example

import com.example.security.PhoneVerificationService
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneVerificationTest {

    @Test
    fun `formatE164Phone normalizes local numbers with leading zero and country dial code`() {
        assertEquals("+2348012345678", PhoneVerificationService.formatE164Phone("+234", "0801 234 5678"))
        assertEquals("+2348012345678", PhoneVerificationService.formatE164Phone("+234", "8012345678"))
        assertEquals("+14155552671", PhoneVerificationService.formatE164Phone("+1", "(415) 555-2671"))
        assertEquals("+447911123456", PhoneVerificationService.formatE164Phone("+44", "+44 7911 123456"))
        assertEquals("+2348012345678", PhoneVerificationService.formatE164Phone("+1", "002348012345678"))
        assertEquals("+77012345678", PhoneVerificationService.formatE164Phone("+7", "7012345678"))
        assertEquals("+2342341234567", PhoneVerificationService.formatE164Phone("+234", "02341234567"))
        assertEquals("", PhoneVerificationService.formatE164Phone("+234", "12345"))
    }

    @Test
    fun `maskPhoneNumber obscures middle digits cleanly`() {
        assertEquals("+234 •••• 5678", PhoneVerificationService.maskPhoneNumber("+2348012345678"))
    }
}
