package com.example.pokeworld.ui.handlers;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import com.example.pokeworld.core.GameView;
import com.example.pokeworld.managers.MissionManager;
import com.example.pokeworld.managers.MissionManager.Quest;

import java.util.List;

/** Jornada do Treinador: cartões do ato atual com progresso, dica de como cumprir e recompensa. */
public class MissionUI extends BaseUI {
    public RectF exitBtn = new RectF();
    public RectF tabJourney = new RectF(), tabDaily = new RectF();
    public RectF tabEvents = new RectF();
    public RectF tabWeekly = new RectF();
    public boolean showDaily = false, showEvents = false, showWeekly = false;
    public final RectF claimAllBtn = new RectF();
    /** Botões REIVINDICAR do último desenho: retângulo + chave ("q:id", "d:i" ou "bonus"). */
    public final java.util.List<RectF> claimRects = new java.util.ArrayList<>();
    public final java.util.List<String> claimKeys = new java.util.ArrayList<>();

    @Override
    public void draw(Canvas canvas, GameView gv) {
        float w = canvas.getWidth(), h = canvas.getHeight();
        MissionManager mm = gv.missions;
        int total = MissionManager.totalQuests();
        int act = mm.currentAct();
        boolean finished = act == 0;
        drawHeader(canvas, "JORNADA DO TREINADOR",
                "Missões cumpridas: " + mm.doneCount() + " / " + total + "   •   toque em REIVINDICAR quando a missão estiver pronta", exitBtn);
        claimRects.clear(); claimKeys.clear(); claimAllBtn.setEmpty();
        int readyAll = mm.readyJourneyCount() + mm.readyDailyCount();
        if (readyAll > 0) {
            claimAllBtn.set(w - 36 - 330, 112, w - 36, 154);
            pillButton(canvas, claimAllBtn, "🎁 REIVINDICAR TUDO (" + readyAll + ")", C_GOOD, 22);
        }

        // abas: Jornada | Diárias
        tabJourney.set(36, 112, 36 + 190, 154);
        tabDaily.set(36 + 200, 112, 36 + 200 + 220, 154);
        tabWeekly.set(36 + 430, 112, 36 + 430 + 220, 154);
        tabEvents.set(36 + 660, 112, 36 + 660 + 190, 154);
        boolean journey = !showDaily && !showEvents && !showWeekly;
        pillTab(canvas, tabJourney, "📖 JORNADA", journey, C_ACCENT);
        pillTab(canvas, tabDaily, "📅 DIÁRIAS " + mm.dailiesDone() + "/3", showDaily, C_GOOD);
        pillTab(canvas, tabWeekly, "🗓 SEMANAIS " + mm.weekliesDone() + "/3", showWeekly, Color.rgb(120, 200, 255));
        pillTab(canvas, tabEvents, "🎉 EVENTOS", showEvents, Color.rgb(255, 150, 90));
        if (showEvents) { drawEvents(canvas, w, h); return; }
        if (showWeekly) { drawWeekly(canvas, gv, w, h); return; }
        if (showDaily) { drawDaily(canvas, gv, w, h); return; }
        // barra geral da jornada
        bar(canvas, new RectF(36, 162, w - 36, 176), mm.doneCount() / (float) total, C_ACCENT);

        if (finished) {
            panel(canvas, new RectF(36, 200, w - 36, 340), C_PANEL, C_GOOD, 3);
            text(canvas, "🏆 Jornada completa!", w / 2f, 260, 34, C_GOOD, Paint.Align.CENTER, true);
            text(canvas, "Você cumpriu todas as missões. Continue evoluindo, fortaleça a base e suba a Torre.", w / 2f, 302, 22, Color.WHITE, Paint.Align.CENTER, false);
            return;
        }

        text(canvas, MissionManager.ACT_NAMES[act], 40, 212, 28, Color.WHITE, Paint.Align.LEFT, true);
        List<Quest> quests = mm.questsOfAct(act);
        float top = 230, gap = 10;
        float cardH = Math.min(130, (h - top - 20 - gap * (quests.size() - 1)) / Math.max(1, quests.size()));
        float y = top;
        for (Quest q : quests) {
            boolean done = mm.isQuestDone(q);
            int prog = done ? q.target : Math.min(q.target, mm.progress(q, gv));
            boolean ready = !done && prog >= q.target;
            RectF card = new RectF(36, y, w - 36, y + cardH);
            panel(canvas, card, done ? Color.argb(230, 20, 48, 34) : ready ? Color.argb(235, 60, 52, 18) : C_PANEL, done ? C_GOOD : ready ? C_ACCENT : C_LINE, ready ? 4 : 2);
            text(canvas, (done ? "✅ " : ready ? "🎁 " : "🎯 ") + q.title, card.left + 18, card.top + 34, 26, done ? C_GOOD : ready ? C_ACCENT : Color.WHITE, Paint.Align.LEFT, true);
            paint.setTextSize(19);
            text(canvas, fit(q.desc, card.width() * 0.62f), card.left + 18, card.top + 62, 19, Color.rgb(210, 216, 230), Paint.Align.LEFT, false);
            if (cardH >= 100) {
                paint.setTextSize(17);
                text(canvas, fit("Dica: " + q.hint, card.width() - 36), card.left + 18, card.top + 88, 17, C_MUTED, Paint.Align.LEFT, false);
            }
            if (ready) {
                text(canvas, q.rewardText(), card.right - 276, card.centerY() + 7, 20, Color.rgb(255, 214, 90), Paint.Align.RIGHT, true);
                RectF cb = new RectF(card.right - 262, card.top + 6, card.right - 14, card.bottom - 6);
                pillButton(canvas, cb, "REIVINDICAR", C_GOOD, 22);
                claimRects.add(cb); claimKeys.add("q:" + q.id);
            } else {
                text(canvas, q.rewardText(), card.right - 18, card.top + 34, 20, Color.rgb(255, 214, 90), Paint.Align.RIGHT, true);
                RectF pb = new RectF(card.right - 260, card.top + 48, card.right - 18, card.top + 64);
                bar(canvas, pb, prog / (float) q.target, done ? C_GOOD : C_ACCENT);
                text(canvas, prog + " / " + q.target, pb.centerX(), pb.bottom + 20, 16, Color.WHITE, Paint.Align.CENTER, false);
            }
            y += cardH + gap;
        }
    }

    /** Aba: cheia na cor quando está selecionada, escura quando não. */
    private void pillTab(Canvas canvas, RectF r, String label, boolean active, int color) {
        panel(canvas, r, active ? color : Color.argb(220, 30, 42, 62), active ? Color.WHITE : C_LINE, active ? 3 : 2);
        paint.setTextSize(20);
        text(canvas, fit(label, r.width() - 12), r.centerX(), r.centerY() + 7, 20, active ? Color.BLACK : Color.WHITE, Paint.Align.CENTER, true);
    }

    private void drawWeekly(Canvas canvas, GameView gv, float w, float h) {
        MissionManager mm = gv.missions;
        java.util.List<MissionManager.Daily> ws = mm.weeklies();
        int left = MissionManager.weekDaysLeft();
        text(canvas, "Missões da semana — renovam na segunda (faltam " + left + (left == 1 ? " dia)" : " dias)"), 40, 196, 24, Color.WHITE, Paint.Align.LEFT, true);
        float y = 214, gap = 10, cardH = Math.min(110, (h - y - 120) / 3f);
        for (int i = 0; i < ws.size(); i++) {
            MissionManager.Daily q = ws.get(i);
            boolean done = mm.weeklyDone(i);
            int prog = done ? q.target : mm.weeklyProgress(q);
            boolean ready = !done && prog >= q.target;
            RectF card = new RectF(36, y, w - 36, y + cardH);
            panel(canvas, card, done ? Color.argb(230, 20, 48, 34) : ready ? Color.argb(235, 60, 52, 18) : C_PANEL, done ? C_GOOD : ready ? C_ACCENT : C_LINE, ready ? 4 : 2);
            text(canvas, fit((done ? "✅ " : ready ? "🎁 " : "🗓 ") + q.title, card.width() * 0.5f), card.left + 18, card.top + 36, 24, done ? C_GOOD : ready ? C_ACCENT : Color.WHITE, Paint.Align.LEFT, true);
            if (ready) {
                text(canvas, q.rewardText(), card.right - 276, card.top + 36, 20, Color.rgb(255, 214, 90), Paint.Align.RIGHT, true);
                RectF cb = new RectF(card.right - 262, card.top + 8, card.right - 14, card.top + 8 + Math.min(52, cardH - 16));
                pillButton(canvas, cb, "REIVINDICAR", C_GOOD, 22);
                claimRects.add(cb); claimKeys.add("w:" + i);
            } else {
                text(canvas, q.rewardText(), card.right - 18, card.top + 36, 20, Color.rgb(255, 214, 90), Paint.Align.RIGHT, true);
            }
            RectF pb = new RectF(card.left + 18, card.top + 54, card.right - 18, card.top + 70);
            bar(canvas, pb, prog / (float) q.target, done ? C_GOOD : C_ACCENT);
            text(canvas, prog + " / " + q.target, pb.centerX(), pb.bottom + 20, 16, Color.WHITE, Paint.Align.CENTER, false);
            y += cardH + gap;
        }
        RectF bonus = new RectF(36, y, w - 36, y + 70);
        boolean got = mm.weeklyBonusTaken();
        panel(canvas, bonus, got ? Color.argb(230, 20, 48, 34) : C_PANEL, got ? C_GOOD : Color.rgb(120, 200, 255), 2);
        if (mm.weeklyBonusReady()) {
            text(canvas, "🏆 Baú semanal: 💎 5 gemas + 2x Gema de Boost + 🪙", bonus.left + 20, bonus.centerY() + 8, 22, Color.rgb(255, 214, 90), Paint.Align.LEFT, true);
            RectF cb = new RectF(bonus.right - 262, bonus.top + 10, bonus.right - 14, bonus.bottom - 10);
            pillButton(canvas, cb, "REIVINDICAR", C_GOOD, 22);
            claimRects.add(cb); claimKeys.add("wbonus");
        } else {
            text(canvas, (got ? "✅ " : "🏆 ") + "Cumpra as 3 semanais: baú com 💎 5 gemas + 2x Gema de Boost", bonus.centerX(), bonus.centerY() + 8, 22, got ? C_GOOD : Color.rgb(255, 214, 90), Paint.Align.CENTER, true);
        }
    }

    private void drawDaily(Canvas canvas, GameView gv, float w, float h) {
        MissionManager mm = gv.missions;
        java.util.List<MissionManager.Daily> ds = mm.dailies();
        text(canvas, "Missões de hoje — renovam à meia-noite", 40, 196, 24, Color.WHITE, Paint.Align.LEFT, true);
        float y = 214, gap = 10, cardH = Math.min(110, (h - y - 120) / 3f);
        for (int i = 0; i < ds.size(); i++) {
            MissionManager.Daily q = ds.get(i);
            boolean done = mm.dailyDone(i);
            int prog = done ? q.target : mm.dailyProgress(q);
            boolean ready = !done && prog >= q.target;
            RectF card = new RectF(36, y, w - 36, y + cardH);
            panel(canvas, card, done ? Color.argb(230, 20, 48, 34) : ready ? Color.argb(235, 60, 52, 18) : C_PANEL, done ? C_GOOD : ready ? C_ACCENT : C_LINE, ready ? 4 : 2);
            text(canvas, fit((done ? "✅ " : ready ? "🎁 " : "🎯 ") + q.title, card.width() * 0.5f), card.left + 18, card.top + 36, 24, done ? C_GOOD : ready ? C_ACCENT : Color.WHITE, Paint.Align.LEFT, true);
            if (ready) {
                text(canvas, q.rewardText(), card.right - 276, card.top + 36, 20, Color.rgb(255, 214, 90), Paint.Align.RIGHT, true);
                RectF cb = new RectF(card.right - 262, card.top + 8, card.right - 14, card.top + 8 + Math.min(52, cardH - 16));
                pillButton(canvas, cb, "REIVINDICAR", C_GOOD, 22);
                claimRects.add(cb); claimKeys.add("d:" + i);
            } else {
                text(canvas, q.rewardText(), card.right - 18, card.top + 36, 20, Color.rgb(255, 214, 90), Paint.Align.RIGHT, true);
            }
            RectF pb = new RectF(card.left + 18, card.top + 54, card.right - 18, card.top + 70);
            bar(canvas, pb, prog / (float) q.target, done ? C_GOOD : C_ACCENT);
            text(canvas, prog + " / " + q.target, pb.centerX(), pb.bottom + 20, 16, Color.WHITE, Paint.Align.CENTER, false);
            y += cardH + gap;
        }
        RectF bonus = new RectF(36, y, w - 36, y + 70);
        boolean got = mm.dailyBonusTaken();
        panel(canvas, bonus, got ? Color.argb(230, 20, 48, 34) : C_PANEL, got ? C_GOOD : Color.rgb(255, 200, 90), 2);
        boolean bonusReady = mm.bonusReady();
        if (bonusReady) {
            text(canvas, "🎁 Bônus pronto: 💎 2 gemas + 1x Gema de Boost", bonus.left + 20, bonus.centerY() + 8, 22, Color.rgb(255, 214, 90), Paint.Align.LEFT, true);
            RectF cb = new RectF(bonus.right - 262, bonus.top + 10, bonus.right - 14, bonus.bottom - 10);
            pillButton(canvas, cb, "REIVINDICAR", C_GOOD, 22);
            claimRects.add(cb); claimKeys.add("bonus");
        } else {
            text(canvas, (got ? "✅ " : "🎁 ") + "Reivindique as 3 diárias: 💎 2 gemas + 1x Gema de Boost", bonus.centerX(), bonus.centerY() + 8, 22, got ? C_GOOD : Color.rgb(255, 214, 90), Paint.Align.CENTER, true);
        }
    }

    private void drawEvents(Canvas canvas, float w, float h) {
        text(canvas, "Calendário semanal — um bônus diferente a cada dia", 40, 196, 24, Color.WHITE, Paint.Align.LEFT, true);
        int today = com.example.pokeworld.managers.EventCalendar.dayIndex();
        float y = 214, gap = 8, ch = Math.min(78, (h - y - 20 - gap * 6) / 7f);
        // começa em segunda e termina em domingo
        for (int n = 0; n < 7; n++) {
            int d = (n + 1) % 7;
            com.example.pokeworld.managers.EventCalendar.Event e = com.example.pokeworld.managers.EventCalendar.WEEK[d];
            boolean isToday = d == today;
            RectF card = new RectF(36, y, w - 36, y + ch);
            panel(canvas, card, isToday ? Color.argb(235, 70, 52, 20) : C_PANEL, isToday ? C_ACCENT : C_LINE, isToday ? 4 : 1);
            text(canvas, com.example.pokeworld.managers.EventCalendar.DAY_NAMES[d] + (isToday ? "  • HOJE" : ""), card.left + 18, card.centerY() + 8, 20, isToday ? C_ACCENT : C_MUTED, Paint.Align.LEFT, true);
            text(canvas, fit(e.icon + " " + e.name, 360), card.left + 210, card.centerY() - 4, 22, Color.WHITE, Paint.Align.LEFT, true);
            text(canvas, fit(e.desc, card.width() - 240), card.left + 210, card.centerY() + 20, 16, isToday ? Color.rgb(255, 230, 150) : Color.rgb(190, 198, 214), Paint.Align.LEFT, false);
            y += ch + gap;
        }
    }
}
