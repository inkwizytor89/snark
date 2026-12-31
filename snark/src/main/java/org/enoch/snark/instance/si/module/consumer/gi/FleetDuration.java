package org.enoch.snark.instance.si.module.consumer.gi;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FleetDuration {
    private static final Pattern TIME = Pattern.compile("^(\\d+):([0-5]\\d):([0-5]\\d)(?:\\s+.*)?$");

    private FleetDuration() {
    }

    public static long parseSeconds(String text) {
        if (text == null) {
            throw new IllegalStateException("Fleet duration is missing");
        }
        Matcher matcher = TIME.matcher(text.trim());
        if (!matcher.matches()) {
            throw new IllegalStateException("Fleet duration is invalid: " + text);
        }
        try {
            long hours = Long.parseLong(matcher.group(1));
            long minutes = Long.parseLong(matcher.group(2));
            long seconds = Long.parseLong(matcher.group(3));
            return Math.addExact(Math.addExact(Math.multiplyExact(hours, 3600), minutes * 60), seconds);
        } catch (NumberFormatException | ArithmeticException exception) {
            throw new IllegalStateException("Fleet duration is outside the supported range", exception);
        }
    }
}
