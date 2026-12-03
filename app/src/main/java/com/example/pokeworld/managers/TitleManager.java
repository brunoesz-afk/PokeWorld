package com.example.pokeworld.managers;

import com.example.pokeworld.core.DatabaseHelper;
import com.example.pokeworld.core.GameView;
import com.example.pokeworld.ui.UIManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Títulos desbloqueáveis (conquistas, Torre, Chefe Mundial, guilda, amigos). O título equipado aparece acima do nome
 * para os outros jogadores. O id é a posição na lista — novos títulos entram sempre no FIM.
 * Depois de desbloqueado, o título fica salvo (mesmo que a condição deixe de valer, ex.: sair da guilda).
 */
public class TitleManager {
    public static final class Def {
        public final String name, desc, icon;
        final int kind, arg; final String ach;
        Def(String name, String desc, String icon, int kind, int arg, String ach) { this.name = name; this.desc = desc; this.icon = icon; this.kind = kind; this.arg = arg; this.ach = ach; }
    }
    private static final int ALWAYS = 0, ACH = 1, TOWER = 2, GUILD = 3, BOSS_CLAIMS = 4, BOSS_FIRST = 5, FRIENDS = 6, GROUPED = 7, PLAYER_LV = 8;

    public static final List<Def> ALL = new ArrayList<>();
    private static void t(String n, String d, String i, int k, int a, String ach) { ALL.add(new Def(n, d, i, k, a, ach)); }
    static {
        t("Novato", "Todo treinador começa aqui", "🌱", ALWAYS, 0, null);
        t("Colecionador", "Conquista: Mestre Colecionador", "🏛️", ACH, 0, "Mestre Colecionador");
        t("Caçador de Brilho", "Conquista: Brilho Raro", "✨", ACH, 0, "Brilho Raro");
        t("Lenda Viva", "Conquista: Lenda Viva", "👑", ACH, 0, "Lenda Viva");
        t("Pesquisador", "Conquista: Pesquisador", "📚", ACH, 0, "Pesquisador");
        t("Mestre da Pokédex", "Conquista: Pokédex Perfeita", "📖", ACH, 0, "Pokédex Perfeita");
        t("Escalador", "Conclua o andar 10 da Torre", "🏰", TOWER, 10, null);
        t("Mestre da Torre", "Conclua o andar 20 da Torre", "🏆", TOWER, 20, null);
        t("Milionário", "Conquista: Milionário", "💎", ACH, 0, "Milionário");
        t("Arquiteto", "Conquista: Fortaleza", "🏯", ACH, 0, "Fortaleza");
        t("Treinador Veterano", "Chegue ao nível 15 de treinador", "🎖️", PLAYER_LV, 15, null);
        t("Em Grupo", "Entre num grupo com outro jogador", "🤝", GROUPED, 0, null);
        t("Amigo de Todos", "Tenha 5 amigos adicionados", "💞", FRIENDS, 5, null);
        t("Membro da Guilda", "Entre numa guilda", "🛡️", GUILD, 0, null);
        t("Caçador de Chefes", "Resgate o prêmio do Chefe Mundial", "🌍", BOSS_CLAIMS, 1, null);
        t("Veterano de Guerra", "Resgate o prêmio do Chefe Mundial 5 vezes", "⚔️", BOSS_CLAIMS, 5, null);
        t("Campeão Mundial", "Fique em 1º no ranking do Chefe Mundial", "🥇", BOSS_FIRST, 0, null);
    }

    private static final TitleManager I = new TitleManager();
    public static TitleManager getInstance() { return I; }

    /** Título equipado (lido pelo multiplayer e pelo desenho do nome; -1 = nenhum). */
    private static volatile int active = -1;
    public static int activeId() { return active; }
    public static String nameOf(int id) { return id > 0 && id < ALL.size() ? ALL.get(id).icon + " " + ALL.get(id).name : ""; }

    // avisos vindos de outras threads (resgate do chefe)
    private static final AtomicInteger bossClaims = new AtomicInteger(), bossFirst = new AtomicInteger();
    public static void noteBossClaim(int rank) { bossClaims.incrementAndGet(); if (rank == 1) bossFirst.incrementAndGet(); }

    private DatabaseHelper db;
    private final boolean[] unlocked = new boolean[64];
    private long lastCheck = 0;
    private UIManager ui;

    public void bind(DatabaseHelper db, UIManager ui) {
        this.db = db; this.ui = ui;
        for (int i = 0; i < ALL.size(); i++) unlocked[i] = i == 0 || db.getKv("title_u_" + i, 0) == 1;
        int a = db.getKv("title_active", 0);
        active = a > 0 && a < ALL.size() && unlocked[a] ? a : 0;
    }

    public boolean isUnlocked(int id) { return id >= 0 && id < ALL.size() && unlocked[id]; }
    public int unlockedCount() { int n = 0; for (int i = 0; i < ALL.size(); i++) if (unlocked[i]) n++; return n; }

    public boolean equip(int id) {
        if (db == null || !isUnlocked(id)) return false;
        active = id; db.setKv("title_active", id); return true;
    }

    public void tick(GameView gv) {
        if (db == null) return;
        long now = System.currentTimeMillis();
        if (now - lastCheck < 3000) return;
        lastCheck = now;
        int c = bossClaims.getAndSet(0), f = bossFirst.getAndSet(0);
        if (c > 0) db.setKv("title_boss_claims", db.getKv("title_boss_claims", 0) + c);
        if (f > 0) db.setKv("title_boss_first", 1);
        for (int i = 1; i < ALL.size(); i++) {
            if (unlocked[i]) continue;
            Def d = ALL.get(i);
            boolean ok;
            switch (d.kind) {
                case ACH: ok = gv.achievements.getUnlockedAchievements().contains(d.ach); break;
                case TOWER: ok = gv.tower.getHighestCleared() >= d.arg; break;
                case PLAYER_LV: ok = gv.player.getLevel() >= d.arg; break;
                case GROUPED: ok = GroupManager.getInstance().inGroup(); break;
                case FRIENDS: ok = FriendManager.getInstance().getFriends().size() >= d.arg; break;
                case GUILD: ok = GuildManager.getInstance().inGuild(); break;
                case BOSS_CLAIMS: ok = db.getKv("title_boss_claims", 0) >= d.arg; break;
                case BOSS_FIRST: ok = db.getKv("title_boss_first", 0) == 1; break;
                default: ok = false;
            }
            if (ok) {
                unlocked[i] = true; db.setKv("title_u_" + i, 1);
                if (ui != null) ui.showMessage("🎖️ NOVO TÍTULO: " + d.icon + " " + d.name);
                if (active <= 0) equip(i);   // primeiro título conquistado já vem equipado
            }
        }
    }
}
