<div align="center">

# ⚔ Death Rematch
### *Are You Not Entertained?*

A **server-only** Minecraft Forge 1.20.1 mod that lets a slain player **call out their killer** to a high-stakes, axes-only rematch inside a weathered Roman Colosseum suspended in The End.

![Minecraft](https://img.shields.io/badge/Minecraft-1.20.1-62B47A?style=flat-square)
![Forge](https://img.shields.io/badge/Forge-47.4.32-3E4A59?style=flat-square)
![Java](https://img.shields.io/badge/Java-17-D4B483?style=flat-square)
![Side](https://img.shields.io/badge/Side-Server--Only-6EE7B7?style=flat-square)

</div>

---

## Overview

When one player kills another, the **victim** gets to decide whether to accept the loss or **raise a rematch challenge**.

If they challenge:
- The **killer's inventory locks immediately** so they can't stash, drop, or destroy their loot before answering.
- If the killer accepts, both players are stripped down to **an iron axe each**, sealed inside opposing **iron-bar gladiator chambers** in The End Colosseum, and released into the pit after a 5-second countdown.
- **Winner takes all** — the loser's full inventory is placed in vanilla chest(s) beside the winner's return point.
- If the **original victim wins**, their death is **completely erased** from both the vanilla `deaths` statistic and every `deathCount` scoreboard objective.

> **No client mod required.** Pure server-side logic using vanilla chat, titles, action bars, particles, sounds, and chests (`displayTest="IGNORE_SERVER_VERSION"`).

---

## Duel Flow

```mermaid
flowchart LR
    A["IDLE"] -->|PvP Kill| B["OFFERED<br/>(Victim: Challenge / Skip)"]
    B -->|Skip / Timeout / Disconnect| A
    B -->|Victim clicks Challenge| C["PROMPTED<br/>(Killer locked: Accept / Decline)"]
    C -->|Decline / Timeout / Disconnect| A
    C -->|Killer clicks Accept| D["PREPARING<br/>(Chambers closed · 5s countdown)"]
    D -->|Gates open| E["FIGHTING<br/>(Axes-only · 3m limit)"]
    E -->|0 HP / Forfeit| F["RESOLVING<br/>(Restore · Crate · Death Count)"]
    E -->|Timeout| A
    F --> A
```

### In-Game Chat & Controls

Designed to stay clean and understated — no walls of text or noisy borders:

```text
Rematch · Killed by Killer. Raise a rematch? (30s)
  Your drops are held until you decide.
  [Challenge]   [Skip]
```

```text
Rematch · Victim challenged you to an axes-only duel (30s).
  Your inventory is wagered and locked until you decide.
  [Accept]   [Decline]
```

During the fight, both duelists see a minimal action-bar HUD:

```text
2:47  ·  Victim 18.0 hp
```

---

## The End Colosseum

Run `/rematch colosseum` once as an operator to generate a weathered Roman Colosseum far out in `minecraft:the_end` at **`(5000, 100, 5000)`** — over 7,000 blocks away from the main island and dragon fight.

- **Weathered ruin architecture:** tapered deepslate/cobblestone underside, mossy stone & cracked brick podium wall, stepped amphitheater tiers with moss overgrowth, draped vines, broken arched outer facade crowned with flickering campfires.
- **Clean PvP pit:** flat sandy/mossy floor with a subtle sandstone medallion and invisible vanilla `Light` blocks above so visibility stays crisp against The End sky.
- **Gladiator chambers & portcullis gates:** opposing dimly lit chambers (West = Victim, East = Killer) with hanging lanterns, iron-bar peep windows, and **3×3 iron-bar gates**. Gates stay sealed during the 5-second countdown, slam open with iron-door/piston audio and smoke on `Fight`, and reset closed after every duel.

*(Prefer your own arena? Use `/rematch setarena <pos1> <pos2>` in any dimension.)*

---

## Outcomes

| | Victim Wins | Killer Wins |
|---|---|---|
| **Winner's items** | Original pre-kill items returned | Pre-duel inventory returned |
| **Reward crate** | Killer's full inventory in chest(s) | Victim's full inventory in chest(s) |
| **Death counter** | Erased (vanilla `deaths` stat + `deathCount` scoreboards) | Original kill stands |
| **Loser** | Returns with empty inventory | Returns to spawn with empty inventory |

- Reward crates use **1 single chest** (≤ 27 stacks) or **2 adjacent chests forming a double chest** (> 27 stacks), placed near the winner's return point without overwriting existing blocks.
- Both players receive their saved XP and potion effects back.
- With `keepInventory = true`, no items are wagered — the duel decides only the victim's death counter.

---

## Anti-Stash Killer Loot-Lock

The instant a victim raises the challenge (`PROMPTED` and `PREPARING`), the killer's inventory is locked down server-side until they decline or enter the arena:

- Auto-closes any open container on challenge start.
- Blocks opening chests, barrels, shulkers, ender chests, hoppers, furnaces, anvils, crafting tables, lecterns, etc.
- Cancels `ItemTossEvent` and returns dropped stacks directly to inventory with a full sync.
- Blocks block breaking/placing, entity interactions (item frames, armor stands, chest boats/minecarts, donkeys/mules, villagers), and risky items (buckets, bundles, ender pearls, chorus fruit, flint & steel, fire charges, throwable potions, spawn eggs).
- Blocks commands (except `/rematch accept`, `/rematch decline`, and OP `/rematch cancel` / `status`), teleports, and portals.
- Cancels incoming damage and death so the killer cannot wipe loot via lava or void suicide.

---

## Duel Rules

- **Axes-only direct melee damage** from your opponent.
- **Fall damage is off.**
- No item drops, pickups, block breaking/placing, commands, teleports, or portals.
- Spectators and other players are kept outside the arena radius and cannot interfere or deal damage.
- **One rematch at a time** — PvP kills during an active rematch behave normally.
- **3-minute fight timer** — if time expires, both players are restored and the victim's held drops fall at the original death location.

---

## Commands

### Player Commands
| Command | Description |
|---|---|
| `/rematch challenge` | *(Victim, during `OFFERED`)* Raise a rematch challenge against your killer |
| `/rematch skip` | *(Victim, during `OFFERED`)* Skip the rematch and drop your items normally |
| `/rematch accept` | *(Killer, during `PROMPTED`)* Accept the challenge and enter the arena |
| `/rematch decline` | *(Killer, during `PROMPTED`)* Decline the challenge and release the victim's loot |

### Operator Commands *(Permission Level 2)*
| Command | Description |
|---|---|
| `/rematch colosseum` | Generate/rebuild the End Colosseum at `(5000, 100, 5000)` and link its chambers |
| `/rematch setarena <pos1> <pos2>` | Set custom fighter spawn points in your current dimension |
| `/rematch cancel` | Abort an active rematch and restore everyone |
| `/rematch toggle` | Enable or disable Death Rematch |
| `/rematch status` | Show enabled state, current state machine phase, and linked arena |

---

## Persistence & Edge Cases

- **Crash / restart safe:** Active duel state, held victim drops, pre-kill death counters, player snapshots, arena config, and offline `pendingRestores` are persisted in overworld `SavedData` (`deathrematch_data`). On restart after an interruption, the duel is canceled and all players/items are safely restored.
- **Disconnects:**
  - During `OFFERED` or `PROMPTED`: cancels cleanly and drops victim's held items at the death site.
  - During `PREPARING` / `FIGHTING`: disconnecting player forfeits; their post-match state is restored on next login.
- **Arena not set:** Deaths remain completely normal with no prompt.

---

## Installation & Building

### Server Installation
1. Grab `deathrematch-1.0.0.jar` from `build/libs/` (or build from source below).
2. Drop it into your Forge 1.20.1 server's **`mods/`** folder — players do **not** need to install it.
3. Start the server and run **`/rematch colosseum`** as an operator (or `/rematch setarena <pos1> <pos2>` for a custom arena).

### Building from Source
Requires **Java 17**.

```bash
./gradlew build
```

The remapped production JAR is output to:
```text
build/libs/deathrematch-1.0.0.jar
```

### Local Testing
1. Start a dedicated server:
   ```bash
   ./gradlew runServer
   ```
   *(Ensure `online-mode=false` in `run/server.properties` for offline test usernames.)*
2. Launch two Minecraft 1.20.1 clients with different usernames:
   ```bash
   ./gradlew runClient --args="--username Victim"
   ./gradlew runClient --args="--username Killer"
   ```
3. Connect both to `localhost:25565`, OP one player, run `/rematch colosseum`, and test!

---

## Project Structure

```text
src/main/java/com/ayush/deathrematch/
├── DeathRematchMod.java      # @Mod entry point & lifecycle hooks
├── RematchState.java         # IDLE → OFFERED → PROMPTED → PREPARING → FIGHTING → RESOLVING
├── RematchSavedData.java     # Persistent NBT SavedData & offline pending restores
├── PlayerSnapshot.java       # Full player inventory, armor, offhand, XP, position & effects snapshot
├── ColosseumBuilder.java     # Weathered End Colosseum generator & portcullis gate control
├── RematchManager.java       # State machine, timers, crates, death counter reset & recovery
├── RematchEvents.java        # Kill/drop capture, killer loot-lock & duel combat/world rules
├── RematchMessages.java      # Sleek chat cards, clickable controls, titles, action bars & audio
└── RematchCommands.java      # Brigadier /rematch command registration
```
