package de.withfriends;

import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * One page of /missing, drawn as a dialog or as a chest menu.
 *
 * @param about    what the page is about, without a click
 * @param entries  the advancements, or the missing parts of one
 * @param back     the button to the list, or null on the list itself
 * @param previous the button to the page before, or null on the first one
 * @param next     the button to the page after, or null on the last one
 */
record MissingPage(Component title, Entry about, List<Entry> entries, Entry back, Entry previous, Entry next, Component close) {

    /** @param onClick what a click does, or null if there is nothing to click */
    record Entry(Component name, List<Component> lines, ItemStack icon, Runnable onClick) {
    }

    interface View {
        /** How many entries fit on a page. */
        int pageSize();

        void show(Player player, MissingPage page);
    }
}
