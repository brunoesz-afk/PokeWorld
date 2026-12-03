package com.example.pokeworld.ui.input;

import com.example.pokeworld.core.GameView;
import com.example.pokeworld.managers.TitleManager;
import com.example.pokeworld.ui.UIManager;
import com.example.pokeworld.ui.handlers.TitleUI;

public class TitleInput extends TapScrollInput {
    @Override
    protected void onScroll(float x, float y, float dy, GameView gv) {
        TitleUI ui = (TitleUI) gv.ui.getHandler(UIManager.UIState.TITLES);
        if (ui != null && ui.listArea.contains(x, y)) ui.scroll = Math.max(0, Math.min(ui.maxScroll, ui.scroll - dy));
    }

    @Override
    protected boolean onTap(float x, float y, GameView gv) {
        TitleUI ui = (TitleUI) gv.ui.getHandler(UIManager.UIState.TITLES);
        if (ui == null) return false;
        if (ui.exitBtn.contains(x, y)) { gv.ui.state = UIManager.UIState.ACHIEVEMENTS; return true; }
        for (int i = 0; i < ui.rects.size(); i++)
            if (ui.rects.get(i).contains(x, y)) { if (TitleManager.getInstance().equip(ui.ids.get(i))) gv.activity.saveCurrentGame(); return true; }
        return true;
    }
}
