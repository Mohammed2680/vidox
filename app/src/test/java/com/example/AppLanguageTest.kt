package com.example

import com.example.data.local.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AppLanguageTest {
    @Test
    fun systemLanguageFollowsDeviceAndManualArabicEnglishChoicesOverride() {
        assertEquals(AppLanguage.ARABIC, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("ar-SA")))
        assertEquals(AppLanguage.ARABIC, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("ar")))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("en-US")))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.SYSTEM.resolve(Locale.forLanguageTag("fr-FR")))
        assertEquals(AppLanguage.ARABIC, AppLanguage.ARABIC.resolve(Locale.forLanguageTag("en-US")))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.ENGLISH.resolve(Locale.forLanguageTag("ar-SA")))
    }
}
