package tv.miqat.home;

import java.util.ArrayList;
import java.util.List;

/** The enabled-service list edit for Miqat's one recorded accessibility service. */
final class AccessibilityRecovery {
    final String withoutService;
    final String withService;
    final boolean rebind;

    private AccessibilityRecovery(String withoutService, String withService, boolean rebind) {
        this.withoutService = withoutService;
        this.withService = withService;
        this.rebind = rebind;
    }

    static AccessibilityRecovery plan(String list, String shortName, String fullName, int accessibilityEnabled) {
        if (list == null || list.equals("null")) list = "";
        List<String> others = new ArrayList<>();
        boolean listed = false;
        for (String entry : list.split(":", -1)) {
            if (entry.equals(shortName) || entry.equals(fullName)) listed = true;
            else if (!entry.isEmpty()) others.add(entry);
        }
        if (listed) {
            return accessibilityEnabled == 0 ? new AccessibilityRecovery(String.join(":", others), list, true) : null;
        }
        String updated = list + (list.isEmpty() ? "" : ":") + shortName;
        return new AccessibilityRecovery(list, updated, false);
    }
}
