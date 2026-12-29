package de.withfriends;

import java.util.Collection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryHolder;

/** Marks an inventory that is only there to be looked at. Every click in it is cancelled. */
interface ReadOnlyMenu extends InventoryHolder {

    /** A click on a slot, after it was cancelled. */
    default void clicked(int slot) {
    }

    /**
     * Closes the ones that are open. Without the plugin nothing cancels the clicks in them any more,
     * and the items could be taken out.
     */
    static void closeAll(Collection<? extends Player> players) {
        for (Player player : players) {
            if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof ReadOnlyMenu) {
                player.closeInventory();
            }
        }
    }
}
