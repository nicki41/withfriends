package de.withfriends;

import de.withfriends.Goal.Standing;
import de.withfriends.MissingPage.Entry;
import de.withfriends.PartNames.Kind;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * /missing: what a player still needs for the advancements with several parts and which friend has it
 * already, and one line above the hotbar after progress.
 */
final class StillMissing {
    private static final String PERMISSION = "withfriends.missing";
    private static final int NAMES_SHOWN = 2;
    /** Asked only once: after a plugin manager has disabled the plugin, looking for a class fails. */
    private static final boolean DIALOGS = hasDialogs();

    private final WithFriendsPlugin plugin;
    private final PlayerDataStore players;
    private final AdvancementMemory memory;
    private final PartNames partNames;
    private final MissingPage.View view;
    /** The criteria players got since the last tick, by advancement. */
    private final Map<UUID, Map<NamespacedKey, List<String>>> progress = new HashMap<>();
    /** All advancements with several parts. Null until somebody needs them. */
    private Map<NamespacedKey, Goal> goals;

    StillMissing(WithFriendsPlugin plugin, PlayerDataStore players) {
        this.plugin = plugin;
        this.players = players;
        memory = new AdvancementMemory(dataFile(plugin));
        partNames = new PartNames(PartNames::serverTextKey, (advancement, part) -> values().partName(advancement, part));
        view = DIALOGS ? new MissingDialog() : new MissingMenu.View();
    }

    private static Path dataFile(WithFriendsPlugin plugin) {
        return plugin.getDataFolder().toPath().resolve("advancements.json");
    }

    private static boolean hasDialogs() {
        try {
            Class.forName("io.papermc.paper.dialog.Dialog", false, StillMissing.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException exception) {
            return false;
        }
    }

    private ConfigValues values() {
        return plugin.configValues();
    }

    void load() {
        try {
            memory.load(Bukkit.getWorlds().getFirst().getUID());
        } catch (IllegalStateException exception) {
            plugin.getLogger().warning(exception.getMessage() + "; /missing starts without knowing who has what. The choices "
                    + "of players are lost, too: they have to use /missing private and /missing quiet again.");
        }
    }

    void save() {
        try {
            memory.save();
        } catch (IllegalStateException exception) {
            plugin.getLogger().warning(exception.getMessage());
        }
    }

    /** The configuration or the advancements of the server have changed. */
    void reload() {
        goals = null;
        if (!values().missingShowsWho()) {
            memory.forgetEveryone();
            save();
        }
        Bukkit.getOnlinePlayers().forEach(this::remember);
    }

    /** Takes over what a player has now, also what they got without this plugin or have lost. */
    void remember(Player player) {
        if (!values().enabled("missing") || !values().missingShowsWho()) {
            return;
        }
        // Without the permission they could not use /missing private.
        if (!player.hasPermission(PERMISSION)) {
            memory.forget(player.getUniqueId());
            return;
        }
        Map<NamespacedKey, Collection<String>> found = new HashMap<>();
        for (NamespacedKey key : goals().keySet()) {
            Advancement advancement = Bukkit.getAdvancement(key);
            if (advancement != null) {
                found.put(key, player.getAdvancementProgress(advancement).getAwardedCriteria());
            }
        }
        memory.remember(player.getUniqueId(), found);
    }

    private Map<NamespacedKey, Goal> goals() {
        if (goals == null) {
            Map<NamespacedKey, Goal> found = new HashMap<>();
            for (Iterator<Advancement> all = Bukkit.advancementIterator(); all.hasNext(); ) {
                AdvancementParts.read(all.next()).ifPresent(goal -> found.put(goal.key(), goal));
            }
            goals = found;
        }
        return goals;
    }

    /** How far a player is, or null if this advancement is not shown to them. */
    private Standing standing(Player player, Goal goal) {
        Advancement advancement = Bukkit.getAdvancement(goal.key());
        if (advancement == null || !values().missingLists(goal.key())) {
            return null;
        }
        AdvancementProgress progress = player.getAdvancementProgress(advancement);
        Standing standing = goal.standing(progress.getAwardedCriteria());
        // Hidden advancements are a surprise until they are done.
        boolean secret = advancement.getDisplay().isHidden() && !progress.isDone();
        return secret || !standing.needsSeveral(progress.isDone()) ? null : standing;
    }

    // --- After progress -------------------------------------------------------------------------

    /** Runs for every criterion, also the thousands that unlock recipes. */
    void gotCriterion(Player player, AdvancementProgress current, String criterion) {
        NamespacedKey advancement = current.getAdvancement().getKey();
        Goal goal = values().enabled("missing") ? goals().get(advancement) : null;
        // Without the permission nobody could switch any of this off for themselves.
        if (goal == null || !player.hasPermission(PERMISSION)) {
            return;
        }
        if (values().missingShowsWho()) {
            memory.add(player.getUniqueId(), advancement, criterion);
        }
        if (values().missingActionBar() && !memory.isQuiet(player.getUniqueId())
                && goal.completesPart(criterion, current.getAwardedCriteria())) {
            // In the next tick, when everything one action has brought is there: it is a single line.
            if (progress.isEmpty()) {
                Bukkit.getScheduler().runTask(plugin, this::showProgress);
            }
            progress.computeIfAbsent(player.getUniqueId(), key -> new LinkedHashMap<>())
                    .computeIfAbsent(advancement, key -> new ArrayList<>()).add(criterion);
        }
    }

    private void showProgress() {
        Map<UUID, Map<NamespacedKey, List<String>>> all = Map.copyOf(progress);
        progress.clear();
        all.forEach((uuid, criteria) -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                Component line = progressLine(player, criteria);
                if (line != null) {
                    player.sendActionBar(line);
                }
            }
        });
    }

    /** The line for the advancement that is closest to done, or null if nothing is worth one. */
    private Component progressLine(Player player, Map<NamespacedKey, List<String>> criteria) {
        Standing closest = criteria.keySet().stream().map(goals()::get)
                .filter(goal -> goal != null)
                .map(goal -> standing(player, goal))
                // Minecraft itself announces an advancement that is done.
                .filter(standing -> standing != null && !standing.finished())
                .min(Goal.CLOSEST_FIRST).orElse(null);
        if (closest == null) {
            return null;
        }
        Goal goal = closest.goal();
        Kind kind = partNames.kindOf(goal);
        Map<String, String> numbers = Map.of("count", String.valueOf(closest.missing().size()));
        Map<String, Component> names = Map.of("part", partNames.name(goal.key(), criteria.get(goal.key()).getLast(), kind),
                "advancement", title(goal.key()));
        if (kind != Kind.BIOME) {
            return values().message("missing.progress.other", numbers, names);
        }
        return closest.missing().size() == 1 ? values().message("missing.progress.biome-one", numbers, names)
                : values().message("missing.progress.biome", numbers, names);
    }

    // --- Settings of a player ---------------------------------------------------------------------

    /** @return whether the line above the hotbar is off now */
    boolean toggleQuiet(Player player) {
        boolean quiet = !memory.isQuiet(player.getUniqueId());
        memory.setQuiet(player.getUniqueId(), quiet);
        return quiet;
    }

    /** @return whether others don't see any more what the player has */
    boolean togglePrivate(Player player) {
        boolean hidden = !memory.isPrivate(player.getUniqueId());
        memory.setPrivate(player.getUniqueId(), hidden);
        remember(player);
        // At once, not with the next autosave: a crash must not bring back what others may not see.
        save();
        return hidden;
    }

    // --- The pages ----------------------------------------------------------------------------------

    /** @return false if there is not a single advancement to show */
    boolean open(Player player) {
        return showList(player, 0);
    }

    private boolean showList(Player player, int page) {
        List<Standing> standings = goals().values().stream().map(goal -> standing(player, goal))
                .filter(standing -> standing != null).sorted(Goal.CLOSEST_FIRST).toList();
        if (standings.isEmpty()) {
            return false;
        }
        List<Component> about = new ArrayList<>();
        about.add(values().message("missing.finished", Map.of("done", String.valueOf(standings.stream().filter(Standing::finished).count()),
                "total", String.valueOf(standings.size())), Map.of()));
        if (values().missingActionBar()) {
            about.add(values().message("missing.hint-quiet", Map.of(), Map.of()));
        }
        if (values().missingShowsWho()) {
            about.add(values().message("missing.hint-private", Map.of(), Map.of()));
        }
        Component title = values().message("missing.title", Map.of(), Map.of());
        show(player, new Entry(title, about, new ItemStack(Material.KNOWLEDGE_BOOK), null),
                standings, standing -> listEntry(player, standing), page,
                other -> showList(player, other), null);
        return true;
    }

    private Entry listEntry(Player player, Standing standing) {
        NamespacedKey key = standing.goal().key();
        Component name = values().message(standing.finished() ? "missing.entry-done" : "missing.entry", numbers(standing),
                Map.of("advancement", title(key)));
        return new Entry(name, List.of(description(key)), icon(key), click(player, () -> showParts(player, key, 0)));
    }

    private void showParts(Player player, NamespacedKey key, int page) {
        Goal goal = goals().get(key);
        Standing standing = goal == null ? null : standing(player, goal);
        if (standing == null) {
            // Not there any more after /reload or a changed configuration.
            showList(player, 0);
            return;
        }
        Kind kind = partNames.kindOf(goal);
        Component title = values().message("missing.parts-title", numbers(standing), Map.of("advancement", title(key)));
        List<Component> about = List.of(description(key), values().message(
                standing.finished() ? "missing.nothing-missing" : "missing.these-missing",
                Map.of("count", String.valueOf(standing.missing().size())), Map.of()));
        show(player, new Entry(title, about, icon(key), null),
                standing.missing(), part -> partEntry(player, goal, part, kind), page,
                other -> showParts(player, key, other), () -> showList(player, 0));
    }

    private Entry partEntry(Player player, Goal goal, List<String> part, Kind kind) {
        Component name = Component.join(JoinConfiguration.separator(values().message("missing.or", Map.of(), Map.of())),
                part.stream().map(criterion -> partNames.name(goal.key(), criterion, kind)).toList());
        Component who = values().missingShowsWho() ? who(player, goal, part, kind) : null;
        Material icon = PartNames.icon(kind, part.getFirst());
        return new Entry(values().message("missing.part", Map.of(), Map.of("part", name)), who == null ? List.of() : List.of(who),
                icon == null ? icon(goal.key()) : new ItemStack(icon), null);
    }

    /** "Anna has been there", or null if nobody has. */
    private Component who(Player viewer, Goal goal, List<String> part, Kind kind) {
        // Whoever can be asked right now comes first - unless the viewer must not know that they are online.
        Map<Boolean, List<UUID>> byOnline = memory.whoHas(goal.key(), part).stream()
                .filter(uuid -> !uuid.equals(viewer.getUniqueId()))
                .collect(Collectors.partitioningBy(uuid -> {
                    Player player = Bukkit.getPlayer(uuid);
                    return player != null && viewer.canSee(player);
                }));
        List<String> names = new ArrayList<>(players.names(byOnline.get(true)));
        names.addAll(players.names(byOnline.get(false)));
        if (names.isEmpty()) {
            return null;
        }
        String listed = String.join(", ", names.subList(0, Math.min(names.size(), NAMES_SHOWN)));
        Component shown = names.size() <= NAMES_SHOWN ? Component.text(listed)
                : values().message("missing.who.more", Map.of("players", listed, "count", String.valueOf(names.size() - NAMES_SHOWN)), Map.of());
        Map<String, Component> placeholders = Map.of("players", shown);
        if (kind == Kind.BIOME) {
            return names.size() == 1 ? values().message("missing.who.biome-one", Map.of(), placeholders)
                    : values().message("missing.who.biome", Map.of(), placeholders);
        }
        return names.size() == 1 ? values().message("missing.who.other-one", Map.of(), placeholders)
                : values().message("missing.who.other", Map.of(), placeholders);
    }

    /**
     * Shows what fits on this page, with the buttons that are needed. Only that becomes entries: with
     * big datapacks there can be hundreds of advancements, and thousands of parts.
     */
    private <T> void show(Player player, Entry about, List<T> all, Function<T, Entry> entry, int page, IntConsumer open, Runnable back) {
        int pages = Math.max(1, (all.size() + view.pageSize() - 1) / view.pageSize());
        int shown = Math.clamp(page, 0, pages - 1);
        List<Entry> onPage = all.stream().skip((long) shown * view.pageSize()).limit(view.pageSize()).map(entry).toList();
        view.show(player, new MissingPage(about.name(), about, onPage,
                back == null ? null : button("missing.back", Map.of(), click(player, back)),
                shown == 0 ? null : button("missing.previous", pageNumbers(shown, pages), click(player, () -> open.accept(shown - 1))),
                shown == pages - 1 ? null : button("missing.next", pageNumbers(shown + 2, pages), click(player, () -> open.accept(shown + 1))),
                values().message("missing.close", Map.of(), Map.of())));
    }

    private Entry button(String text, Map<String, String> placeholders, Runnable onClick) {
        return new Entry(values().message(text, placeholders, Map.of()), List.of(), new ItemStack(Material.ARROW), onClick);
    }

    /** Which page a button leads to. */
    private static Map<String, String> pageNumbers(int page, int pages) {
        return Map.of("page", String.valueOf(page), "pages", String.valueOf(pages));
    }

    /** The page may have been open for a while: the feature can be off by now, or the player gone. */
    private Runnable click(Player player, Runnable action) {
        return () -> {
            if (plugin.isEnabled() && player.isOnline() && values().enabled("missing")) {
                // A tick later: an inventory must not be opened while a click in another one is handled.
                Bukkit.getScheduler().runTask(plugin, action);
            }
        };
    }

    private static Map<String, String> numbers(Standing standing) {
        return Map.of("done", String.valueOf(standing.done()), "total", String.valueOf(standing.total()));
    }

    private static Component title(NamespacedKey key) {
        return Bukkit.getAdvancement(key).getDisplay().title();
    }

    private Component description(NamespacedKey key) {
        return values().message("missing.description", Map.of(), Map.of("description", Bukkit.getAdvancement(key).getDisplay().description()));
    }

    private static ItemStack icon(NamespacedKey key) {
        ItemStack icon = Bukkit.getAdvancement(key).getDisplay().icon();
        return icon.isEmpty() ? new ItemStack(Material.PAPER) : icon;
    }
}
