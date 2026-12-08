package tv.miqat.home;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import tv.miqat.core.ThemeDocument;
import tv.miqat.core.ThemePalette;

final class ThemeSpec {
    static final int[] BASE = {Tokens.LAPIS_950, Tokens.LAPIS_900, Tokens.LAPIS_800, Tokens.LAPIS_700,
        Tokens.GOLD_400, Tokens.GOLD_200, Tokens.PLASTER_100, Tokens.MIST_400};
    static final Map<String, String> DEFAULT_COLORS = defaults();

    private static Map<String, String> defaults() {
        Map<String, String> colors = new LinkedHashMap<>();
        for (int i = 0; i < BASE.length; i++)
            colors.put(ThemeCatalog.COLORS[i], String.format(Locale.ROOT, "#%06X", BASE[i] & 0xffffff));
        return java.util.Collections.unmodifiableMap(colors);
    }

    static ThemeDocument checked(String json) {
        return checked(parseIntegerTokens(json));
    }

    static ThemeDocument checkedLanValue(String json, int maximumBytes) {
        return checked(ThemeDocument.Companion.parse(json, maximumBytes, ThemeDocument.IntegerPolicy.EXACT_VALUE, true));
    }

    static ThemeDocument parseIntegerTokens(String json) {
        return ThemeDocument.Companion.parse(json, ThemePalette.INSTANCE.importLimit(), ThemeDocument.IntegerPolicy.TOKEN, true);
    }

    private static ThemeDocument checked(ThemeDocument theme) {
        ThemePalette rules = ThemePalette.INSTANCE;
        if (theme == null || !theme.supports(Arrays.asList(ThemeCatalog.COLORS),
                Arrays.asList(ThemeCatalog.BACKGROUNDS), Arrays.asList(ThemeCatalog.SURFACES)))
            throw new IllegalArgumentException("Invalid theme document");
        if (!rules.readable(theme.mergedColors(DEFAULT_COLORS), theme.getSurface(), Tokens.SURFACE_GLASS_OPACITY, false))
            throw new IllegalArgumentException("Insufficient theme contrast");
        return theme;
    }
}
