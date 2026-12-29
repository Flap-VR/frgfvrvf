package com.chessmod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Hand-drawn animated menu: tabs, glowing buttons, sliders and a live preview. */
public class ChessScreen extends Screen {
    private static final int W = 396, H = 224;
    private static final String[] TABS = {"Play", "Board", "Pieces", "Effects", "Match"};
    private static final int[] ACCENT = {0x7C5CFF, 0x22D3EE, 0xFBBF24, 0xF472B6, 0x4ADE80};
    // name, then values for light, dark, yours, theirs, rim, trail, burst, aura
    private static final Object[][] PRESETS = {
        {"Stone", 10, 15, 24, 1, 2, 0, 0, 1},
        {"Neon", 21, 1, 23, 9, 4, 5, 4, 5},
        {"Lava", 3, 21, 16, 19, 5, 1, 6, 4},
        {"Sakura", 0, 9, 10, 8, 3, 4, 5, 3},
        {"Ocean", 20, 7, 12, 6, 4, 0, 0, 2},
    };
    private static int tab = 0;

    private record Hit(int x, int y, int w, int h, Runnable action, int slider) {}

    private final List<Hit> hits = new ArrayList<>();
    private final long opened = System.currentTimeMillis();
    private float scale = 1, left, top;
    private int mx, my;          // mouse in panel space
    private int dragging = -1;
    private boolean dirty = false;

    public ChessScreen() {
        super(Component.literal("Chess"));
    }

    // ---------------- drawing helpers ----------------
    private static int argb(int alpha, int rgb) {
        return alpha << 24 | rgb;
    }

    private static int mix(int a, int b, double t) {
        int out = 0;
        for (int s = 0; s <= 16; s += 8) {
            out |= (int) (((a >> s) & 255) * (1 - t) + ((b >> s) & 255) * t) << s;
        }
        return out;
    }

    private void box(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x + 1, y, x + w - 1, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    private void label(GuiGraphicsExtractor g, String s, int x, int y, int rgb) {
        g.text(font, s, x, y, argb(255, rgb), true);
    }

    private void centered(GuiGraphicsExtractor g, String s, int cx, int y, int rgb) {
        label(g, s, cx - font.width(s) / 2, y, rgb);
    }

    private boolean over(int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    private void button(GuiGraphicsExtractor g, String text, int x, int y, int w, int h, int rgb, Runnable action) {
        boolean hot = over(x, y, w, h);
        if (hot) box(g, x - 2, y - 2, w + 4, h + 4, argb(70, rgb));
        box(g, x, y, w, h, argb(235, mix(0x1B1D2A, rgb, hot ? 0.55 : 0.22)));
        g.fill(x + 2, y + h - 2, x + w - 2, y + h - 1, argb(255, rgb));
        centered(g, text, x + w / 2, y + (h - 8) / 2, 0xFFFFFF);
        hits.add(new Hit(x, y, w, h, action, -1));
    }

    private void command(String cmd) {
        ChessClient.sendStyle();
        ChessClient.send(cmd);
        onClose();
    }

    private void set(int option, int value) {
        ChessClient.style[option] = value;
        dirty = true;
    }

    // ---------------- layout ----------------
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        // drawn below, without the vanilla blur
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        hits.clear();
        double t = Math.min(1, (System.currentTimeMillis() - opened) / 260.0);
        double ease = 1 - Math.pow(1 - t, 3);
        scale = (float) (Math.min(1.0, Math.min((width - 8) / (double) W, (height - 8) / (double) H)) * (0.85 + 0.15 * ease));
        left = (width - W * scale) / 2;
        top = (float) ((height - H * scale) / 2 + (1 - ease) * 30);
        mx = (int) ((mouseX - left) / scale);
        my = (int) ((mouseY - top) / scale);
        int accent = ACCENT[tab];
        double time = System.currentTimeMillis() / 1000.0;

        g.fill(0, 0, width, height, argb((int) (150 * ease), 0x05060A));
        for (int i = 0; i < 28; i++) { // drifting sparkles
            int x = (int) ((i * 97 + time * (6 + i % 5)) % (width + 1));
            int y = (int) (height - (i * 53 + time * (10 + i % 7)) % (height + 1));
            g.fill(x, y, x + 2, y + 2, argb(60 + i % 4 * 30, accent));
        }

        g.pose().pushMatrix();
        g.pose().translate(left, top);
        g.pose().scale(scale, scale);

        double pulse = (Math.sin(time * 2.2) + 1) / 2;
        box(g, -4, -4, W + 8, H + 8, argb((int) (35 + 35 * pulse), accent));
        box(g, -1, -1, W + 2, H + 2, argb(255, mix(accent, 0xFFFFFF, pulse * 0.3)));
        box(g, 0, 0, W, H, argb(248, 0x10111A));
        box(g, 0, 0, 76, H, argb(255, 0x171926));
        centered(g, "CHESS", 38, 10, accent);
        g.fill(14, 22, 62, 23, argb(255, accent));

        for (int i = 0; i < TABS.length; i++) {
            int index = i, y = 32 + i * 24;
            boolean on = i == tab, hot = over(6, y, 64, 20);
            if (on || hot) box(g, 6, y, 64, 20, argb(on ? 255 : 140, mix(0x171926, ACCENT[i], on ? 0.45 : 0.25)));
            if (on) g.fill(6, y + 3, 8, y + 17, argb(255, ACCENT[i]));
            label(g, TABS[i], 16, y + 6, on ? 0xFFFFFF : 0x9CA3AF);
            hits.add(new Hit(6, y, 64, 20, () -> tab = index, -1));
        }

        if (tab == 0) play(g);
        else options(g);
        if (tab >= 1 && tab <= 3) preview(g, time);

        g.pose().popMatrix();
    }

    private void play(GuiGraphicsExtractor g) {
        if (!ChessClient.serverHasMod()) {
            box(g, 86, 40, 300, 92, argb(255, 0x3B1219));
            centered(g, "This world doesn't have the chess mod", 236, 50, 0xFCA5A5);
            centered(g, "Your game has it, the server doesn't.", 236, 68, 0xFFFFFF);
            centered(g, "Try a single player world, or ask the owner", 236, 82, 0xFFFFFF);
            centered(g, "to put this mod and Fabric API on the server.", 236, 94, 0xFFFFFF);
            centered(g, "Realms can't run mods.", 236, 112, 0x9CA3AF);
            return;
        }
        if (ChessClient.locked) {
            button(g, "Hint (bot games)", 86, 14, 98, 24, 0x4ADE80, () -> command("chess hint"));
            button(g, "Top view", 187, 14, 98, 24, 0x22D3EE, () -> command("chess view"));
            button(g, "Resign", 288, 14, 98, 24, 0xF87171, () -> command("chess resign"));
            label(g, "Emotes", 86, 52, 0x9CA3AF);
            for (int i = 0; i < ChessMod.EMOTES.length; i++) {
                int which = i;
                button(g, ChessMod.EMOTES[i], 86 + i % 3 * 102, 66 + i / 3 * 24, 96, 20, 0x7C5CFF,
                        () -> command("chess emote " + which));
            }
            return;
        }
        label(g, "Battle a bot", 86, 10, 0x9CA3AF);
        button(g, "Easy  100", 86, 22, 96, 34, 0x4ADE80, () -> command("chess ai easy"));
        button(g, "Medium  400", 188, 22, 96, 34, 0xFBBF24, () -> command("chess ai medium"));
        button(g, "Hard  600", 290, 22, 96, 34, 0xF87171, () -> command("chess ai hard"));

        label(g, "Challenge a player", 86, 66, 0x9CA3AF);
        int n = 0;
        if (minecraft.player != null) {
            for (var info : minecraft.player.connection.getOnlinePlayers()) {
                if (info.getProfile().id().equals(minecraft.player.getUUID()) || n == 6) continue;
                String name = info.getProfile().name();
                button(g, name, 86 + n % 3 * 102, 78 + n / 3 * 24, 96, 20, 0x22D3EE, () -> command("chess challenge " + name));
                n++;
            }
        }
        if (n == 0) label(g, "Nobody else is online right now.", 86, 82, 0x6B7280);

        button(g, "Accept challenge", 86, 134, 148, 22, 0x4ADE80, () -> command("chess accept"));
        button(g, "Decline", 238, 134, 148, 22, 0xF87171, () -> command("chess decline"));
        button(g, "My elo and record", 86, 162, 300, 20, 0x7C5CFF, () -> command("chess rating"));

        label(g, "Theme presets", 86, 190, 0x9CA3AF);
        for (int i = 0; i < PRESETS.length; i++) {
            Object[] p = PRESETS[i];
            button(g, (String) p[0], 86 + i * 61, 201, 57, 17, Style.RGB[(int) p[3]], () -> {
                int[] slots = {Style.LIGHT, Style.DARK, Style.YOURS, Style.THEIRS, Style.RIM, Style.TRAIL, Style.BURST, Style.AURA};
                for (int k = 0; k < slots.length; k++) set(slots[k], (int) p[k + 1]);
            });
        }
    }

    private void options(GuiGraphicsExtractor g) {
        int y = 12, accent = ACCENT[tab];
        int w = tab == 4 ? 300 : 196;
        for (int i = 0; i < Style.OPTIONS.length; i++) {
            Style.Option o = Style.OPTIONS[i];
            if (o.tab() != tab) continue;
            int index = i, value = ChessClient.style[i], row = y;
            box(g, 86, row, w, 26, argb(over(86, row, w, 26) ? 255 : 190, 0x1B1D2A));
            label(g, o.name(), 92, row + 3, 0x9CA3AF);
            if (o.labels() == null) { // slider
                String text = value + o.suffix();
                label(g, text, 86 + w - 6 - font.width(text), row + 3, 0xFFFFFF);
                int bar = w - 16, fill = bar * (value - o.min()) / (o.max() - o.min());
                g.fill(94, row + 18, 94 + bar, row + 21, argb(255, 0x32354A));
                g.fill(94, row + 18, 94 + fill, row + 21, argb(255, accent));
                box(g, 91 + fill, row + 15, 7, 9, argb(255, 0xFFFFFF));
                hits.add(new Hit(86, row + 12, w, 14, () -> {}, index));
            } else {
                int count = o.labels().length;
                button(g, "<", 90, row + 13, 14, 11, accent, () -> set(index, (value + count - 1) % count));
                button(g, ">", 86 + w - 18, row + 13, 14, 11, accent, () -> set(index, (value + 1) % count));
                centered(g, o.labels()[value], 86 + w / 2, row + 14, 0xFFFFFF);
                if (o.labels() == Style.COLORS) {
                    box(g, 86 + w - 14, row + 3, 8, 8, argb(255, Style.RGB[value]));
                }
            }
            y += 27;
        }
        button(g, "Reset this tab", 86, H - 18, 90, 14, 0x6B7280, () -> {
            for (int i = 0; i < Style.OPTIONS.length; i++) {
                if (Style.OPTIONS[i].tab() == tab) set(i, Style.OPTIONS[i].def());
            }
        });
    }

    /** A waving mini board with your pieces on it. */
    private void preview(GuiGraphicsExtractor g, double time) {
        int[] s = ChessClient.style;
        box(g, 288, 12, 100, 200, argb(255, 0x0B0C12));
        centered(g, "Preview", 338, 18, 0x9CA3AF);
        for (int r = 0; r < 6; r++) {
            for (int f = 0; f < 6; f++) {
                double wave = Math.sin(time * 2.4 * s[Style.SPEED] / 100.0 + f * 0.7 + r * 0.55) * 2 * s[Style.WAVE] / 100.0;
                int x = 296 + f * 14, y = (int) (62 + r * 9 - wave);
                g.fill(x, y, x + 14, y + 9, argb(255, Style.RGB[s[(r + f) % 2 == 0 ? Style.LIGHT : Style.DARK]]));
                g.fill(x, y + 9, x + 14, y + 11, argb(150, 0x000000));
            }
        }
        drawPiece(g, 5, s[Style.YOURS], 314, 170);
        drawPiece(g, 2, s[Style.THEIRS], 362, 170);
        centered(g, "White", 314, 178, 0x6B7280);
        centered(g, "Black", 362, 178, 0x6B7280);
        for (int i = 0; i < 8; i++) { // trail colour hint
            double a = time * 2 + i * 0.25;
            int x = (int) (338 + Math.cos(a) * 34), y = (int) (48 + Math.sin(a * 2) * 8);
            if (!Style.TRAILS[s[Style.TRAIL]].isEmpty()) g.fill(x, y, x + 2, y + 2, argb(255 - (7 - i) * 28, ACCENT[tab]));
        }
    }

    private void drawPiece(GuiGraphicsExtractor g, int type, int color, int cx, int base) {
        int[] s = ChessClient.style;
        double k = 115 * s[Style.SIZE] / 100.0;
        double wide = k * (s[Style.SHAPE] == 2 ? 1.25 : s[Style.SHAPE] == 3 ? 0.8 : 1);
        double tall = k * (s[Style.SHAPE] == 2 ? 0.8 : s[Style.SHAPE] == 3 ? 1.3 : 1);
        for (double[] q : Style.shape(type)) {
            int half = (int) Math.max(1, q[0] * wide / 2);
            int y1 = (int) (base - q[3] * tall), y0 = (int) (base - (q[3] + q[1]) * tall);
            g.fill(cx - half, y0, cx + half, y1, argb(255, Style.RGB[color]));
            g.fill(cx + half / 3, y0, cx + half, y1, argb(70, 0x000000));
            g.fill(cx - half, y0, cx + half, y0 + 1, argb(90, 0xFFFFFF));
        }
    }

    // ---------------- input ----------------
    private void drag(double x) {
        Style.Option o = Style.OPTIONS[dragging];
        int w = o.tab() == 4 ? 300 : 196;
        double f = Math.max(0, Math.min(1, ((x - left) / scale - 94) / (w - 16)));
        set(dragging, o.min() + (int) Math.round(f * (o.max() - o.min())));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        mx = (int) ((event.x() - left) / scale);
        my = (int) ((event.y() - top) / scale);
        for (Hit h : new ArrayList<>(hits)) {
            if (!over(h.x, h.y, h.w, h.h)) continue;
            if (h.slider >= 0) {
                dragging = h.slider;
                drag(event.x());
            } else h.action.run();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging < 0) return super.mouseDragged(event, dx, dy);
        drag(event.x());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = -1;
        return super.mouseReleased(event);
    }

    @Override
    public void removed() {
        if (dirty) {
            ChessClient.save();
            if (ChessClient.serverHasMod()) ChessClient.sendStyle();
            dirty = false;
        }
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
