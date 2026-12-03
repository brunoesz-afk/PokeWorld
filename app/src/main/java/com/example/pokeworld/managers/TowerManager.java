package com.example.pokeworld.managers;

import android.graphics.Color;
import com.example.pokeworld.core.GameView;
import com.example.pokeworld.entities.NPC;
import com.example.pokeworld.entities.Loot;

public class TowerManager {
    private final GameView gv;
    private int towerFloor = 1;
    private int currentWave = 1;
    private static final int TOTAL_WAVES = 3; // 3 hordas por andar
    private boolean waveActive = false;
    private boolean waitingForNpcAdvance = false;
    private boolean endless = false;   // modo infinito: andares 21, 22, 23... sem fim
    private boolean coop = false;      // Torre cooperativa: o grupo anda junto e as ondas só avançam quando todos terminam
    private int coopSize = 1;
    private long lastAdvanceEmit = 0;

    public TowerManager(GameView gv) {
        this.gv = gv;
    }

    public void startTower() {
        startTowerAtFloor(1);
    }

    /** Modo infinito (libera ao concluir o andar 20): começa no andar 21 e segue enquanto você aguentar. */
    public void startEndless() {
        startTowerAtFloor(MAX_FLOOR + 1);
        endless = true;
        gv.ui.showMessage("♾️ MODO INFINITO! Recorde: andar " + getEndlessBest());
    }

    public boolean isEndless() { return endless; }
    public int getEndlessBest() { return Math.max(MAX_FLOOR, gv.activity.dbHelper.getKv("tower_endless_best", MAX_FLOOR)); }
    public boolean isEndlessUnlocked() { return getHighestCleared() >= MAX_FLOOR; }

    public boolean isCoop() { return coop; }

    /** Encerra qualquer run da Torre em andamento (solo ou em grupo) antes de usar o mapa para outra coisa. */
    public void abandonRun() { leaveCoop(true); waveActive = false; waitingForNpcAdvance = false; }
    public int getCoopSize() { return coopSize; }

    private void leaveCoop(boolean tellServer) {
        if (!coop) return;
        coop = false; coopSize = 1;
        if (tellServer) GroupManager.getInstance().towerLeave();
    }

    /** Solo: sai de uma run cooperativa, se houver, e começa o andar sozinho. */
    public void startTowerAtFloor(int floor) {
        leaveCoop(true);
        beginFloor(floor, 1);
    }

    private void beginFloor(int floor, int wave) {
        endless = floor > MAX_FLOOR;
        towerFloor = floor;
        currentWave = wave;
        waveActive = false;
        waitingForNpcAdvance = false;
        
        if (gv.world != null) {
            gv.world.enemies.clear();
            gv.world.loots.clear();
            gv.world.npcs.clear();
        }

        gv.world.loadMap("TOWER", gv.player, gv.companion, "CENTER");
        gv.ui.showMessage((coop ? "👥 TORRE EM GRUPO" : "🏰 TORRE") + " - ANDAR " + towerFloor + " (Onda " + currentWave + "/" + TOTAL_WAVES + ")");
        spawnWave();
    }

    // ---- cooperativa: eventos vindos do servidor (GroupManager) ----
    private void pollCoop() {
        Object[] ev;
        GroupManager gm = GroupManager.getInstance();
        while ((ev = gm.pollTowerEvent()) != null) {
            String name = (String) ev[0];
            org.json.JSONObject d = (org.json.JSONObject) ev[1];
            switch (name) {
                case "towerEnter":
                    coop = true; coopSize = Math.max(1, d.optInt("size", 1));
                    beginFloor(Math.max(1, d.optInt("floor", 1)), Math.max(1, Math.min(TOTAL_WAVES, d.optInt("wave", 1))));
                    break;
                case "towerRun": if (coop) coopSize = Math.max(1, d.optInt("size", 1)); break;
                case "towerWave":
                    if (!coop) break;
                    currentWave = d.optInt("wave", currentWave + 1);
                    waveActive = false;
                    gv.ui.showMessage("⚡ ONDA " + currentWave + " / " + TOTAL_WAVES + " — o grupo está pronto!");
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this::spawnWave, 1200);
                    break;
                case "towerFloorDone": if (coop) finishFloor(); break;
                case "towerFloorStart": if (coop) { coopSize = Math.max(1, d.optInt("size", coopSize)); enterNextFloor(d.optInt("floor", towerFloor + 1)); } break;
                case "towerKick": leaveCoop(false); gv.ui.showMessage("🗼 Você saiu da Torre em grupo."); break;
                default: break;
            }
        }
        if (coop && !gm.inGroup()) { leaveCoop(false); gv.ui.showMessage("🗼 O grupo acabou: a Torre em grupo terminou."); }
        else if (coop && !gv.world.tileMap.getMapName().equals("TOWER")) leaveCoop(true);   // saiu da torre (morreu, teleportou, voltou à cidade)
    }

    public void update() {
        pollCoop();
        if (gv.world.tileMap.getMapName().equals("TOWER")) {
            if (waveActive && gv.world.enemies.isEmpty()) {
                waveActive = false;
                if (coop) {                                        // espera os colegas: o servidor libera a próxima onda
                    gv.ui.showMessage("⏳ Onda " + currentWave + " concluída! Aguardando o grupo...");
                    GroupManager.getInstance().towerDone(currentWave);
                    return;
                }

                if (currentWave < TOTAL_WAVES) {
                    currentWave++;
                    gv.ui.showMessage("⚡ ONDA " + currentWave + " / " + TOTAL_WAVES + " INICIANDO!");
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this::spawnWave, 1500);
                } else {
                    finishFloor();
                }
            }
        }
    }

    /** Última onda do andar concluída (sozinho, ou todo o grupo na Torre cooperativa). */
    private void finishFloor() {
        waveActive = false;
        double coopMult = coop ? 1.0 + 0.25 * (coopSize - 1) : 1.0;     // bônus cooperativo: +25% de ouro por colega
        int goldReward = (int) Math.round(rewardGold(towerFloor) * Economy.REWARD * (1.0 + EventCalendar.towerGoldBonus()) * coopMult);
        gv.player.addGold(goldReward);
        String item = rewardItem(towerFloor);
        int amount = rewardItemAmount(towerFloor);
        gv.player.addItem(item, amount);
        int gemsB = rewardBoostGems(towerFloor);
        if (gemsB > 0) gv.player.addItem("Gema de Boost", gemsB);
        if (towerFloor <= MAX_FLOOR) { if (!coop || towerFloor <= getMaxUnlockedFloor()) markCleared(towerFloor); }
        else if (towerFloor > getEndlessBest()) {
            gv.activity.dbHelper.setKv("tower_endless_best", towerFloor);
            gv.ui.showMessage("🏅 NOVO RECORDE NO MODO INFINITO: andar " + towerFloor + "!");
        }
        gv.missions.count(MissionManager.Metric.TOWER_RUNS);
        gv.ui.showMessage("🎉 ANDAR " + towerFloor + " CONCLUÍDO! +" + goldReward + "🪙  +" + amount + " " + item + (gemsB > 0 ? "  +" + gemsB + " 💎 Gema de Boost" : ""));
        waitingForNpcAdvance = true;
        
        double midX = gv.player.getPositionX();
        double midY = Math.max(160, gv.player.getPositionY() - 260);
        
        // O Mestre fica ao lado e o portal um pouco acima: o jogador precisa andar até ele
        // (antes o portal nascia dentro do raio de coleta e era pego na hora).
        gv.world.npcs.add(new NPC("Mestre da Torre", "Parabéns! Entre no portal ou fale comigo para o Andar " + (towerFloor + 1), midX + 110, midY + 40, NPC.Type.GUARD));
        
        Loot portalLoot = new Loot("aincrad_portal", midX - 60, midY, Loot.Type.ITEM);
        portalLoot.setRadius(55);
        gv.world.loots.add(portalLoot);
        gv.activity.saveCurrentGame();
        if (coop && coopSize > 1) gv.ui.showMessage("👥 Bônus cooperativo: +" + (25 * (coopSize - 1)) + "% de ouro!");
    }

    public void advanceFloor() {
        if (!(waitingForNpcAdvance && (towerFloor < MAX_FLOOR || endless))) return;
        if (coop) {                                               // em grupo, o portal de qualquer um leva todos (o servidor confirma)
            long now = System.currentTimeMillis();
            if (now - lastAdvanceEmit > 2500) {
                lastAdvanceEmit = now;
                gv.ui.showMessage("🌀 Abrindo o portal para o grupo...");
                GroupManager.getInstance().towerAdvance(towerFloor);
            }
            return;
        }
        enterNextFloor(towerFloor + 1);
    }

    private void enterNextFloor(int floor) {
        towerFloor = floor;
        currentWave = 1;
        waitingForNpcAdvance = false;
        endless = floor > MAX_FLOOR;

        if (gv.world != null) {
            gv.world.enemies.clear();
            gv.world.loots.clear();
            gv.world.npcs.clear();
        }

        gv.world.loadMap("TOWER", gv.player, gv.companion, "CENTER");
        gv.ui.showMessage((coop ? "👥 TORRE EM GRUPO" : "🏰 TORRE DE DESAFIO") + " - ANDAR " + towerFloor + " (Onda 1/" + TOTAL_WAVES + ")");
        if (towerFloor == 2 && !coop) {
            gv.ui.showMessage("🧪 DICA: Use o botão de Poção na esquerda caso precise curar seu Pokémon!");
        }
        spawnWave();
    }

    private void spawnWave() {
        if (!gv.world.tileMap.getMapName().equals("TOWER")) return;   // jogador saiu durante o intervalo entre ondas
        double px = gv.player.getPositionX();
        double py = gv.player.getPositionY() - 250;

        String[] pool = towerFloor > MAX_FLOOR
                ? new String[]{"Growlithe", "Machop", "Gastly", "Onix", "Arbok", "Haunter", "Golbat", "Ponyta"}
                : new String[]{"Rattata", "Pidgey", "Zubat", "Caterpie", "Ekans", "Oddish", "Pikachu", "Charmander"};
        int count = (towerFloor == 1 && currentWave == 1) ? 3 : 2 + currentWave;
        if (towerFloor > MAX_FLOOR) count = Math.min(9, count + (towerFloor - MAX_FLOOR) / 4);   // mais inimigos conforme sobe
        if (coop && coopSize > 1) count = Math.min(14, (int) Math.ceil(count * (1.0 + 0.6 * (coopSize - 1))));   // em grupo vem mais inimigo
        int baseLevel = towerFloor * 2 + currentWave;
        int color = Color.rgb(150, 50, 200);

        for (int i = 0; i < count; i++) {
            double angle = i * (2 * Math.PI / count);
            double ex = px + Math.cos(angle) * 180;
            double ey = py + Math.sin(angle) * 180;
            String species = pool[i % pool.length];

            gv.world.addEnemy(species, ex, ey, 32, color, false, false, baseLevel, 0);
        }

        // Andares 5, 10, 15 e 20: um CHEFE aparece na última onda (solta gemas, pedras e runas)
        if (isBossFloor(towerFloor) && currentWave == TOTAL_WAVES) {
            String[] bosses = {"Onix", "Gengar", "Arcanine", "Charizard"};
            String boss = bosses[(towerFloor / 5 - 1) % bosses.length];
            gv.world.addEnemy(boss, px, py - 40, 56, Color.rgb(220, 60, 60), true, false, towerFloor * 2 + currentWave + 3, 0);
            gv.ui.showMessage("👑 CHEFE DO ANDAR: " + boss + "!");
        }

        waveActive = true;
    }

    public static boolean isBossFloor(int floor) { return floor % 5 == 0; }

    public int getTowerFloor() {
        return towerFloor;
    }

    public static final int MAX_FLOOR = 20;
    private static final String[] RUNES = {"Runa de Ferro", "Runa de Sangue", "Runa de Mercúrio", "Runa da Sorte", "Runa de Zeus"};

    /** Maior andar já concluído (salvo em preferências). */
    public int getHighestCleared() {
        return Math.max(gv.activity.dbHelper.getKv("tower_cleared", 0), gv.activity.getSharedPreferences("tower", 0).getInt("cleared", 0));
    }

    public int getMaxUnlockedFloor() {
        return Math.min(MAX_FLOOR, getHighestCleared() + 1);
    }

    private void markCleared(int floor) {
        if (floor > getHighestCleared()) gv.activity.dbHelper.setKv("tower_cleared", floor);
    }

    /** Item de prêmio do andar: runa a cada 5 andares, pedra nos pares, Pokébolas nos ímpares. */
    public static String rewardItem(int floor) {
        if (floor % 5 == 0) return RUNES[(floor / 5 - 1) % RUNES.length];
        if (floor % 2 == 0) return com.example.pokeworld.entities.EvolutionTable.STONES[(floor / 2 - 1) % com.example.pokeworld.entities.EvolutionTable.STONES.length];
        return "Pokébola";
    }

    public static int rewardItemAmount(int floor) {
        return (floor % 5 != 0 && floor % 2 != 0) ? 2 + floor / 4 : 1;
    }

    /** Gemas de Boost nos andares 5, 10, 15 e 20 (o último dá 2). */
    public static int rewardBoostGems(int floor) { return floor % 5 == 0 ? 1 + floor / 20 : 0; }

    public static int rewardGold(int floor) { return floor * 150; }

    /** Nível médio dos inimigos na última onda do andar. */
    public static int enemyLevel(int floor) { return floor * 2 + TOTAL_WAVES; }

    public boolean isWaitingForNpcAdvance() {
        return waitingForNpcAdvance;
    }
}
