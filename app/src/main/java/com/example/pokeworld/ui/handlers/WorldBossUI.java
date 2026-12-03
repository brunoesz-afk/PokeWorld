package com.example.pokeworld.ui.handlers;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import com.example.pokeworld.core.GameView;
import com.example.pokeworld.managers.FriendManager;
import com.example.pokeworld.managers.MultiplayerManager;
import com.example.pokeworld.managers.SpriteManager;
import com.example.pokeworld.managers.WorldBossManager;

/** Chefe Mundial da semana: vida global, seu dano, ranking e prêmios. */
public class WorldBossUI extends BaseUI {
    public final RectF exitBtn = new RectF(), fightBtn = new RectF(), claimBtn = new RectF(), claimPrevBtn = new RectF();

    private void button(Canvas canvas, RectF r, String label, int color, boolean enabled, float size) {
        panel(canvas, r, enabled ? color : Color.rgb(48, 54, 66), enabled ? Color.WHITE : Color.rgb(80, 88, 104), 3);
        paint.setTextSize(size);
        text(canvas, fit(label, r.width() - 14), r.centerX(), r.centerY() + size * 0.34f, size, enabled ? Color.BLACK : Color.rgb(120, 128, 142), Paint.Align.CENTER, true);
    }

    @Override
    public void draw(Canvas canvas, GameView gv) {
        FriendManager fm = FriendManager.getInstance();
        String n;
        while ((n = fm.pollNotice()) != null) gv.ui.showMessage(n);
        WorldBossManager wm = WorldBossManager.getInstance();
        wm.refreshIfStale(15_000);
        WorldBossManager.View v = wm.get();
        fightBtn.setEmpty(); claimBtn.setEmpty(); claimPrevBtn.setEmpty();

        float w = canvas.getWidth(), h = canvas.getHeight();
        boolean online = MultiplayerManager.getInstance().isConnected();
        String sub = v == null ? (online ? "Carregando…" : "🟡 Conectando ao servidor…") : (v.defeated ? "Derrotado! Resgate o prêmio" : "Faltam " + v.daysLeft + (v.daysLeft == 1 ? " dia" : " dias") + " • todos os jogadores atacam o mesmo chefe");
        drawHeader(canvas, "🌍 CHEFE MUNDIAL", sub, exitBtn);
        if (fm.getMyCode().isEmpty()) {
            RectF r = new RectF(w * 0.2f, h * 0.3f, w * 0.8f, h * 0.7f);
            panel(canvas, r, C_PANEL, C_LINE, 2);
            text(canvas, "O Chefe Mundial precisa de um código de amigo", r.centerX(), r.top + 70, 26, Color.WHITE, Paint.Align.CENTER, true);
            wrap(canvas, "Entre com a sua conta (e fique online) para enfrentar o chefe da semana junto com todos os jogadores.", r.left + 40, r.top + 120, r.width() - 80, 20, C_MUTED, 28);
            return;
        }
        if (v == null) return;

        float lw = Math.min(w * 0.5f, 600);
        RectF left = new RectF(30, 124, 30 + lw, h - 24), right = new RectF(left.right + 18, 124, w - 30, h - 24);
        panel(canvas, left, C_PANEL, C_LINE, 2);
        panel(canvas, right, C_PANEL, C_LINE, 2);

        // ---------------- esquerda: o chefe
        text(canvas, v.name.toUpperCase() + "  •  Nv. " + v.level, left.centerX(), left.top + 40, 28, Color.rgb(255, 120, 100), Paint.Align.CENTER, true);
        Bitmap bmp = SpriteManager.getInstance().getUnitSprite(v.name, 0, 1, false);
        float sz = Math.min(left.width() - 120, 210);
        if (bmp != null) canvas.drawBitmap(bmp, null, new Rect((int) (left.centerX() - sz / 2), (int) (left.top + 58), (int) (left.centerX() + sz / 2), (int) (left.top + 58 + sz)), null);
        float y = left.top + 58 + sz + 26;
        float frac = v.maxHp == 0 ? 0 : (float) v.hp / v.maxHp;
        bar(canvas, new RectF(left.left + 30, y, left.right - 30, y + 28), frac, frac > 0.5f ? C_BAD : frac > 0.2f ? C_ACCENT : C_GOOD);
        text(canvas, "❤ " + v.hp + " / " + v.maxHp + "   (" + Math.round(frac * 100) + "%)", left.centerX(), y + 52, 20, Color.WHITE, Paint.Align.CENTER, true);

        y += 84;
        text(canvas, "Seu dano: " + v.mine + (v.rank > 0 ? "   •   #" + v.rank + " de " + v.participants : ""), left.centerX(), y, 22, C_ACCENT, Paint.Align.CENTER, true);
        if (v.mine < v.minDmg) text(canvas, "Cause " + v.minDmg + " de dano para ter direito ao prêmio (faltam " + (v.minDmg - v.mine) + ")", left.centerX(), y + 30, 16, C_MUTED, Paint.Align.CENTER, false);
        else text(canvas, "✔ Você já garantiu o prêmio da semana", left.centerX(), y + 30, 16, C_GOOD, Paint.Align.CENTER, false);

        fightBtn.set(left.left + 30, left.bottom - 88, left.right - 30, left.bottom - 24);
        button(canvas, fightBtn, v.defeated ? "CHEFE DERROTADO" : wm.isFighting() ? "⚔ LUTANDO…" : "⚔ LUTAR CONTRA O CHEFE", Color.rgb(255, 110, 90), !v.defeated, 24);

        // ---------------- direita: ranking e prêmios
        text(canvas, "🏅 RANKING DE DANO", right.left + 22, right.top + 38, 22, Color.WHITE, Paint.Align.LEFT, true);
        float ry = right.top + 56, rh = 38;
        if (v.top.isEmpty()) text(canvas, "Ninguém atacou ainda. Seja o primeiro!", right.centerX(), right.top + 120, 20, C_MUTED, Paint.Align.CENTER, false);
        for (int i = 0; i < v.top.size() && i < 10; i++) {
            WorldBossManager.Row r = v.top.get(i);
            RectF cell = new RectF(right.left + 14, ry + i * (rh + 4), right.right - 14, ry + i * (rh + 4) + rh);
            panel(canvas, cell, r.me ? Color.argb(240, 60, 84, 124) : C_PANEL_HI, r.me ? Color.WHITE : C_LINE, r.me ? 3 : 1);
            String medal = i == 0 ? "🥇" : i == 1 ? "🥈" : i == 2 ? "🥉" : (i + 1) + "º";
            paint.setTextSize(19);
            text(canvas, medal + "  " + fit(r.name, cell.width() - 200), cell.left + 12, cell.centerY() + 7, 19, Color.WHITE, Paint.Align.LEFT, r.me);
            text(canvas, String.valueOf(r.dmg), cell.right - 12, cell.centerY() + 7, 19, C_ACCENT, Paint.Align.RIGHT, true);
        }

        float by = right.bottom - 24;
        WorldBossManager.View p = wm.getPrev();
        if (p != null && p.canClaim && p.prize != null) {
            claimPrevBtn.set(right.left + 14, by - 56, right.right - 14, by);
            button(canvas, claimPrevBtn, "🎁 PRÊMIO DA SEMANA PASSADA (" + p.name + ")  💎 " + p.prize.gems, C_GOOD, true, 18);
            by -= 66;
        }
        if (v.canClaim && v.prize != null) {
            claimBtn.set(right.left + 14, by - 56, right.right - 14, by);
            button(canvas, claimBtn, "🎁 RESGATAR  🪙 " + v.prize.gold + "  💎 " + v.prize.gems + (v.prize.boost > 0 ? "  +" + v.prize.boost + " Boost" : ""), C_GOOD, true, 18);
        } else if (v.claimed) {
            text(canvas, "✔ Prêmio desta semana resgatado", right.centerX(), by - 20, 18, C_GOOD, Paint.Align.CENTER, true);
        } else {
            text(canvas, v.defeated ? "Cause dano para ter prêmio na próxima semana" : "Prêmio: ao derrotar o chefe ou no fim da semana  •  🥇 💎 +20  🥈🥉 +10", right.centerX(), by - 20, 15, C_MUTED, Paint.Align.CENTER, false);
        }
    }
}
