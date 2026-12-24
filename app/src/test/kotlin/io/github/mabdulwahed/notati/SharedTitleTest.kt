package io.github.mabdulwahed.notati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedTitleTest {
    @Test fun `names that say something`() {
        val pdf = "application/pdf"
        assertEquals("عقد الإيجار", nameOfFile("عقد الإيجار.pdf", pdf))
        assertEquals("02 241226 PI XORA", nameOfFile("02 241226  PI  XORA.pdf", pdf))
        assertEquals("20451", nameOfFile("20451.pdf", pdf))
        assertEquals("رحلة العلا", nameOfFile("رحلة العلا.jpg", "image/jpeg"))
        for (name in listOf("IMG-20261225-WA0003.jpg", "20261225_003512.jpg", "Screenshot_20261225.png", "WhatsApp Image 2026-12-25 at 12.38.11 AM.jpeg")) assertNull(name, nameOfFile(name, "image/jpeg"))
        for (name in listOf("DOC-20261225-WA0003.pdf", "3f2b8c1e-9d4a-4b6f-8a21-0c5d7e9f1a2b.pdf", "file", "")) assertNull(name, nameOfFile(name, pdf))
        assertNull(nameOfFile("PTT-20261225-WA0001.opus", "audio/ogg"))
    }

    @Test fun `the title of shared files`() {
        assertEquals("عقد الإيجار · واتساب", titleOfFiles(listOf("عقد الإيجار"), "واتساب", "25 ديسمبر"))
        assertEquals("عقد الإيجار", titleOfFiles(listOf("عقد الإيجار"), null, "25 ديسمبر"))
        assertEquals("واتساب · 25 ديسمبر", titleOfFiles(listOf(null), "واتساب", "25 ديسمبر"))
        assertEquals("several", "واتساب · 25 ديسمبر", titleOfFiles(listOf("أ", "ب"), "واتساب", "25 ديسمبر"))
        assertEquals("", titleOfFiles(listOf(null), null, "25 ديسمبر"))
    }
}
