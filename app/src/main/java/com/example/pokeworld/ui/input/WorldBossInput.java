package com.example.pokeworld.ui.input;

import com.example.pokeworld.core.GameView;
import com.example.pokeworld.managers.WorldBossManager;
import com.example.pokeworld.ui.UIManager;
import com.example.pokeworld.ui.handlers.WorldBossUI;

public class WorldBossInput implements InputExtension {
    @Override
    public boolean handle(float x, float y, GameView gv) {
        WorldBossUI ui = (WorldBossUI) gv.ui.getHandler(UIManager.UIState.WORLD_BOSS);
        if (ui == null) return false;
        WorldBossManager wm = WorldBossManager.getInstance();
        if (ui.exitBtn.contains(x, y)) { gv.ui.state = UIManager.UIState.EXPLORING; return true; }
        if (!ui.fightBtn.isEmpty() && ui.fightBtn.contains(x, y)) {
            if (wm.startFight(gv)) gv.ui.state = UIManager.UIState.EXPLORING;
            return true;
        }
        WorldBossManager.View v = wm.get(), p = wm.getPrev();
        if (!ui.claimBtn.isEmpty() && ui.claimBtn.contains(x, y) && v != null) { wm.claim(v.week); return true; }
        if (!ui.claimPrevBtn.isEmpty() && ui.claimPrevBtn.contains(x, y) && p != null) { wm.claim(p.week); return true; }
        return true;
    }
}
