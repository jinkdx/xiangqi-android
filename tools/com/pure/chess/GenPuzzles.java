package com.pure.chess;
import java.util.*;

/** 残局生成器：随机构造局面，用求解器验证是否为强制杀棋，输出 Puzzle 代码 */
public class GenPuzzles {

    static Random rnd = new Random(20261027);

    // 红方攻击组合
    static final int[][] COMBOS = {
        {Board.ROOK, Board.ROOK},            // 双车
        {Board.ROOK, Board.CANNON},          // 车炮
        {Board.ROOK, Board.KNIGHT},          // 车马
        {Board.KNIGHT, Board.CANNON},        // 马炮
        {Board.CANNON, Board.PAWN},          // 炮兵
        {Board.ROOK, Board.PAWN},            // 车兵
        {Board.KNIGHT, Board.CANNON, Board.PAWN}, // 马炮兵
        {Board.ROOK, Board.KNIGHT, Board.CANNON}, // 车马炮
        {Board.CANNON, Board.CANNON},        // 双炮
        {Board.ROOK},                        // 单车
        {Board.ROOK, Board.CANNON, Board.KNIGHT, Board.PAWN},
    };
    static final String[] COMBO_NAME = {
        "双车", "车炮", "车马", "马炮", "炮兵", "车兵", "马炮兵", "车马炮", "双炮", "单车", "车马炮兵"
    };

    static class Cand {
        String fen; int steps; String line; String theme;
        Cand(String f, int s, String l, String t) { fen=f; steps=s; line=l; theme=t; }
    }

    public static void main(String[] a) {
        int target = a.length > 0 ? Integer.parseInt(a[0]) : 40;
        Set<String> seen = new LinkedHashSet<>();
        List<Cand> out = new ArrayList<>();
        int tried = 0;
        long t0 = System.currentTimeMillis();

        while (out.size() < target && System.currentTimeMillis() - t0 < 600000) {
            tried++;
            int ci = rnd.nextInt(COMBOS.length);
            int[] combo = COMBOS[ci];
            Board b = new Board();
            b.clear();

            // 黑将
            int bk = palace(0) [rnd.nextInt(9)];
            b.sq[bk] = Board.KING; b.kingSq[0] = bk;
            // 红帅
            int rk = palace(1)[rnd.nextInt(9)];
            b.sq[rk] = Board.KING | Board.RED; b.kingSq[1] = rk;

            // 黑方防守子力 0-2 个
            int defs = rnd.nextInt(3);
            for (int i = 0; i < defs; i++) {
                int t = rnd.nextBoolean() ? Board.ADVISOR : Board.BISHOP;
                int s = -1;
                for (int k = 0; k < 30 && s < 0; k++) {
                    int cand = legalSquareFor(t, false);
                    if (b.sq[cand] == 0) s = cand;
                }
                if (s >= 0) b.sq[s] = t; // 黑子
            }

            // 红方攻击子力
            for (int t : combo) {
                int s = -1;
                for (int k = 0; k < 40 && s < 0; k++) {
                    int cand = legalSquareFor(t, true);
                    if (b.sq[cand] == 0 && cand != bk && cand != rk) s = cand;
                }
                if (s < 0) { s = -1; break; }
                b.sq[s] = t | Board.RED;
            }

            // 合法性检查：红方不将军、黑方不被将军、红有棋可走
            if (b.inCheck(Board.RED)) continue;
            if (b.inCheck(0)) continue;
            ArrayList<Integer> rm = new ArrayList<>();
            b.genLegal(Board.RED, rm);
            if (rm.isEmpty()) continue;
            ArrayList<Integer> bm = new ArrayList<>();
            b.genLegal(0, bm);
            if (bm.isEmpty()) continue;
            // 子力不能太少或太挤
            if (countPieces(b) > 9) continue;

            String fen = toFen(b);
            if (seen.contains(fen)) continue;

            // 求解：找 1~3 步强制杀
            int steps = -1; String line = null;
            for (int d = 1; d <= 3; d++) {
                long t1 = System.currentTimeMillis();
                line = Solver.attack(b, Board.RED, d, new ArrayList<String>(), 0);
                if (line != null) { steps = d; break; }
                if (System.currentTimeMillis() - t1 > 3000) break;
            }
            if (steps < 1) continue;

            seen.add(fen);
            out.add(new Cand(fen, steps, line, COMBO_NAME[ci]));
        }

        System.out.println("尝试局面=" + tried + " 得到残局=" + out.size() + " 耗时=" + (System.currentTimeMillis()-t0)/1000 + "s");
        // 按步数排序输出
        out.sort((x, y) -> x.steps - y.steps);
        for (Cand c : out) {
            String first = c.line == null ? "" : c.line.trim().split("\\s+")[0];
            System.out.println("CAND|" + c.theme + "|" + c.steps + "|" + c.fen + "|" + first + "|" + c.line);
        }
    }

    static int countPieces(Board b) { int n=0; for (int s=0;s<90;s++) if (b.sq[s]!=0) n++; return n; }

    static int[] palace(int side) { // side 0=黑(上), 1=红(下)
        int[] r = new int[9]; int n=0;
        int r0 = side==0 ? 0 : 7;
        for (int rr=r0; rr<r0+3; rr++) for (int cc=3; cc<=5; cc++) r[n++]=rr*9+cc;
        return r;
    }

    static int legalSquareFor(int t, boolean red) {
        switch (t) {
            case Board.ADVISOR: {
                int r0 = red ? 7 : 0;
                int[][] pos = {{r0,3},{r0,5},{r0+1,4},{r0+2,3},{r0+2,5}};
                int[] p = pos[rnd.nextInt(pos.length)];
                return p[0]*9+p[1];
            }
            case Board.BISHOP: {
                int[][] pos = red ? new int[][]{{9,2},{7,0},{7,4},{5,2},{9,6},{7,8},{5,6}}
                                  : new int[][]{{0,2},{2,0},{2,4},{4,2},{0,6},{2,8},{4,6}};
                int[] p = pos[rnd.nextInt(pos.length)];
                return p[0]*9+p[1];
            }
            case Board.PAWN: {
                int r = red ? (rnd.nextInt(7)) : (9 - rnd.nextInt(7)); // 红兵 row 0-6
                int c = rnd.nextInt(9);
                return r*9+c;
            }
            default: return rnd.nextInt(90);
        }
    }

    static String toFen(Board b) {
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < 10; r++) {
            int empty = 0;
            for (int c = 0; c < 9; c++) {
                int p = b.sq[r*9+c];
                if (p == 0) { empty++; }
                else {
                    if (empty > 0) { sb.append(empty); empty = 0; }
                    char ch;
                    switch (Board.type(p)) {
                        case Board.KING: ch='k'; break;
                        case Board.ADVISOR: ch='a'; break;
                        case Board.BISHOP: ch='b'; break;
                        case Board.KNIGHT: ch='n'; break;
                        case Board.ROOK: ch='r'; break;
                        case Board.CANNON: ch='c'; break;
                        default: ch='p'; break;
                    }
                    if (p >= 9) ch = Character.toUpperCase(ch);
                    sb.append(ch);
                }
            }
            if (empty > 0) sb.append(empty);
            if (r < 9) sb.append('/');
        }
        return sb.toString();
    }
}
