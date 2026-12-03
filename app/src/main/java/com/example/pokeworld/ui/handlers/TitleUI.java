package com.example.pokeworld.ui.handlers;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import com.example.pokeworld.core.GameView;
import com.example.pokeworld.managers.TitleManager;

import java.util.ArrayList;
import java.util.List;

/** Títulos: lista rolável; toque num título desbloqueado para equipar (aparece acima do nome para os outros jogadores). */
public class TitleUI extends BaseUI {
    public final RectF exitBtn = new RectF(), listArea = new RectF();
    public final List<RectF> rects = new ArrayList<>();
    public final List<Integer> ids = new ArrayList<>();
    public float scroll = 0, maxScroll = 0;

    @Override
    public void draw(Canvas canvas, GameView gv) {
        float w = canvas.getWidth(), h = canvas.getHeight();
        TitleManager m = TitleManager.getInstance();
        int act = TitleManager.activeId();
        drawHeader(canvas, "TÍTULOS", "Desbloqueados: " + m.unlockedCount() + " / " + TitleManager.ALL.size() + "   •   Equipado: " + (act > 0 ? TitleManager.nameOf(act) : "nenhum"), exitBtn);
        rects.clear(); ids.clear();
        listArea.set(30, 124, w - 30, h - 24);
        panel(canvas, listArea, Color.argb(120, 10, 16, 28), C_LINE, 2);

        float pad = 14, gap = 12, ch = 92;
        int cols = w > 1000 ? 2 : 1;
        float cw = (listArea.width() - pad * 2 - gap * (cols - 1)) / cols;
        int n = TitleManager.ALL.size(), rows = (n + cols - 1) / cols;
        maxScroll = Math.max(0, pad * 2 + rows * ch + (rows - 1) * gap - listArea.height());
        scroll = Math.max(0, Math.min(maxScroll, scroll));
        canvas.save();
        canvas.clipRect(listArea);
        for (int i = 0; i < n; i++) {
            TitleManager.Def d = TitleManager.ALL.get(i);
            boolean has = m.isUnlocked(i), on = has && act == i;
            float x = listArea.left + pad + (i % cols) * (cw + gap), y = listArea.top + pad + (i / cols) * (ch + gap) - scroll;
            RectF r = new RectF(x, y, x + cw, y + ch);
            if (r.bottom < listArea.top || r.top > listArea.bottom) continue;
            panel(canvas, r, on ? Color.rgb(34, 72, 52) : has ? Color.rgb(64, 56, 24) : C_PANEL, on ? C_GOOD : has ? Color.rgb(255, 215, 0) : C_LINE, has ? 3 : 2);
            text(canvas, has ? d.icon : "🔒", r.left + 44, r.centerY() + 16, 44, Color.WHITE, Paint.Align.CENTER, false);
            text(canvas, fit(d.name, cw - 88 - 150), r.left + 88, r.top + 38, 23, has ? Color.rgb(255, 225, 120) : Color.WHITE, Paint.Align.LEFT, true);
            text(canvas, fit(d.desc, cw - 100), r.left + 88, r.top + 68, 16, C_MUTED, Paint.Align.LEFT, false);
            if (has && !on) { RectF b = new RectF(r.right - 138, r.top + 14, r.right - 14, r.top + 50); pillButton(canvas, b, "EQUIPAR", C_GOOD, 18); rects.add(b); ids.add(i); }
            else if (on) text(canvas, "✔ EQUIPADO", r.right - 14, r.top + 38, 17, C_GOOD, Paint.Align.RIGHT, true);
        }
        canvas.restore();
        scrollbar(canvas, listArea, scroll, maxScroll);
    }
}
