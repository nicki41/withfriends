package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Chest;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class DeathChestManagerTest {
    private static final List<BlockFace> FACES = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);

    @TempDir
    Path folder;
    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final PlayerDeathEvent event = mock(PlayerDeathEvent.class);
    private final List<ItemStack> drops = new ArrayList<>(List.of(mock(ItemStack.class)));
    private DeathChestManager manager;

    @BeforeEach
    void setUp() {
        WithFriendsPlugin plugin = mock(WithFriendsPlugin.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.configValues()).thenReturn(ConfigValues.from(new YamlConfiguration(), new YamlConfiguration()));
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
