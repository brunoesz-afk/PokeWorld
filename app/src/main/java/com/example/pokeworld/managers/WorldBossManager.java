package com.example.pokeworld.managers;

import android.graphics.Color;

import com.example.pokeworld.core.GameView;
import com.example.pokeworld.entities.Enemy;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Chefe Mundial: um chefe por semana com vida global (server/index.js, eventos boss*). Aqui o jogador luta contra uma cópia
 * local (sem XP nem drops, para não virar farm) e o dano causado é enviado em lotes. O prêmio sai ao derrotar o chefe
 * ou no fim da semana, por ranking de dano.
 */
public class WorldBossManager {
    public static class Row { public String name = ""; public int dmg; public boolean me; }
    public static class Prize { public int gold, gems, boost, rank; }
    public static class View {
        public int week, level, hp, maxHp, daysLeft, mine, rank, participants, minDmg;
        public String name = "";
        public boolean defeated, claimed, canClaim;
        public Prize prize;
        public List<Row> top = new ArrayList<>();
    }

    private static final WorldBossManager INSTANCE = new WorldBossManager();
    public static WorldBossManager getInstance() { return INSTANCE; }

    private volatile View cur, prev;
    private volatile boolean loaded;
    private volatile long lastRefresh = 0, lastFlush = 0, respawnAt = 0;
    private final AtomicInteger pending = new AtomicInteger(0);
    private final AtomicInteger goldDelta = new AtomicInteger(0), gemDelta = new AtomicInteger(0), boostDelta = new AtomicInteger(0);

    private boolean fighting = false;
    private Enemy boss;
    private int lastHp;

    // ------------------------------------------------------------------ leitura
    public View get() { return cur; }
    public View getPrev() { return prev; }
    public boolean isLoaded() { return loaded; }
    public boolean isFighting() { return fighting; }
    /** Há prêmio esperando (semana passada ou chefe derrotado): bolinha vermelha no HUD. */
    public boolean hasClaim() { View c = cur, p = prev; return (c != null && c.canClaim) || (p != null && p.canClaim); }

    private static View parse(JSONObject o) {
        if (o == null) return null;
        View v = new View();
        v.week = o.optInt("week"); v.name = o.optString("name"); v.level = o.optInt("level", 60); v.hp = o.optInt("hp"); v.maxHp = o.optInt("maxHp", 1);
        v.daysLeft = o.optInt("daysLeft"); v.mine = o.optInt("mine"); v.rank = o.optInt("rank"); v.participants = o.optInt("participants"); v.minDmg = o.optInt("minDmg", 1000);
        v.defeated = o.optBoolean("defeated"); v.claimed = o.optBoolean("claimed"); v.canClaim = o.optBoolean("canClaim");
        JSONObject p = o.optJSONObject("prize");
        if (p != null) { v.prize = new Prize(); v.prize.gold = p.optInt("gold"); v.prize.gems = p.optInt("gems"); v.prize.boost = p.optInt("boost"); v.prize.rank = p.optInt("rank"); }
        JSONArray a = o.optJSONArray("top");
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject r = a.optJSONObject(i);
            if (r == null) continue;
            Row row = new Row(); row.name = r.optString("name", "Treinador"); row.dmg = r.optInt("dmg"); row.me = r.optBoolean("me");
            v.top.add(row);
        }
        return v;
    }

    // ------------------------------------------------------------------ servidor
    public void refresh() {
        lastRefresh = System.currentTimeMillis();
        MultiplayerManager.getInstance().emitAck("bossInfo", new JSONObject(), args -> {
            JSONObject res = args.length > 0 && args[0] instanceof JSONObject ? (JSONObject) args[0] : null;
            if (res != null && res.optBoolean("ok")) { cur = parse(res.optJSONObject("cur")); prev = parse(res.optJSONObject("prev")); loaded = true; }
        });
    }

    public void refreshIfStale(long ms) { if (System.currentTimeMillis() - lastRefresh > ms) refresh(); }

    public void onDefeated(JSONObject d) {
        FriendManager.getInstance().notice("🌍 O chefe mundial " + (d == null ? "" : d.optString("name")) + " foi derrotado! Resgate o prêmio na tela do Chefe.");
        refresh();
    }

    public void claim(final int week) {
        try {
            boolean sent = MultiplayerManager.getInstance().emitAck("bossClaim", new JSONObject().put("week", week), args -> {
                JSONObject res = args.length > 0 && args[0] instanceof JSONObject ? (JSONObject) args[0] : null;
                if (res != null && res.optBoolean("ok")) {
                    TitleManager.noteBossClaim(res.optInt("rank")); goldDelta.addAndGet(res.optInt("gold")); gemDelta.addAndGet(res.optInt("gems")); boostDelta.addAndGet(res.optInt("boost"));
                    FriendManager.getInstance().notice("🏆 Prêmio do chefe mundial (#" + res.optInt("rank") + "): 🪙 " + res.optInt("gold") + "  💎 " + res.optInt("gems") + (res.optInt("boost") > 0 ? "  +" + res.optInt("boost") + " Gema de Boost" : ""));
                    refresh();
                } else FriendManager.getInstance().notice(res != null ? res.optString("error", "Não foi possível resgatar.") : "Sem resposta do servidor.");
            });
            if (!sent) FriendManager.getInstance().notice("Sem conexão com o servidor.");
        } catch (Exception e) { FriendManager.getInstance().notice("Erro ao resgatar."); }
    }

    private void flush() {
        int n = pending.get();
        if (n <= 0 || !MultiplayerManager.getInstance().isConnected()) return;
        final int send = Math.min(n, 8000);
        pending.addAndGet(-send);
        try {
            boolean sent = MultiplayerManager.getInstance().emitAck("bossHit", new JSONObject().put("dmg", send), args -> {
                JSONObject res = args.length > 0 && args[0] instanceof JSONObject ? (JSONObject) args[0] : null;
                if (res == null || !res.optBoolean("ok")) { pending.addAndGet(send); return; }       // não contou: tenta de novo
                View v = cur;
                if (v != null) { v.hp = res.optInt("hp", v.hp); v.maxHp = res.optInt("maxHp", v.maxHp); v.defeated = res.optBoolean("defeated"); v.mine = res.optInt("mine", v.mine); }
            });
            if (!sent) pending.addAndGet(send);
        } catch (Exception e) { pending.addAndGet(send); }
    }

    // ------------------------------------------------------------------ luta (laço do jogo)
    /** Leva o jogador à arena do chefe (usa o mapa da Torre vazio): uma cópia local do chefe da semana, que renasce após cair. */
    public boolean startFight(GameView gv) {
        View v = cur;
        if (v == null) { gv.ui.showMessage("Conectando ao servidor… tente de novo em instantes."); return false; }
        if (v.defeated) { gv.ui.showMessage("O chefe desta semana já foi derrotado!"); return false; }
        if (gv.world.defense != null && gv.world.defense.isActive()) { gv.ui.showMessage("🚫 Termine a defesa da base antes."); return false; }
        gv.tower.abandonRun();
        gv.world.loadMap("TOWER", gv.player, gv.companion, "CENTER");
        fighting = true; boss = null; respawnAt = 0; pending.set(0);
        gv.ui.showMessage("🌍 " + v.name.toUpperCase() + " — cada golpe conta para o servidor inteiro!");
        spawn(gv);
        return true;
    }

    private void spawn(GameView gv) {
        View v = cur;
        if (v == null || !gv.world.tileMap.getMapName().equals("TOWER")) return;
        Enemy e = new Enemy(v.name, gv.player.getPositionX(), gv.player.getPositionY() - 260, 56, Color.rgb(200, 40, 40), true, Math.max(1, v.level));
        e.worldBoss = true;
        gv.world.enemies.add(e);
        boss = e; lastHp = e.hp;
    }

    /** Todo quadro: mede o dano que o chefe local sofreu, reaparece depois de cair e envia os lotes. */
    public void update(GameView gv) {
        if (!fighting) return;
        if (!gv.world.tileMap.getMapName().equals("TOWER")) { stop(); return; }       // saiu (morreu, teleportou, voltou à cidade)
        long now = System.currentTimeMillis();
        if (boss != null) {
            int hpNow = Math.max(0, boss.hp);
            if (hpNow < lastHp) pending.addAndGet(lastHp - hpNow);
            lastHp = hpNow;
            if (hpNow <= 0 || !boss.isAlive) {
                boss = null; respawnAt = now + 6000;
                gv.ui.showMessage("💥 Chefe derrubado! Uma nova rodada começa já…");
            }
        } else if (respawnAt > 0 && now >= respawnAt) {
            respawnAt = 0;
            View v = cur;
            if (v != null && v.defeated) { gv.ui.showMessage("🎉 O chefe mundial caiu! Resgate seu prêmio."); stop(); return; }
            spawn(gv);
        }
        if (now - lastFlush > 4000) { lastFlush = now; flush(); }
    }

    private void stop() {
        if (!fighting) return;
        fighting = false; boss = null;
        flush();
        refresh();
    }

    /** Ajustes de ouro/gemas dos prêmios (aplicados no laço do jogo). */
    public void applyRewards(GameView gv) {
        int g = goldDelta.getAndSet(0), m = gemDelta.getAndSet(0), b = boostDelta.getAndSet(0);
        if (g != 0) gv.player.addGold(g);
        if (m != 0) gv.player.addGems(m);
        if (b != 0) gv.player.addItem("Gema de Boost", b);
    }

    public void tick(GameView gv) {
        applyRewards(gv);
        update(gv);
        if (MultiplayerManager.getInstance().isConnected() && !FriendManager.getInstance().getMyCode().isEmpty()) refreshIfStale(loaded ? 120_000 : 20_000);
    }
}
