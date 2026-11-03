package com.dmgallery.campfire

object ChessSeedData {

    val SEED_PUZZLES = listOf(
        // Rating 600 - 800: Mate in 1 & Hanging Pieces
        ChessPuzzleEntity("p_600_1", "r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4", "c4f7", 650, "Mate in 1, Hanging Piece"),
        ChessPuzzleEntity("p_600_2", "6kk/5ppp/8/8/8/8/5PPP/1R4K1 w - - 0 1", "b1b8", 680, "Back Rank Mate, Mate in 1"),
        ChessPuzzleEntity("p_600_3", "r1bqk2r/pppp1ppp/2n5/4p3/2B1P3/3P1N2/PPP2PPP/RNBQK2R b KQkq - 0 5", "d7d5 c4d5", 720, "Hanging Piece, Fork"),
        ChessPuzzleEntity("p_600_4", "rnbqkb1r/pppp1ppp/5n2/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3", "f3e5 d7d6", 750, "Hanging Piece"),
        ChessPuzzleEntity("p_600_5", "r1bqk2r/pppp1ppp/8/4n3/2B1P3/8/PPP2PPP/RNBQK2R w KQkq - 0 6", "c4f7 e8f7", 780, "Fork, Hanging Piece"),

        // Rating 800 - 1000: Forks & Pins
        ChessPuzzleEntity("p_800_1", "r1bqkb1r/pppp1ppp/2n5/4p3/4n3/2N2N2/PPPP1PPP/R1BQKB1R w KQkq - 0 4", "c3e4 d7d5", 820, "Fork, Hanging Piece"),
        ChessPuzzleEntity("p_800_2", "rnb1k2r/pppp1ppp/5n2/4q3/4P3/2N5/PPP2PPP/R1BQKB1R w KQkq - 0 6", "f2f4 e5e7", 870, "Fork, Skewer"),
        ChessPuzzleEntity("p_800_3", "r1b1k2r/pppp1ppp/2n2n2/4p3/1b2P3/2N2N2/PPPP1PPP/R1BQKB1R w KQkq - 4 5", "d2d3 b4c3", 910, "Pin"),
        ChessPuzzleEntity("p_800_4", "r1bqkb1r/pppp1ppp/8/4n3/4P3/8/PPPP1PPP/RNBQKB1R w KQkq - 0 5", "d2d4 e5g6", 950, "Fork, Hanging Piece"),
        ChessPuzzleEntity("p_800_5", "r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/2P2N2/PP1P1PPP/RNBQK2R w KQkq - 1 5", "d2d4 e5d4", 980, "Fork, Pin"),

        // Rating 1000 - 1200: Mate in 2 & Discovered Attack
        ChessPuzzleEntity("p_1000_1", "r1b1kb1r/pppp1ppp/5n2/4q3/8/4P3/PPP2PPP/RNBQKB1R w KQkq - 0 6", "f1c4 f6d5", 1050, "Mate in 2, Discovered Attack"),
        ChessPuzzleEntity("p_1000_2", "r1bqk2r/pppp1ppp/2n5/4n3/2B1P3/2N2N2/PPP2PPP/R1BQK2R w KQkq - 0 7", "c4f7 e5f7", 1120, "Discovered Attack, Fork"),
        ChessPuzzleEntity("p_1000_3", "r2q1rk1/ppp2ppp/2n5/3p4/3Pn3/2PB1N2/P1Q2PPP/R1B2RK1 w - - 0 12", "d3e4 d5e4 c2e4", 1180, "Hanging Piece, Pin"),
        ChessPuzzleEntity("p_1000_4", "r1b1rk1/ppp2ppp/2p5/8/8/2B5/PPP2PPP/R2R2K1 w - - 0 14", "d1d8 e8d8", 1190, "Back Rank Mate, Skewer"),

        // Rating 1200 - 1500: Complex Tactics & Skewer
        ChessPuzzleEntity("p_1200_1", "r1b2rk1/ppp2ppp/2n5/3q4/3P4/5N2/PP1Q1PPP/R3KB1R w KQ - 0 10", "f1e2 c8bg4", 1250, "Pin, Skewer"),
        ChessPuzzleEntity("p_1200_2", "r4rk1/ppp2ppp/2n5/3qp3/3P4/5N2/PP1Q1PPP/R3R1K1 w - - 0 12", "d4e5 d5d2 f3d2", 1320, "Discovered Attack, Skewer"),
        ChessPuzzleEntity("p_1200_3", "r1bq1rk1/ppp2ppp/2n5/3pP3/3Pn3/2PB1N2/P4PPP/R1BQ1RK1 w - - 0 11", "d3e4 d5e4", 1410, "Fork, Pin"),
        ChessPuzzleEntity("p_1200_4", "r2q1rk1/1pp2ppp/p1np1n2/4p3/1PP1P3/P1NP1N2/4QPPP/R4RK1 w - - 0 13", "b4b5 c6a5", 1450, "Skewer, Fork"),
        ChessPuzzleEntity("p_1200_5", "2r2rk1/pp1n1ppp/1q2p3/3pP3/3P4/1P1B1N2/P4PPP/2RQ1RK1 w - - 0 16", "c1c8 f8c8", 1480, "Hanging Piece, Skewer")
    )

    val SEED_OPENINGS = listOf(
        ChessOpeningEntity(
            id = "cow_white",
            eco = "A00",
            name = "The Cow Opening (White)",
            pgnMoves = "1. e3 e5 2. d3 d5 3. Nd2 Nf6 4. Ne2 Nc6 5. Ng3 Bd6 6. Be2 O-O",
            fen = "r1bq1rk1/ppp2ppp/2nb1n2/3pp3/8/3PP1N1/PPPNBPPP/R1BQK2R w KQ - 6 7",
            userColor = "WHITE"
        ),
        ChessOpeningEntity(
            id = "cow_black",
            eco = "A00",
            name = "The Cow Opening (Black)",
            pgnMoves = "1. e4 e6 2. d4 d6 3. Nf3 Ne7 4. Nc3 Nd7 5. Bd3 Ng6 6. O-O Be7",
            fen = "r1bqk2r/ppp1bppp/3pp1n1/8/3PP3/2NB1N2/PPP2PPP/R1BQ1RK1 w kq - 6 7",
            userColor = "BLACK"
        ),
        ChessOpeningEntity(
            id = "italian_game",
            eco = "C50",
            name = "Italian Game (Giuoco Piano)",
            pgnMoves = "1. e4 e5 2. Nf3 Nc6 3. Bc4 Bc5 4. c3 Nf6 5. d4 exd4 6. cxd4 Bb4+",
            fen = "r1bqk2r/pppp1ppp/2n2n2/8/1b1PP3/5N2/PP3PPP/RNBQK2R w KQkq - 1 7",
            userColor = "WHITE"
        ),
        ChessOpeningEntity(
            id = "london_system",
            eco = "D02",
            name = "London System",
            pgnMoves = "1. d4 d5 2. Bf4 Nf6 3. e3 e6 4. Nf3 Bd6 5. Bg3 O-O 6. Nbd2",
            fen = "r1bq1rk1/ppp2ppp/3bpn2/3p4/3P1B2/4PNB1/PPPN1PPP/R2QKB1R w KQ - 5 7",
            userColor = "WHITE"
        ),
        ChessOpeningEntity(
            id = "queens_gambit",
            eco = "D30",
            name = "Queen's Gambit Declined",
            pgnMoves = "1. d4 d5 2. c4 e6 3. Nc3 Nf6 4. Bg5 Be7 5. e3 O-O 6. Nf3",
            fen = "rnbq1rk1/ppp1bppp/4pn2/3p2B1/2PP4/2N1PN2/PP3PPP/R2QKB1R w KQ - 5 7",
            userColor = "WHITE"
        ),
        ChessOpeningEntity(
            id = "caro_kann",
            eco = "B18",
            name = "Caro-Kann Defense (Classical)",
            pgnMoves = "1. e4 c6 2. d4 d5 3. Nc3 dxe4 4. Nxe4 Bf5 5. Ng3 Bg6 6. h4 h6",
            fen = "rn1qkbnr/pp2ppp1/2p3bp/8/3P3P/6N1/PPP2PP1/R1BQKBNR w KQkq - 0 7",
            userColor = "BLACK"
        ),
        ChessOpeningEntity(
            id = "scandinavian",
            eco = "B01",
            name = "Scandinavian Defense (Main Line)",
            pgnMoves = "1. e4 d5 2. exd5 Qxd5 3. Nc3 Qa5 4. d4 Nf6 5. Nf3 c6",
            fen = "rn2kb1r/pp2pppp/2p2n2/q7/3P4/2N2N2/PPP2PPP/R1BQKB1R w KQkq - 1 6",
            userColor = "BLACK"
        ),
        ChessOpeningEntity(
            id = "kings_indian",
            eco = "E61",
            name = "King's Indian / Pirc Setup",
            pgnMoves = "1. d4 Nf6 2. c4 g6 3. Nc3 Bg7 4. e4 d6 5. Nf3 O-O 6. Be2 e5",
            fen = "rnbq1rk1/ppp2pbp/3p1np1/4p3/2PPP3/2N2N2/PP2BPPP/R1BQK2R w KQ - 0 7",
            userColor = "BLACK"
        ),
        ChessOpeningEntity(
            id = "slav_defense",
            eco = "D15",
            name = "Slav Defense",
            pgnMoves = "1. d4 d5 2. c4 c6 3. Nf3 Nf6 4. Nc3 dxc4 5. a4 Bf5",
            fen = "rn1qkb1r/pp2pppp/2p2n2/5b2/P1pP4/2N2N2/1P2PPPP/R1BQKB1R w KQkq - 1 6",
            userColor = "BLACK"
        )
    )
}
