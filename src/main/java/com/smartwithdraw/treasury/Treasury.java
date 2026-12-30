package com.smartwithdraw.treasury;

import com.smartwithdraw.SmartWithdraw;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The Tax Treasury: every withdraw/deposit tax is saved here (per currency)
 * instead of vanishing. A pool may go negative (debt) after an admin-forced
 * event; later taxes repay the debt automatically.
 */
public final class Treasury {

    private static final Map<String, Long> POOLS = new LinkedHashMap<>();

    private static File file;
    private static boolean dirty;
    private static BukkitTask saveTask;

    private Treasury() {
    }

    public static synchronized void init() {

        SmartWithdraw plugin = SmartWithdraw.getInstance();

        file = new File(plugin.getDataFolder(), "treasury.yml");
        POOLS.clear();

        if (file.exists()) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            ConfigurationSection section = yaml.getConfigurationSection("pools");
            if (section != null) {
                for (String key : section.getKeys(false)) {
                    POOLS.put(key.toLowerCase(Locale.ROOT), section.getLong(key));
                }
            }
        }

        dirty = false;

        // Small file: flush at most every 30 seconds, off the main thread.
        saveTask = Bukkit.getScheduler().runTaskTimerAsynchronously(
                plugin, Treasury::saveIfDirty, 600L, 600L);
    }

    public static synchronized void shutdown() {
        if (saveTask != null) {
            saveTask.cancel();
            saveTask = null;
        }
        save();
    }

    // ── Reading / writing ─────────────────────────────────────────────

    public static synchronized long get(String currencyId) {
        return POOLS.getOrDefault(key(currencyId), 0L);
    }

    public static synchronized void add(String currencyId, long amount) {
        if (amount == 0) return;
        POOLS.merge(key(currencyId), amount, Long::sum);
        dirty = true;
    }

    /**
     * Takes {@code amount} from the pool. Fails (returns false) if the pool
     * would drop below zero - or below -maxDebt when debt is allowed.
     */
    public static synchronized boolean tryDebit(String currencyId, long amount,
                                                boolean allowDebt, long maxDebt) {

        if (amount <= 0) return true;

        long after = get(currencyId) - amount;
        long floor = allowDebt ? -Math.max(0, maxDebt) : 0;

        if (after < floor) return false;

        POOLS.put(key(currencyId), after);
        dirty = true;
        return true;
    }

    /**
     * Called for every logged transaction. Only tax entries are collected.
     * (Hooked in TransactionLogger so every tax site is covered, even when
     * transaction logging itself is switched off.)
     */
    public static void collect(String type, String currencyId, long amount) {

        if (amount <= 0 || type == null || currencyId == null) return;
        if (!type.equals("TAX_WITHDRAW") && !type.equals("TAX_DEPOSIT")) return;

        int share = SmartWithdraw.getInstance().getConfig()
                .getInt("treasury.share-percent", 100);
        share = Math.max(0, Math.min(100, share));

        long portion = amount * share / 100;
        if (portion > 0) add(currencyId, portion);
    }

    // ── Persistence ───────────────────────────────────────────────────

    private static synchronized void saveIfDirty() {
        if (dirty) save();
    }

    private static synchronized void save() {

        if (file == null) return;

        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<String, Long> entry : POOLS.entrySet()) {
            yaml.set("pools." + entry.getKey(), entry.getValue());
        }

        try {
            Path tmp = new File(file.getParentFile(), "treasury.yml.tmp").toPath();
            Files.writeString(tmp, yaml.saveToString());
            Files.move(tmp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            SmartWithdraw.getInstance().getLogger()
                    .warning("Could not save treasury.yml: " + e.getMessage());
        }
    }

    private static String key(String currencyId) {
        return currencyId.toLowerCase(Locale.ROOT);
    }
}
