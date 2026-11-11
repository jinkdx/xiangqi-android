package com.pure.chess;

/**
 * 残局棋谱库：用 FEN 风格的紧凑字符串保存局面。
 * 格式：棋子用 K/A/B/N/R/C/P（红）与 k/a/b/n/r/c/p（黑）表示，
 * 每行 9 格，用 '/' 分隔 10 行（第 0 行是黑方底线）。
 */
public final class Puzzle {

    public final String name;
    public final String fen;
    public final String intro;
    /** 提示着法（中文记谱），可为空 */
    public final String hint;
    public final int level;

    public Puzzle(String name, String fen, String intro, String hint, int level) {
        this.name = name;
        this.fen = fen;
        this.intro = intro;
        this.hint = hint;
        this.level = level;
    }

    public Board toBoard() {
        Board b = new Board();
        b.clear();
        String[] rows = fen.split("/");
        for (int r = 0; r < 10 && r < rows.length; r++) {
            int c = 0;
            String row = rows[r];
            for (int i = 0; i < row.length() && c < 9; i++) {
                char ch = row.charAt(i);
                if (ch >= '1' && ch <= '9') {
                    c += (ch - '0');
                } else {
                    int pc = pieceFrom(ch);
                    int s = r * 9 + c;
                    b.sq[s] = pc;
                    if (Board.type(pc) == Board.KING) {
                        b.kingSq[Board.isRed(pc) ? 1 : 0] = s;
                    }
                    c++;
                }
            }
        }
        return b;
    }

    private static int pieceFrom(char ch) {
        boolean red = Character.isUpperCase(ch);
        char l = Character.toLowerCase(ch);
        int t = 0;
        switch (l) {
            case 'k': t = Board.KING; break;
            case 'a': t = Board.ADVISOR; break;
            case 'b': t = Board.BISHOP; break;
            case 'n': t = Board.KNIGHT; break;
            case 'r': t = Board.ROOK; break;
            case 'c': t = Board.CANNON; break;
            case 'p': t = Board.PAWN; break;
            default: return 0;
        }
        return Board.make(t, red ? Board.RED : 0);
    }

    /** 红方走棋的残局列表（由浅入深），全部经求解器验证可胜 */
    public static final Puzzle[] RED = {

            new Puzzle("双车错",
                    "3k5/9/9/9/9/9/9/9/R8/4K1R2",
                    "双车交替将军，黑将无处可逃，这就是“双车错”。\n先想清楚哪台车先将军。",
                    "车九平六",
                    1),

            new Puzzle("海底捞月",
                    "4k4/9/9/3R5/6R2/9/9/9/9/3K5",
                    "一车沉底、一车策应，两步之内将黑将逼入绝境。",
                    "车六进二",
                    2),

            new Puzzle("车兵杀手",
                    "3k5/9/9/9/9/9/9/9/3PR4/4K4",
                    "车兵配合的经典两步杀：车先叫将，再车兵合力封死将门。",
                    "车五进一",
                    2),

            new Puzzle("车炮点杀",
                    "3k5/9/9/9/9/9/9/9/3CR4/4K4",
                    "车炮联手，炮走底线控制缺口，车平六路将死。",
                    "炮六进七",
                    2),

            new Puzzle("马后炮（入门）",
                    "3k5/9/9/9/9/9/9/9/2N1C4/4K4",
                    "马控将门、炮在后排将军——最经典的“马后炮”。\n这一局只要两步。",
                    "炮五平六",
                    2),

            new Puzzle("车马冷着",
                    "2b1k1b2/9/9/9/9/9/9/9/4N4/2R1K1R2",
                    "车马冷着：黑方双象看似能守，其实暗藏杀机。\n这是三步杀，注意马控要点。",
                    "车七进九",
                    3),

            new Puzzle("炮兵巧胜",
                    "3k5/9/9/9/9/9/9/9/3PC4/4K4",
                    "炮兵巧胜：炮借兵做“炮架”，兵再进一压死将门。",
                    "炮五平四",
                    3),

            new Puzzle("马后炮（进阶）",
                    "3k5/9/9/9/9/9/9/9/3N4C/5K3",
                    "远处的炮配合马控将门，红帅还要先走一步让位。\n四步杀。",
                    "帅四平五",
                    3),

            new Puzzle("双马饮泉",
                    "3k5/9/9/9/9/9/9/9/2N1C4/4K4",
                    "双马交替将军看似简单，其实炮在中场呼应。\n先让马跳到正确位置。",
                    "炮五平六",
                    2),

            new Puzzle("车马杀将",
                    "3k5/9/9/9/9/9/9/9/3NR4/4K4",
                    "车马配合的两步杀：先用马封住将的退路，再车平六路将军。",
                    "马六退八",
                    2),

            new Puzzle("马炮兵",
                    "3k5/9/9/9/9/9/9/9/3NC4/5K3",
                    "马、炮、帅三子配合。走错一步就让黑将脱身。",
                    "炮五平六",
                    2),

            new Puzzle("铁门栓",
                    "2ba1k3/9/9/9/9/9/9/9/4R4/2n1K4",
                    "红车直插中路，配合红帅的“脸面”威压，一步锁死黑将。",
                    "车五平四",
                    2),


            // ===== 机选验证局（程序生成 + 求解器验证） =====
            new Puzzle("双车绝杀",
                    "3k5/R8/4b4/9/9/9/9/4K4/9/5R3",
                    "红方先行，1步内将死黑方。\n看点：双车配合入局。",
                    "车四进九",
                    1),

            new Puzzle("单车擒王",
                    "3a5/3k5/9/R8/9/9/9/9/9/4K4",
                    "红方先行，1步内将死黑方。\n看点：单车配合入局。",
                    "车九平六",
                    1),

            new Puzzle("车马一击",
                    "7N1/9/3k5/9/9/9/2R6/9/4K4/9",
                    "红方先行，1步内将死黑方。\n看点：车马配合入局。",
                    "车七平六",
                    1),

            new Puzzle("车马连环",
                    "9/3k5/9/3N5/9/9/9/R8/9/3K5",
                    "红方先行，2步内将死黑方。\n看点：车马配合入局。",
                    "车九平六",
                    2),

            new Puzzle("双车叠杀",
                    "4k4/9/8R/9/9/9/9/1R7/5K3/9",
                    "红方先行，2步内将死黑方。\n看点：双车配合入局。",
                    "车一进一",
                    2),

            new Puzzle("双车破士",
                    "3a5/4k4/6R2/9/9/9/9/3K5/7R1/9",
                    "红方先行，2步内将死黑方。\n看点：双车配合入局。",
                    "车三进一",
                    2),

            new Puzzle("车兵合璧",
                    "9/2R6/3k4b/9/9/5P3/9/9/4K4/9",
                    "红方先行，2步内将死黑方。\n看点：车兵配合入局。",
                    "车七退二",
                    2),

            new Puzzle("马炮兵联攻",
                    "7N1/9/3k5/9/9/9/6P2/8C/4K4/9",
                    "红方先行，2步内将死黑方。\n看点：马炮兵配合入局。",
                    "马二退四",
                    2),

            new Puzzle("双炮轰宫",
                    "9/3k5/9/8C/6C2/9/9/9/9/4K4",
                    "红方先行，2步内将死黑方。\n看点：双炮配合入局。",
                    "炮一平六",
                    2),

            new Puzzle("车炮夹击",
                    "6b2/1C2a4/5k3/2R6/9/9/9/3K5/9/9",
                    "红方先行，2步内将死黑方。\n看点：车炮配合入局。",
                    "帅六平五",
                    2),

            new Puzzle("车马困将",
                    "9/4a3R/5k3/9/N8/9/9/3K5/9/9",
                    "红方先行，3步内将死黑方。\n看点：车马配合入局。",
                    "帅六平五",
                    3),

            new Puzzle("单车迂回",
                    "9/4k4/9/9/9/9/2R6/9/3K5/9",
                    "红方先行，3步内将死黑方。\n看点：单车配合入局。",
                    "车七平五",
                    3),

            new Puzzle("车兵推进",
                    "9/4ak3/9/7R1/2bP5/9/9/4K4/9/9",
                    "红方先行，3步内将死黑方。\n看点：车兵配合入局。",
                    "车二平四",
                    3),

            new Puzzle("车炮借帅",
                    "6b2/3k5/9/9/9/C8/4R4/9/9/5K3",
                    "红方先行，3步内将死黑方。\n看点：车炮配合入局。",
                    "帅四平五",
                    3),

            new Puzzle("车马炮合围",
                    "5a3/5k3/4b4/9/6N2/4R4/9/2C6/3K5/9",
                    "红方先行，3步内将死黑方。\n看点：车马炮配合入局。",
                    "车五进三",
                    3),

            new Puzzle("马驰车随",
                    "4k2N1/9/9/9/9/6R2/9/9/5K3/9",
                    "红方先行，3步内将死黑方。\n看点：车马配合入局。",
                    "马二退三",
                    3),

            new Puzzle("兵临城下",
                    "3a1k3/9/4P4/8R/6b2/9/9/9/9/4K4",
                    "红方先行，3步内将死黑方。\n看点：车兵配合入局。",
                    "兵五平四",
                    3),

            new Puzzle("车马侧击",
                    "2b2k3/2R6/N8/9/9/9/9/3K5/9/9",
                    "红方先行，3步内将死黑方。\n看点：车马配合入局。",
                    "车七进一",
                    3),

            new Puzzle("三子归边",
                    "2b6/9/4k3b/9/C8/9/8N/9/3K5/R8",
                    "红方先行，3步内将死黑方。\n看点：车马炮配合入局。",
                    "车九平五",
                    3),

            new Puzzle("四子总攻",
                    "8R/3k3N1/9/P8/1Cb6/9/9/9/9/5K3",
                    "红方先行，3步内将死黑方。\n看点：车马炮兵配合入局。",
                    "帅四平五",
                    3),
    };

    /** 黑方走棋的残局 */
    public static final Puzzle[] BLACK = {
            new Puzzle("黑方马后炮",
                    "3k1n3/4c4/9/9/9/9/9/9/4A4/4K4",
                    "黑方走棋，利用马后炮将死红帅。",
                    "炮4平5",
                    2),
    };
}
