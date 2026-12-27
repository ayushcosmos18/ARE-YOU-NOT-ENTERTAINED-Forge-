# Death Rematch: Mod Requirements

## 1. Overview
When one player kills another, the killer is offered an axes-only duel. The winner takes the loser's items. If the original victim wins, their death is also erased from the death counter.

- **Target:** Minecraft Java 1.20.1, Forge 47.x, Java 17
- **Side:** server logic only, so players don't need to install it
- **Content:** no new blocks, items, entities or client screens (vanilla chat, titles and chests only)
- **mods.toml:** set `displayTest="IGNORE_SERVER_ONLY"`

## 2. Terms
- **Victim:** the player killed in the original fight
- **Killer:** the player credited with that kill (melee or projectile)

## 3. Flow
1. A player kills another player.
2. The mod holds the victim's drops (nothing falls on the ground) and records their death count from before the kill.
3. The killer gets a clickable chat prompt, `[ACCEPT] [DECLINE]`, with a 30 s timeout. It warns that their whole inventory is at stake. The victim sees "Waiting for your rematch".
4. **Decline or timeout:** the victim's items drop at the death location and the death stands.
5. **Accept:** once the victim has respawned, save both players' inventory, armour, offhand, XP, position, dimension, health, hunger and effects.
6. Clear both, give each one iron axe, restore health and hunger, and teleport them to the arena.
7. Run a 5 s countdown, then fight.
8. The first player to reach 0 health loses. Cancel that death: no death screen, drops or counter change.

## 4. Outcomes
| | Victim wins | Killer wins |
|---|---|---|
| Winner's own items | Original items returned | Pre-duel inventory returned |
| Crate | Killer's items | Victim's items |
| Death counter | Victim's restored to pre-kill value | Victim's death stands |
| Loser | Killer returns with nothing | Victim returns to spawn with nothing |

- The crate is one or two vanilla chests (41 slots can exceed one chest), placed beside the winner's return point. Never overwrite existing blocks.
- "Death counter" means both the vanilla `deaths` statistic and any scoreboard objective using `deathCount`.
- Both players get their saved XP and effects back.

## 5. Duel rules
- Only axe melee damage from the opponent counts. Fall damage is off.
- No item drops, pickups, block breaking or placing, commands, teleports or portals.
- Spectators and other players cannot enter or cause damage.
- One duel at a time. A kill during an active duel behaves as normal.
- Duel time limit: 3 min. On timeout, treat it as a decline and restore both players.

## 6. Admin commands (operator only)
- `/rematch setarena <pos1> <pos2>`: the two fighter start points
- `/rematch cancel`: abort and restore everyone
- `/rematch toggle`: enable or disable the mod

## 7. Edge cases
- **Disconnect during the prompt:** treat as decline.
- **Disconnect during the duel:** that player forfeits. Restore their state on next login.
- **Server stop or crash:** held items and saved player states persist in `SavedData`. On restart, cancel the duel and restore. Items must never be lost or duplicated.
- **`keepInventory` true:** no items are wagered; the duel only affects the death counter.
- **Arena not set:** no prompt, normal death.

## 8. Implementation notes
- `LivingDropsEvent`: capture and cancel the victim's drops.
- `LivingDeathEvent`: detect the original kill; cancel the duel death.
- `LivingHurtEvent` / `LivingAttackEvent`: enforce the damage rules.
- `PlayerEvent.PlayerRespawnEvent`, `PlayerLoggedInEvent`, `PlayerLoggedOutEvent`: state transitions.
- Model the duel as a state machine: `IDLE → PROMPTED → PREPARING → FIGHTING → RESOLVING → IDLE`.

## 9. Acceptance tests
Run a local dedicated server (`gradlew runServer`, `online-mode=false`) with two clients using different usernames.

1. Accept, victim wins: items, crate and death count are correct.
2. Accept, killer wins: items and crate are correct, and the death count includes the original kill only.
3. Decline and timeout: items drop normally.
4. Disconnect in each state: no loss or duplication.
5. Stop the server mid-duel, then restart: both players are restored.
6. A client without the mod can join and play.

## 10. Out of scope
Client UI, queues, multiple arenas, team fights, betting and rankings.
