package com.smarttranslator.pro

import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.ocr.OcrScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test
    fun atLeast30Languages_includingGreek() {
        assertTrue("languages=${Languages.all.size}", Languages.all.size >= 30)
        assertTrue("el" in Languages.all)
        assertTrue("en" in Languages.all)
    }

    @Test
    fun normalize() {
        assertEquals("he", Languages.normalize("iw"))
        assertEquals("zh", Languages.normalize("zh-Latn"))
        assertEquals("el", Languages.normalize("EL"))
        assertEquals("pt", Languages.normalize("pt_BR"))
        assertNull(Languages.normalize("und"))
        assertNull(Languages.normalize(null))
        assertNull(Languages.normalize("xx"))
    }

    @Test
    fun ocrScriptSelection() {
        assertEquals(OcrScript.Tesseract("ell"), OcrScript.forLanguage("el"))
        assertEquals(OcrScript.Tesseract("rus"), OcrScript.forLanguage("ru"))
        assertEquals(OcrScript.Chinese, OcrScript.forLanguage("zh"))
        assertEquals(OcrScript.Devanagari, OcrScript.forLanguage("hi"))
        assertEquals(OcrScript.Latin, OcrScript.forLanguage("de"))
    }

    @Test
    fun everyNonLatinLanguageHasAnOcrEngine() {
        val nonLatin = listOf("ar", "be", "bg", "bn", "el", "fa", "gu", "he", "hi", "ja", "ka", "kn", "ko", "mk", "mr", "ru", "ta", "te", "th", "uk", "ur", "zh")
        nonLatin.forEach { assertTrue("$it uses Latin OCR", OcrScript.forLanguage(it) != OcrScript.Latin) }
    }
}
