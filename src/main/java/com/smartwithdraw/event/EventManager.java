package com.smartwithdraw.event;

import com.smartwithdraw.SmartWithdraw;
import com.smartwithdraw.currency.Currency;
import com.smartwithdraw.currency.CurrencyManager;
import com.smartwithdraw.currency.NoteFactory;
import com.smartwithdraw.currency.TaxConfig;
import com.smartwithdraw.treasury.Treasury;
import com.smartwithdraw.util.InventoryUtils;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Server events (Money Rain, Gift Drop, Jackpot, Tax-Free Hour).
 * Everything that costs money is paid out of the Tax Treasury, note by note,
 * so the treasury always matches the money that was actually created.
 *
 * To remove events later: delete this package and the few hooks listed in
 * the release notes. The Tax Treasury is separate and stays.
 */
public final class EventManager {

    private static final long MAX_LATE_MS = 10 * 60 * 1000L;
    private static final long RETRY_MS    = 10 * 60 * 1000L;
    private static final DateTimeFormatter AT_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static Active active;
    private static BukkitTask ticker;
    private static long lastAuto;
    private static File stateFile;

    private static final Set<String> FIRED = new HashSet<>();
    private static final List<Lingering> LINGERING = new ArrayList<>();

    private EventManager() {
    }

    private static final class Active {
        EventType type;
        Currency currency;
        World world;
        Location center;
        boolean atSpawn;
        boolean allowDebt;
        long maxDebt;
        BossBar bar;
        long startMs;
        long endMs;
        BukkitTask task;
        Runnable stepper;
        Runnable onEnd;
        final List<TagResolver> vars = new ArrayList<>();
        final Set<UUID> viewers = new HashSet<>();
        final List<Item> items = new ArrayList<>();
        final ArrayDeque<Integer> queue = new ArrayDeque<>();
        int batch = 1;
    }

    private static final class Lingering {
        final List<Item> items;
        BukkitTask task;
        Lingering(List<Item> items) {
            this.items = items;
        }
    }

    // ── Lifecycle ─────────────────────────────────────────────────────

    public static void init() {

        SmartWithdraw plugin = SmartWithdraw.getInstance();

        stateFile = new File(plugin.getDataFolder(), "event-state.yml");

        if (stateFile.exists()) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(stateFile);
            lastAuto = yaml.getLong("last-auto", 0);
            FIRED.addAll(yaml.getStringList("fired"));
        }

        if (lastAuto <= 0) lastAuto = System.currentTimeMillis();

        ticker = Bukkit.getScheduler().runTaskTimer(plugin, EventManager::tick, 100L, 20L);
    }

    public static void shutdown() {

        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }

        if (active != null) abort(active);

        for (Lingering l : new ArrayList<>(LINGERING)) {
            if (l.task != null) l.task.cancel();
            removeItems(l.items);
        }
        LINGERING.clear();

        // Never leave tax switched off after a stop/reload.
        TaxConfig.setGlobalTaxFree(false);

        saveState();
    }

    public static boolean isActive() {
        return active != null;
    }

    // ── Automatic triggers ────────────────────────────────────────────

    private static void tick() {

        if (active != null) return;

        FileConfiguration cfg = SmartWithdraw.getInstance().getConfig();
        if (!cfg.getBoolean("event.enabled", false)) return;

        long now = System.currentTimeMillis();

        // 1) Fixed date/time events (e.g. New Year midnight)
        for (String at : cfg.getStringList("event.schedule.at")) {

            if (at == null || FIRED.contains(at)) continue;

            long when = parseAt(at);
            if (when < 0) {
                FIRED.add(at);
                saveState();
                SmartWithdraw.getInstance().getLogger().warning(
                        "event.schedule.at: could not read '" + at
                                + "' (use yyyy-MM-dd HH:mm). Ignored.");
                continue;
            }

            if (now < when) continue;

            FIRED.add(at);
            saveState();

            // Missed while the server was offline? Then skip it quietly.
            if (now - when > MAX_LATE_MS) continue;

            EventType type = EventType.parse(cfg.getString("event.schedule.type", "money-rain"))
                    .orElse(EventType.MONEY_RAIN);
            long amount = cfg.getLong("event.schedule.amount", 0);
            boolean debt = cfg.getBoolean("event.schedule.allow-overdraft", false);

            String error = start(type, amount, debt, true, null);
            if (error != null) {
                SmartWithdraw.getInstance().getLogger().warning(
                        "Scheduled event '" + at + "' could not start: " + error);
            }
            return;
        }

        // 2) Repeating events
        int hours = cfg.getInt("event.interval-hours", 3);
        if (hours <= 0) return;

        long interval = hours * 3_600_000L;

        if (now - lastAuto < interval) return;

        List<EventType> choices = new ArrayList<>();
        for (String s : cfg.getStringList("event.auto-types")) {
            EventType.parse(s).ifPresent(choices::add);
        }

        if (choices.isEmpty()) {
            lastAuto = now;
            saveState();
            return;
        }

        EventType type = choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
        String error = start(type, 0, false, false, null);

        // Conditions not met (few players, empty treasury): try again soon.
        lastAuto = error == null ? now : now - interval + RETRY_MS;
        saveState();
    }

    private static long parseAt(String text) {
        try {
            return LocalDateTime.parse(text.trim(), AT_FORMAT)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            return -1;
        }
    }

    /** Milliseconds until the next automatic event, or -1 if none. */
    public static long millisUntilNextAuto() {

        FileConfiguration cfg = SmartWithdraw.getInstance().getConfig();
        if (!cfg.getBoolean("event.enabled", false)) return -1;

        long now = System.currentTimeMillis();
        long best = Long.MAX_VALUE;

        for (String at : cfg.getStringList("event.schedule.at")) {
            if (at == null || FIRED.contains(at)) continue;
            long when = parseAt(at);
            if (when > now) best = Math.min(best, when - now);
        }

        int hours = cfg.getInt("event.interval-hours", 3);
        if (hours > 0) {
            best = Math.min(best, Math.max(0, lastAuto + hours * 3_600_000L - now));
        }

        return best == Long.MAX_VALUE ? -1 : best;
    }

    /** Remaining milliseconds of the running event, or -1. */
    public static long millisLeft() {
        return active == null ? -1 : Math.max(0, active.endMs - System.currentTimeMillis());
    }

    public static EventType activeType() {
        return active == null ? null : active.type;
    }

    // ── Starting ──────────────────────────────────────────────────────

    /**
     * Starts an event. Returns null on success, or the key of the
     * event.messages entry that explains why it could not start.
     *
     * @param requestedPrize prize in the event currency, or 0 to use the
     *                       automatic percentage of the treasury
     * @param allowDebt      may the treasury go negative (admin-forced)?
     * @param ignoreMinPlayers skip the min-players rule
     * @param override       centre of the event (null = world spawn)
     */
    public static String start(EventType type, long requestedPrize, boolean allowDebt,
                               boolean ignoreMinPlayers, Location override) {

        if (active != null) return "err-active";

        SmartWithdraw plugin = SmartWithdraw.getInstance();
        FileConfiguration cfg = plugin.getConfig();

        Currency currency = CurrencyManager.get(cfg.getString("event.currency", "coins"))
                .orElse(null);

        if (type.costsMoney() && (currency == null || !currency.enabled())) {
            return "err-currency";
        }

        World world;
        Location center;
        boolean atSpawn;

        if (override != null && override.getWorld() != null) {
            world = override.getWorld();
            center = override.clone();
            atSpawn = false;
        } else {
            world = configuredWorld();
            if (world == null) return "err-world";
            center = world.getSpawnLocation();
            atSpawn = true;
        }

        if (type.costsMoney() && !currency.isWorldAllowed(world.getName())) {
            return "err-world-currency";
        }

        List<Player> players = new ArrayList<>(world.getPlayers());
        int minPlayers = ignoreMinPlayers ? 1 : Math.max(1, cfg.getInt("event.min-players", 2));

        boolean needsPlayers = type == EventType.GIFT_DROP || type == EventType.JACKPOT;
        if ((needsPlayers && players.isEmpty()) || players.size() < minPlayers) {
            return "err-no-players";
        }

        long maxDebt = Math.max(0, cfg.getLong("event.max-debt", 100000));
        long prize = 0;

        if (type.costsMoney()) {

            long pool = Treasury.get(currency.id());

            if (requestedPrize > 0) {
                prize = Math.min(requestedPrize, Integer.MAX_VALUE);
            } else {
                if (pool < cfg.getLong("event.auto-min-treasury", 10000)) {
                    return "err-treasury";
                }
                int percent = Math.max(1, Math.min(100, cfg.getInt("event.auto-percent", 25)));
                long cap = cfg.getLong("event.max-prize", 1_000_000);
                if (cap <= 0 || cap > Integer.MAX_VALUE) cap = Integer.MAX_VALUE;

                prize = Math.min(pool * percent / 100, cap);

                if (prize < Math.max(1, cfg.getLong("event.min-prize", 100))) {
                    return "err-prize";
                }
            }

            long floor = allowDebt ? -maxDebt : 0;
            if (pool - prize < floor) return "err-treasury";
        }

        Active a = new Active();
        a.type = type;
        a.currency = currency;
        a.world = world;
        a.center = center;
        a.atSpawn = atSpawn;
        a.allowDebt = allowDebt;
        a.maxDebt = maxDebt;
        a.startMs = System.currentTimeMillis();
        a.vars.add(EventMessages.title(type));
        a.vars.add(EventMessages.text("world", world.getName()));
        a.vars.add(EventMessages.text("where", atSpawn ? "spawn"
                : world.getName() + " " + center.getBlockX() + ", "
                + center.getBlockY() + ", " + center.getBlockZ()));

        active = a;

        String error;
        try {
            error = switch (type) {
                case MONEY_RAIN -> startRain(a, prize);
                case GIFT_DROP -> startGift(a, prize, players);
                case JACKPOT -> startJackpot(a, prize, players);
                case TAX_FREE -> startTaxFree(a);
            };
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Event " + type.id() + " failed: " + e);
            error = "err-internal";
        }

        if (error != null) {
            abort(a);
            return error;
        }

        plugin.getLogger().info("Event started: " + type.id()
                + (type.costsMoney() ? " (prize " + prize + " " + currency.id() + ")" : ""));

        announceStart(a);
        return null;
    }

    private static World configuredWorld() {

        String name = SmartWithdraw.getInstance().getConfig().getString("event.world", "");

        if (name != null && !name.isBlank()) return Bukkit.getWorld(name.trim());

        List<World> worlds = Bukkit.getWorlds();
        return worlds.isEmpty() ? null : worlds.get(0);
    }

    // ── Event types ───────────────────────────────────────────────────

    private static String startRain(Active a, long prize) {

        FileConfiguration cfg = SmartWithdraw.getInstance().getConfig();

        int duration = Math.max(5, cfg.getInt("event.money-rain.duration-seconds", 60));
        int notes = (int) Math.min(Math.max(1, cfg.getInt("event.money-rain.notes", 40)), prize);

        if (prize < 1) return "err-prize";

        for (int v : EventMath.split(prize, notes, ThreadLocalRandom.current())) {
            a.queue.add(v);
        }

        int steps = duration * 2; // one step every 10 ticks
        a.batch = Math.max(1, (int) Math.ceil(notes / (double) steps));
        a.endMs = a.startMs + duration * 1000L;

        a.vars.add(EventMessages.text("amount", a.currency.format(prize)));

        a.stepper = () -> {
            for (int i = 0; i < a.batch && !a.queue.isEmpty(); i++) {
                dropNote(a, a.queue.poll());
            }
        };

        // Anything left at the end is dropped, so the full prize is paid.
        a.onEnd = () -> {
            while (!a.queue.isEmpty()) dropNote(a, a.queue.poll());
            long lifetime = Math.max(10, SmartWithdraw.getInstance().getConfig()
                    .getInt("event.money-rain.lifetime-seconds", 120));
            scheduleCleanup(a.items, lifetime * 20L);
        };

        beginTimed(a, BossBar.Color.PURPLE);
        return null;
    }

    private static String startGift(Active a, long prize, List<Player> players) {

        long each = prize / players.size();
        if (each < 1) return "err-prize";

        int given = 0;

        for (Player p : players) {
            if (giveNote(a, p, (int) each)) given++;
        }

        if (given == 0) return "err-treasury";

        a.vars.add(EventMessages.text("each", a.currency.format(each)));
        a.vars.add(EventMessages.text("amount", a.currency.format(each * given)));
        a.vars.add(EventMessages.text("players", String.valueOf(given)));

        a.endMs = a.startMs + barMillis();
        beginTimed(a, BossBar.Color.PINK);
        return null;
    }

    private static String startJackpot(Active a, long prize, List<Player> players) {

        int percent = Math.max(1, Math.min(100, SmartWithdraw.getInstance().getConfig()
                .getInt("event.jackpot.winner-percent", 60)));

        Player winner = players.get(ThreadLocalRandom.current().nextInt(players.size()));
        int others = players.size() - 1;

        long winnerValue = others == 0 ? prize : Math.max(1, prize * percent / 100);
        long each = others == 0 ? 0 : (prize - winnerValue) / others;

        if (!giveNote(a, winner, (int) winnerValue)) return "err-treasury";

        long paidOthers = 0;
        if (each >= 1) {
            for (Player p : players) {
                if (p == winner) continue;
                if (giveNote(a, p, (int) each)) paidOthers++;
            }
        }

        a.vars.add(EventMessages.text("winner", winner.getName()));
        a.vars.add(EventMessages.text("amount", a.currency.format(winnerValue)));
        a.vars.add(EventMessages.text("each", a.currency.format(each)));
        a.vars.add(EventMessages.text("players", String.valueOf(paidOthers)));

        a.endMs = a.startMs + barMillis();
        beginTimed(a, BossBar.Color.YELLOW);
        return null;
    }

    private static String startTaxFree(Active a) {

        int minutes = Math.max(1, SmartWithdraw.getInstance().getConfig()
                .getInt("event.tax-free.duration-minutes", 60));

        a.endMs = a.startMs + minutes * 60_000L;
        a.vars.add(EventMessages.text("minutes", String.valueOf(minutes)));

        TaxConfig.setGlobalTaxFree(true);
        a.onEnd = () -> TaxConfig.setGlobalTaxFree(false);

        beginTimed(a, BossBar.Color.GREEN);
        return null;
    }

    // ── Paying out ────────────────────────────────────────────────────

    /** Takes the value from the treasury, then hands a note to the player. */
    private static boolean giveNote(Active a, Player player, int value) {

        if (!Treasury.tryDebit(a.currency.id(), value, a.allowDebt, a.maxDebt)) return false;

        ItemStack note = NoteFactory.createNote(a.currency, value);

        if (note == null) {
            Treasury.add(a.currency.id(), value);
            return false;
        }

        InventoryUtils.give(player, note);

        List<TagResolver> vars = new ArrayList<>(a.vars);
        vars.add(EventMessages.text("amount", a.currency.format(value)));
        player.sendMessage(EventMessages.prefixed("you-received", vars));
        return true;
    }

    private static void dropNote(Active a, int value) {

        if (!Treasury.tryDebit(a.currency.id(), value, a.allowDebt, a.maxDebt)) {
            a.queue.clear();
            return;
        }

        ItemStack note = NoteFactory.createNote(a.currency, value);
        Location where = randomDropPoint(a);

        if (note == null || where == null) {
            Treasury.add(a.currency.id(), value);
            return;
        }

        Item item = a.world.dropItem(where, note);
        item.setPickupDelay(10);
        item.setGlowing(true);
        a.items.add(item);
    }

    private static Location randomDropPoint(Active a) {

        int radius = Math.max(3, SmartWithdraw.getInstance().getConfig()
                .getInt("event.radius", 25));
        ThreadLocalRandom rnd = ThreadLocalRandom.current();

        for (int attempt = 0; attempt < 5; attempt++) {

            int x = a.center.getBlockX() + rnd.nextInt(-radius, radius + 1);
            int z = a.center.getBlockZ() + rnd.nextInt(-radius, radius + 1);

            if (!a.world.isChunkLoaded(x >> 4, z >> 4)) continue;

            int y = a.world.getHighestBlockYAt(x, z) + 10 + rnd.nextInt(0, 7);
            y = Math.min(y, a.world.getMaxHeight() - 2);

            return new Location(a.world, x + 0.5, y, z + 0.5);
        }

        return null;
    }

    // ── Timing, boss bar, announcements ───────────────────────────────

    private static long barMillis() {
        return Math.max(3, SmartWithdraw.getInstance().getConfig()
                .getInt("event.bar-seconds", 12)) * 1000L;
    }

    private static void beginTimed(Active a, BossBar.Color color) {

        a.bar = BossBar.bossBar(Component.empty(), 1.0f, color, BossBar.Overlay.PROGRESS);

        a.task = new BukkitRunnable() {
            @Override
            public void run() {
                step(a);
            }
        }.runTaskTimer(SmartWithdraw.getInstance(), 0L, 10L);
    }

    private static void step(Active a) {

        if (active != a) {
            if (a.task != null) a.task.cancel();
            return;
        }

        if (a.stepper != null) a.stepper.run();

        long now = System.currentTimeMillis();
        long left = Math.max(0, a.endMs - now);

        updateBar(a, left);

        if (now >= a.endMs) finish(a, true);
    }

    private static void updateBar(Active a, long left) {

        long total = Math.max(1, a.endMs - a.startMs);

        List<TagResolver> vars = new ArrayList<>(a.vars);
        vars.add(EventMessages.text("seconds", String.valueOf((left + 999) / 1000)));
        vars.add(EventMessages.text("time", formatTime(left)));

        a.bar.name(EventMessages.msg(a.type.messageKey() + "-bar", vars));
        a.bar.progress((float) Math.max(0.0, Math.min(1.0, left / (double) total)));

        // Show the bar to everyone in scope, including late joiners.
        for (Player p : audience(a)) {
            if (a.viewers.add(p.getUniqueId())) p.showBossBar(a.bar);
        }
    }

    private static Collection<? extends Player> audience(Active a) {

        String scope = SmartWithdraw.getInstance().getConfig()
                .getString("event.announce-scope", "all");

        return "world".equalsIgnoreCase(scope) ? a.world.getPlayers()
                : Bukkit.getOnlinePlayers();
    }

    private static void announceStart(Active a) {

        List<TagResolver> vars = new ArrayList<>(a.vars);
        vars.add(EventMessages.text("seconds",
                String.valueOf(Math.max(0, (a.endMs - a.startMs) / 1000))));
        vars.add(EventMessages.text("time", formatTime(a.endMs - a.startMs)));

        Collection<? extends Player> targets = audience(a);
        String key = a.type.messageKey();

        EventMessages.broadcast(targets, EventMessages.prefixed(key + "-chat-1", vars));
        if (EventMessages.has(key + "-chat-2")) {
            EventMessages.broadcast(targets, EventMessages.msg(key + "-chat-2", vars));
        }

        playStartSound(targets);
    }

    private static void playStartSound(Collection<? extends Player> targets) {

        SmartWithdraw plugin = SmartWithdraw.getInstance();

        if (!plugin.getConfig().getBoolean("sounds.enabled", true)) return;

        String name = plugin.getConfig().getString("event.sound", "ENTITY_PLAYER_LEVELUP");
        if (name == null || name.isBlank()) return;

        try {
            Sound sound = Sound.valueOf(name.toUpperCase(Locale.ROOT));
            for (Player p : targets) p.playSound(p.getLocation(), sound, 0.8f, 1.0f);
        } catch (IllegalArgumentException ignored) {
        }
    }

    // ── Ending ────────────────────────────────────────────────────────

    /** Admin stop. Returns false if nothing was running. */
    public static boolean stop() {

        if (active == null) return false;

        finish(active, true);
        return true;
    }

    private static void finish(Active a, boolean announce) {

        if (active != a) return;

        if (a.task != null) a.task.cancel();
        if (a.onEnd != null) a.onEnd.run();

        hideBar(a);

        if (announce) {
            String key = a.type.messageKey() + "-end";
            if (EventMessages.has(key)) {
                EventMessages.broadcast(audience(a), EventMessages.prefixed(key, a.vars));
            }
        }

        active = null;
    }

    /** Silent clean-up (shutdown or a failed start). */
    private static void abort(Active a) {

        if (a.task != null) a.task.cancel();

        // Not onEnd: that would pay out the rest of a rain just to delete it.
        if (a.type == EventType.TAX_FREE) TaxConfig.setGlobalTaxFree(false);

        hideBar(a);
        removeItems(a.items);

        if (active == a) active = null;
    }

    private static void hideBar(Active a) {

        if (a.bar == null) return;

        for (UUID id : a.viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.hideBossBar(a.bar);
        }
        a.viewers.clear();
    }

    private static void scheduleCleanup(List<Item> items, long ticks) {

        if (items.isEmpty()) return;

        Lingering l = new Lingering(items);
        LINGERING.add(l);

        l.task = Bukkit.getScheduler().runTaskLater(SmartWithdraw.getInstance(), () -> {
            removeItems(l.items);
            LINGERING.remove(l);
        }, ticks);
    }

    private static void removeItems(List<Item> items) {
        for (Item item : items) {
            if (item != null && item.isValid()) item.remove();
        }
        items.clear();
    }

    // ── Helpers ───────────────────────────────────────────────────────

    public static String formatTime(long millis) {
        long total = Math.max(0, (millis + 999) / 1000);
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
                : String.format(Locale.ROOT, "%d:%02d", m, s);
    }

    private static void saveState() {

        if (stateFile == null) return;

        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("last-auto", lastAuto);
        yaml.set("fired", new ArrayList<>(FIRED));

        try {
            yaml.save(stateFile);
        } catch (IOException e) {
            SmartWithdraw.getInstance().getLogger()
                    .warning("Could not save event-state.yml: " + e.getMessage());
        }
    }

    /** Used by the command for the optional "here" argument. */
    static Optional<Location> hereOf(org.bukkit.command.CommandSender sender) {
        return sender instanceof Player p ? Optional.of(p.getLocation()) : Optional.empty();
    }
}
