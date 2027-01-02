# Does it work? The numbers

Chess & Cards promises three things: the cards help, the game knows your level, and a weaker player gets a fair game. This page shows what we measured, also where it falls short. Measured from 30 December 2026 to 2 January 2027. We measure again when the cards change.

| Promise | Goal | Now |
|---|---|---|
| The cards help | clearly more points than without | yes, most for beginners |
| The game finds your level | within 200 points after 3 games, for 8 in 10 players | 78 % |
| An uneven game becomes fair | the weaker player scores 45 to 55 % | at 200 points yes, at 400 nearly (43 % at level 1200), if they use the cards well |
| The game picks the right help | the weaker player scores 45 to 55 % | yes up to 400 points for a player it knows; a new player gets too little help at 400 |
| Your level stays honest | after 30 games with help still within 100 points | with the cards used well: yes, in about 9 of 10 runs or more; used carelessly it keeps sinking |

## 1. How much do the cards help?

Extra Elo points against a computer opponent of your own level that has no cards.

<!-- cards-elo -->
| Your level | You use the cards well | You use them carelessly |
|---|---|---|
| 800 | +230 (± 35) | +45 (± 30) |
| 1200 | +220 (± 35) | +65 (± 30) |
| 1600 | +115 (± 35) | +45 (± 30) |
| 2000 | +125 (± 35) | +15 (± 30) |
<!-- /cards-elo -->

Measured again on 2 January 2027 with the rules as they are now: a gem every turn, a card every two turns, one die and the new Shield. 400 games per number. Before that it was +255, +220, +165 and +135 for who uses them well; the differences are not larger than chance.

"Well" means following every hint, "carelessly" playing a random card now and then and following half of what it shows. A real person is somewhere in between. The same games without any cards should give 0; they gave -20, +10, -10 and +25, so at 2000 the real worth may be about 20 lower.

What made the cards better on 30 December (with the rules of that day), each measured with 800 games per level:

| | 1200 | 1600 | 2000 |
|---|---|---|---|
| Hints that look above your own level | +10 (± 20) | +14 (± 25) | +22 (± 27) |
| A Shield that sees more bad moves | +40 (± 35) | +58 (± 33) | +33 (± 29) |

Not good enough: Loose Pieces. We rebuilt it, so that it shows what can really be won or lost. Each play now gains a little more (about 2 points of the chance to win at level 1200, was 1; hardly anything at 2000), but over whole games we see no difference: -19 (± 35), +7 (± 35) and +3 (± 31) at 1200, 1600 and 2000.

The Shield now warns only when it can show what you lose. On 481 moves from real games it spoke on 12 % (19 % at level 800, 6 % at 2000); before that it was 22 %, and 31 % for + and ++. Of the 60 biggest mistakes it still names 40; in the other 20 no piece is lost that it could show. The tables above and in section 3 were measured after this change.

## 2. Does the game find your level?

It looks at your own moves, not only at who won. Tested on 169 people from Lichess with a known rapid rating, spread evenly from about 400 to 2500, three games each.

| | Usually off by | Within 200 points |
|---|---|---|
| After 1 game | 135 | 70 % |
| After 2 games | 113 | 76 % |
| After 3 games | 107 | 78 % |

After one game, one guess in ten is off by 380 points or more. The weakest players are guessed about 100 points too high. So you can always set the level yourself.

## 3. Does an uneven game become fair?

The weaker player has the cards and uses them well, the stronger one has none. Share of the points the weaker one wins, 300 games per number (± 4 to 6):

| Game | No cards* | Cards | 3 stronger* | All stronger (+) | All strongest (++) |
|---|---|---|---|---|---|
| 800 against 1000 | 26 % | 59 % | 69 % | | |
| 800 against 1200 | 10 % | 34 % | 48 % | 51 % | 68 % |
| 800 against 1400 | 3 % | 11 % | | 26 % | 40 % |
| 800 against 1600 | 2 % | 6 % | | 14 % | 21 % |
| 1200 against 1400 | 18 % | 48 % | 50 % | | |
| 1200 against 1600 | 9 % | 22 % | 29 % | 35 % | 43 % |
| 1200 against 1800 | 4 % | 7 % | | 15 % | 22 % |
| 1200 against 2000 | 1 % | 5 % | | 5 % | 13 % |

\* Measured on 30 and 31 December, before the last change of the rules; the other columns on 2 January.

So yes at 200 points, and at 400 for a beginner; at 1200 against 1600 the strongest help stops at 43 %. At 600 only a beginner comes close, and at 800 no help is enough. Since the last change the strongest help gives less at level 1200: 22 % instead of 31 % against 1800, which is more than chance. Who uses the cards carelessly gets much less: 15 % instead of 50 % at 800 against 1200 with 6 stronger cards.

What we tried for the biggest gaps, on top of all cards at their strongest: beginning with 3 cards and 3 gems (measured before the last change of the rules).

| Game | All strongest | With the bigger start |
|---|---|---|
| 800 against 1400 | 44 % | 47 % |
| 800 against 1600 | 26 % | 24 % |
| 1200 against 1800 | 31 % | 40 % |
| 1200 against 2000 | 16 % | 17 % |

Only at 1200 against 1800 is the gain bigger than chance, and there it was gone again when more gems came on top (34 %). So we did not add it to the game.

Not proven: the Upgrade card. At level 1200 a player does as well without it, at 3 gems (-17 ± 37 Elo) and at 2 (-5 ± 36). It was played only once in about three games, so this does not tell how strong it is once it is played.

## 4. Does your level stay honest, and does the game pick the help?

Measured before the last change of the rules.

A simulated player of a fixed strength plays many games in a row against a stronger computer opponent, with the help the game advises. The game changes their level after every game.

Your level in Card Chess is a level *with* cards. So the right number is your own level plus what the cards really give you: about 1055 for a player of 800 who uses them well and 860 for one who uses them carelessly, and 1420 and 1225 for a player of 1200. The game cannot know how well you use them and begins at 1090 and 1360.

**Cards used well: it holds.**

| Game | Right number | After 30 games | Within 100 points | After 60 games | Points won |
|---|---|---|---|---|---|
| 800 against 1000 | 1055 | 1068 (± 32) | 95 % | 1061 (± 39) | 59 % |
| 800 against 1200 | 1055 | 1081 (± 14) | 98 % | 1082 (± 17) | 49 % |
| 1200 against 1400 | 1420 | 1369 (± 24) | 91 % | 1376 (± 28) | 53 % |
| 1200 against 1600 | 1420 | 1360 (± 18) | 89 % | 1355 (± 28) | 49 % |

**Used carelessly: it keeps sinking.**

| Game | Right number | After 30 games | After 60 games | Points won |
|---|---|---|---|---|
| 800 against 1000 | 860 | 944 (± 35) | 856 (± 51) | 35 % |
| 800 against 1200 | 860 | 916 (± 15) | 792 (± 18) | 16 % |
| 1200 against 1400 | 1225 | 1232 (± 15) | 1136 (± 25) | 27 % |
| 1200 against 1600 | 1225 | 1193 (± 11) | 1115 (± 20) | 11 % |

After 30 games these numbers are close to right, but only because they pass it on the way down. The game expects somebody with fitting help to win half of the points. Who does not use the help wins far less, and loses a little of their level each time. After 60 games it had not stopped.

**A new player**, after three games in which the game looked for their level, cards used well (goal 45 to 55 %):

| Game | Against the computer | Two people |
|---|---|---|
| 1200 against 1400 | 57 % (± 5) | 50 % (± 12) |
| 1200 against 1600 | 38 % (± 5) | 40 % (± 5) |

These are averages; one game can be far off, because the first guess is. We could not test this for 800: the simulated beginner moves worse than any level the game can recognise.

With two people at one board in Classic the level stands still while there is help. It cannot drift, but a wrong first guess is not put right either.

## How we measure

- The cards: whole games in the real game code. The player and the opponent choose moves like people of that level (Maia 3); only the player has cards. 400 games per number in the first table, 300 in section 3, 800 in the older ones. The ± is the 95 % range.
- Section 4: 2,000 series per row, drawn from 6,520 played games and put through the game's own level code.
- The level: public games from the [Lichess database](https://database.lichess.org). No names are kept.
- Not measured yet: real people with the cards on a real board. A simulated player is not a person.
