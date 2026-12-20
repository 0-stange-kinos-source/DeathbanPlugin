# Deathban

Temporary deathbans for **PaperMC 1.21.x** (Java 21). Made to run next to NickPlugin.

- When a player dies, they are banned for the configured time and kicked. There is **no** "got deathbanned" broadcast.
- Bans, permissions and the bypass list always use the real UUID / real name. NickPlugin only changes packets,
  so nicked players are handled correctly. Use real names in `/deathban unban` and `/deathban bypass`.
- Bots (VexBot / NPC players) are not banned. For them the `vexbot.remove-command` from the config is run.

## Commands (permission `deathban.admin`)

| Command | Effect |
|---|---|
| `/deathban enable` / `disable` | turn deathbans on or off |
| `/deathban time <duration>` | e.g. `30s`, `15m`, `2h`, `1d` |
| `/deathban status` | state, duration and number of bypassed players |
| `/deathban unban <player>` | remove a deathban |
| `/deathban bypass add\|remove <player>` / `list` | players who are never banned |

## Permissions

- `deathban.admin` - manage the system (default: op)
- `deathban.bypass` - never banned on death (default: op)
- `deathban.*` - both

## Build

Same as NickPlugin: upload the files to a GitHub repository, the workflow builds the JAR (Actions -> Artifacts),
or run `mvn clean package` locally. Compiled against Paper API 1.21.11.
