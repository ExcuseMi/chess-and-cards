# Dungeon Chess texts

`en.json` and `nl.json` have identical keys. Both are written natively (the Dutch is not a translation), so rhymes rhyme in each language. Placeholders are `{name}` style and the same in both files.

| key | content |
|---|---|
| `rhymes.<event>_dice` | the same event when the game is played with the d20; every other text must work without dice |
| `rhymes.<event>` | list of couplets `[line1, line2]`, 6 or more per event, max 70 characters per line. Ids follow SCENARIOS.md; cards are `card_effect_<card>`. Extra: `blunder_parent` (instead of `blunder` when Maia or the stronger side blunders; `{side}` is Maia, White or Black, always in the third person). The two languages may have a different number of couplets: pick by random index per language. |
| `dm.<situation>` | Dungeon Master voice, lists of single lines (6+): `handout_start`, `handout_mission`, `handout_found`, `handout_crit`, `handout_favour`, `event_dungeon_shakes`, `event_fog_of_war`, `event_fog_lifts`, `intro`, `farewell`, `praise`, `mana_saving`, `mana_empty`, `tease_parent` (only for a person on the stronger side, addressed as you/jij). `dm.name` is his name. |
| `banners.<event>` | arena-announcer words, upper case |
| `ideas.<idea>` | `name`, `explain` (one line that names the idea), `hint_danger` (it threatens you) and `hint_chance` (you can do it), neither gives the answer, `found` (praise) |
| `threat_sense.*` | "You sense danger..." by count (`none`, `one`, `two`, `many` with `{count}`, `mate_threat`), level names, find/point/show lines |
| `missions.child` (25), `missions.parent` (15) | `id`, `title`, `text`, `check` (rule in words), `rule` (machine rule, the same in both files) |
| `cards.<card>` | `name`, `effect`, `flavour`; plus rarity and deck labels. Chaos cards: freeze, ice_wall, fireball, zombie, guard (`{target}`). Battle mode: armour_up. |
| `pieces.*` | piece and colour names for `{piece}` |
| `ui.<screen>.*` | app, home, setup, game, dice, review, store, settings, board_check, errors |
| `review.*` | the "one thing each" lines of the review screen |

## Mission rules

All move numbers are the side's own move count (its 1st, 2nd, ... move). Ranks are counted from the side's own back rank (1 to 8).

- `goal`: `do` (the event happens `count` times, default 1), `avoid` (it never happens in the window), `only` (every move in the window matches), `state` (a position test).
- `event`: move, capture, capture_free, loss (own piece captured), check, in_check, castle, develop (a piece leaves its start square for the first time), promotion, checkmate, fork, first_blood, blunder_guard_fire, threat_found_self, think_first_hit, game_end.
- `where`: `piece` (kinds of the moving piece), `victim`, `to_rank`, `to_rank_min`, `promoted_to`, `promotion` (bool), `side` (short/long), `value_gain_min` (victim value minus attacker value; pawn 1, knight 3, bishop 3, rook 5, queen 9).
- Window: `from_move`, `until_move` (inclusive). No window = whole game; an `avoid` without `until_move` is decided at game end.
- `distinct`: count different values of that field (e.g. three piece kinds).
- `state`: `pawn_on` (`squares`), `rooks_connected`, `pawn_count_min` / `piece_count_min` (`piece`, `value`), `no_queens`; tested at `at_move` (after that move) or at any time up to `until_move`.
- `result`: `win` means the mission also needs a win.

## Tone

Funny but kind. Nothing mocks the child; `blunder_parent` and `dm.tease_parent` tease gently, and no text calls a player papa, dad or any other family name (`check_texts.py` checks it). No em-dashes.

## Extra text files (onboarding, cards v2, campaign)

`onboarding.*.json` (guided first game `first.*`, question state `question.*`, Trouble card `trouble.*`), `cards_v2.*.json` (CARDS-V2: `cards.<card>` with `name`, `face`, `ask`, `right`, `wrong`, `reveal` by d20 range `low` 1-6, `mid` 7-13, `high` 14-19, `crit` 20, or `show` for cards without a die; `common.*` shared lines) and `campaign.*.json` (`campaign.floors.<floor>`, `levels`, `achievements.list.<id>`, `scales`). A list is a set of variants, pick one at random; both languages have the same number. A string is one speech bubble: at most 2 lines (`\n`) of 48 characters; `desc` 70; `face` 7 words.

Check everything with `python3 tools/check_texts.py` (keys, placeholders, lengths, no em-dash).
