package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.Test;

class ListenersTest {
    /** One listener anywhere makes the server create this event for every item a hopper moves. */
    @Test
    void hoppersAreOnlyWatchedWhileDeathChestsAreLocked() {
        Plugin plugin = mock(Plugin.class);
        Server server = mock(Server.class);
        PluginManager plugins = mock(PluginManager.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.getPluginManager()).thenReturn(plugins);
        DeathChestHoppers hoppers = new DeathChestHoppers(mock(DeathChestManager.class));

        hoppers.configure(plugin, false);
        verify(plugins, never()).registerEvents(any(), any());
        hoppers.configure(plugin, true);
        verify(plugins).registerEvents(hoppers, plugin);

        InventoryMoveItemEvent.getHandlerList().register(
                new RegisteredListener(hoppers, (listener, event) -> { }, EventPriority.NORMAL, plugin, true));
        hoppers.configure(plugin, false);
        assertEquals(0, InventoryMoveItemEvent.getHandlerList().getRegisteredListeners().length);
    }

    @Test
    void thePluginItselfDoesNotListenToHoppers() {
        List<Method> handlers = Arrays.stream(WithFriendsPlugin.class.getMethods())
                .filter(method -> Arrays.asList(method.getParameterTypes()).contains(InventoryMoveItemEvent.class))
                .toList();

        assertEquals(List.of(), handlers);
    }

    /** Clicks in the copy are only cancelled while the plugin runs. */
    @Test
    void readOnlyEnderChestsAreClosedWithThePlugin() {
        Player copy = viewerOf(mock(EnderChestViewer.class));
        Player other = viewerOf(null);
        EnderChestViewer.closeAll(List.of(copy, other));

        verify(copy).closeInventory();
        verify(other, never()).closeInventory();
    }

    private static Player viewerOf(InventoryHolder holder) {
        Inventory top = mock(Inventory.class);
        when(top.getHolder(false)).thenReturn(holder);
        InventoryView view = mock(InventoryView.class);
        when(view.getTopInventory()).thenReturn(top);
        Player player = mock(Player.class);
        when(player.getOpenInventory()).thenReturn(view);
        return player;
    }
}
