<img src="assets/withfriends-logo.svg" alt="withfriends" width="96" align="right">

# withfriends

[![Build](https://github.com/nicki41/withfriends/actions/workflows/build.yml/badge.svg)](https://github.com/nicki41/withfriends/actions/workflows/build.yml)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue.svg)](LICENSE)
[![Modrinth](https://img.shields.io/badge/Modrinth-withfriends-00AF5C)](https://modrinth.com/plugin/withfriends)

withfriends is a plugin for Paper servers you play on with friends. It lets the
night pass when enough of you sleep, puts your items into a chest when you die,
notices who is AFK, and shows what each of you still needs for the big
advancements. Every part can be switched off on its own.

## What it does

- **Sleeping:** the night, or a thunderstorm, is over when 75 % of the players
  in the Overworld sleep, or a fixed number of them. AFK players do not count.
- **Death chests:** your items lie in a chest instead of on the ground, safe
  from explosions. If you fall into the void, it stands where you last stood.
  `/deathchest` tells you where your chests are.
- **Advancements:** `/missing` lists the biomes, foods or mobs you still need,
  and which friend already has them: "Anna has been there". After progress, a
  line above the hotbar says how many are left.
- **AFK:** after five minutes, or with `/afk`. AFK players are marked in the
  player list and cannot be hurt or pushed. That starts ten seconds after the
  last action, so it is no way out of a fight.
- **Chat:** the world in front of every name, deaths and playtime when you point
  at it, `@name` with a sound, and private messages with `/msg` and `/r`.
- **Who, where, how long:** playtime, deaths, when somebody was last online,
  sharing your coordinates, and the distance to a friend.
- **Player list and names:** the world and the death count in the player list,
  hearts below the name.
- **Joining:** who is online, which day and time it is, and how often you have
  died.
- **Death messages:** with the coordinates; a click copies them.
- **Sitting:** right-click a slab or a stair with an empty hand.

All texts are in English and German and can be changed.

## Requirements

| | Supported versions |
|---|---|
| Paper or Purpur | 1.21.1 - 1.21.11, 26.1 - 26.3 |
| Java | the one your Paper version needs (21 or newer) |

Tried with players on Paper 1.21.1, 1.21.4, 1.21.11 and 26.1.2; on 26.3 only
starting, reloading and the commands in the console. Spigot, CraftBukkit and
Folia are not supported.

## Installation

1. Put the jar from [Modrinth](https://modrinth.com/plugin/withfriends) or the
   [releases](https://github.com/nicki41/withfriends/releases) into `plugins/`
   and restart the server.
2. Change what you like in `plugins/withfriends/config.yml`, then run
   `/withfriends reload`.

There is nothing else to set up. For German texts set `general.language: de`.
After an update, new settings and texts are added to your files; your own
changes stay as they are.

## Commands

| Command | What it does |
|---|---|
| `/missing` | What you still need for the advancements with several parts |
| `/missing quiet`, `/missing private` | Switches the line after progress off; hides what you have from others |
| `/deathchest` | Where your death chests are, and how long they stay |
| `/afk [reason]` | Marks you as AFK, or as back |
| `/msg <player> <message>`, `/reply <message>` | Private messages; also `/tell`, `/whisper` and `/r` |
| `/coords [player]` | Tells your coordinates to everyone, or to one player |
| `/distance <player>` | How far away somebody in the same world is |
| `/seen <player>` | When somebody was last online |
| `/playtime [player]`, `/playtime top` | How long somebody has played; who has played the most |
| `/deaths [player]`, `/deaths top` | How often somebody has died; who has died the most |
| `/enderchest [player]` | A look into your ender chest or somebody else's; also `/ec` |
| `/withfriends reload`, `/withfriends status` | Reads the files again; players online and how sleeping works; also `/wf` |

If another plugin has a command of the same name, write `/withfriends:msg`,
`/withfriends:ec` and so on.

## Permissions

| Permission | Default | Allows |
|---|---|---|
| `withfriends.admin` | operators | `/withfriends`, opening locked death chests |
| `withfriends.enderchest` | everyone | `/enderchest` for your own ender chest |
| `withfriends.enderchest.others` | everyone | Looking into the ender chests of others |
| `withfriends.missing` | everyone | `/missing`, the line after progress, and being shown to friends |
| `withfriends.sit` | everyone | Sitting on slabs and stairs |
| `withfriends.<command>` | everyone | `afk`, `coords`, `deathchest`, `deaths`, `distance`, `msg` (with `/reply`), `playtime`, `seen` |

## Settings

`plugins/withfriends/config.yml` explains all of them. The ones most servers
look at:

| Setting | Default | Meaning |
|---|---|---|
| `features.<name>` | `true` | Switches each part on or off |
| `general.language` | `en` | `en` or `de`; the texts are in `lang/` |
| `sleep.mode` | `percent` | `percent`: `sleep.percent` (75) of the players; `fixed`: `sleep.fixed-players` |
| `death-chest.mode` | `always` | `lava-only`: only when there is lava near the place of death |
| `death-chest.persistence` | `permanent` | `timed`: the chest goes after `death-chest.expire-seconds` (600), and what is left drops |
| `death-chest.owner-only` | `false` | Only the player who died can open the chest |
| `deaths.display` | `tablist` | `tablist`, `scoreboard`, `both` or `none` |
| `death-messages.show-cause` | `false` | `true` keeps Minecraft's message with the cause of death |
| `afk.timeout-seconds` | `300` | After how long somebody is AFK |
| `enderchest.allow-edit` | `false` | `true`: `/enderchest` can change your own chest, not only show it |
| `missing.show-who-has-it` | `true` | `false` hides who has what, and deletes what was remembered |

## Good to know

- **Ender chests:** with the defaults everybody can look into everybody's ender
  chest, but never take anything out. Take `withfriends.enderchest.others` away
  to change that.
- **`/missing` and friends who are offline:** the server only knows the
  advancements of players who are online. withfriends remembers them from the
  day you install it, so a friend shows up after their next visit.
- **`/missing` on older versions:** a dialog on 1.21.7 and newer, a chest menu
  before. Before 1.21.4 an advancement of a datapack that needs only one of its
  parts is listed as if it needed all of them.
- **Death chests from version 1.0.5** are only listed, not locked or removed:
  they carry no mark.
- **Vanished players** of other plugins are left out of lists and messages.

## Files

Everything is in `plugins/withfriends/`:

| File | What is in it |
|---|---|
| `config.yml`, `lang/en.yml`, `lang/de.yml` | Settings and texts, in [MiniMessage](https://docs.papermc.io/adventure/minimessage/format/) format |
| `players.json` | Deaths, playtime and when somebody was last online, by UUID |
| `deathchests.json` | Where the death chests are, whose they are, and how long they stay |
| `advancements.json` | What everybody has of the advancements with several parts; nothing about players who use `/missing private` |

## Usage statistics

withfriends reports anonymous usage statistics every 30 to 45 minutes: a random
installation id, the versions of the plugin, Minecraft and Java, and the number
of online and maximum players. No names, no chat, no addresses, no list of
plugins. `telemetry.enabled: false` in the `config.yml` switches it off
completely.
The totals are [public](https://telemetry.0nicki.de/?plugin=withfriends).

## Support

Bugs and ideas: [issues](https://github.com/nicki41/withfriends/issues). What is
new: [changelog](CHANGELOG.md).

## Building

```bash
mvn package   # target/withfriends-<version>.jar
```

It needs Java 21 or newer and Maven.

## License

[GNU GPL v3.0](LICENSE).
