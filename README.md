# GrandLandRefill (v1.0.0)

Lightweight, zero-NMS Paper `1.21+` / `26.2+` plugin that automatically refills depleted main-hand and off-hand stacks (and optionally broken tools/shields) from your inventory — similar to StackRefill.

## Features

- **Depleted Stack Refill:** Automatically pulls a matching stack from your main inventory (slots `9–35`) into your main hand or off-hand when you place the last block, eat the last food, or use the last throwable/consumable.
- **Broken Tool Swap (Configurable):** Automatically swaps in a matching replacement tool or shield when one breaks (`refill-broken-tools: true`).
- **Hotbar-Safe:** Only pulls from inventory rows (`9–35`) by default (`pull-from-hotbar: false`) so your hotbar layout stays intact.
- **Dupe-Safe:** Moves stacks atomically 1 tick after depletion only if the hand slot is empty and no container GUI is open; ignores Creative/Spectator modes and blacklisted items (`TOTEM_OF_UNDYING`).
- **Per-Player & Per-Rank Control:** Gated behind the `grandlandrefill.use` LuckPerms permission node (`require-permission: true`), with a CMI-friendly `/autorefill` toggle (persisted in `players.yml`). Clean tab-complete hides `grandlandrefill:*` and hides `/autorefill` from players without permission.

## Commands & Permissions

| Command | Description | Permission |
| :--- | :--- | :--- |
| `/autorefill [on\|off\|status]` | Toggle or check automatic hand-stack refill | `grandlandrefill.use` |
| `/autorefill reload` | Reload `config.yml` live | `grandlandrefill.admin` (OP) |

## Building from Source

```bash
node build.mjs
```

Outputs `dist/GrandLandRefill-1.0.0.jar`.
