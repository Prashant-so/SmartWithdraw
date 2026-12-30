package com.smartwithdraw.event;

import java.util.random.RandomGenerator;

/** Prize maths (pure logic, no Bukkit). */
final class EventMath {

    private EventMath() {
    }

    /**
     * Splits {@code total} into {@code n} positive amounts that add up to
     * exactly {@code total}. Amounts vary by about +-40% so a rain feels
     * natural. Requires 1 <= n <= total.
     */
    static int[] split(long total, int n, RandomGenerator rnd) {

        if (n < 1 || total < n) {
            throw new IllegalArgumentException("need 1 <= n <= total");
        }

        int[] values = new int[n];
        long remaining = total;

        for (int i = 0; i < n; i++) {

            int left = n - i;

            if (left == 1) {
                values[i] = (int) remaining;
                break;
            }

            long avg = remaining / left;
            long lo = Math.max(1, avg * 60 / 100);
            long hi = Math.max(lo, avg * 140 / 100);

            long v = lo + rnd.nextLong(hi - lo + 1);
            v = Math.min(v, remaining - (left - 1));   // keep >= 1 for the rest
            v = Math.max(1, v);

            values[i] = (int) v;
            remaining -= v;
        }

        return values;
    }
}
