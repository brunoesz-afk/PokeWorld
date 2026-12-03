package com.example.pokeworld.ui.input;

import com.example.pokeworld.core.GameView;
import com.example.pokeworld.ui.UIManager;
import com.example.pokeworld.ui.handlers.TowerSelectUI;

public class TowerSelectInput implements InputExtension {
    @Override
    public boolean handle(float x, float y, GameView gv) {
        TowerSelectUI ui = (TowerSelectUI) gv.ui.getHandler(UIManager.UIState.TOWER_SELECT);
        if (ui == null) return false;

        if (ui.exitBtn.contains(x, y)) {
            gv.ui.state = UIManager.UIState.EXPLORING;
            return true;
        }

        if (!ui.coopBtn.isEmpty() && ui.coopBtn.contains(x, y)) {
            com.example.pokeworld.managers.GroupManager gm = com.example.pokeworld.managers.GroupManager.getInstance();
            if (!gm.isLeader()) gv.ui.showMessage("Só o líder do grupo inicia a Torre cooperativa.");
            else if (ui.selectedFloor > gv.tower.getMaxUnlockedFloor()) gv.ui.showMessage("🔒 Andar bloqueado! Complete os anteriores.");
            else { gm.startTower(ui.selectedFloor); gv.ui.state = UIManager.UIState.EXPLORING; gv.ui.showMessage("🗼 Chamando o grupo..."); }
            return true;
        }
        if (!ui.endlessBtn.isEmpty() && ui.endlessBtn.contains(x, y)) {
            if (gv.tower.isEndlessUnlocked()) {
                gv.tower.startEndless();
                gv.ui.state = UIManager.UIState.EXPLORING;
            } else gv.ui.showMessage("🔒 Conclua o andar 20 para liberar o modo infinito.");
            return true;
        }
        for (TowerSelectUI.FloorCard card : ui.floorCards) {
            if (card.rect.contains(x, y)) {
                ui.selectedFloor = card.floor;
                if (!card.unlocked) gv.ui.showMessage("🔒 Conclua o andar " + (card.floor - 1) + " para liberar este.");
                return true;
            }
        }
        if (!ui.enterBtn.isEmpty() && ui.enterBtn.contains(x, y)) {
            if (ui.selectedFloor <= gv.tower.getMaxUnlockedFloor()) {
                gv.tower.startTowerAtFloor(ui.selectedFloor);
                gv.ui.state = UIManager.UIState.EXPLORING;
            } else {
                gv.ui.showMessage("🔒 Andar bloqueado! Complete os anteriores.");
            }
        }
        return true;
    }
}
