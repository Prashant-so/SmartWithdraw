package com.smartwithdraw.treasury;

/** Text progress bars like ▰▰▰▱▱ (pure logic, no Bukkit). */
public final class Progress {

    private Progress() {
    }

    public static String bar(double fraction, int length) {

        if (length <= 0) return "";

        double f = Double.isNaN(fraction) ? 0 : Math.max(0, Math.min(1, fraction));
        int filled = (int) Math.round(f * length);

        return "\u25B0".repeat(filled) + "\u25B1".repeat(length - filled);
    }
}
