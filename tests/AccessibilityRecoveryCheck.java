package tv.miqat.home;

public final class AccessibilityRecoveryCheck {
    public static void main(String[] args) {
        String shortName = "tv.miqat.home/.RemoteKeys";
        String fullName = "tv.miqat.home/tv.miqat.home.RemoteKeys";
        String others = "other.app/.Reader:another.app/another.app.Service";
        String listed = "other.app/.Reader:" + fullName + ":another.app/another.app.Service";
        AccessibilityRecovery crashed = AccessibilityRecovery.plan(listed, shortName, fullName, 0);
        if (crashed == null || !crashed.rebind || !others.equals(crashed.withoutService) || !listed.equals(crashed.withService))
            throw new AssertionError("Only Miqat should be rebound when the switch is off");
        for (int enabled : new int[]{1, -1}) {
            if (AccessibilityRecovery.plan(listed, shortName, fullName, enabled) != null)
                throw new AssertionError("A healthy or unreadable switch should not trigger a rebind");
        }
        AccessibilityRecovery missing = AccessibilityRecovery.plan(others, shortName, fullName, 0);
        if (missing == null || missing.rebind || !(others + ":" + shortName).equals(missing.withService))
            throw new AssertionError("Force-stop recovery should still restore a missing entry");
    }
}
