package com.smartwithdraw.treasury;

import com.smartwithdraw.SmartWithdraw;
import com.smartwithdraw.currency.Currency;
import com.smartwithdraw.currency.CurrencyManager;
import com.smartwithdraw.gui.Theme;
import com.smartwithdraw.util.Lang;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;

/** /sw treasury - shows the tax pool and its progress bar. */
public final class TreasuryCommand {

    public static final String PERMISSION = "smartwithdraw.treasury";

    private static final int BAR_LENGTH = 12;

    private TreasuryCommand() {
    }

    public static void handle(CommandSender sender) {

        if (!sender.hasPermission(PERMISSION)) {
            Lang.send(sender, "no-permission");
            return;
        }

        long milestone = Math.max(1, SmartWithdraw.getInstance().getConfig()
                .getLong("treasury.milestone", 100000));

        sender.sendMessage(Theme.gradient(Theme.TREASURY,
                Theme.smallCaps("tax treasury"), true));
        sender.sendMessage(Theme.divider());

        boolean any = false;

        for (Currency c : CurrencyManager.getAll().values()) {

            if (!c.enabled()) continue;
            any = true;

            long pool = Treasury.get(c.id());
            boolean debt = pool < 0;

            String value = debt ? "-" + c.format(-pool) : c.format(pool);
            double fraction = debt ? 0 : Math.min(1.0, (double) pool / milestone);

            Component line = Component.text(c.name() + "  ", NamedTextColor.WHITE)
                    .append(Component.text(value, debt
                            ? Theme.textColor(Theme.DANGER)
                            : Theme.textColor(Theme.SUCCESS)))
                    .append(Component.text("  "))
                    .append(Component.text(Progress.bar(fraction, BAR_LENGTH),
                            Theme.textColor(Theme.TREASURY)))
                    .append(Component.text(" " + Math.round(fraction * 100) + "%",
                            NamedTextColor.GRAY));

            if (debt) {
                line = line.append(Component.text("  (debt)",
                        Theme.textColor(Theme.DANGER)));
            }

            sender.sendMessage(line);
        }

        if (!any) sender.sendMessage(Theme.gray("No currencies are enabled."));

        sender.sendMessage(Theme.divider());
        sender.sendMessage(Theme.gray(
                "Taxes from withdrawing and depositing fill the treasury."));
        sender.sendMessage(Theme.gray(
                "Server events are paid from it."));
    }
}
