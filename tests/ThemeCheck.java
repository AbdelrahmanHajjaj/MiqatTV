package tv.miqat.home;
public final class ThemeCheck {
    static void rejects(Runnable test) { try { test.run(); } catch (IllegalArgumentException expected) { return; } throw new AssertionError("Accepted invalid theme"); }
    public static void main(String[] args) {
        ThemeSpec.checked(args.length == 0 ? "{\"version\":1}" : args[0]);
        for (String background : ThemeCatalog.BACKGROUNDS) {
            ThemeSpec.checked("{\"version\":1,\"background\":\"" + background + "\",\"lighting\":0}");
            ThemeSpec.checked("{\"version\":1,\"background\":\"" + background + "\",\"lighting\":100}");
        }
        ThemeSpec.checked("\uFEFF{\"version\":1,\"lighting\":35}");
        String normalizedNumbers = "{\"version\":1.0,\"lighting\":3.5e1}";
        if (!Integer.valueOf(35).equals(ThemeSpec.checkedLanValue("\uFEFF" + normalizedNumbers, normalizedNumbers.length() + 3).getLighting()))
            throw new AssertionError("LAN lighting should parse to its exact integer value");
        rejects(() -> ThemeSpec.checkedLanValue("\uFEFF" + normalizedNumbers, normalizedNumbers.length() + 2));
        rejects(() -> ThemeSpec.checked(normalizedNumbers));
        rejects(() -> ThemeSpec.checked("{\"version\":1,\"surface\":\"blur\"}"));
        int[] palette = ThemeSpec.BASE;
        ThemeSurface original = new ThemeSurface("classic", palette);
        for (int color : palette) if (original.fill(color) != color) throw new AssertionError("Classic changed");
        for (String name : ThemeCatalog.SURFACES) {
            ThemeSurface surface = new ThemeSurface(name, palette);
            // Current prayer and selected tile colours retain their solid, contrasting semantics.
            for (int i = 4; i < 8; i++) if (surface.fill(palette[i]) != palette[i]) throw new AssertionError("State colour changed");
            if (surface.fill(0) != 0) throw new AssertionError("Transparent control changed");
        }
        for (String fields : new String[] {"\"colors\":{\"gold-400\":\"url(http://invalid)\"}",
                "\"colors\":{\"gold-400\":\"#FFFFFF00\"}", "\"background\":\"video\"", "\"lighting\":101",
                "\"colors\":{\"plaster-100\":\"" + ThemeSpec.DEFAULT_COLORS.get("lapis-900") + "\"}",
                "\"colors\":{\"gold-400\":\"#ABCDEF\",\"gold\\u002d400\":\"#FFFFFF\"}", "\"version\":1"})
            rejects(() -> ThemeSpec.checked("{\"version\":1," + fields + "}"));
    }
}
