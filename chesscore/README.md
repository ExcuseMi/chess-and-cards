# chesscore

Over-the-board chess logic for a Chessnut board, in plain Kotlin/JVM (no Android). It needs no transport: placements go in, LED frames and events come out. Licence GPL-3.0, like ChessnutNext, where much of it was ported from.

Build and test: `./gradlew test` (from this folder).
Dependency: chesslib 1.3.7 (Apache-2.0, on JitPack) handles legal move generation. The Android build needs `maven("https://jitpack.io")` in its repositories.

## API (package `io.github.excusemi.evo.chesscore`)
- `OtbGame(OtbConfig)`: `onBoardFen(placement, nowMs)` and `tick(nowMs)` return `List<OtbEvent>`. `frame(nowMs)` returns a `LedFrame`: 64 colours 0xRRGGBB in physical order, index 0 = a8. Also has `position`, `sideToMove`, `moves`, `phase` (SETUP / PLAYING / GAME_OVER), `result`, `takeBack()`, `correctPromotion(piece)`, `threats()`, `pgn(...)` and `newGame(fen)`.
- `OtbEvent`: PieceLifted / PiecePlaced (with kind), GameStarted, BoardSynced, MovePlayed, Capture (captured kind), Check, Illegal, IllegalCleared, TakeBack, MoveCorrected, GameEnded, OrientationChanged.
- `Board` interface plus `BoardCapabilities` (ledColors NONE / SINGLE / RGB, maxFrameRate). `OtbSession(board, game)` connects the two, throttles frames and makes them single-colour where needed. `EvoProtocol` formats the Evo `led` text commands.
- `ChessPosition`: wraps chesslib and adds SAN, repetition key and insufficient material. `gameEnd(history)` checks mate, stalemate, insufficient material, threefold repetition and the 50-move rule.
- `Threats.analyze(position)`: for each side, pieces attacked and undefended and pieces attacked by a lower-value piece, plus free captures for the side to move.
- `GameNotation.buildPgn`, `MoveQualityLightsService`, `BoardOrientationResolver`, `BoardFenStabilityBuffer`, `BoardFen` helpers.

## Behaviour
- Setup: missing pieces show blue and wrong squares red until the board matches the start position. The start signal is two green pulses on ranks 4 and 5.
- Debounce as in Chessnut: a placement counts after 2 equal readings. A matching move must then hold for 800 ms (fenDelay). A wrong placement is flagged illegal after 2.8 s (fenDelay + moveRestoreDelay) and flashes red until it is restored. Placements where pieces were only taken off are never flagged.
- Move inference is Chessnut's: it finds the legal move whose resulting placement is on the board. Added here:
  - Amend: the last move can be replaced by another move from the same position until the opponent moves. This covers castling rook first with a pause and pauses mid-slide.
  - Promotion: a pawn left on the last rank counts as a queen, and the pawn may stay there for the rest of the game. Swapping it for another piece corrects the promotion.
  - Take-back: putting the last move back physically undoes it.
  - Illegal flash: points at the squares that differ from the closest legal result, so a knocked piece is shown on its own.
- Orientation is found automatically during setup and then fixed for the game.

## Ported from ChessnutNext (github.com/chessnutech/ChessnutNext)
| here | source |
|---|---|
| BoardFen.kt | lib/services/physical_board_orientation.dart, board_editor_led_feedback.dart, board helpers in lib/screens/game_room_screen.dart, BoardFenStabilityBuffer in board_settings_service.dart |
| OtbGame.kt | game_room_screen.dart: _applyPhysicalBoardFen, _resolvePhysicalBoardFenMove, lift selection, _schedulePhysicalBoardMove, LED layers, _updateGameOver, _takeBackOtbMove; the setup gate (_otbPhysicalSetupTargetFen) |
| MoveQualityLights.kt | lib/services/move_quality_lights_service.dart |
| Pgn.kt | lib/services/game_notation_service.dart (buildPgn) |
| Rules.kt | insufficient material from dartchess Position.hasInsufficientMaterial |
| PortedChessnutTest.kt | test/physical_board_orientation_test.dart, move_quality_lights_service_test.dart, board_editor_led_feedback_test.dart, game_notation_service_test.dart |
| OtbGameTest.kt (some cases) | widget_test.dart game room cases: legal move from FEN, transient FEN, reversed FEN, wrong squares lit |

Written here: SAN, Threats, Board / OtbSession, and the additions listed under Behaviour.
Not ported: local_game_record_store.dart (SQLite storage, which belongs in the app), Chess960, clocks, bots, the Chess.com PGN repair.

## Later: Chessnut Air (BLE)
The Air protocol is in ChessnutNext lib/services/physical_board_protocol.dart (FEN and LED codecs) and lib/services/universal_ble_board_transport.dart (BLE transport), with the gateway in physical_board_gateway.dart. Its LEDs are single-colour, so use `LedColors.SINGLE`.

## Known gaps
- Defenders in Threats ignore pins and x-rays. Free captures do use legal moves.
- Nothing is tested on a real board yet. The timings are Chessnut's defaults and live in OtbConfig.
