# Chess & Cards for Chessnut

Real chess on your Chessnut board, with cards that help you.

You play against one of nine opponents, from the Rat King (level 600) to the Dragon (level 2200). While you play you earn gems and draw cards. A card never changes the rules of chess: it shows you something, warns you or gives you a choice. The board's lights show the way.

<p>
<img src="pictures/table.webp" width="190" alt="Playing the Goat on the Evo's screen">
<img src="pictures/look_back.webp" width="190" alt="Looking back at a mistake">
<img src="pictures/three_choices.webp" width="190" alt="The card Three Choices on a phone">
<img src="pictures/phone.webp" width="190" alt="Playing the White Tiger on a phone">
</p>

**First public test version.** It works, but expect rough edges. Tell us what goes wrong under Issues.

## What you need

| Board | Where the app runs |
|---|---|
| Chessnut Evo | on the Evo itself |
| Chessnut Air | on an Android phone (Android 8 or newer), over Bluetooth |
| No board | on an Android phone or tablet: tap or drag the pieces |

**[All Chessnut boards: which work, which do not](DEVICES.md)**. Tested on one Evo and one Air with a Samsung phone. No iPhone version. Two players can also play on one phone that lies flat between them.

On a phone you can change between the board and the screen in the middle of a game: tap the gear, then "Board".

## Install

1. Download the `.apk` from [Releases](../../releases) on the Evo or the phone.
2. Open it and allow installing from this source.
3. Air: switch on the board, close the Chessnut app, start Chess & Cards and allow Bluetooth.

Had a version up to 0.15.20? Since 0.15.21 Chess & Cards has another package name, so install it once by hand. It stands next to the old one, which you can then remove; games and levels of the old one do not come along.

On the Evo, switch off Chessnut Vision while you play. Vision reads the screen and lights the board itself.

## In the game

- **Card Chess:** [seventeen helping cards](CARDS.md). The Spy shows the opponent's next move, the Shield warns you before a mistake, Three Choices lets you find the best of three moves.
- **Classic:** the same opponents, without cards.
- **Two players** on one board, with or without cards.
- **Openings:** lift a piece and see which openings start there.
- **Review:** your biggest mistakes as Stockfish sees them. Find a better move yourself on the screen, or see it, and play on from any moment. Share a game with Lichess or another chess app.
- **Puzzles:** 55,000 from real games, all in the app, so no internet is needed. They follow your own puzzle level, or you practise one kind: forks, pins, checkmates, endgames and more. A page shows how you do. Thank you, [Lichess](https://lichess.org), for giving them away.
- **Your mistakes:** the big mistakes of your last games come back until you find a better move yourself. "?" explains a fork, pin, skewer or hanging piece in your own position.
- **Help:** for two players who are not equally strong, one slider with stronger cards and hints. The chess clock has the usual times, and each player can have their own.
- **Freestyle (Chess960):** the back row in another order every game, with a level of its own.
- English and Dutch. No account, no advertising, nothing to buy.

On the Air the lights have one colour, so your phone shows the coloured board.

## The cards

<p>
<a href="CARDS.md"><img src="pictures/cards/spy.webp" width="150" alt="Spy"></a>
<a href="CARDS.md"><img src="pictures/cards/shield.webp" width="150" alt="Shield"></a>
<a href="CARDS.md"><img src="pictures/cards/three_choices.webp" width="150" alt="Three Choices"></a>
<a href="CARDS.md"><img src="pictures/cards/ambush.webp" width="150" alt="Ambush"></a>
<a href="CARDS.md"><img src="pictures/cards/true_colors.webp" width="150" alt="True Colors"></a>
</p>

**[See all seventeen cards and what they do](CARDS.md)**

### How much do the cards help?

Extra Elo points against a computer opponent of your own level that has no cards:

<!-- cards-elo -->
| Your level | You use the cards well | You use them carelessly |
|---|---|---|
| 800 | +230 (± 35) | +45 (± 30) |
| 1200 | +220 (± 35) | +65 (± 30) |
| 1600 | +115 (± 35) | +45 (± 30) |
| 2000 | +125 (± 35) | +15 (± 30) |
<!-- /cards-elo -->

Measured with hundreds of computer games per number, by a simulated player who chooses moves like a person of that level. "Well" means following every hint; a real person is somewhere in between. We measure again when the cards change.

**[All numbers, how we measured them and what is not good enough yet](NUMBERS.md)**

## Good to know

- Not made by, or connected to, Chessnut.
- The opponents think with [Maia 3](https://github.com/CSSLab/maia3) (University of Toronto), a network that learned to play like people. It runs on your device.
- The shapes of the chess pieces are by Colin M.L. Burnett ([Wikimedia Commons](https://commons.wikimedia.org/wiki/Category:SVG_chess_pieces), GPL-2.0-or-later), painted for this game.
- [Stockfish](https://github.com/official-stockfish/Stockfish) judges your moves in Review and for some cards: version 11 is in the app, the newest one is a download of 100 MB when you ask for it. It never plays against you.
- The pictures were made with AI, and the app was built with a lot of AI help.
- The app only goes online to look for a new version here, to fetch the newest Stockfish when you ask for it, and to send the technical log to the maker when you tap Send (Options, About). That log holds the moves of your last game and what the app and the board did, no names; you get a code to refer to, and it is deleted after 60 days.

## Support

Do you like the game? You can support its maker on [Ko-fi](https://ko-fi.com/excusemi). It unlocks nothing: everybody has the whole game.

## Source and licence

Build it yourself: `cd dungeon/app && ./gradlew :dungeonchess:assembleDebug` (JDK 21, Android SDK 35).

The full source is in this repository, under GPL-3.0. Maia 3 is AGPL-3.0; parts of the board logic come from [ChessnutNext](https://github.com/chessnutech/ChessnutNext) (GPL-3.0). All sources and licences are in the app and in [LICENSES.md](dungeon/app/dungeonchess/src/main/assets/licences/LICENSES.md).
