package com.livemapper.transformer;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Simple console logger for user-facing progress on stderr.
 */
public final class ConsoleLog {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static volatile boolean enabled = true;

    private ConsoleLog() {
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void info(String message) {
        if (!enabled) {
            return;
        }
        System.err.printf("%s  %s%n", LocalTime.now().format(TIME), message);
    }

    public static void info(String format, Object... args) {
        if (!enabled) {
            return;
        }
        info(String.format(format, args));
    }
}
