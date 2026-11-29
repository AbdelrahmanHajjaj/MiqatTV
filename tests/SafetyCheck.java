package tv.miqat.installer;
public final class SafetyCheck {
    public static void main(String[] args) {
        for (String p : new String[]{"android", "tv.miqat.home", "com.android.systemui", "com.android.ext.services",
                "com.google.android.permissioncontroller", "com.android.providers.media", "com.android.vending",
                "android.ext.shared", "com.google.android.sdksandbox", "com.android.location.fused", "com.cltv.mal",
                "com.mediatek.tv.service", "com.mediatek.backgrounddetection", "com.cvte.tv.launcher", "com.vt.factory", "x;reboot"})
            if (!Safety.protectedPackage(p)) throw new AssertionError(p);
        if (Safety.protectedPackage("com.example.optional")) throw new AssertionError("Optional app blocked");
        if (Safety.home("com.cvte.tv.hkcfac/.Main") || Safety.home("android/com.android.internal.app.ResolverActivity"))
            throw new AssertionError("Unsafe Home accepted");
        if (!Safety.sameHome("tv.miqat.home/.MainActivity", "tv.miqat.home/tv.miqat.home.MainActivity"))
            throw new AssertionError("Short Home component differs");

        String name = "com.example.optional";
        String details = "Package [" + name + "]";
        if (!Safety.checkedNoTvInput(name, details, "No services found"))
            throw new AssertionError("Confirmed optional app was blocked");
        if (Safety.checkedNoTvInput(name, details, name + "/.Input")
                || Safety.checkedNoTvInput(name, details, "Unknown command")
                || Safety.checkedNoTvInput(name, "", "No services found")
                || Safety.checkedNoTvInput(name, details + "\nandroid.permission.TV_INPUT_HARDWARE", "No services found"))
            throw new AssertionError("TV input or incomplete result allowed");

        String catalogue = "com.example.optional\t4\t0\tbackground\ttest\n"
                + "com.example.keep\t4\t0\tads\ttest\n"
                + "com.example.conflict\t4\t1\tads\ttest\n"
                + "# guide\tcom.example.optional\tPrinting support\tدعم الطباعة\n"
                + "# guide\tcom.example.conflict\tMissing translation\t\n"
                + "# profile\tboard\tBUILD\t5\ttracking\tcom.example.optional\n"
                + "# profile\tboard\tBUILD\t5\tkeep\tcom.example.keep\n"
                + "# profile\tboard\tBUILD\t5\tdemo\tcom.example.conflict\n";
        Setup.Catalogue exact = Setup.parseCatalogue(catalogue, "board\nBUILD\n5");
        if (exact.apps.size() != 2 || !exact.apps.get(0).suggested || !exact.apps.get(0).kind.equals("tracking")
                || exact.apps.get(1).suggested || !exact.keepEnabled.contains("com.example.keep"))
            throw new AssertionError("Exact firmware must use its reviewed entries and keep evidence");
        for (String unknown : new String[]{"board\nBUILD\n6", "different\nBUILD\n5", ""}) {
            Setup.Catalogue unmatched = Setup.parseCatalogue(catalogue, unknown);
            if (unmatched.apps.size() != 3 || unmatched.apps.stream().anyMatch(app -> app.suggested))
                throw new AssertionError("Unmatched firmware must be review-only");
            Setup.Guidance guide = unmatched.apps.get(0).guidance;
            if (guide == null || !guide.text(false).equals("Printing support") || !guide.text(true).equals("دعم الطباعة")
                    || unmatched.apps.get(2).guidance != null)
                throw new AssertionError("Manual choice must use bilingual guidance only when both descriptions exist");
        }
        String ar10 = "BeyondTV4\nRP1A.200622.001\nAR10";
        String fingerprint = "TCL/BeyondTV6/BeyondTV4:11/RP1A.200622.001/AR10:user/release-keys";
        String strict = "com.tcl.bi\t45\t0\tbackground\n# profile\tBeyondTV4\tRP1A.200622.001\tAR10\ttracking\tcom.tcl.bi\t"
                + fingerprint;
        Setup.Catalogue matched = Setup.parseCatalogue(strict, ar10 + "\n" + fingerprint);
        if (!matched.matched || !matched.apps.get(0).suggested)
            throw new AssertionError("Exact AR10 fingerprint must receive the reviewed recommendation");
        for (String mismatch : new String[]{ar10, ar10 + "\n" + fingerprint.replace("BeyondTV6", "OtherProduct")}) {
            Setup.Catalogue manual = Setup.parseCatalogue(strict, mismatch);
            if (manual.matched || manual.apps.get(0).suggested)
                throw new AssertionError("An absent or different fingerprint must leave AR10 manual");
        }
        if (!Setup.parseCatalogue(catalogue, "board\nBUILD\n5\nany-fingerprint").matched)
            throw new AssertionError("Existing profiles still match their original three firmware properties");
    }
}
