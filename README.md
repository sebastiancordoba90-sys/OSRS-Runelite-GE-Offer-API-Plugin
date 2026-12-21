# OSRS Runelite GE Offer API Plugin

A RuneLite plugin that publishes your Grand Exchange offers and coin totals as a local JSON file, so any program on
your computer (a spreadsheet, a script, a flipping tool) can follow your trades live.

It only listens to game events. It never clicks, types, opens or confirms anything, and it sends nothing over the
network. The file stays on your computer.

## Where the file is

| OS      | Path |
|---------|------|
| Windows | `%USERPROFILE%\.runelite\plugin-data\osrs-runelite-ge-offer-api\offers.json` |
| macOS / Linux | `~/.runelite/plugin-data/osrs-runelite-ge-offer-api/offers.json` |

The file is replaced in one step (written to a temporary file, then moved), so a reader never sees half a file. It is
rewritten when an offer changes, when your coin count changes, and every 30 seconds as a heartbeat.

## Format (schema `osrs-ge-offer-api`, version 1)

```json
{
  "schema": "osrs-ge-offer-api",
  "version": 1,
  "updatedAt": 1766300000000,
  "loggedIn": true,
  "account": { "hash": -1234567890123, "name": "Player" },
  "coins": { "inventory": 1500000, "bank": 42000000 },
  "offers": [
    { "slot": 0, "state": "BUYING", "type": "buy", "status": "active", "itemId": 4151, "itemName": "Abyssal whip",
      "price": 1500000, "quantity": 2, "filled": 1, "spent": 1490000 },
    { "slot": 1, "state": "EMPTY", "type": null, "status": "empty", "itemId": null, "itemName": null,
      "price": 0, "quantity": 0, "filled": 0, "spent": 0 },
    null, null, null, null, null, null
  ],
  "events": [
    { "seq": 7, "time": 1766299990000, "accountHash": -1234567890123,
      "slot": 0, "state": "BUYING", "type": "buy", "status": "active", "itemId": 4151, "itemName": "Abyssal whip",
      "price": 1500000, "quantity": 2, "filled": 1, "spent": 1490000 }
  ]
}
```

### Top level

| Field | Type | Meaning |
|-------|------|---------|
| `schema` | string | Always `osrs-ge-offer-api`. |
| `version` | number | Format version. Fields may be added within a version; a breaking change raises it. |
| `updatedAt` | number | When the file was written, in milliseconds since the Unix epoch. More than about 90 seconds old means RuneLite is closed or the plugin is off. |
| `loggedIn` | boolean | Whether a character is logged in. |
| `account` | object or null | `hash`: RuneLite's account hash, stable per account (use it to tell accounts apart). `name`: the character's display name. Null when logged out. |
| `coins` | object | `inventory` and `bank` coin totals, platinum tokens counted as 1,000 coins. Each is null until seen this session (`bank` needs the bank to be opened once). Reset at logout. |
| `offers` | array of 8 | One entry per GE slot, index = slot. Null until the game reports that slot after login. |
| `events` | array | The last 100 offer changes, oldest first, kept across restarts. |

### Offer

| Field | Type | Meaning |
|-------|------|---------|
| `slot` | number | GE slot, 0 to 7. |
| `state` | string | RuneLite's raw state: `EMPTY`, `BUYING`, `BOUGHT`, `CANCELLED_BUY`, `SELLING`, `SOLD`, `CANCELLED_SELL`. |
| `type` | string or null | `buy`, `sell`, or null for an empty slot. |
| `status` | string | `empty`, `active`, `completed` or `cancelled`. |
| `itemId` | number or null | The item's id. |
| `itemName` | string or null | The item's name. |
| `price` | number | Price per item offered. |
| `quantity` | number | Items in the offer. |
| `filled` | number | Items bought or sold so far. |
| `spent` | number | Coins spent (buy) or received before tax (sell) so far. The average price is `spent / filled`. |

### Event

An offer (all the fields above) plus:

| Field | Type | Meaning |
|-------|------|---------|
| `seq` | number | Increases by 1 with each change. It restarts from 1 if the file is deleted, so order by `time`, then `seq`. |
| `time` | number | When the change happened, in milliseconds since the Unix epoch. |
| `accountHash` | number | The account the change belongs to. |

An offer can fill and be collected between two reads of the file. The `offers` array then shows the slot as empty
again, but the `events` journal still holds the completed change. Remember the last (`time`, `seq`) you handled and
process anything newer.

## Develop

Needs JDK 11+. `gradlew build` compiles and runs the tests (including a check against APIs the Plugin Hub rejects).
`gradlew run` starts a RuneLite developer client with the plugin loaded.
