package com.example.pokeworld.ui.handlers;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import com.example.pokeworld.core.GameView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Fábrica do Reino: estoque de materiais à esquerda e uma grade de receitas à direita (cada cartão mostra o custo e o botão). */
public class CraftingUI extends BaseUI {
    public final RectF exitBtn = new RectF();
    public final RectF buildBtn = new RectF();

    /** Um cartão desenhado neste quadro; a entrada de toque percorre esta lista. */
    public static class Card {
        public String id; public RectF btn = new RectF(); public boolean enabled;
    }
    public final List<Card> cards = new ArrayList<>();

    private static final String[] STOCK = {"Madeira", "Pedra", "Ferro", "Fruta", "Pelo"};
    private static final String[] STOCK_ICON = {"🪵", "🪨", "⛓️", "🍎", "🧶"};

    @Override
    public void draw(Canvas canvas, GameView gv) {
        float w = canvas.getWidth(), h = canvas.getHeight();
        drawHeader(canvas, "🔨 FÁBRICA DO REINO", "Fabrique itens, melhore ferramentas e cozinhe", exitBtn);
        Map<String, Integer> inv = gv.player.getInventory();
        cards.clear();

        float top = 124, bottom = h - 24, pad = 30;
        float leftW = Math.min(w * 0.27f, 340);
        RectF stock = new RectF(pad, top, pad + leftW, bottom);
        RectF grid = new RectF(stock.right + 20, top, w - pad, bottom);

        // ---- esquerda: estoque
        panel(canvas, stock, C_PANEL, C_LINE, 2);
        text(canvas, "📦 ESTOQUE", stock.centerX(), stock.top + 40, 24, C_ACCENT, Paint.Align.CENTER, true);
        float y = stock.top + 86;
        for (int i = 0; i < STOCK.length; i++) {
            text(canvas, STOCK_ICON[i] + "  " + STOCK[i], stock.left + 28, y, 21, Color.WHITE, Paint.Align.LEFT, false);
            text(canvas, String.valueOf(inv.getOrDefault(STOCK[i], 0)), stock.right - 28, y, 22, C_ACCENT, Paint.Align.RIGHT, true);
            y += 44;
        }
        paint.setColor(C_LINE); paint.setStrokeWidth(2); canvas.drawLine(stock.left + 24, y - 20, stock.right - 24, y - 20, paint);
        y += 14;
        text(canvas, "💎  Gemas", stock.left + 28, y, 21, Color.WHITE, Paint.Align.LEFT, false);
        text(canvas, String.valueOf(gv.player.getGems()), stock.right - 28, y, 22, C_ACCENT, Paint.Align.RIGHT, true);
        y += 44;
        text(canvas, "🔴  Pokébolas", stock.left + 28, y, 21, Color.WHITE, Paint.Align.LEFT, false);
        text(canvas, String.valueOf(inv.getOrDefault("Pokébola", 0)), stock.right - 28, y, 22, C_ACCENT, Paint.Align.RIGHT, true);
        y += 44;
        text(canvas, "🧪  Poções", stock.left + 28, y, 21, Color.WHITE, Paint.Align.LEFT, false);
        text(canvas, String.valueOf(inv.getOrDefault("Poção", 0)), stock.right - 28, y, 22, C_ACCENT, Paint.Align.RIGHT, true);

        buildBtn.setEmpty();
        if (gv.world.tileMap.getMapName().equals("HOME")) {
            buildBtn.set(stock.left + 20, stock.bottom - 76, stock.right - 20, stock.bottom - 20);
            pillButton(canvas, buildBtn, "🔨 CONSTRUIR NA BASE", Color.rgb(120, 200, 255), 19);
        }

        // ---- direita: grade 2 x 4 de receitas
        int axe = inv.getOrDefault("Machado_Lv", 1), pick = inv.getOrDefault("Picareta_Lv", 1);
        boolean stove = inv.containsKey("Fogão");
        int cols = 2, rows = 4;
        float gap = 14;
        float cw = (grid.width() - gap) / cols, ch = (grid.height() - gap * (rows - 1)) / rows;
        int n = 0;
        n = card(canvas, grid, n, cols, cw, ch, gap, "BALL", "🔴", "Pokébola ×5", "Captura Pokémon selvagens.", "FABRICAR", Color.rgb(255, 110, 110),
                inv, new String[]{"Ferro", "Fruta"}, new int[]{5, 2}, true);
        n = card(canvas, grid, n, cols, cw, ch, gap, "POTION", "🧪", "Poção ×3", "Cura ou reanima o companheiro.", "FABRICAR", Color.rgb(120, 220, 150),
                inv, new String[]{"Fruta", "Madeira"}, new int[]{4, 2}, true);
        if (stove) n = card(canvas, grid, n, cols, cw, ch, gap, "COOK", "🍲", "Doce de Fruta", "Recupera a vida do treinador.", "COZINHAR", Color.rgb(255, 190, 90),
                inv, new String[]{"Fruta"}, new int[]{5}, true);
        else n = card(canvas, grid, n, cols, cw, ch, gap, "STOVE", "🍳", "Construir Fogão", "Libera a cozinha: doces de fruta.", "CONSTRUIR", Color.rgb(255, 190, 90),
                inv, new String[]{"Ferro"}, new int[]{15}, true);
        n = card(canvas, grid, n, cols, cw, ch, gap, "CAPE", "🧣", "Capa Térmica", "Protege do frio da neve.", "FABRICAR", Color.rgb(150, 200, 255),
                inv, new String[]{"Pelo"}, new int[]{10}, true);
        n = card(canvas, grid, n, cols, cw, ch, gap, "AXE", "🪓", "Machado Nv." + axe + " ➜ " + (axe + 1), "Corta árvores mais rápido.", "MELHORAR", Color.rgb(255, 220, 90),
                inv, new String[]{"Madeira"}, new int[]{20}, true);
        n = card(canvas, grid, n, cols, cw, ch, gap, "PICK", "⛏️", "Picareta Nv." + pick + " ➜ " + (pick + 1), "Quebra pedra e minério mais rápido.", "MELHORAR", Color.rgb(255, 220, 90),
                inv, new String[]{"Ferro"}, new int[]{20}, true);
        n = card(canvas, grid, n, cols, cw, ch, gap, "PAVE", "🧱", "Piso de Pedra", "Pavimenta o chão onde você tocar.", "COLOCAR", Color.rgb(190, 190, 205),
                inv, new String[]{"Pedra"}, new int[]{2}, true);
    }

    private int card(Canvas canvas, RectF grid, int idx, int cols, float cw, float ch, float gap, String id, String icon, String title, String desc,
                     String action, int accent, Map<String, Integer> inv, String[] res, int[] need, boolean available) {
        float x = grid.left + (idx % cols) * (cw + gap), y = grid.top + (idx / cols) * (ch + gap);
        RectF r = new RectF(x, y, x + cw, y + ch);
        if (id.equals("PAVE")) { r.right = grid.right; cw = r.width(); }     // último cartão ocupa a linha inteira
        panel(canvas, r, C_PANEL, C_LINE, 2);
        float bw = Math.min(150, cw * 0.30f), tx = r.left + 78;
        text(canvas, icon, r.left + 38, r.centerY() + 16, 44, Color.WHITE, Paint.Align.CENTER, false);
        text(canvas, fit(title, cw - 78 - bw - 34, 22), tx, r.top + 34, 22, Color.WHITE, Paint.Align.LEFT, true);
        paint.setTextSize(15);
        float yy = wrap(canvas, desc, tx, r.top + 56, cw - 78 - bw - 34, 15, C_MUTED, 18);
        // custo: "Ferro 3/5   Fruta 2/2" (vermelho quando falta)
        float cx = tx, cy = Math.max(yy + 10, r.bottom - 22);
        boolean enough = true;
        for (int i = 0; i < res.length; i++) {
            int have = inv.getOrDefault(res[i], 0);
            boolean ok = have >= need[i];
            enough &= ok;
            String t = res[i] + " " + have + "/" + need[i];
            text(canvas, t, cx, cy, 16, ok ? C_GOOD : C_BAD, Paint.Align.LEFT, true);
            paint.setTextSize(16);
            cx += paint.measureText(t) + 18;
        }
        Card c = new Card();
        c.id = id; c.enabled = available && enough;
        c.btn.set(r.right - bw - 14, r.centerY() - 28, r.right - 14, r.centerY() + 28);
        panel(canvas, c.btn, c.enabled ? accent : Color.rgb(48, 54, 66), c.enabled ? Color.WHITE : Color.rgb(80, 88, 104), 3);
        text(canvas, action, c.btn.centerX(), c.btn.centerY() + 7, 19, c.enabled ? Color.BLACK : Color.rgb(120, 128, 142), Paint.Align.CENTER, true);
        cards.add(c);
        return idx + 1;
    }

    private String fit(String s, float maxW, float size) {
        paint.setTextSize(size);
        if (paint.measureText(s) <= maxW) return s;
        int n = s.length();
        while (n > 1 && paint.measureText(s, 0, n) + paint.measureText("…") > maxW) n--;
        return s.substring(0, n) + "…";
    }
}
