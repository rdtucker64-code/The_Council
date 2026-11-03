package com.dmgallery.campfire

object ChessSeedData {

    val SEED_PUZZLES = listOf(
        // Real verified Lichess tactical puzzles (1st move in solutionMovesUci is opponent setup blunder)
        ChessPuzzleEntity("002GQ", "5rk1/5ppp/4p3/4N3/8/1Pn5/5PPP/5RK1 w - - 0 28", "f1c1 c3e2 g1f1 e2c1", 653, "crushing endgame fork short"),
        ChessPuzzleEntity("000rZ", "2kr1b1r/p1p2pp1/2pqb3/7p/3N2n1/2NPB3/PPP2PPP/R2Q1RK1 w - - 2 13", "d4e6 d6h2", 662, "kingsideAttack mate mateIn1 oneMove opening"),
        ChessPuzzleEntity("001gi", "r6r/1pNk1ppp/2np4/b3p3/4P1b1/N1Q5/P4PPP/R3KB1R w KQ - 3 18", "c7a8 a5c3", 785, "bodenMate hangingPiece mate mateIn1 middlegame oneMove"),
        ChessPuzzleEntity("001pC", "r4rk1/pp3ppp/3b4/2p1pPB1/7N/2PP3n/PP4PP/R2Q1RqK w - - 5 18", "f1g1 h3f2", 848, "mate mateIn1 middlegame oneMove smotheredMate"),
        ChessPuzzleEntity("002CP", "r5k1/pp4pp/4p1q1/4p3/3n4/P5P1/1PP2Q1P/2KR1R2 w - - 4 24", "f2e3 g6c2", 923, "endgame mate mateIn1 oneMove queensideAttack"),
        ChessPuzzleEntity("002Mm", "rn1qr1k1/ppp3pQ/3p1pP1/3Pp3/2P1P3/8/PP3PP1/R1B1K3 b Q - 2 16", "g8f8 h7h8 f8e7 h8g7", 927, "deflection mate mateIn2 middlegame short"),
        ChessPuzzleEntity("000o3", "8/2p1k3/6p1/1p1P1p2/1P3P2/3K2Pp/7P/8 b - - 1 43", "e7d6 d3d4 g6g5 f4g5", 959, "crushing endgame pawnEndgame short zugzwang"),
        ChessPuzzleEntity("001wr", "r4rk1/p3ppbp/Pp1q1np1/3PpbB1/2B5/2N5/1PPQ1PPP/3RR1K1 w - - 4 18", "f2f3 d6c5 g1h1 c5c4", 989, "advantage fork master masterVsMaster middlegame short"),
        ChessPuzzleEntity("002O7", "r3qrk1/2p2pp1/p2bpn1p/2ppNb2/3P1P2/1PP1P1B1/P2N2PP/R2Q1RK1 b - - 0 14", "f5g4 e5g4 f6g4 d1g4", 1008, "crushing middlegame short"),
        ChessPuzzleEntity("001om", "5r1k/pp4pp/5p2/1BbQp1r1/6K1/7P/1PP3P1/3R3R w - - 2 26", "g4h4 c5f2 g2g3 f2g3", 1018, "mate mateIn2 middlegame morphysMate short"),
        ChessPuzzleEntity("001w5", "1rb2rk1/q5P1/4p2p/3p3p/3P1P2/2P5/2QK3P/3R2R1 b - - 0 29", "f8f7 c2h7 g8h7 g7g8q", 1034, "advancedPawn attraction mate mateIn2 middlegame promotion short"),
        ChessPuzzleEntity("0009B", "r2qr1k1/b1p2ppp/pp4n1/P1P1p3/4P1n1/B2P2Pb/3NBP1P/RN1QR1K1 b - - 1 16", "b6c5 e2g4 h3g4 d1g4", 1084, "advantage middlegame short"),
        ChessPuzzleEntity("000rO", "3R4/8/K7/pB2b3/1p6/1P2k3/3p4/8 w - - 4 58", "a6a5 e5c7 a5b4 c7d8", 1110, "crushing endgame fork master short"),
        ChessPuzzleEntity("002HE", "1qr2rk1/1p1p1ppp/pB2p1n1/7n/2P1P3/1Q2NP1P/PP2B1Pb/3R1RK1 w - - 1 20", "g1f2 b8g3", 1116, "master mate mateIn1 middlegame oneMove"),
        ChessPuzzleEntity("001Wz", "4r1k1/5ppp/r1p5/p1n1RP2/8/2P2N1P/2P3P1/3R2K1 b - - 0 21", "e8e5 d1d8 e5e8 d8e8", 1118, "backRankMate endgame mate mateIn2 short"),
        ChessPuzzleEntity("001wb", "r3k2r/pb1p1ppp/1b4q1/1Q2P3/8/2NP1Pn1/PP4PP/R1B2R1K w kq - 1 17", "h2g3 g6h5", 1149, "mate mateIn1 middlegame oneMove"),
        ChessPuzzleEntity("001wR", "6nr/pp3p1p/k1p5/8/1QN5/2P1P3/4KPqP/8 b - - 5 26", "b7b5 b4a5 a6b7 c4d6 b7b8 a5d8", 1152, "endgame long mate mateIn3"),
        ChessPuzzleEntity("000pA", "5rk1/5pp1/7p/3p4/1ppPn3/1K2PPP1/1P2N1P1/r4R1R w - - 0 24", "b3b4 f8b8", 1162, "endgame mate mateIn1 oneMove"),
        ChessPuzzleEntity("002IE", "r3brk1/5pp1/p1nqpn1p/P2pN3/2pP4/2P1PN2/5PPP/RB1QK2R b KQ - 4 16", "c6e5 d4e5 d6e7 e5f6", 1229, "advantage fork middlegame short"),
        ChessPuzzleEntity("001Fg", "2R2r1k/pQ4pp/5rp1/3B4/q2n4/7P/P4PP1/5RK1 w - - 3 30", "c8c7 d4e2 g1h2 a4f4 h2h1 e2g3 f2g3 f4f1", 1256, "advantage middlegame veryLong"),
        ChessPuzzleEntity("001xl", "8/4R1k1/p5pp/3B4/5q2/8/5P1P/6K1 b - - 5 40", "g7f6 e7f7 f6e5 f7f4", 1299, "advantage endgame master masterVsMaster short skewer superGM"),
        ChessPuzzleEntity("000lC", "3r3r/pQNk1ppp/1qnb1n2/1B6/8/8/PPP3PP/3R1R1K w - - 5 19", "d1d6 d7d6 b7b6 a7b6", 1356, "advantage hangingPiece middlegame short"),
        ChessPuzzleEntity("000Zo", "4r3/1k6/pp3r2/1b2P2p/3R1p2/P1R2P2/1P4PP/6K1 w - - 0 35", "e5f6 e8e1 g1f2 e1f1", 1363, "endgame mate mateIn2 operaMate short"),
        ChessPuzzleEntity("0008Q", "8/4R3/1p2P3/p4r2/P6p/1P3Pk1/4K3/8 w - - 1 64", "e7f7 f5e5 e2f1 e5e6", 1383, "advantage endgame rookEndgame short"),
        ChessPuzzleEntity("000hf", "r1bqk2r/pp1nbNp1/2p1p2p/8/2BP4/1PN3P1/P3QP1P/3R1RK1 b kq - 0 19", "e8f7 e2e6 f7f8 e6f7", 1391, "mate mateIn2 middlegame short"),
        ChessPuzzleEntity("000aY", "r4rk1/pp3ppp/2n1b3/q1pp2B1/8/P1Q2NP1/1PP1PP1P/2KR3R w - - 0 15", "g5e7 a5c3 b2c3 c6e7", 1412, "advantage master middlegame short"),
        ChessPuzzleEntity("001m3", "7r/6k1/2b1pp2/8/P1N3p1/5nP1/4RP2/Q4K2 w - - 2 38", "e2e6 h8h1 f1e2 h1a1", 1455, "advantage endgame short skewer"),
        ChessPuzzleEntity("000Sa", "2Q2bk1/5p1p/p5p1/2p3P1/2r1B3/7P/qPQ2P2/2K4R b - - 0 32", "c4c2 e4c2 a2a1 c2b1", 1476, "advantage endgame short"),
        ChessPuzzleEntity("000c8", "6k1/Bp3pp1/p3p3/3pPn1p/N4P1q/P2Q1R1P/1P4PK/2r5 w - - 0 28", "a4c5 h4e1 f3f1 e1f1 d3f1 c1f1", 1478, "crushing long middlegame"),
        ChessPuzzleEntity("001cr", "8/3B2pp/p5k1/2p3P1/1p1p1K2/8/1P6/8 b - - 0 38", "c5c4 d7e8", 1517, "bishopEndgame endgame mate mateIn1 oneMove"),
        ChessPuzzleEntity("0000D", "5rk1/1p3ppp/pq3b2/8/8/1P1Q1N2/P4PPP/3R2K1 w - - 2 27", "d3d6 f8d8 d6d8 f6d8", 1529, "advantage endgame short"),
        ChessPuzzleEntity("000Pw", "6k1/5p1p/4p3/4q3/3nN3/2Q3P1/PP3P1P/6K1 w - - 2 37", "e4d2 d4e2 g1f1 e2c3", 1530, "crushing endgame fork short"),
        ChessPuzzleEntity("0000H", "r4rk1/pp3ppp/8/2bqp2b/3N4/P2Bn2P/1PPN1P2/R1BQ1RK1 w - - 1 15", "d1h5 d5g2", 1554, "mate mateIn1 middlegame oneMove"),
        ChessPuzzleEntity("000Vc", "8/8/4k1p1/2KpP2p/5PP1/8/8/8 w - - 0 53", "g4h5 g6h5 f4f5 e6e5 f5f6 e5f6", 1569, "crushing endgame long pawnEndgame"),
        ChessPuzzleEntity("002KJ", "r3kb1r/ppq2ppp/4pn2/2Ppn3/1P4bP/2P2N2/P3BPP1/RNBQ1RK1 b kq - 2 10", "f8e7 f3e5 c7e5 e2g4", 1569, "crushing discoveredAttack middlegame short"),
        ChessPuzzleEntity("0017R", "r2qk2r/pp2ppbp/1n1p2p1/3Pn3/2P5/2NBBP1P/PP3P2/R2QK2R b KQkq - 0 12", "e5c4 d3c4 b6c4 d1a4 d8d7 a4c4", 1655, "advantage fork long middlegame"),
        ChessPuzzleEntity("001XA", "1qr2rk1/pb2bppp/8/8/2p1N3/P1Bn2P1/2Q2PBP/1R3RK1 b - - 3 23", "b8c7 b1b7 c7b7 e4f6 e7f6 g2b7", 1687, "crushing discoveredAttack long master middlegame sacrifice"),
        ChessPuzzleEntity("001h8", "2r3k1/2r4p/4p1p1/1p1q1pP1/p1bP1P1Q/P6R/5B2/2R3K1 b - - 5 34", "c4e2 h4h7 c7h7 c1c8 g8g7 c8c7", 1749, "crushing deflection kingsideAttack long middlegame sacrifice"),
        ChessPuzzleEntity("00008", "r6k/pp2r2p/4Rp1Q/3p4/8/1N1P2R1/PqP2bPP/7K b - - 0 24", "f2g3 e6e7 b2b1 b3c1 b1c1 h6c1", 1811, "crushing hangingPiece long middlegame"),
        ChessPuzzleEntity("000mr", "5r1k/5rp1/p7/1b2B2p/1P1P1Pq1/2R1Q3/P3p1P1/2R3K1 w - - 0 41", "e3g3 f7f4 e5f4 f8f4", 1943, "crushing middlegame short")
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
