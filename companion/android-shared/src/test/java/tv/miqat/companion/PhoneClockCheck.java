package tv.miqat.companion;

import java.util.function.BooleanSupplier;

public final class PhoneClockCheck {
    public static void main(String[] args) {
        for (boolean system24Hour : new boolean[] {false, true}) {
            if (PhoneClock.is24Hour("system", () -> system24Hour) != system24Hour)
                throw new AssertionError("System clock must use the OS hour cycle");
        }
        BooleanSupplier unavailable = () -> { throw new AssertionError("Explicit modes must not read the OS"); };
        if (PhoneClock.is24Hour("12", unavailable) || !PhoneClock.is24Hour("24", unavailable))
            throw new AssertionError("Explicit clock modes must keep their hour cycle");
        System.out.println("PASS: phone clock follows both system hour cycles and preserves explicit choices");
    }
}
