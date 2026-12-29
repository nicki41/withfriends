package de.withfriends;

import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.plugin.Plugin;

/**
 * Keeps hoppers away from locked death chests. A listener of its own: the server creates this event
 * for every single item a hopper moves as soon as anyone listens to it, so it is only registered
 * while death chests are locked at all.
 */
final class DeathChestHoppers implements Listener {
    private final DeathChestManager deathChests;

    DeathChestHoppers(DeathChestManager deathChests) {
        this.deathChests = deathChests;
    }

    /** Registers or unregisters the listener, when the plugin is enabled and after every reload. */
    void configure(Plugin plugin, boolean ownerOnly) {
        HandlerList.unregisterAll(this);
        if (ownerOnly) {
            plugin.getServer().getPluginManager().registerEvents(this, plugin);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemMove(InventoryMoveItemEvent event) {
        deathChests.onItemMove(event);
    }
}
