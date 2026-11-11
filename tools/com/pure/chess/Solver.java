package com.pure.chess;

import java.util.ArrayList;

/** PC 端残局求解器：验证残局是否真的能在 N 步内取胜 */
public class Solver {

    static final int WIN = 1000;
    static int solved = 0;

    public static void main(String[] a) {
        for (Puzzle pz : Puzzle.RED) {
            Board b = pz.toBoard();
            boolean redToMove = true;
            String line = solveAll(b, Board.RED, 7);
            System.out.println(pz.name + " => " + (line == null ? "未解出(<=7步)" : "杀! " + line));
        }
    }

    /** 攻击方先走，防守方全力抵抗，找强制杀棋 */
    static String solveAll(Board b, int side, int depth) {
        return attack(b, side, depth, new ArrayList<String>(), 0);
    }

    static String attack(Board b, int side, int depth, ArrayList<String> path, int plies) {
        if (depth <= 0) return null;
        ArrayList<Integer> moves = new ArrayList<>();
        b.genLegal(side, moves);
        for (int m : moves) {
            Board nb = new Board();
            nb.copyFrom(b);
            String txt = Board.moveText(b, m);
            nb.make(m);
            int opp = side == Board.RED ? 0 : Board.RED;
            ArrayList<Integer> opMoves = new ArrayList<>();
            nb.genLegal(opp, opMoves);
            path.add(txt);
            if (opMoves.isEmpty()) {
                if (nb.inCheck(opp)) {
                    String s = String.join(" ", path);
                    path.remove(path.size() - 1);
                    return s;
                }
                path.remove(path.size() - 1);
                continue; // 困毙不算胜
            }
            // 防守方所有应对都必须输
            boolean allLose = true;
            String witness = null;
            for (int om : opMoves) {
                Board b3 = new Board();
                b3.copyFrom(nb);
                String otxt = Board.moveText(nb, om);
                b3.make(om);
                if (!b3.hasLegalMove(side)) { allLose = false; break; }
                ArrayList<String> sub = new ArrayList<>();
                String r = attack(b3, side, depth - 1, sub, plies + 1);
                if (r == null) { allLose = false; break; }
                witness = r;
            }
            path.remove(path.size() - 1);
            if (allLose) {
                return String.join(" ", path) + " " + txt + " ... " + witness;
            }
        }
        return null;
    }
}
