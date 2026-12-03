package com.example.pokeworld.ui.input;

import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;

import com.example.pokeworld.core.GameView;
import com.example.pokeworld.managers.GuildManager;
import com.example.pokeworld.ui.UIManager;
import com.example.pokeworld.ui.handlers.GuildUI;

public class GuildInput implements InputExtension {
    @Override
    public boolean handle(float x, float y, GameView gv) {
        GuildUI ui = (GuildUI) gv.ui.getHandler(UIManager.UIState.GUILD);
        if (ui == null) return false;
        GuildManager gm = GuildManager.getInstance();

        if (ui.exitBtn.contains(x, y)) { ui.confirmLeave = false; gv.ui.state = UIManager.UIState.EXPLORING; return true; }
        for (GuildUI.Hit h : ui.hits) {
            if (!h.r.contains(x, y)) continue;
            boolean keepConfirm = h.action.equals("leave");
            if (!keepConfirm) ui.confirmLeave = false;
            switch (h.action) {
                case "tab": ui.onTab(Integer.parseInt(h.arg)); break;
                case "prev": ui.page = Math.max(0, ui.page - 1); break;
                case "next": ui.page++; break;
                case "reload": gm.loadList(""); gm.refresh(); break;
                case "search": askText(gv, "Buscar guilda", "Nome ou sigla", 16, "BUSCAR", t -> gm.loadList(t)); break;
                case "create": askCreate(gv); break;
                case "join": gm.join(h.arg); break;
                case "motd": askText(gv, "Mural da guilda", "Mensagem para todos os membros", 120, "SALVAR", t -> gm.setMotd(t)); break;
                case "donate": gm.donate(Integer.parseInt(h.arg)); break;
                case "upgrade": gm.upgrade(); break;
                case "claim": gm.claim(); break;
                case "open": gm.setOpen("1".equals(h.arg)); break;
                case "leave":
                    if (ui.confirmLeave) { ui.confirmLeave = false; gm.leave(); ui.onTab(0); }
                    else { ui.confirmLeave = true; gv.ui.showMessage("Toque de novo para confirmar a saída."); }
                    break;
                case "member": ui.selected = h.arg.equals(ui.selected) ? "" : h.arg; break;
                case "role": { String[] p = h.arg.split(":"); gm.setRole(p[0], p[1]); break; }
                case "leader": gm.setRole(h.arg, "leader"); break;
                case "kick": gm.kick(h.arg); ui.selected = ""; break;
                case "chat": askText(gv, "Chat da guilda", "Escreva uma mensagem", 120, "ENVIAR", t -> gm.sendChat(t)); break;
                default: break;
            }
            return true;
        }
        ui.confirmLeave = false;
        return true;
    }

    private interface TextCb { void got(String t); }

    private void askText(GameView gv, String title, String hint, int max, String ok, TextCb cb) {
        gv.activity.runOnUiThread(() -> {
            final EditText in = new EditText(gv.activity);
            in.setSingleLine(true);
            in.setHint(hint);
            in.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
            new AlertDialog.Builder(gv.activity)
                    .setTitle(title)
                    .setView(in)
                    .setPositiveButton(ok, (d, w) -> { cb.got(in.getText().toString().trim()); gv.activity.hideSystemUI(); })
                    .setNegativeButton("Cancelar", (d, w) -> gv.activity.hideSystemUI())
                    .setOnCancelListener(d -> gv.activity.hideSystemUI())
                    .show();
        });
    }

    private void askCreate(GameView gv) {
        if (gv.player.getGold() < GuildManager.CREATE_COST) { gv.ui.showMessage("Faltam " + (GuildManager.CREATE_COST - gv.player.getGold()) + " de ouro."); return; }
        gv.activity.runOnUiThread(() -> {
            LinearLayout box = new LinearLayout(gv.activity);
            box.setOrientation(LinearLayout.VERTICAL);
            int pad = (int) (20 * gv.activity.getResources().getDisplayMetrics().density);
            box.setPadding(pad, pad / 2, pad, 0);
            final EditText name = new EditText(gv.activity);
            name.setSingleLine(true); name.setHint("Nome da guilda (3 a 16)");
            name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16)});
            final EditText tag = new EditText(gv.activity);
            tag.setSingleLine(true); tag.setHint("Sigla (2 a 4 letras)");
            tag.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            tag.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
            box.addView(name); box.addView(tag);
            new AlertDialog.Builder(gv.activity)
                    .setTitle("Criar guilda (🪙 " + GuildManager.CREATE_COST + ")")
                    .setView(box)
                    .setPositiveButton("CRIAR", (d, w) -> { GuildManager.getInstance().create(name.getText().toString().trim(), tag.getText().toString().trim()); gv.activity.hideSystemUI(); })
                    .setNegativeButton("Cancelar", (d, w) -> gv.activity.hideSystemUI())
                    .setOnCancelListener(d -> gv.activity.hideSystemUI())
                    .show();
        });
    }
}
