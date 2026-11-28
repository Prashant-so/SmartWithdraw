package com.smartwithdraw.listener;

import com.smartwithdraw.SmartWithdraw;
import com.smartwithdraw.security.NoteKeys;
import com.smartwithdraw.util.Lang;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Notes are player heads. Placing one turns it into a block, and breaking
 * it drops a plain head that has lost all note data (value, currency,
 * signature), so it can never be deposited again.
 * Placing a note is therefore always blocked: main hand, off-hand, any
 * gamemode, whatever notes.right-click-deposit is set to.
 */
public class NotePlaceListener implements Listener {

    private final NamespacedKey markerKey =
            new NamespacedKey(SmartWithdraw.getInstance(), NoteKeys.NOTE_MARKER);

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlace(BlockPlaceEvent event) {

        if (!isNote(event.getItemInHand())) return;

        event.setCancelled(true);
        Lang.send(event.getPlayer(), "cannot-place-note");
    }

    // Checks the marker only (not the signature), so even a note whose
    // currency is temporarily disabled/removed is protected from being destroyed.
    private boolean isNote(ItemStack item) {

        if (item == null || !item.hasItemMeta()) return false;

        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;

        return meta.getPersistentDataContainer()
                .has(markerKey, PersistentDataType.BYTE);
    }
}
