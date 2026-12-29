# Changelog

Format follows [Keep a Changelog](https://keepachangelog.com/), versions follow
[Semantic Versioning](https://semver.org/).

## [1.2.0] - 2026-12-29

`/missing` shows what you still need for the advancements that want everything: every biome, every food,
every mob. Existing configs, language files and player data keep working; the new settings are added to
them.

### Added

- `/missing` lists the advancements with several parts and how far you are, the ones closest to done on
  top. A click shows the missing parts, named in the language of your game. It is a dialog on 1.21.7 and
  newer, and a chest menu on older versions.
- "Anna has been there": `/missing` shows which friend already has a missing part, also while they are
  offline. The plugin remembers this from now on, so everyone shows up after their next visit.
  `/missing private` takes you out of it.
- One line above the hotbar after progress, such as "Ice Spikes found, 12 biomes to go". `/missing quiet`
  switches it off for you.
- Settings for it: `missing.show-who-has-it`, `missing.action-bar`, `missing.include-datapack-advancements`,
  `missing.hidden` for advancements to leave out, and `features.missing` to switch everything off.
- The permission `withfriends.missing`, granted to everyone by default.

## [1.1.0] - 2026-12-29

Death chests you can rely on, more to do for everyone, and support for Minecraft 1.21.1 and newer.
Existing configs, language files and player data keep working; new settings are added to them.

Death chests that were placed by 1.0.5 can't be told apart from normal chests. `/deathchest` lists
them as long as there is something in them, but they are not locked, protected, removed when empty,
or expired any more.

### Added

- `/afk [reason]`: say that you are away before the timer does.
- `/reply` (`/r`) answers the last private message. `/msg` also works from the console, and tells you
  when the recipient is AFK.
- `/deaths [player]`, and `/playtime top` and `/deaths top` with the ten highest values.
- Chat mentions: `@name` is highlighted, and the player hears a sound.
- `/deathchest` lists your death chests with their coordinates and the time left.
- Death chests for players who fall into the void, placed where they last stood.
- Death chests are safe from creepers, TNT and withers (`death-chest.explosion-proof`).
- `death-messages.show-cause` keeps Minecraft's message with the cause of death and adds the location.
- A permission for every command, for sitting, and for looking into other players' Ender Chests. All
  of them are granted to everyone by default.
- Support for Minecraft 1.21.1 to 26.3 with Java 21. Before, only 26.3 with Java 25 was supported.
- New settings and texts are added to existing `config.yml` and language files, with their comments.
- New players start with the deaths and playtime the server has already counted for them.

### Fixed

- All items were lost when a player died in the void with death chests switched on.
- Large inventories got two single chests next to each other instead of a double chest. What did not
  fit into the first one was dropped on the ground.
- Items were doubled when another plugin or a setting let players keep their inventory after the
  death chest was filled, and deaths cancelled by other plugins were counted.
- Death chests with `owner-only` could be broken or emptied with a hopper by everyone. A chest placed
  later at the same spot was locked, or removed when the old one expired.
- An editable Ender Chest opened with `/ec` was a copy that was only saved when it was closed. It is
  the real one now.
- `players.json` and `deathchests.json` were overwritten with empty data if they could not be read. The
  broken file is kept now.
- Players stayed without collision after a crash while they were AFK, and were taken out of the
  scoreboard team of another plugin.
- `/afk` protection no longer stops `/kill` and the void. Looking around, using inventories and
  chatting without `custom-chat` count as activity.
- The sleep vote is counted again when someone goes AFK, comes back or changes the world. A daytime
  thunderstorm is no longer announced as skipped when `sleep.clear-weather` is off.
- Players who were online when the server stopped had no or an old time in `/seen`, and players who
  were online during `/reload` lost their playtime.
- Vanished players showed up in `/msg`, `/seen`, `/distance`, `/coords`, tab completion and the join
  summary.
- Sitting ignored protected areas, put players into the wrong height on upper slabs and upside-down
  stairs, allowed two players on one seat, and left them inside the block when standing up.
- `death-messages` only worked together with `deaths`.
- Extra worlds were always shown as Overworld. They have their own name and use
  `world-prefixes.custom`.
- Texts with old `§` color codes caused errors.
- A read-only Ender Chest that was open while a plugin manager disabled the plugin could be emptied,
  which doubled the items.
- A few texts were always English, and the German ones had no umlauts. An existing `lang/de.yml` keeps
  its texts as they are: delete it and run `/withfriends reload` to get the new ones.
- A `config.yml` that has a syntax error or can't be read no longer switches the usage statistics on.
