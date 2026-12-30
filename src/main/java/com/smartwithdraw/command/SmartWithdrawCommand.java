package com.smartwithdraw.command;

import com.smartwithdraw.SmartWithdraw;
import com.smartwithdraw.currency.Currency;
import com.smartwithdraw.currency.CurrencyManager;
import com.smartwithdraw.currency.DenominationCalculator;
import com.smartwithdraw.currency.NoteFactory;
import com.smartwithdraw.event.EventCommand;
import com.smartwithdraw.gui.BankMenu;
import com.smartwithdraw.gui.InspectMenu;
import com.smartwithdraw.health.HealthManager;
import com.smartwithdraw.logging.TransactionLogger;
import com.smartwithdraw.storage.PendingNoteStorage;
import com.smartwithdraw.treasury.TreasuryCommand;
import com.smartwithdraw.update.UpdateManager;
import com.smartwithdraw.util.AmountUtil;
import com.smartwithdraw.util.DailyLimitManager;
import com.smartwithdraw.util.InventoryUtils;
import com.smartwithdraw.util.Lang;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

public class SmartWithdrawCommand implements CommandExecutor, TabCompleter {

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                              String label, String[] args) {

        if (args.length == 0) { sendHelp(sender); return true; }

        switch (args[0].toLowerCase()) {
            case "gui", "bank" -> openGui(sender);
            case "give"        -> handleGive(sender, args);
            case "reload"      -> handleReload(sender);
            case "currencies"  -> listCurrencies(sender);
            case "inspect"     -> handleInspect(sender);
            case "limit"       -> handleLimit(sender, args);
            case "update", "updates" -> handleUpdate(sender, args);
            case "status", "health"  -> handleStatus(sender);
            case "treasury"    -> TreasuryCommand.handle(sender);
            case "event", "events" -> EventCommand.handle(sender, args);
            default            -> sendHelp(sender);
        }

        return true;
    }

    private void openGui(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can open the bank menu.");
            return;
        }
        if (!player.hasPermission("smartwithdraw.gui")) {
            Lang.send(player, "no-permission");
            return;
        }
        BankMenu.open(player);
    }

    private void listCurrencies(CommandSender sender) {
        sender.sendMessage("§6§lAvailable Currencies:");
        for (Currency currency : CurrencyManager.getAllEnabled().values()) {
            sender.sendMessage("§e- " + currency.id()
                    + " §7(" + currency.format(1)
                    + (currency.isDefault() ? " §a[default]" : "") + ")"
                    + " §8[" + currency.backend().name() + "]");
        }
    }

    private void handleInspect(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use /sw inspect.");
            return;
        }
        if (!player.hasPermission("smartwithdraw.inspect")) {
            Lang.send(player, "no-permission");
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held == null || held.getType().isAir()) {
            player.sendMessage("§c§l✖ §cHold a note in your main hand.");
            return;
        }
        InspectMenu.open(player, held);
    }

    private void handleLimit(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use /sw limit.");
            return;
        }
        Currency currency = CurrencyManager.getDefault();
        if (args.length >= 2) {
            currency = CurrencyManager.get(args[1]).orElse(null);
            if (currency == null) {
                Lang.send(player, "unknown-currency", Map.of("currency", args[1]));
                return;
            }
        }
        if (!currency.hasDailyLimit()) {
            player.sendMessage("§7Daily limit for §f" + currency.name() + "§7: §aUnlimited");
            return;
        }
        long used  = DailyLimitManager.getWithdrawn(player.getUniqueId(), currency.id());
        String reset = DailyLimitManager.resetString(player.getUniqueId(), currency.id());
        Lang.send(player, "daily-limit-info", Map.of(
                "used",     currency.format(used),
                "limit",    currency.format(currency.dailyLimit()),
                "currency", currency.name(),
                "reset",    reset
        ));
    }

    @SuppressWarnings("deprecation")
    private void handleGive(CommandSender sender, String[] args) {

        if (!sender.hasPermission("smartwithdraw.admin.give")) {
            Lang.send(sender, "no-permission");
            return;
        }
        if (args.length < 3 || args.length > 4) {
            sender.sendMessage("§cUsage: /sw give <player> <amount> [currency]");
            return;
        }

        String targetName = args[1];
        OptionalInt parsedAmount = AmountUtil.parse(args[2]);
        if (parsedAmount.isEmpty()) {
            Lang.send(sender, "invalid-amount");
            return;
        }
        int amount = parsedAmount.getAsInt();

        Currency currency = CurrencyManager.getDefault();
        if (args.length == 4) {
            currency = CurrencyManager.get(args[3]).orElse(null);
            if (currency == null) {
                Lang.send(sender, "unknown-currency", Map.of("currency", args[3]));
                return;
            }
        }

        if (!currency.enabled()) {
            Lang.send(sender, "currency-disabled");
            return;
        }

        Player target = Bukkit.getPlayerExact(targetName);

        if (target != null) {
            boolean autoSplit = SmartWithdraw.getInstance().getConfig()
                    .getBoolean("notes.auto-split-notes", false);
            if (autoSplit) {
                Map<Integer, Integer> notes =
                        DenominationCalculator.calculate(amount, currency);
                for (Map.Entry<Integer, Integer> entry : notes.entrySet()) {
                    for (int i = 0; i < entry.getValue(); i++) {
                        InventoryUtils.give(target,
                                NoteFactory.createNote(currency, entry.getKey()));
                    }
                }
            } else {
                InventoryUtils.give(target, NoteFactory.createNote(currency, amount));
            }
            TransactionLogger.log("ADMIN_GIVE", target, currency.id(), amount);
            Lang.send(sender, "give-success", Map.of(
                    "player", target.getName(),
                    "amount", currency.format(amount)
            ));
            Lang.send(target, "give-received",
                    Map.of("amount", currency.format(amount)));
        } else {
            OfflinePlayer offlineTarget = Bukkit.getOfflinePlayer(targetName);
            if (!offlineTarget.hasPlayedBefore()) {
                sender.sendMessage("§c§l✖ §cPlayer '§f" + targetName
                        + "§c' has never played on this server.");
                return;
            }
            PendingNoteStorage.addPendingNote(
                    offlineTarget.getUniqueId(), currency.id(), amount);
            Lang.send(sender, "give-pending", Map.of("player", targetName));
        }
    }

    private void handleReload(CommandSender sender) {
        if (!sender.hasPermission("smartwithdraw.admin.reload")) {
            Lang.send(sender, "no-permission");
            return;
        }
        SmartWithdraw.getInstance().reloadConfig();
        CurrencyManager.load();
        HealthManager.scheduleRefresh();
        UpdateManager.reload();
        Lang.send(sender, "reload-success");
    }

    private void handleUpdate(CommandSender sender, String[] args) {
        if (!sender.hasPermission("smartwithdraw.admin.update")) {
            Lang.send(sender, "no-permission");
            return;
        }
        String sub = args.length >= 2 ? args[1].toLowerCase() : "check";
        switch (sub) {
            case "check"               -> UpdateManager.manualCheck(sender);
            case "install", "download" -> UpdateManager.install(sender);
            default -> sender.sendMessage("§cUsage: /sw update <check|install>");
        }
    }

    private void handleStatus(CommandSender sender) {
        if (!sender.hasPermission("smartwithdraw.admin.health")) {
            Lang.send(sender, "no-permission");
            return;
        }
        HealthManager.sendStatus(sender);
    }

    private void sendHelp(CommandSender sender) {

        sender.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        sender.sendMessage("§6§l💰 SmartWithdraw");
        sender.sendMessage("");
        sender.sendMessage("§e/withdraw <amount> [currency]  §7➜ Withdraw as notes");
        sender.sendMessage("§e/deposit                       §7➜ Deposit all notes");
        sender.sendMessage("§e/sw gui                        §7➜ Open bank menu");
        sender.sendMessage("§e/sw currencies                 §7➜ List currencies");
        sender.sendMessage("§e/sw inspect                    §7➜ Inspect held note");
        sender.sendMessage("§e/sw limit [currency]           §7➜ View daily limit");
        sender.sendMessage("§e/sw treasury                   §7➜ Tax treasury & progress");

        if (sender.hasPermission("smartwithdraw.admin.give")) {
            sender.sendMessage("§c/sw give <player> <amount> [currency] §7➜ Give notes");
        }

        if (sender.hasPermission("smartwithdraw.admin.reload")) {
            sender.sendMessage("§c/sw reload                     §7➜ Reload config");
        }

        if (sender.hasPermission("smartwithdraw.admin.update")) {
            sender.sendMessage("§c/sw update [check|install]  §7➜ Check / install updates");
        }

        if (sender.hasPermission("smartwithdraw.admin.health")) {
            sender.sendMessage("§c/sw status                  §7➜ Health & dependency report");
        }

        if (sender.hasPermission("smartwithdraw.admin.event")) {
            sender.sendMessage("§c/sw event <start|stop|status|next> §7➜ Server events");
        }

        sender.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
    }

    @Override
    @SuppressWarnings("deprecation")
    public List<String> onTabComplete(CommandSender sender, Command command,
                                       String label, String[] args) {
        List<String> completions = new ArrayList<>();
        if (args.length == 1) {
            String partial = args[0].toLowerCase();
            Arrays.asList("gui", "bank", "give", "reload",
                    "currencies", "inspect", "limit", "update", "status", "treasury", "event")
                    .stream().filter(s -> s.startsWith(partial))
                    .forEach(completions::add);
            return completions;
        }
        String sub = args[0].toLowerCase();
        if (sub.equals("event") || sub.equals("events")) {
            return EventCommand.tab(sender, args);
        }
        if (sub.equals("give")) {
            if (args.length == 2) {
                String partial = args[1].toLowerCase();
                Bukkit.getOnlinePlayers().stream()
                        .map(Player::getName)
                        .filter(n -> n.toLowerCase().startsWith(partial))
                        .forEach(completions::add);
                return completions;
            }
            if (args.length == 3 && AmountUtil.isShorthandInputEnabled()) {
                String partial = args[2].toLowerCase();
                Arrays.asList("1k", "10k", "100k", "1m")
                        .stream().filter(n -> n.startsWith(partial))
                        .forEach(completions::add);
                return completions;
            }
            if (args.length == 4) {
                String partial = args[3].toLowerCase();
                CurrencyManager.getAllEnabled().keySet().stream()
                        .filter(id -> id.startsWith(partial))
                        .forEach(completions::add);
                return completions;
            }
        }
        if (sub.equals("limit") && args.length == 2) {
            String partial = args[1].toLowerCase();
            CurrencyManager.getAllEnabled().keySet().stream()
                    .filter(id -> id.startsWith(partial))
                    .forEach(completions::add);
        }
        if (sub.equals("update") && args.length == 2) {
            String partial = args[1].toLowerCase();
            Arrays.asList("check", "install")
                    .stream().filter(s -> s.startsWith(partial))
                    .forEach(completions::add);
        }
        return completions;
    }
                      }
