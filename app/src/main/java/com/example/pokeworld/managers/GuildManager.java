package com.example.pokeworld.managers;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Guilda: o servidor guarda tudo (server/index.js, eventos guild*); aqui fica a cópia local para a tela e o bônus de XP.
 * Ouro é local ao aparelho: doações e criação são descontadas antes do pedido e devolvidas se o servidor recusar
 * (o ajuste chega ao jogo por {@link #pollGold()}, lido no laço do jogo).
 */
public class GuildManager {
    public static class Member { public String code = "", name = "Treinador", role = "member"; public int contrib; public boolean online; }
    public static class Info {
        public String id = "", name = "", tag = "", leader = "", motd = "", myRole = "member";
        public boolean open; public int level = 1, bank, maxMembers = 10, upCost, kills, goal, reward; public boolean claimed;
        public List<Member> members = new ArrayList<>();
        public boolean canManage() { return "leader".equals(myRole) || "officer".equals(myRole); }
        public boolean isLeader() { return "leader".equals(myRole); }
    }
    public static class Row { public String id = "", name = "", tag = "", leaderName = ""; public int level, count, max; public boolean open; }
    public static class Chat { public String name = "", text = ""; public long at; }
    public static class Invite { public String id = "", name = "", tag = "", fromName = ""; public long at; }

    private static final GuildManager INSTANCE = new GuildManager();
    public static GuildManager getInstance() { return INSTANCE; }

    public static final int CREATE_COST = 5000;
    public static final double XP_PER_LEVEL = 0.02;       // +2% de XP por nível da guilda

    private volatile Info mine;
    private volatile boolean loaded;
    private volatile List<Row> list = new ArrayList<>();
    private volatile List<Chat> chat = new ArrayList<>();
    private volatile Invite pending;
    private volatile long lastRefresh = 0, lastFlush = 0;
    private volatile int unreadChat = 0;
    private final AtomicInteger goldDelta = new AtomicInteger(0);
    private final AtomicInteger killBuffer = new AtomicInteger(0);

    // ------------------------------------------------------------------ leitura (tela / jogo)
    public Info get() { return mine; }
    public boolean inGuild() { return mine != null; }
    public boolean isLoaded() { return loaded; }
    public List<Row> getList() { return list; }
    public List<Chat> getChat() { return chat; }
    public int unreadChat() { return unreadChat; }
    public void clearUnread() { unreadChat = 0; }
    /** Bônus multiplicador de XP (0.0 sem guilda). */
    public double xpBonus() { Info g = mine; return g == null ? 0 : XP_PER_LEVEL * g.level; }
    public Invite pendingInvite() {
        Invite i = pending;
        if (i != null && System.currentTimeMillis() - i.at > 120_000) { pending = null; return null; }
        return i;
    }
    public void dismissInvite() { pending = null; }
    /** Ouro a somar (positivo) ou descontar (negativo) no jogador; zera ao ler. */
    public int pollGold() { return goldDelta.getAndSet(0); }

    // ------------------------------------------------------------------ servidor -> cliente
    private static Info parse(JSONObject g) {
        if (g == null) return null;
        Info i = new Info();
        i.id = g.optString("id"); i.name = g.optString("name"); i.tag = g.optString("tag"); i.leader = g.optString("leader");
        i.motd = g.optString("motd"); i.myRole = g.optString("myRole", "member"); i.open = g.optBoolean("open");
        i.level = g.optInt("level", 1); i.bank = g.optInt("bank"); i.maxMembers = g.optInt("maxMembers", 10); i.upCost = g.optInt("upCost");
        JSONObject d = g.optJSONObject("daily");
        if (d != null) { i.kills = d.optInt("kills"); i.goal = d.optInt("goal"); i.reward = d.optInt("reward"); i.claimed = d.optBoolean("claimed"); }
        JSONArray arr = g.optJSONArray("members");
        if (arr != null) for (int k = 0; k < arr.length(); k++) {
            JSONObject o = arr.optJSONObject(k);
            if (o == null) continue;
            Member m = new Member();
            m.code = o.optString("code"); m.name = o.optString("name", "Treinador"); m.role = o.optString("role", "member");
            m.contrib = o.optInt("contrib"); m.online = o.optBoolean("online");
            i.members.add(m);
        }
        return i;
    }

    public void onUpdate(JSONObject d) {
        if (d == null) return;
        Info before = mine;
        mine = parse(d.optJSONObject("guild"));
        loaded = true;
        if (mine == null && before != null) FriendManager.getInstance().notice(d.has("kicked") ? "🛡 Você foi removido da guilda " + d.optString("kicked") + "." : "🛡 Você não está mais na guilda.");
        else if (mine != null && before != null && mine.level > before.level) FriendManager.getInstance().notice("🛡 A guilda subiu para o nível " + mine.level + "! (+" + (int) Math.round(xpBonus() * 100) + "% de XP)");
        else if (mine != null && before != null && before.kills < before.goal && mine.kills >= mine.goal) FriendManager.getInstance().notice("🎯 Meta diária da guilda batida! Resgate o prêmio na tela da Guilda.");
    }

    public void onInvite(JSONObject d) {
        if (d == null || mine != null) return;
        Invite i = new Invite();
        i.id = d.optString("id"); i.name = d.optString("name"); i.tag = d.optString("tag"); i.fromName = d.optString("fromName", "Treinador"); i.at = System.currentTimeMillis();
        if (i.id.isEmpty()) return;
        pending = i;
        FriendManager.getInstance().notice("🛡 " + i.fromName + " convidou você para a guilda " + i.name + "!");
    }

    public void onChat(JSONObject d) {
        if (d == null) return;
        Chat c = new Chat();
        c.name = d.optString("n", "Treinador"); c.text = d.optString("t"); c.at = d.optLong("at", System.currentTimeMillis());
        List<Chat> l = new ArrayList<>(chat);
        l.add(c);
        while (l.size() > 60) l.remove(0);
        chat = l;
        unreadChat++;
    }

    // ------------------------------------------------------------------ cliente -> servidor
    private interface Done { void ok(JSONObject res); }

    private void call(String ev, JSONObject data, Done onOk) {
        boolean sent = MultiplayerManager.getInstance().emitAck(ev, data, args -> {
            JSONObject res = args.length > 0 && args[0] instanceof JSONObject ? (JSONObject) args[0] : null;
            if (res != null && res.optBoolean("ok")) { if (onOk != null) onOk.ok(res); }
            else FriendManager.getInstance().notice(res != null ? res.optString("error", "Não foi possível.") : "Sem resposta do servidor.");
        });
        if (!sent) FriendManager.getInstance().notice("Sem conexão com o servidor.");
    }

    private void applyGuild(JSONObject res) { if (res.has("guild")) { mine = parse(res.optJSONObject("guild")); loaded = true; } }

    public void refresh() {
        lastRefresh = System.currentTimeMillis();
        MultiplayerManager.getInstance().emitAck("guildMine", new JSONObject(), args -> {
            JSONObject res = args.length > 0 && args[0] instanceof JSONObject ? (JSONObject) args[0] : null;
            if (res != null && res.optBoolean("ok")) { mine = parse(res.optJSONObject("guild")); loaded = true; }
        });
    }

    public void refreshIfStale(long ms) { if (System.currentTimeMillis() - lastRefresh > ms) refresh(); }

    public void loadList(String q) {
        try {
            call("guildList", new JSONObject().put("q", q == null ? "" : q), res -> {
                List<Row> rows = new ArrayList<>();
                JSONArray a = res.optJSONArray("guilds");
                if (a != null) for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null) continue;
                    Row r = new Row();
                    r.id = o.optString("id"); r.name = o.optString("name"); r.tag = o.optString("tag"); r.leaderName = o.optString("leaderName");
                    r.level = o.optInt("level", 1); r.count = o.optInt("count"); r.max = o.optInt("max"); r.open = o.optBoolean("open");
                    rows.add(r);
                }
                list = rows;
            });
        } catch (Exception ignored) {}
    }

    public void loadChat() {
        call("guildChatHistory", new JSONObject(), res -> {
            List<Chat> l = new ArrayList<>();
            JSONArray a = res.optJSONArray("chat");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                Chat c = new Chat(); c.name = o.optString("n"); c.text = o.optString("t"); c.at = o.optLong("at");
                l.add(c);
            }
            chat = l;
        });
    }

    /** O ouro já deve ter sido conferido pela tela; é descontado agora e devolvido se o servidor recusar. */
    public void create(String name, String tag) {
        goldDelta.addAndGet(-CREATE_COST);
        try {
            boolean sent = MultiplayerManager.getInstance().emitAck("guildCreate", new JSONObject().put("name", name).put("tag", tag), args -> {
                JSONObject res = args.length > 0 && args[0] instanceof JSONObject ? (JSONObject) args[0] : null;
                if (res != null && res.optBoolean("ok")) { applyGuild(res); FriendManager.getInstance().notice("🛡 Guilda criada! Convide seus amigos."); }
                else { goldDelta.addAndGet(CREATE_COST); FriendManager.getInstance().notice(res != null ? res.optString("error", "Não foi possível criar.") : "Sem resposta do servidor."); }
            });
            if (!sent) { goldDelta.addAndGet(CREATE_COST); FriendManager.getInstance().notice("Sem conexão com o servidor."); }
        } catch (Exception e) { goldDelta.addAndGet(CREATE_COST); }
    }

    public void join(String id) {
        try { call("guildJoin", new JSONObject().put("id", id), res -> { applyGuild(res); FriendManager.getInstance().notice("🛡 Você entrou na guilda!"); }); } catch (Exception ignored) {}
    }

    public void acceptInvite() {
        Invite i = pending; pending = null;
        if (i != null) join(i.id);
    }

    public void invite(String code, String name) {
        try { call("guildInvite", new JSONObject().put("code", code), res -> FriendManager.getInstance().notice("🛡 Convite enviado para " + res.optString("name", name) + "!")); } catch (Exception ignored) {}
    }

    public void leave() { call("guildLeave", new JSONObject(), res -> { mine = null; chat = new ArrayList<>(); FriendManager.getInstance().notice("🛡 Você saiu da guilda."); }); }

    public void kick(String code) { try { call("guildKick", new JSONObject().put("code", code), res -> FriendManager.getInstance().notice("Membro removido.")); } catch (Exception ignored) {} }

    public void setRole(String code, String role) { try { call("guildRole", new JSONObject().put("code", code).put("role", role), null); } catch (Exception ignored) {} }

    public void setMotd(String motd) { try { call("guildSet", new JSONObject().put("motd", motd), null); } catch (Exception ignored) {} }

    public void setOpen(boolean open) { try { call("guildSet", new JSONObject().put("open", open), null); } catch (Exception ignored) {} }

    public void donate(final int amount) {
        goldDelta.addAndGet(-amount);
        try {
            boolean sent = MultiplayerManager.getInstance().emitAck("guildDonate", new JSONObject().put("amount", amount), args -> {
                JSONObject res = args.length > 0 && args[0] instanceof JSONObject ? (JSONObject) args[0] : null;
                if (res != null && res.optBoolean("ok")) { applyGuild(res); FriendManager.getInstance().notice("🪙 " + amount + " de ouro doados ao banco da guilda!"); }
                else { goldDelta.addAndGet(amount); FriendManager.getInstance().notice(res != null ? res.optString("error", "Não foi possível doar.") : "Sem resposta do servidor."); }
            });
            if (!sent) { goldDelta.addAndGet(amount); FriendManager.getInstance().notice("Sem conexão com o servidor."); }
        } catch (Exception e) { goldDelta.addAndGet(amount); }
    }

    public void upgrade() { call("guildUpgrade", new JSONObject(), res -> applyGuild(res)); }

    public void claim() {
        call("guildClaim", new JSONObject(), res -> {
            applyGuild(res);
            int gold = res.optInt("gold");
            goldDelta.addAndGet(gold);
            FriendManager.getInstance().notice("🎁 Prêmio diário da guilda: +" + gold + " 🪙!");
        });
    }

    public void sendChat(String text) {
        try { call("guildChat", new JSONObject().put("text", text), null); } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ jogo
    /** Chamado a cada Pokémon derrotado: os abates contam para a meta diária da guilda (enviados em lote). */
    public void onKill() { if (mine != null) killBuffer.incrementAndGet(); }

    /** Todo quadro: envia os abates acumulados (10 ou a cada 30 s) e atualiza a guilda de tempos em tempos. */
    public void tick() {
        long now = System.currentTimeMillis();
        int k = killBuffer.get();
        if (k > 0 && (k >= 10 || now - lastFlush > 30_000) && MultiplayerManager.getInstance().isConnected()) {
            killBuffer.addAndGet(-k);
            lastFlush = now;
            try { MultiplayerManager.getInstance().emit("guildKills", new JSONObject().put("n", Math.min(50, k))); } catch (Exception ignored) {}
        }
        if (MultiplayerManager.getInstance().isConnected() && !FriendManager.getInstance().getMyCode().isEmpty()) refreshIfStale(loaded ? 120_000 : 15_000);
    }
}
