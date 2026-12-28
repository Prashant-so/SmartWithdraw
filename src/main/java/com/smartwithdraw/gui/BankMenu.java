package com.smartwithdraw.gui;

import com.smartwithdraw.SmartWithdraw;
import com.smartwithdraw.balance.BalanceProvider;
import com.smartwithdraw.balance.BalanceProviderRegistry;
import com.smartwithdraw.currency.Currency;
import com.smartwithdraw.currency.CurrencyManager;
import com.smartwithdraw.currency.TaxConfig;
import com.smartwithdraw.util.DailyLimitManager;
import com.smartwithdraw.util.InventoryUtils;
import com.smartwithdraw.util.Lang;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The bank terminal: one framed page with currency tabs on top, a balance
 * card, one tidy row of amount buttons and the deposit actions underneath.
 * Switching currency re-draws the same inventory (no re-opening).
 */
public final class BankMenu {

    public static final String ACTION_KEY                    = "bank_action";
    public static final String DEPOSIT_ALL_ACTION            = "DEPOSIT_ALL";
    public static final String DEPOSIT_HAND_ACTION           = "DEPOSIT_HAND";
    public static final String WITHDRAW_ACTION_PREFIX        = "WITHDRAW_";
    public static final String SWITCH_CURRENCY_ACTION_PREFIX = "SWITCH_CURRENCY_";
    public static final String BACK_ACTION                   = "BACK";
    public static final String CLOSE_ACTION                  = "CLOSE";

    private static final int SIZE              = 54;
    private static final int BALANCE_SLOT      = 4;
    private static final int TAB_CENTRE        = 13;
    private static final int AMOUNT_ROW1_CENTRE = 31;
    private static final int AMOUNT_ROW2_CENTRE = 40;
    private static final int MAX_TABS          = 7;
    private static final int MAX_AMOUNTS       = 14;

    private static final int DEPOSIT_ALL_SLOT  = 46;
    private static final int DEPOSIT_HAND_SLOT = 48;
    private static final int TIPS_SLOT         = 50;
    private static final int CLOSE_SLOT        = 52;

    private static final String ARROW = "\u25B8";
    private static final String CROSS = "\u2716";
    private static final String TICK  = "\u2714";

    private BankMenu() {
    }

    // ── Entry points ──────────────────────────────────────────────────

    public static void open(Player player) {

        List<Currency> usable = usableCurrencies();

        if (usable.isEmpty()) {
            Lang.send(player, "currency-disabled");
            return;
        }

        Currency preferred = CurrencyManager.getDefault();
        Currency start = usable.get(0);

        if (preferred != null) {
            for (Currency c : usable) {
                if (c.id().equals(preferred.id())) {
                    start = c;
                    break;
                }
            }
        }

        openDetail(player, start);
    }

    public static void open(Player player, Currency currency) {
        openDetail(player, currency);
    }

    /** Kept for compatibility: tabs replaced the separate selection page. */
    public static void openSelection(Player player) {
        open(player);
    }

    public static void openDetail(Player player, Currency currency) {

        List<Currency> usable = usableCurrencies();

        if (usable.isEmpty()) {
            Lang.send(player, "currency-disabled");
            return;
        }

        Currency start = currency != null && isUsable(currency) ? currency : usable.get(0);

        BankMenuHolder holder = new BankMenuHolder();
        holder.setCurrency(start);
        holder.setOnCurrencySelectionPage(false);

        Inventory inv = Bukkit.createInventory(holder, SIZE, title());
        holder.setInventory(inv);

        render(player, holder);

        player.openInventory(inv);
    }

    /** Switch tab without re-opening the menu. */
    public static void switchCurrency(Player player, BankMenuHolder holder,
                                      Currency currency) {
        holder.setCurrency(currency);
        render(player, holder);
        Theme.click(player);
    }

    /** Re-draw (balances change after a withdraw/deposit). */
    public static void refresh(Player player, BankMenuHolder holder) {
        render(player, holder);
    }

    // ── Drawing ───────────────────────────────────────────────────────

    private static Component title() {
        return Theme.gradientDark(Theme.MAIN, Theme.smallCaps("smartwithdraw"), true)
                .append(Theme.dark(" \u00B7 " + Theme.smallCaps("bank")));
    }

    private static void render(Player player, BankMenuHolder holder) {

        Inventory inv = holder.getInventory();
        List<Currency> tabs = usableCurrencies();

        Currency current = holder.getCurrency();
        if (current == null || !isUsable(current)) {
            current = tabs.isEmpty() ? null : tabs.get(0);
            holder.setCurrency(current);
        }

        inv.clear();
        GuiItems.paintFrame(inv);

        if (current == null) {
            inv.setItem(22, GuiItems.item(Material.BARRIER,
                    Theme.colored("No currency available", NamedTextColor.RED, true),
                    List.of(Theme.gray("Every currency is disabled or"),
                            Theme.gray("its backend is unavailable.")),
                    null, false));
            inv.setItem(CLOSE_SLOT, closeButton());
            return;
        }

        long balance = balanceOf(player, current);

        paintTabs(inv, player, tabs, current);
        paintBalance(inv, player, current, balance);
        paintAmounts(inv, current, balance);
        paintActions(inv, current);
    }

    private static void paintTabs(Inventory inv, Player player,
                                  List<Currency> tabs, Currency current) {

        List<Currency> visible = new ArrayList<>();
        for (Currency c : tabs) {
            if (visible.size() < MAX_TABS) visible.add(c);
        }

        // Keep the selected currency visible even with more than 7 currencies.
        boolean showing = false;
        for (Currency c : visible) {
            if (c.id().equals(current.id())) showing = true;
        }
        if (!showing && !visible.isEmpty()) {
            visible.set(visible.size() - 1, current);
        }

        int[] slots = Layout.centred(visible.size(), TAB_CENTRE);

        for (int i = 0; i < visible.size(); i++) {

            Currency c = visible.get(i);
            boolean active = c.id().equals(current.id());

            List<Component> lore = new ArrayList<>();
            lore.add(Theme.divider());
            lore.add(Theme.kv("Balance", c.format(balanceOf(player, c)),
                    Theme.textColor(Theme.SUCCESS)));
            lore.add(Theme.divider());
            lore.add(active
                    ? Theme.colored(TICK + " Currently selected",
                            Theme.textColor(Theme.SUCCESS), false)
                    : Theme.colored(ARROW + " Click to switch",
                            Theme.textColor(Theme.BUTTONS), false));

            inv.setItem(slots[i], GuiItems.skull(
                    c.skullTexture(),
                    Theme.gradient(Theme.MAIN, c.name(), true),
                    lore,
                    active ? null : SWITCH_CURRENCY_ACTION_PREFIX + c.id(),
                    active));

            // Bright bar under the selected tab.
            if (active) {
                inv.setItem(slots[i] + 9,
                        GuiItems.pane(Material.YELLOW_STAINED_GLASS_PANE));
            }
        }
    }

    private static void paintBalance(Inventory inv, Player player,
                                     Currency c, long balance) {

        List<Component> lore = new ArrayList<>();
        lore.add(Theme.divider());
        lore.add(Theme.kv("Currency", c.name(), NamedTextColor.WHITE));
        lore.add(Theme.kv("Balance", c.format(balance), Theme.textColor(Theme.SUCCESS)));
        lore.add(Theme.kv("In notes",
                c.format(InventoryUtils.sumHeldNoteValue(player, c)),
                NamedTextColor.WHITE));

        if (c.hasDailyLimit()) {
            long used = DailyLimitManager.getWithdrawn(player.getUniqueId(), c.id());
            lore.add(Theme.kv("Daily limit",
                    c.format(used) + " / " + c.format(c.dailyLimit()),
                    Theme.textColor(Theme.WARNING)));
            lore.add(Theme.kv("Resets in",
                    DailyLimitManager.resetString(player.getUniqueId(), c.id()),
                    NamedTextColor.WHITE));
        }

        lore.add(Theme.divider());

        inv.setItem(BALANCE_SLOT, GuiItems.skull(
                c.skullTexture(),
                Theme.gradient(Theme.MAIN, Theme.smallCaps("your balance"), true),
                lore, null, false));
    }

    private static void paintAmounts(Inventory inv, Currency c, long balance) {

        List<Integer> denominations = c.denominations().stream().sorted().toList();
        int total = Math.min(denominations.size(), MAX_AMOUNTS);

        int[] slots = Layout.amountSlots(total, AMOUNT_ROW1_CENTRE, AMOUNT_ROW2_CENTRE);

        TaxConfig tax = c.tax();

        for (int i = 0; i < total; i++) {

            int value = denominations.get(i);
            long taxAmount = tax.applyOnWithdraw() ? tax.calculateTax(value) : 0;
            long cost = value + taxAmount;
            boolean affordable = balance >= cost;

            List<Component> lore = new ArrayList<>();
            lore.add(Theme.divider());
            lore.add(Theme.gray("Withdraw a single note."));
            if (taxAmount > 0) {
                lore.add(Theme.kv("Tax", c.format(taxAmount),
                        Theme.textColor(Theme.DANGER)));
            }
            lore.add(Theme.kv("You pay", c.format(cost), NamedTextColor.WHITE));
            lore.add(Theme.divider());
            lore.add(affordable
                    ? Theme.colored(ARROW + " Click to withdraw",
                            Theme.textColor(Theme.SUCCESS), false)
                    : Theme.colored(CROSS + " Not enough balance",
                            Theme.textColor(Theme.DANGER), false));

            Component name = affordable
                    ? Theme.gradient(Theme.BUTTONS, c.format(value), true)
                    : Theme.colored(c.format(value), NamedTextColor.DARK_GRAY, true);

            inv.setItem(slots[i], GuiItems.skull(
                    c.skullTexture(), name, lore,
                    WITHDRAW_ACTION_PREFIX + value, false));
        }
    }

    private static void paintActions(Inventory inv, Currency c) {

        TextColor ok   = Theme.textColor(Theme.SUCCESS);
        TextColor info = Theme.textColor(Theme.BUTTONS);

        List<Component> all = new ArrayList<>();
        all.add(Theme.divider());
        all.add(Theme.gray("Deposits every valid note"));
        all.add(Theme.gray("in your inventory at once."));
        all.add(Theme.divider());
        all.add(Theme.colored(ARROW + " Click to deposit", ok, false));

        inv.setItem(DEPOSIT_ALL_SLOT, GuiItems.item(Material.EMERALD,
                Theme.gradient(Theme.SUCCESS, Theme.smallCaps("deposit all"), true),
                all, DEPOSIT_ALL_ACTION, false));

        List<Component> held = new ArrayList<>();
        held.add(Theme.divider());
        held.add(Theme.gray("Deposits the note you are"));
        held.add(Theme.gray("holding in your main hand."));
        held.add(Theme.divider());
        held.add(Theme.colored(ARROW + " Click to deposit", info, false));

        inv.setItem(DEPOSIT_HAND_SLOT, GuiItems.item(Material.CHEST,
                Theme.gradient(Theme.BUTTONS, Theme.smallCaps("deposit held"), true),
                held, DEPOSIT_HAND_ACTION, false));

        inv.setItem(TIPS_SLOT, tipsButton());
        inv.setItem(CLOSE_SLOT, closeButton());
    }

    private static ItemStack tipsButton() {

        SmartWithdraw plugin = SmartWithdraw.getInstance();

        List<Component> lore = new ArrayList<>();
        lore.add(Theme.divider());
        lore.add(Theme.gray("Use " ).append(Theme.colored("/deposit",
                NamedTextColor.WHITE, false)).append(Theme.gray(" to cash in")));
        lore.add(Theme.gray("every note you carry."));

        if (plugin.getConfig().getBoolean("notes.right-click-deposit", true)) {
            lore.add(Theme.gray("Right-click a note to deposit it."));
        }
        if (plugin.getConfig().getBoolean("notes.allow-splitting", true)) {
            lore.add(Theme.gray("Sneak + left-click a note to split it."));
        }

        lore.add(Theme.divider());

        return GuiItems.item(Material.BOOK,
                Theme.gradient(Theme.MAIN, Theme.smallCaps("quick tips"), true),
                lore, null, false);
    }

    private static ItemStack closeButton() {
        return GuiItems.item(Material.BARRIER,
                Theme.gradient(Theme.DANGER, Theme.smallCaps("close"), true),
                List.of(Theme.gray("Click to close the menu.")),
                CLOSE_ACTION, false);
    }

    // ── Helpers ───────────────────────────────────────────────────────

    private static boolean isUsable(Currency c) {
        BalanceProvider provider = BalanceProviderRegistry.get(c.backend());
        return provider != null && provider.isAvailable();
    }

    /** Enabled currencies whose backend works - broken ones are not shown. */
    private static List<Currency> usableCurrencies() {
        List<Currency> list = new ArrayList<>();
        for (Currency c : CurrencyManager.getAllEnabled().values()) {
            if (isUsable(c)) list.add(c);
        }
        return list;
    }

    private static long balanceOf(Player player, Currency c) {
        BalanceProvider provider = BalanceProviderRegistry.get(c.backend());
        return provider != null && provider.isAvailable()
                ? provider.getBalance(player) : 0;
    }
}
