# Sounds approved by the owner (12-27, one by one)

| File | When | Source |
|---|---|---|
| die_hit_1..5 | every bounce; never the same twice in a row | HaelDB, Card Game sounds, OpenGameArt, rolldie.wav |
| die_rest_1 | the die lies still (last knock and wobble) | same |
| card_down_1 | a card touches the table | Kenney Casino Audio, CC0 |
| card_draw_new | a card is drawn | Kenney Casino Audio, CC0 |
| animal_fox | Ambush springs; the jump is at 0.86 s, let the fox leap there | Freesound 173208 Setzilla, 396014 and 396012 morganpurkis, CC0 |
| card_frogs_land, card_frogs_end | Three Choices: they hop in (first ribbit), the best one after the move (second ribbit) | Ribbit frog sounds, EZduzziteh, CC0 (OpenGameArt); noise taken off, louder |
| animal_mouse | Spy; the owner has not heard it yet | made for this app, no recording |
| card_marching_orders | played: war drum | VCSL bass drum and frame drum, CC0 |
| card_treasure | the 2 gems arrive (next turn); when played only its first 0.17 s (lock) | OpenGameArt: 80 CC0 RPG SFX, 100 CC0 SFX, Kenney RPG sounds, CC0 |
| card_payday | gems paid by Payday, 0.7 s after the capture; the owner has not heard it yet | made for this app (`src/sound_payday.py`), no recording |
| card_loose_pieces | played: two pecks on a wooden piece, it rocks and stands still; the owner has not heard it yet | made for this app (`src/sound_cards3.py`), no recording |
| card_pick_a_card | played: three cards turn over; not heard yet | same |
| card_bigger_pouch | played: leather stretches, a gem falls in; not heard yet | same |
| card_true_colors | played: feathers rustle open like a fan; not heard yet | made for this app (`src/sound_colors.py`), no recording |
| card_shield | played, and at every warning it gives | Freesound 370203 nekoninja, CC0 |
| card_fire_dragon | a card burns | Freesound 323496 Spennnyyy, CC0 |
| card_crystal_ball | the answer appears (chime at 0.56 s) | VCSL glockenspiel, CC0 |
| card_double_or_nothing | gems staked, before the throw | Freesound 131935 mcpable, CC0 |
| (Advisor) | keeps card_effect_advisor; owl rejected | |

`example_whole_roll.ogg` is how a roll must sound, do not put it in the app. Per bounce with speed v (1 = first hit): volume v, pitch 0.92 to 1.08 times (1 + 0.10 (1 - v)), below v 0.6 a low-pass at 2500 + 6500 v Hz (or skip it). No synthetic wood, no roll loop, no ticks: the owner heard "a thump". die_shake, die_tick, die_roll_loop and card_down_<material> are cancelled for now.
