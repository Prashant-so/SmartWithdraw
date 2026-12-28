package com.smartwithdraw.gui;

/** Slot maths for the menus (pure logic, no Bukkit). */
final class Layout {

    private Layout() {
    }

    /**
     * Symmetrical slots around {@code centre} inside one 9-slot row.
     * Odd n fills the middle outwards (X X X). Even n leaves the centre
     * slot empty (X X _ X X) so both sides stay balanced.
     * Capacity: 7 for odd n, 6 for even n.
     */
    static int[] centred(int n, int centre) {

        if (n <= 0) return new int[0];

        int[] slots = new int[n];

        if (n % 2 == 1) {
            int start = centre - n / 2;
            for (int i = 0; i < n; i++) slots[i] = start + i;
        } else {
            int half = n / 2;
            for (int i = 0; i < half; i++) slots[i] = centre - half + i;
            for (int i = 0; i < half; i++) slots[half + i] = centre + 1 + i;
        }

        return slots;
    }

    /**
     * Slots for {@code total} amount buttons: one centred row when it fits
     * (7 or fewer), otherwise two balanced rows (max 14 in total).
     */
    static int[] amountSlots(int total, int row1Centre, int row2Centre) {

        if (total <= 0) return new int[0];
        if (total <= 7) return centred(total, row1Centre);

        int first  = (total + 1) / 2;
        int second = total - first;

        int[] a = centred(first, row1Centre);
        int[] b = centred(second, row2Centre);

        int[] all = new int[a.length + b.length];
        System.arraycopy(a, 0, all, 0, a.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        return all;
    }
}
