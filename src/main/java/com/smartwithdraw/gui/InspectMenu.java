package com.smartwithdraw.gui;

import com.smartwithdraw.security.NoteInfo;
import com.smartwithdraw.security.NoteValidator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only note inspector. Holders see only what they need (verdict,
 * value, currency, dates, tax). Technical details are shown only to staff
 * with smartwithdraw.admin.inspect.
 */
public final class InspectMenu {

    public static final String STAFF_PERMISSION = "smartwithdraw.admin.inspect";

    private static final int VERDICT_SLOT = 4;
    private static final int DETAILS_SLOT = 20;
    private static final int NOTE_SLOT    = 22;
    private static final int TIME_SLOT    = 24;
    private static final int TAX_SLOT     = 39;
    private static final int STAFF_SLOT   = 41;
    private static final int CLOSE_SLOT   = 49;

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")
                    .withZone(ZoneId.systemDefault());

    private static final String TICK = "\u2714";
    private static final String CROSS = "\u2716";

    private InspectMenu() {
    }

    public static void open(Player player, ItemStack noteItem) {

        NoteInfo info = NoteValidator.getInfo(noteItem).orElse(null);

        InspectMenuHolder holder = new InspectMenuHolder();

        Component title = Theme.gradientDark(Theme.MAIN,
                        Theme.smallCaps("note inspector"), true);

        Inventory inv = Bukkit.createInventory(holder, 54, title);
        holder.setInventory(inv);

        GuiItems.paintFrame(inv);

        boolean valid   = info != null;
        boolean expired = valid && NoteValidator.isExpired(info);
        boolean good    = valid && !expired;

        inv.setItem(VERDICT_SLOT, verdict(good));
        inv.setItem(DETAILS_SLOT, details(info));
        inv.setItem(NOTE_SLOT, noteItem.clone());
        inv.setItem(TIME_SLOT, time(info));
        inv.setItem(TAX_SLOT, tax(info));

        if (info != null && player.hasPermission(STAFF_PERMISSION)) {
            inv.setItem(STAFF_SLOT, staff(info));
        }

        inv.setItem(CLOSE_SLOT, GuiItems.item(Material.BARRIER,
                Theme.gradient(Theme.DANGER, Theme.smallCaps("close"), true),
                List.of(Theme.gray("Click to close.")),
                BankMenu.CLOSE_ACTION, false));

        player.openInventory(inv);
    }

    // ── Items ─────────────────────────────────────────────────────────

    private static ItemStack verdict(boolean good) {

        if (good) {
            return GuiItems.item(Material.LIME_DYE,
                    Theme.gradient(Theme.SUCCESS,
                            TICK + " " + Theme.smallCaps("valid note"), true),
                    List.of(Theme.gray("This note passed verification"),
                            Theme.gray("and can be redeemed.")),
                    null, true);
        }

        // Deliberately vague: never explain what makes a note fail.
        return GuiItems.item(Material.RED_DYE,
                Theme.gradient(Theme.DANGER,
                        CROSS + " " + Theme.smallCaps("invalid or expired"), true),
                List.of(Theme.gray("This note cannot be redeemed.")),
                null, false);
    }

    private static ItemStack details(NoteInfo info) {

        List<Component> lore = new ArrayList<>();
        lore.add(Theme.divider());

        if (info == null) {
            lore.add(Theme.kv("Value", "Unknown", NamedTextColor.GRAY));
            lore.add(Theme.kv("Currency", "Unknown", NamedTextColor.GRAY));
        } else {
            lore.add(Theme.kv("Value", info.currency().format(info.value()),
                    Theme.textColor(Theme.SUCCESS)));
            lore.add(Theme.kv("Currency", info.currency().name(), NamedTextColor.WHITE));
        }

        lore.add(Theme.divider());

        return GuiItems.item(Material.PAPER,
                Theme.gradient(Theme.MAIN, Theme.smallCaps("details"), true),
                lore, null, false);
    }

    private static ItemStack time(NoteInfo info) {

        List<Component> lore = new ArrayList<>();
        lore.add(Theme.divider());

        if (info == null) {
            lore.add(Theme.kv("Created", "Unknown", NamedTextColor.GRAY));
            lore.add(Theme.kv("Expires", "Unknown", NamedTextColor.GRAY));
        } else {
            lore.add(Theme.kv("Created",
                    info.createdAt() > 0
                            ? DATE_FORMAT.format(Instant.ofEpochMilli(info.createdAt()))
                            : "Unknown",
                    NamedTextColor.WHITE));

            if (info.currency().expiryDays() <= 0) {
                lore.add(Theme.kv("Expires", "Never", Theme.textColor(Theme.SUCCESS)));
            } else {
                long expiryEpoch = info.createdAt()
                        + (long) info.currency().expiryDays() * 86_400_000L;
                lore.add(Theme.kv("Expires",
                        DATE_FORMAT.format(Instant.ofEpochMilli(expiryEpoch)),
                        NamedTextColor.WHITE));

                long days = NoteValidator.daysRemaining(info);
                TextColor color = days <= 1 ? Theme.textColor(Theme.DANGER)
                        : days <= 7 ? Theme.textColor(Theme.WARNING)
                        : Theme.textColor(Theme.SUCCESS);
                lore.add(Theme.kv("Remaining",
                        days <= 0 ? "Expired" : days + " day(s)", color));
            }
        }

        lore.add(Theme.divider());

        return GuiItems.item(Material.CLOCK,
                Theme.gradient(Theme.MAIN, Theme.smallCaps("time"), true),
                lore, null, false);
    }

    private static ItemStack tax(NoteInfo info) {

        List<Component> lore = new ArrayList<>();
        lore.add(Theme.divider());

        if (info == null) {
            lore.add(Theme.kv("Rate", "Unknown", NamedTextColor.GRAY));
        } else {
            lore.add(Theme.kv("Rate", Theme.percent(info.currency().tax().percent()),
                    NamedTextColor.WHITE));
            lore.add(Theme.kv("On withdraw",
                    info.currency().tax().applyOnWithdraw() ? "Yes" : "No",
                    info.currency().tax().applyOnWithdraw()
                            ? Theme.textColor(Theme.DANGER)
                            : Theme.textColor(Theme.SUCCESS)));
            lore.add(Theme.kv("On deposit",
                    info.currency().tax().applyOnDeposit() ? "Yes" : "No",
                    info.currency().tax().applyOnDeposit()
                            ? Theme.textColor(Theme.DANGER)
                            : Theme.textColor(Theme.SUCCESS)));
        }

        lore.add(Theme.divider());

        return GuiItems.item(Material.COMPARATOR,
                Theme.gradient(Theme.TREASURY, Theme.smallCaps("tax"), true),
                lore, null, false);
    }

    /** Staff only: shown when the viewer has smartwithdraw.admin.inspect. */
    private static ItemStack staff(NoteInfo info) {

        List<Component> lore = new ArrayList<>();
        lore.add(Theme.divider());
        lore.add(Theme.kv("Currency ID", info.currency().id(), NamedTextColor.WHITE));
        lore.add(Theme.kv("Raw value", String.valueOf(info.value()), NamedTextColor.WHITE));
        lore.add(Theme.kv("Created (ms)", String.valueOf(info.createdAt()),
                NamedTextColor.WHITE));
        lore.add(Theme.divider());
        lore.add(Theme.dark("Only visible to staff."));

        return GuiItems.item(Material.WRITABLE_BOOK,
                Theme.gradient(Theme.NEW_YEAR, Theme.smallCaps("staff details"), true),
                lore, null, false);
    }
}
