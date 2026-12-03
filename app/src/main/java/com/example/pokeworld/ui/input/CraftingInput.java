package com.example.pokeworld.ui.input;

import com.example.pokeworld.core.GameView;
import com.example.pokeworld.ui.UIManager;
import com.example.pokeworld.ui.handlers.CraftingUI;
import java.util.Map;

public class CraftingInput implements InputExtension {
    @Override
    public boolean handle(float x, float y, GameView gv) {
        CraftingUI ui = (CraftingUI) gv.ui.getHandler(UIManager.UIState.CRAFTING);
        if (ui.exitBtn.contains(x, y)) { gv.ui.state = UIManager.UIState.EXPLORING; return true; }
        if (!ui.buildBtn.isEmpty() && ui.buildBtn.contains(x, y)) {
            if (gv.world.base != null) gv.ui.state = UIManager.UIState.BUILD;
            return true;
        }
        for (CraftingUI.Card c : ui.cards) {
            if (!c.btn.contains(x, y)) continue;
            if (!c.enabled) { gv.ui.showMessage("Faltam materiais para fabricar isso."); return true; }
            switch (c.id) {
                case "BALL": tryCraftPokeballs(gv); break;
                case "POTION": tryCraftPotions(gv); break;
                case "COOK": tryCook(gv); break;
                case "STOVE": tryBuildStove(gv); break;
                case "CAPE": tryCraftCape(gv); break;
                case "AXE": tryUpgradeTool("Machado", "Madeira", gv); break;
                case "PICK": tryUpgradeTool("Picareta", "Ferro", gv); break;
                case "PAVE":
                    gv.ui.placementBuildingName = "PISO_PEDRA";
                    gv.ui.state = UIManager.UIState.PLACEMENT;
                    gv.ui.showMessage("Clique no chão para pavimentar (2 Pedras)");
                    break;
            }
            return true;
        }
        return true;   // toque fora dos botões não fecha mais (a saída é o botão SAIR)
    }

    private void tryCraftPotions(GameView gv) {
        if (gv.player.getInventory().getOrDefault("Fruta", 0) >= 4 && gv.player.getInventory().getOrDefault("Madeira", 0) >= 2) {
            for (int i = 0; i < 4; i++) gv.player.useItem("Fruta");
            for (int i = 0; i < 2; i++) gv.player.useItem("Madeira");
            for (int i = 0; i < 3; i++) gv.player.addItem("Poção");
            gv.ui.showMessage("🧪 3 POÇÕES FABRICADAS!");
            gv.activity.saveCurrentGame();
        } else gv.ui.showMessage("Recursos insuficientes (4 Fruta + 2 Madeira)");
    }

    private void tryCraftPokeballs(GameView gv) {
        Integer ferroObj = gv.player.getInventory().getOrDefault("Ferro", 0);
        Integer frutasObj = gv.player.getInventory().getOrDefault("Fruta", 0);
        int ferro = ferroObj != null ? ferroObj : 0;
        int frutas = frutasObj != null ? frutasObj : 0;
        
        if (ferro >= 5 && frutas >= 2) {
            for (int i = 0; i < 5; i++) gv.player.useItem("Ferro");
            for (int i = 0; i < 2; i++) gv.player.useItem("Fruta");
            for (int i = 0; i < 5; i++) gv.player.addItem("Pokébola");
            gv.ui.showMessage("🔴 5 POKÉBOLAS FABRICADAS!");
            gv.activity.saveCurrentGame();
        } else {
            gv.ui.showMessage("Recursos insuficientes (5 Ferro + 2 Fruta)");
        }
    }

    private void tryUpgradeTool(String toolName, String resourceName, GameView gv) {
        String key = toolName + "_Lv";
        int currentLv = gv.player.getInventory().getOrDefault(key, 1);
        int cost = 20; 

        Integer resObj = gv.player.getInventory().get(resourceName);
        int resAmount = resObj != null ? resObj : 0;

        if (resAmount >= cost) {
            for (int i = 0; i < cost; i++) gv.player.useItem(resourceName);
            gv.player.getInventory().put(key, currentLv + 1);
            gv.ui.showMessage("🛠️ " + toolName.toUpperCase() + " MELHORADO PARA LV." + (currentLv + 1) + "!");
            gv.activity.saveCurrentGame();
        } else {
            gv.ui.showMessage("Faltam " + resourceName + "! (Necessário: " + cost + ")");
        }
    }

    private void tryBuildStove(GameView gv) {
        if (gv.player.getInventory().getOrDefault("Ferro", 0) >= 15) {
            for (int i = 0; i < 15; i++) gv.player.useItem("Ferro");
            gv.player.addItem("Fogão");
            gv.ui.showMessage("🍳 FOGÃO CONSTRUÍDO!");
            gv.activity.saveCurrentGame();
        } else gv.ui.showMessage("Falta Ferro! (15)");
    }

    private void tryCook(GameView gv) {
        if (gv.player.getInventory().getOrDefault("Fruta", 0) >= 5) {
            for (int i = 0; i < 5; i++) gv.player.useItem("Fruta");
            gv.player.addItem("Doce de Fruta");
            gv.ui.showMessage("🍲 DOCE DE FRUTA COZINHADO!");
            gv.activity.saveCurrentGame();
        } else gv.ui.showMessage("Faltam Frutas! (5)");
    }

    private void tryCraftCape(GameView gv) {
        if (gv.player.getInventory().getOrDefault("Pelo", 0) >= 10) {
            for (int i = 0; i < 10; i++) gv.player.useItem("Pelo");
            gv.player.addItem("Capa Térmica");
            gv.ui.showMessage("🧣 CAPA TÉRMICA FABRICADA!");
            gv.activity.saveCurrentGame();
        } else gv.ui.showMessage("Falta Pelo! (10)");
    }
}
