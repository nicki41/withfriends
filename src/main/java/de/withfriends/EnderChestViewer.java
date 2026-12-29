package de.withfriends;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

/**
 * Marks the read-only copy of an Ender Chest, whose clicks are cancelled. An Ender Chest that can be
 * edited is never a copy: the player gets the real one, so its items can't get lost or doubled.
 */
final class EnderChestViewer implements InventoryHolder {
    private final Inventory inventory;

    EnderChestViewer(Inventory enderChest, Component title) {
        inventory = Bukkit.createInventory(this, enderChest.getSize(), title);
        inventory.setContents(enderChest.getContents());
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
