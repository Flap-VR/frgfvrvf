package com.chessmod;

/** Every setting in the menu. Shared by client (menu) and server (board). Add your own options here. */
public final class Style {
    public static final String[] COLORS = {
        "White", "Black", "Red", "Orange", "Yellow", "Lime", "Cyan", "Blue", "Purple", "Pink",
        "Quartz", "Gold", "Diamond", "Emerald", "Oak", "Dark Oak", "Glowstone", "Amethyst",
        "Netherite", "Redstone", "Sea Lantern", "Obsidian", "Red Glass", "Cyan Glass", "Andesite"
    };
    public static final String[] BLOCKS = {
        "white_concrete", "black_concrete", "red_concrete", "orange_concrete", "yellow_concrete",
        "lime_concrete", "cyan_concrete", "blue_concrete", "purple_concrete", "pink_concrete",
        "quartz_block", "gold_block", "diamond_block", "emerald_block", "oak_planks",
        "dark_oak_planks", "glowstone", "amethyst_block", "netherite_block", "redstone_block",
        "sea_lantern", "obsidian", "red_stained_glass", "cyan_stained_glass", "polished_andesite"
    };
    public static final int[] RGB = {
        0xCFD5D6, 0x15161A, 0x8E2121, 0xE06101, 0xF0AF15, 0x5EA818, 0x157788, 0x2C2E8F, 0x64209C, 0xD6658F,
        0xECE6DF, 0xF6D03D, 0x62EDE4, 0x2ACB57, 0xA2834F, 0x432B14, 0xFFCC66, 0x8561BF,
        0x433D3F, 0xAF1805, 0xACC8BE, 0x14111F, 0xB03030, 0x3090A0, 0x848685
    };
    static final String[] TRAILS = {"end_rod", "flame", "soul_fire_flame", "heart", "cherry_leaves", "electric_spark", "note", ""};
    static final String[] BURSTS = {"poof", "explosion", "flame", "soul_fire_flame", "totem_of_undying", "heart", "lava"};
    static final String[] AURAS = {"", "enchant", "end_rod", "cherry_leaves", "flame", "portal"};
    static final String[] SKINS = {"steve", "alex", "ari", "efe", "kai", "makena", "noor", "sunny", "zuri"};

    public record Option(String name, int tab, int min, int max, int def, String suffix, String[] labels) {}

    private static Option pick(String n, int tab, int def, String... labels) {
        return new Option(n, tab, 0, labels.length - 1, def, "", labels);
    }

    private static Option slide(String n, int tab, int min, int max, int def) {
        return new Option(n, tab, min, max, def, "%", null);
    }

    // tabs: 1 board, 2 pieces, 3 effects, 4 match
    public static final int LIGHT = 0, DARK = 1, RIM = 2, SQUARE = 3, HEIGHT = 4, WAVE = 5, SPEED = 6,
            YOURS = 7, THEIRS = 8, SHAPE = 9, SIZE = 10, GLOW = 11, MARKER = 12,
            TRAIL = 13, BURST = 14, AURA = 15, SOUND = 16, DANCE = 17,
            SKIN = 18, THINK = 19, TALK = 20, PROMOTE = 21;
    public static final Option[] OPTIONS = {
        pick("Light squares", 1, 10, COLORS),
        pick("Dark squares", 1, 15, COLORS),
        pick("Board rim", 1, 2, "Off", "Gold", "Netherite", "Amethyst", "Sea Lantern", "Redstone"),
        slide("Board size", 1, 70, 160, 100),
        slide("Float height", 1, 60, 140, 100),
        slide("Wave height", 1, 0, 300, 100),
        slide("Wave speed", 1, 0, 300, 100),
        pick("White pieces", 2, 24, COLORS),
        pick("Black pieces", 2, 1, COLORS),
        pick("Piece shape", 2, 0, "Classic", "Crystal", "Chunky", "Tall"),
        slide("Piece size", 2, 70, 140, 100),
        pick("Piece glow", 2, 0, "Off", "Yours", "Both"),
        pick("Move markers", 2, 5, COLORS),
        pick("Move trail", 3, 0, "Stardust", "Fire", "Soul fire", "Hearts", "Cherry", "Sparks", "Notes", "Off"),
        pick("Capture blast", 3, 0, "Poof", "Explosion", "Fire", "Soul fire", "Totem", "Hearts", "Lava"),
        pick("Board aura", 3, 1, "Off", "Runes", "Stardust", "Cherry", "Embers", "Portal"),
        pick("Sounds", 3, 1, "Off", "On"),
        pick("Victory dance", 3, 1, "Off", "On"),
        pick("Bot skin", 4, 0, "Steve", "Alex", "Ari", "Efe", "Kai", "Makena", "Noor", "Sunny", "Zuri"),
        pick("Bot thinking", 4, 1, "Quick", "Normal", "Dramatic"),
        pick("Bot reactions", 4, 1, "Off", "On"),
        pick("Promote to", 4, 3, "Knight", "Bishop", "Rook", "Queen"),
    };
    static final String[] RIM_BLOCKS = {"", "gold_block", "netherite_block", "amethyst_block", "sea_lantern", "redstone_block"};

    public static int[] defaults() {
        int[] v = new int[OPTIONS.length];
        for (int i = 0; i < v.length; i++) v[i] = OPTIONS[i].def();
        return v;
    }

    public static String write(int[] v) {
        StringBuilder s = new StringBuilder();
        for (int x : v) s.append(s.length() == 0 ? "" : ",").append(x);
        return s.toString();
    }

    /** Bad or missing values fall back to the default. */
    public static int[] read(String text) {
        int[] v = defaults();
        String[] parts = text.trim().split(",");
        for (int i = 0; i < v.length && i < parts.length; i++) {
            try {
                v[i] = Math.max(OPTIONS[i].min(), Math.min(OPTIONS[i].max(), Integer.parseInt(parts[i].trim())));
            } catch (NumberFormatException ignored) {
                v[i] = OPTIONS[i].def();
            }
        }
        return v;
    }

    /** Boxes that make up a piece: width, height, depth, y offset, forward offset (blocks). */
    public static double[][] shape(int type) {
        return switch (type) {
            case 1 -> new double[][]{{.18, .04, .18, 0, 0}, {.09, .11, .09, .04, 0}, {.12, .09, .12, .15, 0}};
            case 4 -> new double[][]{{.21, .05, .21, 0, 0}, {.13, .17, .13, .05, 0}, {.19, .05, .19, .22, 0},
                    {.05, .05, .19, .27, -.07}, {.05, .05, .19, .27, .07}};
            case 2 -> new double[][]{{.21, .05, .21, 0, 0}, {.10, .17, .10, .05, -.02}, {.11, .10, .19, .21, .03},
                    {.03, .05, .03, .31, -.04}};
            case 3 -> new double[][]{{.21, .05, .21, 0, 0}, {.09, .18, .09, .05, 0}, {.14, .11, .14, .23, 0},
                    {.05, .07, .05, .34, 0}};
            case 5 -> new double[][]{{.23, .05, .23, 0, 0}, {.11, .25, .11, .05, 0}, {.19, .04, .19, .30, 0},
                    {.13, .06, .13, .34, 0}, {.05, .05, .05, .40, 0}};
            default -> new double[][]{{.23, .05, .23, 0, 0}, {.12, .27, .12, .05, 0}, {.18, .08, .18, .32, 0},
                    {.04, .14, .04, .40, 0}, {.11, .04, .04, .46, 0}};
        };
    }
}
