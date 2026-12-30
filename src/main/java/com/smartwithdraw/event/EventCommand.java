package com.smartwithdraw.event;

import com.smartwithdraw.SmartWithdraw;
import com.smartwithdraw.util.AmountUtil;
import com.smartwithdraw.util.Lang;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;

/** /sw event start|stop|status|next */
public final class EventCommand {

    public static final String PERMISSION = "smartwithdraw.admin.event";

    private EventCommand() {
    }

    public static void handle(CommandSender sender, String[] args) {

        if (!sender.hasPermission(PERMISSION)) {
            Lang.send(sender, "no-permission");
            return;
        }

        if (args.length < 2) {
            EventMessages.send(sender, "cmd-usage");
            return;
        }

        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "start"  -> start(sender, args);
            case "stop"   -> {
                if (EventManager.stop()) EventMessages.send(sender, "cmd-stopped");
                else EventMessages.send(sender, "cmd-none");
            }
            case "status" -> status(sender);
            case "next"   -> next(sender);
            default       -> EventMessages.send(sender, "cmd-usage");
        }
    }

    private static void start(CommandSender sender, String[] args) {

        if (args.length < 3) {
            EventMessages.send(sender, "cmd-usage");
            return;
        }

        Optional<EventType> type = EventType.parse(args[2]);
        if (type.isEmpty()) {
            EventMessages.send(sender, "cmd-bad-type");
            return;
        }

        long amount = 0;
        boolean here = false;

        for (int i = 3; i < args.length; i++) {
            if (args[i].equalsIgnoreCase("here")) {
                here = true;
            } else {
                OptionalInt parsed = AmountUtil.parse(args[i]);
                if (parsed.isEmpty()) {
                    Lang.send(sender, "invalid-amount");
                    return;
                }
                amount = parsed.getAsInt();
            }
        }

        Location where = null;

        if (here) {
            if (!(sender instanceof Player player)) {
                EventMessages.send(sender, "cmd-no-here");
                return;
            }
            where = player.getLocation();
        }

        // Admin-forced: the treasury may go into debt (up to event.max-debt).
        boolean allowDebt = SmartWithdraw.getInstance().getConfig()
                .getBoolean("event.allow-forced-overdraft", true);

        String error = EventManager.start(type.get(), amount, allowDebt, true, where);

        if (error != null) {
            EventMessages.send(sender, error);
            return;
        }

        EventMessages.send(sender, "cmd-started", EventMessages.title(type.get()));
    }

    private static void status(CommandSender sender) {

        if (!EventManager.isActive()) {
            EventMessages.send(sender, "cmd-idle");
            return;
        }

        EventMessages.send(sender, "cmd-status",
                EventMessages.title(EventManager.activeType()),
                EventMessages.text("time", EventManager.formatTime(EventManager.millisLeft())));
    }

    private static void next(CommandSender sender) {

        long millis = EventManager.millisUntilNextAuto();

        if (millis < 0) {
            EventMessages.send(sender, "cmd-next-off");
            return;
        }

        EventMessages.send(sender, "cmd-next",
                EventMessages.text("time", EventManager.formatTime(millis)));
    }

    public static List<String> tab(CommandSender sender, String[] args) {

        List<String> out = new ArrayList<>();

        if (!sender.hasPermission(PERMISSION)) return out;

        if (args.length == 2) {
            addMatching(out, args[1], "start", "stop", "status", "next");
        } else if (args.length == 3 && args[1].equalsIgnoreCase("start")) {
            addMatching(out, args[2], "money-rain", "gift-drop", "jackpot", "tax-free");
        } else if (args.length >= 4 && args[1].equalsIgnoreCase("start")) {
            addMatching(out, args[args.length - 1], "here", "1k", "10k", "100k");
        }

        return out;
    }

    private static void addMatching(List<String> out, String partial, String... options) {
        String p = partial.toLowerCase(Locale.ROOT);
        for (String option : options) {
            if (option.startsWith(p)) out.add(option);
        }
    }
}
