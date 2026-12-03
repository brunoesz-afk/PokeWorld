package com.example.pokeworld.ui.handlers;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import com.example.pokeworld.core.GameView;
import com.example.pokeworld.managers.FriendManager;
import com.example.pokeworld.managers.GuildManager;
import com.example.pokeworld.managers.MultiplayerManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Guilda: criar/entrar (sem guilda) ou Resumo, Membros e Chat (com guilda). */
public class GuildUI extends BaseUI {
    public static final class Hit {
        public final RectF r; public final String action, arg;
        Hit(RectF r, String action, String arg) { this.r = r; this.action = action; this.arg = arg; }
    }

    public final RectF exitBtn = new RectF();
    public final List<Hit> hits = new ArrayList<>();
    public int tab = 0;                 // 0 resumo, 1 membros, 2 chat
    public int page = 0;
    public String selected = "";        // membro escolhido na aba Membros
    public boolean confirmLeave = false;
    private long lastOpenTab = -1;

    private static final int ROWS = 6;

    private void hit(RectF r, String action, String arg) { hits.add(new Hit(new RectF(r), action, arg)); }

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
        GuildManager gm = GuildManager.getInstance();
        gm.refreshIfStale(20_000);
        hits.clear();

        GuildManager.Info g = gm.get();
        boolean online = MultiplayerManager.getInstance().isConnected();
        String sub = !online ? "🟡 Conectando ao servidor…" : g == null ? "Crie a sua guilda ou entre em uma" : "[" + g.tag + "]  nível " + g.level + "  •  +" + (int) Math.round(gm.xpBonus() * 100) + "% de XP para todos";
        drawHeader(canvas, "🛡 " + (g == null ? "GUILDA" : g.name.toUpperCase()), sub, exitBtn);
        if (fm.getMyCode().isEmpty()) { noAccount(canvas); return; }
        if (g == null) { drawNoGuild(canvas, gv, gm); confirmLeave = false; return; }
        drawGuild(canvas, gv, gm, g);
    }

    private void noAccount(Canvas canvas) {
        float w = canvas.getWidth(), h = canvas.getHeight();
        RectF r = new RectF(w * 0.2f, h * 0.3f, w * 0.8f, h * 0.7f);
        panel(canvas, r, C_PANEL, C_LINE, 2);
        text(canvas, "Guildas precisam de um código de amigo", r.centerX(), r.top + 70, 26, Color.WHITE, Paint.Align.CENTER, true);
        wrap(canvas, "Entre com a sua conta (e fique online) para criar ou entrar em uma guilda e jogar com os amigos.", r.left + 40, r.top + 120, r.width() - 80, 20, C_MUTED, 28);
    }

    // ---------------------------------------------------------------- sem guilda
    private void drawNoGuild(Canvas canvas, GameView gv, GuildManager gm) {
        float w = canvas.getWidth(), h = canvas.getHeight();
        float lw = Math.min(w * 0.36f, 440);
        RectF left = new RectF(30, 124, 30 + lw, h - 24), right = new RectF(left.right + 18, 124, w - 30, h - 24);
        panel(canvas, left, C_PANEL, C_LINE, 2);
        panel(canvas, right, C_PANEL, C_LINE, 2);

        text(canvas, "CRIAR GUILDA", left.centerX(), left.top + 40, 24, C_ACCENT, Paint.Align.CENTER, true);
        float y = wrap(canvas, "Dê um nome e uma sigla. Quem entra ganha bônus de XP, meta diária com prêmio, banco e chat.", left.left + 24, left.top + 78, left.width() - 48, 18, C_MUTED, 26);
        int gold = gv.player.getGold();
        boolean can = gold >= GuildManager.CREATE_COST;
        text(canvas, "Custo: 🪙 " + GuildManager.CREATE_COST, left.centerX(), y + 40, 24, can ? C_GOOD : C_BAD, Paint.Align.CENTER, true);
        text(canvas, "Você tem 🪙 " + gold, left.centerX(), y + 72, 18, C_MUTED, Paint.Align.CENTER, false);
        RectF create = new RectF(left.left + 24, y + 100, left.right - 24, y + 172);
        button(canvas, create, "🛡 CRIAR GUILDA", Color.rgb(120, 200, 255), can, 24);
        hit(create, "create", "");

        // lista de guildas abertas
        text(canvas, "GUILDAS ABERTAS", right.left + 22, right.top + 38, 22, Color.WHITE, Paint.Align.LEFT, true);
        RectF search = new RectF(right.right - 340, right.top + 12, right.right - 190, right.top + 56), reload = new RectF(right.right - 178, right.top + 12, right.right - 16, right.top + 56);
        button(canvas, search, "🔍 BUSCAR", C_ACCENT, true, 17); hit(search, "search", "");
        button(canvas, reload, "↻ ATUALIZAR", C_ACCENT, true, 17); hit(reload, "reload", "");

        List<GuildManager.Row> rows = gm.getList();
        if (rows.isEmpty()) {
            text(canvas, "Nenhuma guilda encontrada.", right.centerX(), right.centerY(), 22, C_MUTED, Paint.Align.CENTER, false);
            text(canvas, "Toque em ATUALIZAR ou crie a primeira!", right.centerX(), right.centerY() + 32, 18, C_MUTED, Paint.Align.CENTER, false);
            return;
        }
        int pages = Math.max(1, (rows.size() + ROWS - 1) / ROWS);
        page = Math.max(0, Math.min(page, pages - 1));
        float top = right.top + 76, gap = 8, rh = Math.min(86f, (right.height() - 76 - 70 - gap * (ROWS - 1)) / ROWS);
        for (int i = 0; i < ROWS; i++) {
            int idx = page * ROWS + i;
            if (idx >= rows.size()) break;
            GuildManager.Row r = rows.get(idx);
            RectF cell = new RectF(right.left + 16, top + i * (rh + gap), right.right - 16, top + i * (rh + gap) + rh);
            panel(canvas, cell, C_PANEL_HI, C_LINE, 2);
            paint.setTextSize(22);
            text(canvas, fit("[" + r.tag + "] " + r.name, cell.width() - 300), cell.left + 18, cell.top + rh * 0.42f, 22, Color.WHITE, Paint.Align.LEFT, true);
            text(canvas, "Nv. " + r.level + "  •  " + r.count + "/" + r.max + " membros  •  líder " + r.leaderName, cell.left + 18, cell.top + rh * 0.78f, 15, C_MUTED, Paint.Align.LEFT, false);
            RectF join = new RectF(cell.right - 150, cell.top + 10, cell.right - 12, cell.bottom - 10);
            boolean ok = r.open && r.count < r.max;
            button(canvas, join, r.open ? (r.count < r.max ? "ENTRAR" : "CHEIA") : "🔒 FECHADA", C_GOOD, ok, 18);
            if (ok) hit(join, "join", r.id);
        }
        pager(canvas, right, pages);
    }

    private void pager(Canvas canvas, RectF area, int pages) {
        if (pages <= 1) return;
        RectF prev = new RectF(area.left + 20, area.bottom - 58, area.left + 140, area.bottom - 14), next = new RectF(area.right - 140, area.bottom - 58, area.right - 20, area.bottom - 14);
        button(canvas, prev, "◀", C_ACCENT, page > 0, 22); if (page > 0) hit(prev, "prev", "");
        button(canvas, next, "▶", C_ACCENT, page < pages - 1, 22); if (page < pages - 1) hit(next, "next", "");
        text(canvas, (page + 1) + " / " + pages, area.centerX(), area.bottom - 28, 20, C_MUTED, Paint.Align.CENTER, false);
    }

    // ---------------------------------------------------------------- com guilda
    private void drawGuild(Canvas canvas, GameView gv, GuildManager gm, GuildManager.Info g) {
        float w = canvas.getWidth(), h = canvas.getHeight();
        String[] names = {"📋 RESUMO", "👥 MEMBROS", "💬 CHAT"};
        float tw = Math.min(210, (w - 60 - 24) / 3f);
        for (int i = 0; i < 3; i++) {
            RectF t = new RectF(30 + i * (tw + 12), 118, 30 + i * (tw + 12) + tw, 164);
            String label = names[i] + (i == 2 && gm.unreadChat() > 0 && tab != 2 ? " •" + Math.min(9, gm.unreadChat()) : "");
            chip(canvas, t, label, tab == i, C_ACCENT);
            hit(t, "tab", String.valueOf(i));
        }
        RectF body = new RectF(30, 176, w - 30, h - 24);
        panel(canvas, body, C_PANEL, C_LINE, 2);
        if (tab == 0) drawSummary(canvas, gv, gm, g, body);
        else if (tab == 1) drawMembers(canvas, gm, g, body);
        else drawChat(canvas, gm, g, body);
    }

    private void drawSummary(Canvas canvas, GameView gv, GuildManager gm, GuildManager.Info g, RectF body) {
        float mid = body.left + body.width() * 0.5f;
        // ---- esquerda: mural, banco, nível
        float x = body.left + 26, y = body.top + 42;
        text(canvas, "📌 MURAL", x, y, 20, C_ACCENT, Paint.Align.LEFT, true);
        float after = wrap(canvas, g.motd.isEmpty() ? "(sem mensagem)" : g.motd, x, y + 32, mid - x - 30, 19, g.motd.isEmpty() ? C_MUTED : Color.WHITE, 26);
        if (g.canManage()) {
            RectF edit = new RectF(mid - 190, body.top + 18, mid - 30, body.top + 58);
            button(canvas, edit, "✏ EDITAR", C_ACCENT, true, 16); hit(edit, "motd", "");
        }
        y = Math.max(after + 20, body.top + 150);
        text(canvas, "🏦 BANCO: 🪙 " + g.bank, x, y, 24, Color.WHITE, Paint.Align.LEFT, true);
        text(canvas, "Membros: " + g.members.size() + " / " + g.maxMembers + "      Nível " + g.level + " / 10", x, y + 34, 18, C_MUTED, Paint.Align.LEFT, false);
        float bw = (mid - x - 30 - 20) / 3f;
        int[] amounts = {500, 2000, 10000};
        for (int i = 0; i < 3; i++) {
            RectF b = new RectF(x + i * (bw + 10), y + 54, x + i * (bw + 10) + bw, y + 108);
            boolean ok = gv.player.getGold() >= amounts[i];
            button(canvas, b, "+" + amounts[i], C_GOOD, ok, 20);
            if (ok) hit(b, "donate", String.valueOf(amounts[i])); 
        }
        text(canvas, "Doe ouro: o banco paga as melhorias da guilda.", x, y + 134, 15, C_MUTED, Paint.Align.LEFT, false);
        RectF up = new RectF(x, y + 152, mid - 30, y + 216);
        if (g.level >= 10) button(canvas, up, "NÍVEL MÁXIMO", Color.rgb(190, 120, 255), false, 20);
        else {
            boolean ok = g.canManage() && g.bank >= g.upCost;
            button(canvas, up, "⬆ MELHORAR  (🪙 " + g.upCost + ")", Color.rgb(190, 120, 255), ok, 20);
            if (g.canManage()) hit(up, "upgrade", "");
            else text(canvas, "Só líder e oficiais melhoram.", up.centerX(), up.bottom + 22, 15, C_MUTED, Paint.Align.CENTER, false);
        }

        // ---- direita: meta diária
        RectF q = new RectF(mid + 6, body.top + 16, body.right - 16, body.top + 290);
        panel(canvas, q, C_PANEL_HI, C_LINE, 2);
        text(canvas, "🎯 META DIÁRIA", q.left + 22, q.top + 40, 22, C_ACCENT, Paint.Align.LEFT, true);
        text(canvas, "Derrotem " + g.goal + " Pokémon (todos juntos)", q.left + 22, q.top + 72, 18, Color.WHITE, Paint.Align.LEFT, false);
        bar(canvas, new RectF(q.left + 22, q.top + 90, q.right - 22, q.top + 116), g.goal == 0 ? 0 : (float) g.kills / g.goal, C_GOOD);
        text(canvas, Math.min(g.kills, g.goal) + " / " + g.goal, q.centerX(), q.top + 140, 20, Color.WHITE, Paint.Align.CENTER, true);
        boolean done = g.kills >= g.goal;
        RectF claim = new RectF(q.left + 22, q.top + 164, q.right - 22, q.top + 230);
        button(canvas, claim, g.claimed ? "✔ PRÊMIO RESGATADO" : done ? "🎁 RESGATAR  +" + g.reward + " 🪙" : "🔒 Prêmio: " + g.reward + " 🪙", C_ACCENT, done && !g.claimed, 20);
        if (done && !g.claimed) hit(claim, "claim", "");
        text(canvas, "Reinicia todo dia (horário de Brasília).", q.centerX(), q.top + 256, 15, C_MUTED, Paint.Align.CENTER, false);

        // ---- direita embaixo: recrutamento e sair
        float yy = q.bottom + 18;
        if (g.canManage()) {
            RectF open = new RectF(q.left, yy, q.right, yy + 56);
            button(canvas, open, g.open ? "🔓 RECRUTAMENTO ABERTO  (tocar p/ fechar)" : "🔒 SÓ POR CONVITE  (tocar p/ abrir)", Color.rgb(120, 200, 255), true, 17);
            hit(open, "open", g.open ? "0" : "1");
            yy += 70;
        }
        RectF leave = new RectF(q.left, yy, q.right, yy + 56);
        button(canvas, leave, confirmLeave ? "CONFIRMAR SAÍDA? (tocar de novo)" : "🚪 SAIR DA GUILDA", Color.rgb(230, 110, 110), true, 18);
        hit(leave, "leave", "");
    }

    private void drawMembers(Canvas canvas, GuildManager gm, GuildManager.Info g, RectF body) {
        List<GuildManager.Member> ms = g.members;
        text(canvas, "MEMBROS (" + ms.size() + "/" + g.maxMembers + ")", body.left + 22, body.top + 38, 22, Color.WHITE, Paint.Align.LEFT, true);
        text(canvas, "Toque num membro para gerenciar  •  convide jogadores tocando neles no mapa", body.left + 22, body.top + 62, 15, C_MUTED, Paint.Align.LEFT, false);
        int pages = Math.max(1, (ms.size() + ROWS - 1) / ROWS);
        page = Math.max(0, Math.min(page, pages - 1));
        float top = body.top + 80, gap = 6, rh = Math.min(70f, (body.height() - 80 - 130 - gap * (ROWS - 1)) / ROWS);
        String me = FriendManager.getInstance().getMyCode();
        GuildManager.Member sel = null;
        for (int i = 0; i < ROWS; i++) {
            int idx = page * ROWS + i;
            if (idx >= ms.size()) break;
            GuildManager.Member m = ms.get(idx);
            boolean isSel = m.code.equals(selected);
            if (isSel) sel = m;
            RectF cell = new RectF(body.left + 16, top + i * (rh + gap), body.right - 16, top + i * (rh + gap) + rh);
            panel(canvas, cell, isSel ? Color.argb(240, 60, 84, 124) : C_PANEL_HI, isSel ? Color.WHITE : C_LINE, isSel ? 3 : 2);
            String role = "leader".equals(m.role) ? "👑" : "officer".equals(m.role) ? "⭐" : "  ";
            paint.setTextSize(21);
            text(canvas, (m.online ? "🟢 " : "⚪ ") + role + " " + fit(m.name + (m.code.equals(me) ? " (você)" : ""), cell.width() - 330), cell.left + 16, cell.centerY() + 7, 21, Color.WHITE, Paint.Align.LEFT, true);
            text(canvas, "contribuição " + m.contrib, cell.right - 16, cell.centerY() + 6, 17, C_MUTED, Paint.Align.RIGHT, false);
            hit(cell, "member", m.code);
        }
        // ações do membro escolhido
        float by = body.bottom - 120;
        if (sel != null && !sel.code.equals(me)) {
            int mine = rank(g.myRole), his = rank(sel.role);
            text(canvas, sel.name, body.left + 22, by + 14, 20, C_ACCENT, Paint.Align.LEFT, true);
            float bx = body.left + 16, bw = 230;
            if (g.isLeader()) {
                RectF b1 = new RectF(bx, by + 26, bx + bw, by + 80);
                button(canvas, b1, "officer".equals(sel.role) ? "⬇ REBAIXAR" : "⭐ PROMOVER", C_GOOD, true, 18);
                hit(b1, "role", sel.code + ":" + ("officer".equals(sel.role) ? "member" : "officer"));
                RectF b2 = new RectF(bx + bw + 10, by + 26, bx + bw * 2 + 10, by + 80);
                button(canvas, b2, "👑 PASSAR LIDERANÇA", C_ACCENT, true, 17);
                hit(b2, "leader", sel.code);
                bx += (bw + 10) * 2;
            }
            if (mine >= 1 && his < mine) {
                RectF b3 = new RectF(bx, by + 26, bx + bw, by + 80);
                button(canvas, b3, "🚫 EXPULSAR", Color.rgb(230, 110, 110), true, 18);
                hit(b3, "kick", sel.code);
            }
        } else text(canvas, "Escolha um membro acima.", body.left + 22, by + 40, 17, C_MUTED, Paint.Align.LEFT, false);
        if (pages > 1) {      // setas no cabeçalho da lista (embaixo ficam os botões de gerenciar)
            RectF prev = new RectF(body.right - 250, body.top + 14, body.right - 140, body.top + 58), next = new RectF(body.right - 126, body.top + 14, body.right - 16, body.top + 58);
            button(canvas, prev, "◀", C_ACCENT, page > 0, 20); if (page > 0) hit(prev, "prev", "");
            button(canvas, next, "▶", C_ACCENT, page < pages - 1, 20); if (page < pages - 1) hit(next, "next", "");
        }
    }

    private static int rank(String r) { return "leader".equals(r) ? 2 : "officer".equals(r) ? 1 : 0; }

    private void drawChat(Canvas canvas, GuildManager gm, GuildManager.Info g, RectF body) {
        if (lastOpenTab != 2) { lastOpenTab = 2; gm.loadChat(); }
        gm.clearUnread();
        text(canvas, "💬 CHAT DA GUILDA", body.left + 22, body.top + 38, 22, Color.WHITE, Paint.Align.LEFT, true);
        RectF write = new RectF(body.right - 250, body.top + 12, body.right - 16, body.top + 62);
        button(canvas, write, "✏ ESCREVER", C_GOOD, true, 20); hit(write, "chat", "");
        List<GuildManager.Chat> msgs = gm.getChat();
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.getDefault());
        float y = body.bottom - 24, lh = 34;
        if (msgs.isEmpty()) text(canvas, "Ninguém falou ainda. Seja o primeiro!", body.centerX(), body.centerY(), 20, C_MUTED, Paint.Align.CENTER, false);
        for (int i = msgs.size() - 1; i >= 0 && y > body.top + 90; i--) {
            GuildManager.Chat c = msgs.get(i);
            paint.setTextSize(19);
            String line = f.format(new Date(c.at)) + "  " + c.name + ": " + c.text;
            text(canvas, fit(line, body.width() - 44), body.left + 22, y, 19, Color.WHITE, Paint.Align.LEFT, false);
            y -= lh;
        }
    }

    /** Quando a aba muda, o chat é recarregado ao abrir. */
    public void onTab(int t) { tab = t; page = 0; selected = ""; confirmLeave = false; if (t != 2) lastOpenTab = t; }
}
