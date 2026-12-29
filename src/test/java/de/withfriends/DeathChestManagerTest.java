package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Chest;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.MockedStatic;

class DeathChestManagerTest {
    private static final List<BlockFace> FACES = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);

    @TempDir
    Path folder;
    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final PlayerDeathEvent event = mock(PlayerDeathEvent.class);
    private final List<ItemStack> drops = new ArrayList<>(List.of(mock(ItemStack.class)));
    private final WithFriendsPlugin plugin = mock(WithFriendsPlugin.class);
    private DeathChestManager manager;

    @BeforeEach
    void setUp() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("death-chest.owner-only", true);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.configValues()).thenReturn(ConfigValues.from(config, new YamlConfiguration()));
        when(plugin.loadedWorld("world")).thenReturn(world);
        when(plugin.isEnabled()).thenReturn(true);
        when(world.getName()).thenReturn("world");
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(event.getEntity()).thenReturn(player);
        when(event.getDrops()).thenReturn(drops);
        manager = new DeathChestManager(plugin);
    }

    /** No chest can be placed below the world. The items have to stay drops instead of being gone. */
    @Test
    void deathInTheVoidWithoutKnownGroundKeepsTheDrops() {
        when(player.getLocation()).thenReturn(new Location(world, 0, -130, 0));
        manager.handleDeath(event);

        assertEquals(1, drops.size());
        assertTrue(manager.chestsOf(player.getUniqueId()).isEmpty());
    }

    @Test
    void keptInventoryIsNotCopiedIntoAChest() {
        when(event.getKeepInventory()).thenReturn(true);
        manager.handleDeath(event);

        assertEquals(1, drops.size());
        verify(world, never()).getBlockAt(any(Location.class));
    }

    @Test
    void dropsStayIfThereIsNoFreeBlock() {
        Block solid = mock(Block.class);
        when(solid.getWorld()).thenReturn(world);
        when(solid.getRelative(anyInt(), anyInt(), anyInt())).thenReturn(solid);
        when(world.getBlockAt(any(Location.class))).thenReturn(solid);
        when(player.getLocation()).thenReturn(new Location(world, 0, 10, 0));
        manager.handleDeath(event);

        assertEquals(1, drops.size());
        verify(solid, never()).setBlockData(any(), anyBoolean());
    }

    /** Before HIGHEST, other plugins can still cancel the death or keep the inventory: items would double. */
    @Test
    void deathsAreHandledAfterOtherPlugins() throws NoSuchMethodException {
        EventHandler handler = WithFriendsPlugin.class.getMethod("onPlayerDeath", PlayerDeathEvent.class).getAnnotation(EventHandler.class);

        assertEquals(EventPriority.HIGHEST, handler.priority());
        assertTrue(handler.ignoreCancelled());
    }

    @Test
    void chestsWithTheMarkOfTheirRecordAreLockedAndProtected() throws IOException {
        Block chest = chest(10, "id-1", 5);
        load(record(10, "id-1"));

        assertTrue(isProtected(chest));
        assertTrue(isLocked(chest));
        assertEquals(1, manager.chestsOf(player.getUniqueId()).size());
    }

    /** Version 1.0.5 never forgot the chests that were broken by hand. */
    @Test
    void nothingIsProtectedWhereTheChestIsGone() throws IOException {
        Block air = block(10, Material.AIR);
        load(record(10, null));

        assertFalse(isProtected(air), "sand that lands here must not disappear");
        assertTrue(manager.chestsOf(player.getUniqueId()).isEmpty());
        assertFalse(Files.readString(folder.resolve("deathchests.json")).contains("ownerId"));
    }

    /** Placed by a command or another plugin, which no event told us about. */
    @Test
    void otherChestsAtTheSamePlaceAreLeftAlone() throws IOException {
        Block unmarked = chest(10, null, 0);
        Block copied = chest(20, "id-of-another-chest", 0);
        load(record(10, "id-1"), record(20, "id-2"));
        close(unmarked);
        close(copied);

        verify(unmarked, never()).setType(any());
        verify(copied, never()).setType(any());
        assertFalse(isLocked(unmarked));
        assertFalse(isProtected(copied));
        assertTrue(manager.chestsOf(player.getUniqueId()).isEmpty());
    }

    /** They may belong to someone else by now, or still hold the items of the player who died. */
    @Test
    void chestsOfOldVersionsAreOnlyListedWhileTheyHoldItems() throws IOException {
        Block full = chest(10, null, 5);
        Block empty = chest(20, null, 0);
        load(record(10, null), record(20, null));

        assertFalse(isLocked(full));
        assertFalse(isProtected(full));
        close(empty);
        verify(empty, never()).setType(any());
        assertEquals(List.of("10 64 10"), manager.chestsOf(player.getUniqueId()).stream().map(DeathChestManager.ChestRecord::coordinates).toList());
        assertEquals(0, manager.chestsOf(player.getUniqueId()).getFirst().expireAt, "an old chest never expires");
    }

    @Test
    void recordsOfOldVersionsAreCheckedOnce() throws IOException {
        Chunk chunk = mock(Chunk.class);
        when(world.getChunkAtAsync(anyInt(), anyInt(), anyBoolean())).thenReturn(CompletableFuture.completedFuture(chunk));
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        when(scheduler.runTask(any(), any(Runnable.class))).thenAnswer(call -> {
            call.<Runnable>getArgument(1).run();
            return null;
        });
        chest(10, null, 5);
        chest(20, null, 0);
        block(30, Material.AIR);
        chest(40, "id-4", 0);
        load(record(10, null), record(20, null), record(30, null), record(40, "id-4"));
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
            manager.checkUnmarkedChests();
        }

        String saved = Files.readString(folder.resolve("deathchests.json"));
        assertTrue(saved.contains("world,10,64,10") && saved.contains("world,40,64,10"), saved);
        assertFalse(saved.contains("world,20,64,10") || saved.contains("world,30,64,10"), saved);
    }

    private boolean isProtected(Block block) {
        EntityChangeBlockEvent change = mock(EntityChangeBlockEvent.class);
        when(change.getBlock()).thenReturn(block);
        manager.onEntityChange(change);
        return mockingDetails(change).getInvocations().stream().anyMatch(call -> call.getMethod().getName().equals("setCancelled"));
    }

    private boolean isLocked(Block block) {
        Player stranger = mock(Player.class);
        when(stranger.getUniqueId()).thenReturn(UUID.randomUUID());
        AtomicBoolean cancelled = new AtomicBoolean();
        Cancellable attempt = mock(Cancellable.class);
        doAnswer(call -> {
            cancelled.set(call.getArgument(0));
            return null;
        }).when(attempt).setCancelled(anyBoolean());
        manager.onBreak(block, stranger, attempt);
        return cancelled.get();
    }

    private void close(Block block) {
        Inventory inventory = mock(Inventory.class);
        org.bukkit.block.Chest state = (org.bukkit.block.Chest) block.getState(false);
        when(inventory.getHolder(false)).thenReturn(state);
        InventoryCloseEvent close = mock(InventoryCloseEvent.class);
        when(close.getInventory()).thenReturn(inventory);
        manager.onInventoryClose(close);
    }

    private Block block(int x, Material type) {
        Block block = mock(Block.class);
        when(block.getWorld()).thenReturn(world);
        when(block.getX()).thenReturn(x);
        when(block.getY()).thenReturn(64);
        when(block.getZ()).thenReturn(10);
        when(block.getType()).thenReturn(type);
        when(world.getBlockAt(x, 64, 10)).thenReturn(block);
        return block;
    }

    private Block chest(int x, String mark, int items) {
        Block block = block(x, Material.CHEST);
        PersistentDataContainer data = mock(PersistentDataContainer.class);
        when(data.get(any(NamespacedKey.class), eq(PersistentDataType.STRING))).thenReturn(mark);
        Inventory inventory = mock(Inventory.class);
        when(inventory.isEmpty()).thenReturn(items == 0);
        org.bukkit.block.Chest state = mock(org.bukkit.block.Chest.class);
        when(state.getBlock()).thenReturn(block);
        when(state.getPersistentDataContainer()).thenReturn(data);
        when(state.getBlockInventory()).thenReturn(inventory);
        when(state.getBlockData()).thenReturn(mock(Chest.class));
        when(block.getState()).thenReturn(state);
        when(block.getState(false)).thenReturn(state);
        return block;
    }

    private String record(int x, String id) {
        return """
                "world,%d,64,10": {%s"world": "world", "x": %d, "y": 64, "z": 10, "x2": -2147483648, "y2": 0, "z2": 0,
                "ownerId": "%s", "ownerName": "Nick", "createdAt": 1, "expireAt": %d}""".formatted(x,
                id == null ? "" : "\"id\": \"" + id + "\", ", x, player.getUniqueId(), id == null ? 1 : 0);
    }

    private void load(String... records) throws IOException {
        Files.writeString(folder.resolve("deathchests.json"), "{" + String.join(",", records) + "}");
        manager.load();
    }

    @ParameterizedTest
    @EnumSource(value = BlockFace.class, names = {"NORTH", "EAST", "SOUTH", "WEST"})
    void doubleChestsFaceAcrossTheirTwoHalves(BlockFace towardsSecondary) {
        for (BlockFace preferred : FACES) {
            BlockFace facing = DeathChestManager.doubleChestFacing(towardsSecondary, preferred);

            assertNotEquals(towardsSecondary, facing);
            assertNotEquals(towardsSecondary.getOppositeFace(), facing);
        }
    }

    /** As in the game: seen from the front, a chest facing north has its LEFT half in the west. */
    @Test
    void theLeftHalfHasTheOtherOneClockwise() {
        assertEquals(Chest.Type.LEFT, DeathChestManager.primaryType(BlockFace.NORTH, BlockFace.EAST));
        assertEquals(Chest.Type.RIGHT, DeathChestManager.primaryType(BlockFace.NORTH, BlockFace.WEST));
        assertEquals(Chest.Type.LEFT, DeathChestManager.primaryType(BlockFace.WEST, BlockFace.NORTH));
        assertEquals(Chest.Type.RIGHT, DeathChestManager.primaryType(BlockFace.WEST, BlockFace.SOUTH));
    }
}
