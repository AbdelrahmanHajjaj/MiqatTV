package tv.miqat.installer;

/** Pure validation used before any package or Home mutation. */
final class Safety {
    static boolean packageName(String p) {
        return p != null && p.matches("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");
    }
    static boolean protectedPackage(String p) {
        if (!packageName(p)) return true;
        String name = p.toLowerCase(java.util.Locale.ROOT);
        return name.startsWith("tv.miqat.") || name.startsWith("com.cvte.")
            || name.matches("android\\.ext\\.(services|shared)")
            || name.matches("com\\.android\\.(systemui|shell|phone|settings|tv\\.settings|vending|externalstorage|location\\.fused|providers\\..*|inputmethod\\..*|networkstack.*)")
            || name.matches("com\\.(google\\.)?android\\.(permissioncontroller|packageinstaller|ext\\.services|ext\\.shared|modulemetadata|sdksandbox|overlay\\.modules.*|gms|gsf|inputmethod\\..*|tv\\.remote\\.service)")
            || name.matches("com\\.(cltv\\.mal|mediatek\\.(tis|tv\\.service|tv\\.agent|backgrounddetection))")
            || name.contains("bluetooth") || name.contains("inputmethod") || name.contains("networkstack")
            || name.contains("factory") || name.contains("hkcfac");
    }
    static final String TV_INPUT_QUERY =
            "cmd package query-services --components --user 0 -a android.media.tv.TvInputService -p ";

    static boolean checkedNoTvInput(String pkg, String details, String services) {
        return "No services found".equals(services)
                && details.contains("Package [" + pkg + "]")
                && !details.contains("TV_INPUT_HARDWARE")
                && !details.contains("BIND_TV_INPUT")
                && !details.contains("android.media.tv.TvInputService");
    }
    static boolean home(String value) {
        if (value == null || !value.matches("[A-Za-z_][\\w.]*/[\\w.$]+")) return false;
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        for (String forbidden : new String[]{"factory", "hkcfac", "fallbackhome", "resolveractivity", "setupwraith", "provision"})
            if (lower.contains(forbidden)) return false;
        return true;
    }
    static boolean sameHome(String a, String b) { return canonical(a).equals(canonical(b)); }
    private static String canonical(String s) {
        int at = s.indexOf("/.");
        return at < 0 ? s : s.substring(0, at + 1) + s.substring(0, at) + s.substring(at + 1);
    }
}
