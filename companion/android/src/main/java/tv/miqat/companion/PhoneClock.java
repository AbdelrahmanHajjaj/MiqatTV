package tv.miqat.companion;

import java.util.function.BooleanSupplier;

final class PhoneClock {
    private PhoneClock() {}

    static boolean is24Hour(String choice, BooleanSupplier system24Hour) {
        return switch (choice) {
            case "system" -> system24Hour.getAsBoolean();
            case "24" -> true;
            default -> false;
        };
    }
}
