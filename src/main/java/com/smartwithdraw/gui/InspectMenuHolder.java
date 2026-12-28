package com.smartwithdraw.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/**
 * Marks the note inspector so its clicks and drags can be cancelled.
 * Without a holder, the cloned note inside the menu could be taken out.
 */
public class InspectMenuHolder implements InventoryHolder {

    private Inventory inventory;

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }
}
