package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppearanceDraftTest {
    @Test fun customizingKeepsPresetAndArtworkIndependent() {
        val preset = AppearanceDraft("mihrab", "mihrab", "solid").pickPreset("ember", "theme")
        assertTrue(preset.matchesPreset("dunes"))
        val edited = preset.pickTheme("forest", "dunes")
        assertEquals(AppearanceDraft("ember", "forest", "dunes"), edited)
        assertFalse(edited.matchesPreset("dunes"))
        assertEquals(AppearanceDraft("ember", "forest", "solid"), edited.pickBackground("solid"))
        assertEquals(AppearanceDraft("ember", "ember", "dunes"), edited.pickPreset("ember", "dunes"))
    }

    @Test fun phoneBackgroundFollowsThePresetAndPreservesPlain() {
        assertEquals("dunes", PhoneBackground.resolve("theme", "dunes", "miqat_signature"))
        assertEquals("plain", PhoneBackground.resolve("theme", "solid", "miqat_signature"))
        assertEquals("solid", PhoneBackground.paletteScene("plain"))
        assertEquals("dunes", PhoneBackground.paletteScene("dunes"))
        assertEquals("miqat_signature", PhoneBackground.resolve("theme", null, "miqat_signature"))
        assertEquals("plain", PhoneBackground.resolve("plain", "dunes", "miqat_signature"))
    }

    @Test fun phonePresetUsesAnActiveBackgroundChoice() {
        val default = "miqat_signature"
        assertEquals("dunes", PhoneBackground.presetChoice("dunes", arrayOf(default, "theme", "dunes"), default))
        assertEquals("theme", PhoneBackground.presetChoice("dunes", arrayOf(default, "theme"), default))
        assertEquals(default, PhoneBackground.presetChoice("dunes", arrayOf("plain", default), default))
    }

    @Test fun phoneThemeMigrationKeepsUnchangedArtworkAfterPresetRetirement() {
        val saved = AppearanceDraft("ember", "ember", "dunes")
        val migrated = saved.copy(background = "plain")
        assertEquals("theme", PhoneBackground.migratedThemeBackground(saved, migrated, "dunes"))
        assertEquals("theme", PhoneBackground.migratedThemeBackground(saved, migrated.copy(preset = "mihrab"), "dunes"))
        assertEquals("plain", PhoneBackground.migratedThemeBackground(saved, migrated, null))
        assertEquals("plain", PhoneBackground.migratedThemeBackground(saved, migrated, "halo"))
        assertEquals("dunes", PhoneBackground.migratedThemeBackground(saved, saved, "dunes"))
        assertEquals("plain", PhoneBackground.migratedThemeBackground(saved, migrated.pickPreset("dusk", "plain"), "dunes"))
        val customized = saved.copy(theme = "dusk")
        assertEquals("plain", PhoneBackground.migratedThemeBackground(customized, customized.copy(background = "plain"), "halo"))
        val imported = saved.copy(theme = "custom")
        assertEquals("plain", PhoneBackground.migratedThemeBackground(imported, imported.copy(background = "plain"), "dunes"))
    }

    @Test fun widgetBackgroundKeepsDrawableScenesIndependentlyOfPhoneChoices() {
        assertEquals("dunes", PhoneBackground.widgetChoice("dunes", true))
        assertEquals("golden_coast", PhoneBackground.widgetChoice("golden_coast", true))
        assertEquals("plain", PhoneBackground.widgetChoice("removed", false))
        assertEquals("theme", PhoneBackground.widgetChoice("theme", false))
        assertEquals("app", PhoneBackground.widgetChoice("app", false))
    }

    @Test fun phoneBackgroundUsesTheSelectedPaletteOrRetainedPresetRecipe() {
        assertEquals("aurora", PhoneBackground.recipeTheme("aurora", "ember"))
        assertEquals("ember", PhoneBackground.recipeTheme("custom", "ember"))
        assertEquals("mihrab", PhoneBackground.recipeTheme("custom", "custom"))
        assertEquals("mihrab", PhoneBackground.recipeTheme("custom", "retired"))
        assertEquals("mihrab", PhoneBackground.recipeTheme("custom", null))
        val ember = PhoneBackground.recipeTheme("ember", "mihrab")
        assertEquals("ember", ember)
        assertEquals("dunes", PhoneBackground.resolve("theme", mapOf("ember" to "dunes")[ember], "miqat_signature"))
        assertEquals("ember", PhoneBackground.recipeThemeForCatalog("ember", "mihrab", arrayOf("mihrab", "ember")))
        assertEquals("mihrab", PhoneBackground.recipeThemeForCatalog("ember", "mihrab", arrayOf("mihrab")))
    }

    @Test fun carouselFillsBothEdges() {
        assertEquals(0, AppearanceCarousel.start(0, 7))
        assertEquals(2, AppearanceCarousel.start(3, 7))
        assertEquals(4, AppearanceCarousel.start(6, 7))
        assertEquals(0, AppearanceCarousel.start(1, 2))
    }
}
