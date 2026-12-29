<p align="center">
  <img src="https://github.com/nicki41/withfriends/raw/master/assets/withfriends-logo.svg" alt="withfriends logo" width="140">
</p>

**withfriends** is a lightweight and fully configurable quality-of-life plugin designed for small and community-focused Minecraft servers. It adds useful social features, clear player information, a flexible sleep system, and many other convenient additions.

Every module can be enabled or disabled independently in the `config.yml`. All text is fully translatable and ships with **English and German** out of the box - switch with a single setting.

## Features

### Player Information

* Clean and customizable join and leave messages
* Personal join summary showing:

  * currently online players
  * the current in-game day and time
  * your death count
* Player health displayed above name tags
* World prefixes in the player list
* Death counts in the player list, scoreboard, or both
* Persistent tracking of playtime, deaths, and player activity

### Communication and Coordinates

* Private messages via `/msg`, shown identically to both sides as `[world] [sender -> recipient]: message`, and answered with `/r`
* View your own or another player's playtime with `/playtime` and their deaths with `/deaths`
* See who played or died the most with `/playtime top` and `/deaths top`
* Check when a player was last online with `/seen`
* Broadcast your coordinates or send them privately
* Display the distance to another player in the same dimension
* Optional chat formatting with world prefixes
* Hover information for deaths and playtime
* Mention a player with `@name` in chat: the name is highlighted and they hear a sound
* Clickable coordinates in death messages with clipboard support
* One consistent, colored world tag (e.g. a green "[Overworld]") used everywhere a world is shown: tab list, chat, `/coords`, `/msg`, and death messages

### Advancements

* `/missing` shows what you still need for the advancements with several parts, such as the biomes of "Adventuring Time", the food of "A Balanced Diet" or the mobs of "Monsters Hunted" - the ones closest to done on top
* A click shows the missing parts, named in the language of your game
* See which friend already has a missing part ("Anna has been there"), also while they are offline
* One line above the hotbar after progress: "Ice Spikes found, 12 biomes to go"
* `/missing quiet` switches that line off for you, `/missing private` takes you out of what others see
* Works with the advancements of datapacks, too

### AFK System

AFK players are detected automatically, or say so themselves with `/afk` and an optional reason. They can be:

* marked in the player list
* excluded from sleep votes
* protected from damage
* protected from knockback
* protected from being pushed around by mob or player collision

The protections start a few seconds after a player's last action, so `/afk` is no way out of a fight.

### Flexible Sleep System

* Sleep voting based on a percentage or fixed player count
* Automatic exclusion of AFK players
* Thunderstorm skipping
* Phantom timer reset
* Particle and sound effects when the night is skipped

### Death Chests

* Dropped items are placed in a chest instead of scattering on death
* Configurable trigger: always create a chest, or only when lava is nearby
* Configurable persistence: permanent chests, or timed chests that expire with an advance warning
* Optional owner-only access so only the player who died (and admins) can open it
* Automatic double chests when an inventory doesn't fit into a single chest
* Items of players who fall into the void are saved in a chest where they last stood
* Safe from creepers, TNT and other explosions (can be switched off)
* `/deathchest` lists your chests with their coordinates and the time left
* Chests are removed automatically once emptied

### Additional Quality-of-Life Features

* Sit on slabs and stairs with an empty hand
* Open your own Ender Chest with `/enderchest` or `/ec`, or peek into another player's - always read-only for anyone but the owner
* Configure your own Ender Chest as read-only or editable
* Fully customizable text formatting using [MiniMessage](https://docs.advntr.dev/minimessage/format.html)

## Commands

| Command                   | Description                                          |
| ------------------------- | ---------------------------------------------------- |
| `/withfriends reload`     | Reloads the plugin configuration                     |
| `/withfriends status`     | Shows the online player count and active sleep mode  |
| `/afk [reason]`           | Marks you as AFK, or as back                         |
| `/playtime [player]`      | Shows your own or another player's playtime          |
| `/playtime top`           | Shows the players with the most playtime             |
| `/deaths [player]`        | Shows your own or another player's deaths            |
| `/deaths top`             | Shows the players with the most deaths               |
| `/seen <player>`          | Shows when a player was last online                  |
| `/coords [player]`        | Broadcasts coordinates or sends them privately       |
| `/distance <player>`      | Shows the distance to a player in the same dimension |
| `/msg <player> <message>` | Sends a formatted private message                    |
| `/reply <message>`, `/r`  | Answers the last private message                     |
| `/deathchest`             | Lists your death chests                              |
| `/missing`                | Shows what you still need for advancements with several parts |
| `/missing quiet`          | Switches the line after progress off, or on again    |
| `/missing private`        | Hides from others what you have, or shows it again   |
| `/enderchest [player]`    | Opens your own or another player's Ender Chest (read-only for others) |
| `/ec [player]`            | Shortcut for `/enderchest`                           |

## Permissions

Everyone may use everything by default. Take a permission away to change that.

| Permission                      | Allows                                                        | Default   |
| ------------------------------- | ------------------------------------------------------------- | --------- |
| `withfriends.admin`             | `/withfriends reload` and `status`, opening locked death chests | operators |
| `withfriends.enderchest`        | `/enderchest` for the own Ender Chest                         | everyone  |
| `withfriends.enderchest.others` | looking into the Ender Chests of other players                | everyone  |
| `withfriends.sit`               | sitting on slabs and stairs                                   | everyone  |
| `withfriends.missing`           | `/missing`, the line above the hotbar after progress, and being shown to friends | everyone  |
| `withfriends.<command>`         | `afk`, `playtime`, `deaths`, `seen`, `coords`, `distance`, `msg` (with `/reply`), `deathchest` | everyone |

## Configuration

All features can be configured independently. The generated `config.yml` contains detailed comments and examples. All display text lives separately in `plugins/withfriends/lang/en.yml` and `lang/de.yml`.

Available settings include:

* `general.language`: `en` or `de` - all text, both bundled languages fully translated
* enabling or disabling individual modules
* death count display location
* death message visibility
* death chest trigger (always / lava-only) and persistence (permanent / timed)
* the shared, colored world tags used everywhere a world is shown
* Ender Chest editing permissions (your own chest only - viewing others is always read-only)
* percentage-based or fixed sleep voting
* AFK protection, including collision immunity
* chat and player-list formatting
* `/missing`: who has what, the line after progress, datapack advancements, advancements to leave out

After making changes, reload the configuration with `/withfriends reload`. After an update, new settings and texts are added to your files, your own changes stay as they are.

The plugin sends anonymous usage statistics (plugin, Minecraft and Java version, player counts, a random installation id). `telemetry.enabled: false` switches them off completely.

## Installation

1. Download the latest JAR file.
2. Place it inside your server's `plugins` directory.
3. Start or restart the server.
4. Adjust `plugins/withfriends/config.yml` if needed.
5. Run `/withfriends reload` or restart the server again.

## Requirements

* **Minecraft:** Java Edition 1.21.1 to 26.3
* **Server software:** Paper or Purpur
* **Java:** 21 or newer (26.1 and newer need Java 25)

## Player Data

Death counts, playtime, last join times, and last-seen timestamps are stored by UUID.

The data is saved in:

```text
plugins/withfriends/players.json
```

The human-readable JSON format keeps player data correctly assigned even when a player changes their username.

Active death chests (location, owner, and expiry time) are stored the same way in:

```text
plugins/withfriends/deathchests.json
```

so timed expiry and owner-only locks survive a server restart. The chest blocks themselves carry a mark, so that another chest at the same place is never locked or removed. Death chests from version 1.0.5 have no mark: they are only listed, as long as there is something in them.

What players have of the advancements with several parts is stored in:

```text
plugins/withfriends/advancements.json
```

The server only knows this about players who are online, so the plugin remembers it from the moment it is installed: an offline friend shows up in `/missing` after their first visit since then. Nothing is stored about players who use `/missing private` or don't have the permission `withfriends.missing`, and `missing.show-who-has-it: false` deletes what is there about everyone. In a new world everyone starts from zero, here as well.

## Compatibility

`/missing` opens a dialog on Minecraft 1.21.7 and newer, and a chest menu on older versions. Before 1.21.4 the server does not tell plugins whether an advancement of a datapack needs all of its parts or just one, so it shows up in `/missing` with the first part a player has.

Other plugins may already provide commands such as `/msg` or `/ec`. If a conflict occurs, use the namespaced command instead:

```text
/withfriends:msg
/withfriends:ec
```

## Feature Requests

New ideas and feature requests are always very welcome! If you have a suggestion for improving **withfriends**, feel free to [open an issue](https://github.com/nicki41/withfriends/issues) and share it.

## Links

* [Source code on GitHub](https://github.com/nicki41/withfriends)
* [Report an issue or suggest a feature](https://github.com/nicki41/withfriends/issues)

## License

**withfriends** is free and open-source software distributed under the [GNU General Public License v3.0](https://github.com/nicki41/withfriends/blob/master/LICENSE).
