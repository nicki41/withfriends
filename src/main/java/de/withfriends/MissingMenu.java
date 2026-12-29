package de.withfriends;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/** Draws /missing as a chest menu, for servers without dialogs. */
final class MissingMenu implements ReadOnlyMenu {
    private static final int ROW = 9;
    private static final int BACK = 0;
    private static final int PREVIOUS = 3;
    private static final int ABOUT = 4;
    private static final int NEXT = 5;

    private final Inventory inventory;
    private final Map<Integer, Runnable> clicks = new HashMap<>();

    private MissingMenu(MissingPage page) {
        int lastRow = (page.entries().size() + ROW - 1) / ROW * ROW;
        inventory = Bukkit.createInventory(this, lastRow + ROW, page.title());
        for (int slot = 0; slot < page.entries().size(); slot++) {
            put(slot, page.entries().get(slot));
        }
        for (int slot = lastRow; slot < lastRow + ROW; slot++) {
            inventory.setItem(slot, pane());
        }
        put(lastRow + BACK, page.back());
        put(lastRow + PREVIOUS, page.previous());
        put(lastRow + ABOUT, page.about());
        put(lastRow + NEXT, page.next());
    }

    /** The other way to draw the same pages. */
    static final class View implements MissingPage.View {
        @Override
        public int pageSize() {
            return 5 * ROW;
        }

        @Override
        public void show(Player player, MissingPage page) {
            player.openInventory(new MissingMenu(page).getInventory());
        }
    }

    @Override
    public void clicked(int slot) {
        Runnable click = clicks.get(slot);
        if (click != null) {
            click.run();
        }
    }

    private void put(int slot, MissingPage.Entry entry) {
        if (entry == null) {
            return;
        }
        ItemStack item = entry.icon().clone();
        item.setAmount(1);
        item.editMeta(meta -> {
            meta.displayName(upright(entry.name()));
            meta.lore(entry.lines().stream().map(MissingMenu::upright).toList());
            meta.addItemFlags(ItemFlag.values());
        });
        inventory.setItem(slot, item);
        if (entry.onClick() != null) {
            clicks.put(slot, entry.onClick());
        }
    }

    private static ItemStack pane() {
        ItemStack pane = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        pane.editMeta(meta -> meta.setHideTooltip(true));
        return pane;
    }

    /** Names and descriptions of items are italic unless they say otherwise. */
    private static Component upright(Component text) {
        return text.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
