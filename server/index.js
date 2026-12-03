const express = require("express");
const http = require("http");
const fs = require("fs");
const path = require("path");
const crypto = require("crypto");
const { Server } = require("socket.io");
const { createWallet, FileStore, PgStore, makeMp } = require("./wallet");

const app = express();
const server = http.createServer(app);
const io = new Server(server, {
    cors: {
        origin: "*",
        methods: ["GET", "POST"]
    }
});

const PORT = process.env.PORT || 3000;
const players = {};   // socket.id -> estado visível no mapa
const online = {};    // código de amigo -> socket.id

// ---------------------------------------------------------------------------
// AMIGOS: cada jogador tem um código (8 letras/números) + um segredo gerado no aparelho.
// O servidor guarda só o hash do segredo (impede que outra pessoa se passe por você),
// o nome, os pedidos pendentes e uma caixa de entrada para quem estava offline.
// Salvo em arquivo: em hospedagem gratuita (disco efêmero) o arquivo pode sumir num reinício,
// nesse caso quem entrar primeiro com um código volta a ser o dono dele.
// ---------------------------------------------------------------------------
const DATA_FILE = process.env.DATA_FILE || path.join(__dirname, "data.json");
const CODE_RE = /^[A-Z0-9]{8}$/;
const SECRET_RE = /^[A-Za-z0-9]{16,64}$/;

let db = { accounts: {}, inbox: {}, reqs: {}, guilds: {}, wboss: { cur: null, prev: null } };
try {
    db = { ...db, ...JSON.parse(fs.readFileSync(DATA_FILE, "utf8")) };
} catch (e) { /* primeiro uso */ }

let saveTimer = null;
function save() {
    if (saveTimer) return;
    saveTimer = setTimeout(() => {
        saveTimer = null;
        fs.writeFile(DATA_FILE, JSON.stringify(db), () => {});
    }, 2000);
}

const normCode = (s) => String(s || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
const cleanName = (s) => String(s || "").replace(/[\u0000-\u001f<>]/g, "").trim().slice(0, 16) || "Treinador";
const hash = (s) => crypto.createHash("sha256").update(String(s)).digest("hex");

function allow(socket) {
    const now = Date.now();
    const recent = (socket.data.reqTimes || []).filter((t) => now - t < 60000);
    if (recent.length >= 10) { socket.data.reqTimes = recent; return false; }
    recent.push(now);
    socket.data.reqTimes = recent;
    return true;
}

// Coloca um aviso (pedido, aceite, remoção) na caixa de entrada do destino e entrega se ele estiver online.
function push(code, item) {
    const box = db.inbox[code] || (db.inbox[code] = []);
    if (!box.some((i) => i.type === item.type && i.fromCode === item.fromCode)) {
        box.push({ ...item, at: Date.now() });
        if (box.length > 50) box.shift();
    }
    save();
    deliver(code);
}

function deliver(code) {
    const sid = online[code];
    const box = db.inbox[code];
    if (!sid || !box || !box.length) return;
    const sock = io.sockets.sockets.get(sid);
    if (!sock) return;
    const snapshot = box.slice();
    // só apaga depois que o aparelho confirmar o recebimento
    sock.timeout(8000).emit("friendInbox", snapshot, (err) => {
        if (err) return;
        const rest = (db.inbox[code] || []).filter(
            (i) => !snapshot.some((s) => s.at === i.at && s.type === i.type && s.fromCode === i.fromCode));
        if (rest.length) db.inbox[code] = rest; else delete db.inbox[code];
        save();
    });
}

// ---------------------------------------------------------------------------
// GRUPOS (party): até 4 jogadores caçam juntos e dividem o XP. Só em memória (somem se o servidor reiniciar).
// Quem cai da conexão continua no grupo por 10 min (queda de sinal); passado isso é removido.
// ---------------------------------------------------------------------------
const MAX_PARTY = 4, INVITE_TTL = 60000, PARTY_OFFLINE_MS = 10 * 60000;
const parties = {};      // id -> { id, leader, members: [código] }
const partyOf = {};      // código -> id do grupo
const pInvites = {};     // código do convidado -> { from, at }
const partyOff = {};     // código -> quando caiu (ms)
let partySeq = 1;

const partyPayload = (p) => p ? { id: p.id, leader: p.leader, members: p.members.map((c) => ({ code: c, name: (db.accounts[c] || {}).name || "Treinador" })) } : null;
function partyBroadcast(p) {
    for (const c of p.members) { const sid = online[c]; if (sid) io.to(sid).emit("partyUpdate", { party: partyPayload(p) }); }
}
function partyRemove(code) {
    towerLeave(code);
    const id = partyOf[code];
    delete partyOf[code];
    const p = id && parties[id];
    if (!p) return;
    p.members = p.members.filter((c) => c !== code);
    const sid = online[code];
    if (sid) io.to(sid).emit("partyUpdate", { party: null });
    if (p.members.length < 2) {                       // sozinho não é grupo
        for (const c of p.members) { delete partyOf[c]; const s2 = online[c]; if (s2) io.to(s2).emit("partyUpdate", { party: null }); }
        delete parties[id]; delete towerRuns[id];
        return;
    }
    if (p.leader === code) p.leader = p.members[0];
    partyBroadcast(p);
}
setInterval(() => {
    const now = Date.now();
    for (const c of Object.keys(partyOff)) {
        if (online[c]) { delete partyOff[c]; continue; }
        if (now - partyOff[c] > PARTY_OFFLINE_MS) { delete partyOff[c]; if (partyOf[c]) partyRemove(c); }
    }
    for (const c of Object.keys(pInvites)) if (now - pInvites[c].at > INVITE_TTL) delete pInvites[c];
    for (const c of Object.keys(gInvites)) if (now - gInvites[c].at > 120000) delete gInvites[c];
    for (const pid of Object.keys(towerRuns)) {                 // alguém sumiu no meio da onda: depois de 90 s o grupo segue sem ele
        const run = towerRuns[pid];
        if (run.phase === "fight" && run.firstDoneAt && now - run.firstDoneAt > 90000) {
            for (const c of [...run.members]) if (!run.done.has(c)) { run.members.delete(c); const sid = online[c]; if (sid) io.to(sid).emit("towerKick", {}); }
            towerCheck(pid);
        }
    }
}, 30000);


// ---------------------------------------------------------------------------
// TORRE COOPERATIVA: o líder do grupo inicia, os colegas entram; as ondas só avançam quando TODOS terminaram a atual.
// Os inimigos continuam sendo calculados em cada aparelho; o servidor só sincroniza o ritmo (onda / fim de andar / próximo andar).
// ---------------------------------------------------------------------------
const towerRuns = {};     // id do grupo -> { floor, wave, members:Set, done:Set, phase, firstDoneAt }
const TOWER_WAVES = 3;
const towerEmit = (run, ev, payload) => { for (const c of run.members) { const sid = online[c]; if (sid) io.to(sid).emit(ev, payload); } };
const towerState = (run) => ({ floor: run.floor, wave: run.wave, size: run.members.size, phase: run.phase });
function towerCheck(pid) {
    const run = towerRuns[pid];
    if (!run || run.phase !== "fight") return;
    if (run.members.size === 0) { delete towerRuns[pid]; return; }
    for (const c of run.members) if (!run.done.has(c)) return;
    run.done.clear(); run.firstDoneAt = 0;
    if (run.wave < TOWER_WAVES) { run.wave++; towerEmit(run, "towerWave", { floor: run.floor, wave: run.wave }); }
    else { run.phase = "cleared"; towerEmit(run, "towerFloorDone", { floor: run.floor, size: run.members.size }); }
}
function towerLeave(code) {
    const pid = partyOf[code], run = pid && towerRuns[pid];
    if (!run || !run.members.has(code)) return;
    run.members.delete(code); run.done.delete(code);
    if (run.members.size === 0) { delete towerRuns[pid]; return; }
    towerEmit(run, "towerRun", towerState(run));
    towerCheck(pid);
}

// ---------------------------------------------------------------------------
// GUILDAS: persistentes (db.guilds). Cargos: leader > officer > member. Banco em ouro, nível (+2% de XP por nível),
// mural, chat e meta diária de abates (premia todo mundo uma vez por dia).
// ---------------------------------------------------------------------------
const GUILD_NAME_RE = /^[\p{L}\p{N} ]{3,16}$/u;
const GUILD_TAG_RE = /^[A-Z0-9]{2,4}$/;
const GUILD_MAX_LEVEL = 10;
const guildOf = {};       // código -> id da guilda
const gInvites = {};      // código -> { id, at }
for (const g of Object.values(db.guilds)) for (const c of Object.keys(g.members)) guildOf[c] = g.id;
const guildMax = (g) => Math.min(50, 10 + 5 * (g.level - 1));
const guildUpCost = (g) => 3000 * g.level;
const todayKey = () => new Date(Date.now() - 3 * 3600 * 1000).toISOString().slice(0, 10);   // dia em horário de Brasília
const guildGoal = (g) => 150 + 50 * Object.keys(g.members).length;
function guildDaily(g) {
    if (!g.daily || g.daily.day !== todayKey()) g.daily = { day: todayKey(), kills: 0, claimed: {} };
    return g.daily;
}
function guildPayload(g, me) {
    const d = guildDaily(g);
    return {
        id: g.id, name: g.name, tag: g.tag, leader: g.leader, open: !!g.open, motd: g.motd || "", level: g.level, bank: g.bank,
        maxMembers: guildMax(g), upCost: g.level >= GUILD_MAX_LEVEL ? 0 : guildUpCost(g), myRole: (g.members[me] || {}).role || "member",
        members: Object.entries(g.members).map(([c, m]) => ({ code: c, name: (db.accounts[c] || {}).name || "Treinador", role: m.role, contrib: m.contrib || 0, online: !!online[c] }))
            .sort((a, b) => (roleRank(b.role) - roleRank(a.role)) || (b.contrib - a.contrib)),
        daily: { kills: d.kills, goal: guildGoal(g), claimed: !!d.claimed[me], reward: 500 + 100 * g.level },
    };
}
const roleRank = (r) => (r === "leader" ? 2 : r === "officer" ? 1 : 0);
function guildBroadcast(g) {
    for (const c of Object.keys(g.members)) { const sid = online[c]; if (sid) io.to(sid).emit("guildUpdate", { guild: guildPayload(g, c) }); }
}
function guildDrop(code) {            // tira o jogador da guilda (sair/expulsão); passa a liderança ou apaga a guilda vazia
    const id = guildOf[code], g = id && db.guilds[id];
    delete guildOf[code];
    if (!g) return;
    delete g.members[code];
    const rest = Object.keys(g.members);
    if (!rest.length) { delete db.guilds[id]; save(); return; }
    if (g.leader === code) {
        rest.sort((a, b) => roleRank(g.members[b].role) - roleRank(g.members[a].role) || (g.members[a].joined || 0) - (g.members[b].joined || 0));
        g.leader = rest[0]; g.members[rest[0]].role = "leader";
    }
    save();
    guildBroadcast(g);
}

// ---------------------------------------------------------------------------
// CHEFE MUNDIAL: um chefe por semana (segunda a domingo, horário de Brasília) com vida GLOBAL. Cada aparelho luta contra
// uma cópia local e avisa o dano causado; o servidor soma, mostra o ranking e libera o prêmio ao fim da semana (ou ao derrotá-lo).
// ---------------------------------------------------------------------------
const WB_BOSSES = [
    { name: "Gengar", level: 60 }, { name: "Charizard", level: 60 }, { name: "Onix", level: 60 }, { name: "Gyarados", level: 60 },
    { name: "Alakazam", level: 60 }, { name: "Arcanine", level: 60 }, { name: "Machamp", level: 60 }, { name: "Golem", level: 60 },
];
const WB_HP = Math.max(10000, parseInt(process.env.WORLD_BOSS_HP, 10) || 250000);
const WB_MIN_DMG = 1000;          // dano mínimo para ter direito ao prêmio
const WB_MAX_HIT = 8000;          // limite por aviso (um aparelho honesto não passa disso em ~4 s)
const brasiliaDay = () => Math.floor((Date.now() - 3 * 3600 * 1000) / 86400000);
const wbWeek = () => Math.floor((brasiliaDay() + 3) / 7);              // semana de segunda a domingo
const wbDaysLeft = () => 7 - ((brasiliaDay() + 3) % 7);
function wbEnsure() {
    const w = wbWeek();
    if (!db.wboss) db.wboss = { cur: null, prev: null };
    if (!db.wboss.cur || db.wboss.cur.week !== w) {
        db.wboss.prev = db.wboss.cur;
        const b = WB_BOSSES[w % WB_BOSSES.length];
        db.wboss.cur = { week: w, name: b.name, level: b.level, maxHp: WB_HP, hp: WB_HP, defeated: false, dmg: {}, claimed: {} };
        save();
    }
    return db.wboss.cur;
}
const wbRanking = (r) => Object.entries(r.dmg).map(([c, v]) => ({ code: c, dmg: v })).sort((a, b) => b.dmg - a.dmg);
function wbPrize(r, code) {
    const rank = wbRanking(r).findIndex((x) => x.code === code) + 1;
    let gold = 3000, gems = 5, boost = 0;
    if (r.defeated) { gems += 10; boost += 2; gold += 4000; }
    if (rank === 1) { gems += 20; boost += 3; } else if (rank >= 2 && rank <= 3) { gems += 10; boost += 1; } else if (rank >= 4 && rank <= 10) gems += 5;
    return { gold, gems, boost, rank };
}

const noop = () => {};
const asFn = (cb) => (typeof cb === "function" ? cb : noop);

app.get("/", (req, res) => {
    res.send("Servidor Multiplayer do PokeWorld está rodando online com Co-op na Torre e Amigos!");
});

// ---------------------------------------------------------------------------
// STATUS (só para o dono): /status?key=SENHA  (JSON: /status?key=SENHA&format=json)
// Defina STATUS_KEY nas variáveis de ambiente da hospedagem; sem ela a página fica desligada (404).
// ---------------------------------------------------------------------------
const esc = (s) => String(s == null ? "" : s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const ago = (t) => {
    if (!t) return "—";
    const m = Math.round((Date.now() - t) / 60000);
    if (m < 1) return "agora";
    if (m < 60) return m + " min atrás";
    if (m < 1440) return Math.floor(m / 60) + " h atrás";
    return Math.floor(m / 1440) + " d atrás";
};
app.get("/status", (req, res) => {
    const want = process.env.STATUS_KEY || "";
    if (!want) return res.status(404).send("Not found");
    const got = String(req.query.key || "");
    const a = crypto.createHash("sha256").update(got).digest(), b = crypto.createHash("sha256").update(want).digest();
    if (!crypto.timingSafeEqual(a, b)) return res.status(403).send("Chave inválida");

    const now = Date.now(), day = 86400000;
    const onlineList = Object.values(players).map((p) => ({
        name: p.name, map: p.mapName, pet: p.petSpecies || "", registered: !!p.code, code: p.code || ""
    }));
    const accs = Object.entries(db.accounts).map(([code, a]) => ({ code, name: a.name || "Treinador", lastSeen: a.lastSeen || 0 }));
    accs.sort((x, y) => y.lastSeen - x.lastSeen);
    const out = {
        online: onlineList.length,
        accounts: accs.length,
        playedToday: accs.filter((a) => now - a.lastSeen < day).length,
        playedWeek: accs.filter((a) => now - a.lastSeen < 7 * day).length,
        players: onlineList,
        recent: accs.slice(0, 30)
    };
    if (req.query.format === "json") return res.json(out);

    const rows = (arr, f) => arr.map(f).join("") || '<tr><td colspan="4">ninguém</td></tr>';
    res.set("Content-Type", "text/html; charset=utf-8").send(`<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="refresh" content="30"><title>PokeWorld – status</title>
<style>body{font-family:system-ui,sans-serif;background:#14161c;color:#eee;margin:0;padding:18px;max-width:820px;margin:auto}
h1{font-size:22px;color:#ffd75a}h2{font-size:16px;margin-top:26px;color:#ff9d3c}
.k{display:flex;gap:10px;flex-wrap:wrap}.k div{background:#222633;border-radius:10px;padding:12px 16px;min-width:120px}
.k b{display:block;font-size:26px;color:#7dff9a}table{width:100%;border-collapse:collapse;margin-top:8px}
td,th{padding:6px 8px;border-bottom:1px solid #2c3140;text-align:left;font-size:14px}th{color:#9aa}small{color:#889}</style>
<h1>PokeWorld – status do servidor</h1>
<div class="k"><div><b>${out.online}</b>online agora</div><div><b>${out.playedToday}</b>jogaram em 24 h</div>
<div><b>${out.playedWeek}</b>jogaram em 7 dias</div><div><b>${out.accounts}</b>contas no total</div></div>
<h2>Online agora</h2><table><tr><th>Nome</th><th>Mapa</th><th>Pokémon</th><th>Código</th></tr>
${rows(out.players, (p) => `<tr><td>${esc(p.name)}</td><td>${esc(p.map)}</td><td>${esc(p.pet) || "—"}</td><td>${esc(p.code) || "<small>convidado</small>"}</td></tr>`)}</table>
<h2>Últimos a jogar</h2><table><tr><th>Nome</th><th>Código</th><th>Visto</th><th></th></tr>
${rows(out.recent, (a) => `<tr><td>${esc(a.name)}</td><td>${esc(a.code)}</td><td>${ago(a.lastSeen)}</td><td>${online[a.code] ? "🟢" : ""}</td></tr>`)}</table>
<p><small>Atualiza sozinha a cada 30 s. “Contas” são as identificações do multiplayer/amigos (uma por aparelho/instalação).</small></p>`);
});

// ---------------------------------------------------------------------------
// CARTEIRA / PIX (ver wallet.js). Variáveis de ambiente:
//   DATABASE_URL     Postgres (obrigatório para cobrar de verdade; o disco do Render grátis é apagado)
//   MP_ACCESS_TOKEN  access token do Mercado Pago (teste: TEST-..., produção: APP_USR-...)
//   PUBLIC_URL       endereço público do servidor (no Render usa RENDER_EXTERNAL_URL sozinho)
//   MP_WEBHOOK_SECRET (opcional) chave secreta do webhook para conferir a assinatura
//   WALLET_FILE_OK=1 só para testes locais: guarda a carteira em arquivo
// ---------------------------------------------------------------------------
let wallet = null;
(async () => {
    try {
        let store = null;
        if (process.env.DATABASE_URL) {
            const { Pool } = require("pg");
            const local = /localhost|127\.0\.0\.1/.test(process.env.DATABASE_URL);
            const pool = new Pool({ connectionString: process.env.DATABASE_URL, ssl: local || process.env.PGSSLMODE === "disable" ? false : { rejectUnauthorized: false }, max: 5 });
            store = new PgStore(pool);
        } else if (process.env.WALLET_FILE_OK === "1") {
            store = new FileStore(process.env.WALLET_FILE || path.join(__dirname, "wallet.json"));
        }
        if (!store) { console.log("[carteira] desligada: defina DATABASE_URL (Postgres)."); return; }
        await store.init();
        const mp = process.env.MP_ACCESS_TOKEN ? makeMp(process.env.MP_ACCESS_TOKEN, process.env.MP_BASE_URL) : null;
        if (!mp) console.log("[carteira] sem MP_ACCESS_TOKEN: saldo e compras funcionam, depósito não.");
        wallet = createWallet({ store, mp, publicUrl: process.env.PUBLIC_URL || process.env.RENDER_EXTERNAL_URL || "", webhookSecret: process.env.MP_WEBHOOK_SECRET || "" });
        setInterval(() => wallet.sweep().catch((e) => console.error("[pix] sweep", e.message)), 120000);
        console.log("[carteira] ligada (" + (process.env.DATABASE_URL ? "Postgres" : "arquivo") + ")");
    } catch (e) { console.error("[carteira] falha ao iniciar:", e.message); wallet = null; }
})();

app.post("/mp/webhook", express.json({ limit: "100kb" }), (req, res) => {
    res.sendStatus(200);                       // responde logo (o Mercado Pago espera até 22 s)
    if (!wallet) return;
    wallet.onWebhook({ query: req.query, body: req.body, headers: req.headers })
        .catch((e) => console.error("[pix] webhook:", e.message));
});

io.on("connection", (socket) => {
    console.log(`[+] Jogador conectado: ${socket.id}`);

    socket.on("join", (data) => {
        data = data || {};
        const name = cleanName(data.name);
        const code = normCode(data.code);
        const secret = String(data.secret || "");

        let identified = false;
        if (CODE_RE.test(code) && SECRET_RE.test(secret)) {
            const acc = db.accounts[code];
            if (!acc) {
                db.accounts[code] = { secretHash: hash(secret), name, lastSeen: Date.now() };
                identified = true;
            } else if (acc.secretHash === hash(secret)) {
                acc.name = name;
                acc.lastSeen = Date.now();
                identified = true;
            } else {
                socket.emit("identityRejected", { code });
            }
        }
        socket.data.code = identified ? code : null;
        socket.data.walletAuth = identified ? { code, hash: hash(secret) } : null;
        if (identified) {
            online[code] = socket.id; save();
            delete partyOff[code];
            if (partyOf[code] && parties[partyOf[code]]) socket.emit("partyUpdate", { party: partyPayload(parties[partyOf[code]]) });   // voltou: reabre o grupo
        }

        players[socket.id] = {
            id: socket.id,
            name,
            code: identified ? code : "",
            mapName: "CITY",
            x: 0,
            y: 0,
            direction: 0,
            frameIndex: 1,
            skinColor: -1,
            isMounted: false,
            petSpecies: "",
            petX: 0,
            petY: 0,
            petDirection: 0,
            petFrameIndex: 1,
            isShiny: false
        };

        socket.emit("currentPlayers", players);
        socket.broadcast.emit("playerJoined", players[socket.id]);
        if (identified) deliver(code);
    });

    // Só campos de movimento/aparência: o cliente não pode trocar id, nome nem código.
    const MOVE_FIELDS = ["mapName", "x", "y", "direction", "frameIndex", "skinColor", "isMounted",
        "petSpecies", "petX", "petY", "petDirection", "petFrameIndex", "isShiny", "title"];
    socket.on("move", (data) => {
        if (!players[socket.id] || !data) return;
        for (const f of MOVE_FIELDS) if (data[f] !== undefined) players[socket.id][f] = data[f];
        socket.broadcast.emit("playerMoved", players[socket.id]);
    });

    // --- AMIGOS ---
    socket.on("rename", (data) => {
        const me = socket.data.code;
        if (!me || !db.accounts[me]) return;
        const name = cleanName(data && data.name);
        db.accounts[me].name = name;
        if (players[socket.id]) players[socket.id].name = name;
        save();
    });

    socket.on("friendRequest", (data, cb) => {
        cb = asFn(cb);
        const me = socket.data.code;
        if (!me) return cb({ ok: false, error: "Sem identidade online. Tente reconectar." });
        if (!allow(socket)) return cb({ ok: false, error: "Muitos pedidos. Aguarde um minuto." });
        const target = normCode(data && data.code);
        if (!CODE_RE.test(target)) return cb({ ok: false, error: "Código inválido." });
        if (target === me) return cb({ ok: false, error: "Esse é o seu próprio código!" });
        const acc = db.accounts[target];
        if (!acc) return cb({ ok: false, error: "Código não encontrado." });

        (db.reqs[target] || (db.reqs[target] = {}))[me] = Date.now();
        push(target, { type: "request", fromCode: me, fromName: db.accounts[me].name });
        cb({ ok: true, name: acc.name });
    });

    socket.on("friendRespond", (data, cb) => {
        cb = asFn(cb);
        const me = socket.data.code;
        if (!me) return cb({ ok: false, error: "Sem identidade online. Tente reconectar." });
        const target = normCode(data && data.code);
        const acc = db.accounts[target];
        const pending = db.reqs[me] && db.reqs[me][target];
        if (!acc || !pending) return cb({ ok: false, error: "Esse pedido não existe mais." });

        delete db.reqs[me][target];
        if (!Object.keys(db.reqs[me]).length) delete db.reqs[me];
        // tira o pedido da própria caixa, se ainda estiver lá
        if (db.inbox[me]) db.inbox[me] = db.inbox[me].filter((i) => !(i.type === "request" && i.fromCode === target));

        if (data.accept) push(target, { type: "accepted", fromCode: me, fromName: db.accounts[me].name });
        save();
        cb({ ok: true, name: acc.name });
    });

    socket.on("friendRemove", (data, cb) => {
        cb = asFn(cb);
        const me = socket.data.code;
        if (!me) return cb({ ok: false, error: "Sem identidade online." });
        const target = normCode(data && data.code);
        if (db.accounts[target]) push(target, { type: "removed", fromCode: me, fromName: db.accounts[me].name });
        cb({ ok: true });
    });

    socket.on("friendsSync", (data, cb) => {
        cb = asFn(cb);
        if (!socket.data.code) return cb({ ok: false, friends: [] });
        const codes = (Array.isArray(data && data.codes) ? data.codes : []).slice(0, 100).map(normCode);
        const friends = codes.filter((c) => db.accounts[c]).map((c) => {
            const sid = online[c];
            const p = sid && players[sid];
            return { code: c, name: db.accounts[c].name, online: !!sid, mapName: p ? p.mapName : "", lastSeen: db.accounts[c].lastSeen || 0 };
        });
        cb({ ok: true, friends });
    });

    // --- GRUPO ---
    const needCode = (cb) => {
        const me = socket.data.code;
        if (!me || !db.accounts[me]) { cb({ ok: false, error: "Entre com um código de amigo (online) para usar grupos." }); return null; }
        if (!allow(socket)) { cb({ ok: false, error: "Muitas ações seguidas. Aguarde um instante." }); return null; }
        return me;
    };
    socket.on("partyInvite", (data, cb) => {
        cb = asFn(cb);
        const me = needCode(cb); if (!me) return;
        const target = normCode(data && data.code);
        if (!CODE_RE.test(target) || target === me || !db.accounts[target]) return cb({ ok: false, error: "Jogador inválido." });
        if (!online[target]) return cb({ ok: false, error: "Esse jogador está offline." });
        if (partyOf[target]) return cb({ ok: false, error: partyOf[target] === partyOf[me] ? "Ele já está no seu grupo." : "Esse jogador já está em outro grupo." });
        const mine = partyOf[me] && parties[partyOf[me]];
        if (mine && mine.leader !== me) return cb({ ok: false, error: "Só o líder do grupo pode convidar." });
        if (mine && mine.members.length >= MAX_PARTY) return cb({ ok: false, error: "Grupo cheio (máx. " + MAX_PARTY + ")." });
        pInvites[target] = { from: me, at: Date.now() };
        io.to(online[target]).emit("partyInvite", { fromCode: me, fromName: db.accounts[me].name || "Treinador" });
        cb({ ok: true, name: db.accounts[target].name || "o jogador" });
    });

    socket.on("partyRespond", (data, cb) => {
        cb = asFn(cb);
        const me = needCode(cb); if (!me) return;
        const from = normCode(data && data.code), inv = pInvites[me];
        if (inv && Date.now() - inv.at > INVITE_TTL) delete pInvites[me];
        if (!inv || inv.from !== from || Date.now() - inv.at > INVITE_TTL) return cb({ ok: false, error: "O convite expirou." });
        delete pInvites[me];
        if (!(data && data.accept)) {
            if (online[from]) io.to(online[from]).emit("partyDeclined", { name: db.accounts[me].name || "O jogador" });
            return cb({ ok: true });
        }
        if (partyOf[me]) return cb({ ok: false, error: "Você já está em um grupo." });
        if (!online[from]) return cb({ ok: false, error: "Quem convidou saiu do jogo." });
        let p = partyOf[from] && parties[partyOf[from]];
        if (!p) { p = { id: "g" + (partySeq++), leader: from, members: [from] }; parties[p.id] = p; partyOf[from] = p.id; }
        if (p.members.length >= MAX_PARTY) return cb({ ok: false, error: "O grupo já está cheio." });
        p.members.push(me); partyOf[me] = p.id;
        partyBroadcast(p);
        cb({ ok: true });
    });

    socket.on("partyLeave", (data, cb) => {
        cb = asFn(cb);
        const me = socket.data.code;
        if (me && partyOf[me]) partyRemove(me);
        cb({ ok: true });
    });

    // XP compartilhado: quem derrota um Pokémon avisa o servidor, que repassa aos colegas do grupo
    // que estão no MESMO mapa e perto (o aparelho decide quanto cada um recebe).
    socket.on("partyXp", (data) => {
        const me = socket.data.code;
        if (!me || !partyOf[me] || !parties[partyOf[me]]) return;
        const t = Date.now(), rec = (socket.data.xpTimes || []).filter((x) => t - x < 60000);
        if (rec.length >= 40) return;
        rec.push(t); socket.data.xpTimes = rec;
        const amount = Math.max(0, Math.min(5000, parseInt(data && data.amount, 10) || 0));
        const mine = players[socket.id];
        if (!amount || !mine) return;
        for (const c of parties[partyOf[me]].members) {
            if (c === me) continue;
            const sid = online[c], q = sid && players[sid];
            if (!q || q.mapName !== mine.mapName) continue;
            const dx = (q.x || 0) - (mine.x || 0), dy = (q.y || 0) - (mine.y || 0);
            if (dx * dx + dy * dy > 3000 * 3000) continue;
            io.to(sid).emit("partyXp", { fromName: (db.accounts[me] || {}).name || "Colega", amount });
        }
    });


    // --- TORRE COOPERATIVA ---
    const allowN = (key, perMin) => {
        const t = Date.now(), k = "rl_" + key, rec = (socket.data[k] || []).filter((x) => t - x < 60000);
        if (rec.length >= perMin) { socket.data[k] = rec; return false; }
        rec.push(t); socket.data[k] = rec; return true;
    };
    const myRun = (me) => { const pid = partyOf[me]; return pid && towerRuns[pid] ? { pid, run: towerRuns[pid] } : null; };
    socket.on("partyTowerStart", (data, cb) => {
        cb = asFn(cb);
        const me = needCode(cb); if (!me) return;
        const pid = partyOf[me], p = pid && parties[pid];
        if (!p || p.members.length < 2) return cb({ ok: false, error: "Crie um grupo (2 ou mais) para a Torre cooperativa." });
        if (p.leader !== me) return cb({ ok: false, error: "Só o líder do grupo inicia a Torre cooperativa." });
        const floor = Math.max(1, Math.min(60, parseInt(data && data.floor, 10) || 1));
        const run = { floor, wave: 1, members: new Set([me]), done: new Set(), phase: "fight", firstDoneAt: 0 };
        towerRuns[pid] = run;
        const name = (db.accounts[me] || {}).name || "Líder";
        for (const c of p.members) { const sid = c !== me && online[c]; if (sid) io.to(sid).emit("towerCoopInvite", { floor, leaderCode: me, leaderName: name }); }
        cb({ ok: true, ...towerState(run) });
    });
    socket.on("partyTowerJoin", (data, cb) => {
        cb = asFn(cb);
        const me = needCode(cb); if (!me) return;
        const r = myRun(me);
        if (!r) return cb({ ok: false, error: "A Torre do grupo já terminou." });
        if (r.run.phase !== "fight") return cb({ ok: false, error: "Esse andar já foi concluído." });
        r.run.members.add(me);
        towerEmit(r.run, "towerRun", towerState(r.run));
        cb({ ok: true, ...towerState(r.run) });
    });
    socket.on("towerWaveDone", (data) => {
        const me = socket.data.code, r = me && myRun(me);
        if (!r || r.run.phase !== "fight" || !r.run.members.has(me) || (parseInt(data && data.wave, 10) || 0) !== r.run.wave) return;
        if (!r.run.done.size) r.run.firstDoneAt = Date.now();
        r.run.done.add(me);
        towerCheck(r.pid);
    });
    socket.on("towerAdvance", (data) => {
        const me = socket.data.code, r = me && myRun(me);
        if (!r || r.run.phase !== "cleared" || !r.run.members.has(me) || (parseInt(data && data.floor, 10) || 0) !== r.run.floor) return;
        r.run.floor++; r.run.wave = 1; r.run.phase = "fight"; r.run.done.clear(); r.run.firstDoneAt = 0;
        towerEmit(r.run, "towerFloorStart", towerState(r.run));
    });
    socket.on("towerLeave", () => { const me = socket.data.code; if (me) towerLeave(me); });

    // --- GUILDA ---
    const needGuild = (cb, perMin) => {
        const me = socket.data.code;
        if (!me || !db.accounts[me]) { cb({ ok: false, error: "Entre com um código de amigo (online) para usar guildas." }); return null; }
        if (!allowN("g", perMin || 40)) { cb({ ok: false, error: "Muitas ações seguidas. Aguarde um instante." }); return null; }
        return me;
    };
    const myGuild = (me) => (guildOf[me] && db.guilds[guildOf[me]]) || null;
    const canManage = (g, me) => g && g.members[me] && roleRank(g.members[me].role) >= 1;
    socket.on("guildMine", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb, 60); if (!me) return;
        const g = myGuild(me);
        cb({ ok: true, guild: g ? guildPayload(g, me) : null });
    });
    socket.on("guildList", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb); if (!me) return;
        const q = String((data && data.q) || "").toLowerCase().trim();
        const rows = Object.values(db.guilds).filter((g) => !q || g.name.toLowerCase().includes(q) || g.tag.toLowerCase() === q)
            .sort((a, b) => (b.level - a.level) || (Object.keys(b.members).length - Object.keys(a.members).length)).slice(0, 25)
            .map((g) => ({ id: g.id, name: g.name, tag: g.tag, level: g.level, count: Object.keys(g.members).length, max: guildMax(g), open: !!g.open, leaderName: (db.accounts[g.leader] || {}).name || "Treinador" }));
        cb({ ok: true, guilds: rows });
    });
    socket.on("guildCreate", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb, 10); if (!me) return;
        if (myGuild(me)) return cb({ ok: false, error: "Você já está em uma guilda." });
        const name = String((data && data.name) || "").replace(/\s+/g, " ").trim();
        const tag = String((data && data.tag) || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
        if (!GUILD_NAME_RE.test(name)) return cb({ ok: false, error: "Nome inválido (3 a 16 letras ou números)." });
        if (!GUILD_TAG_RE.test(tag)) return cb({ ok: false, error: "A sigla precisa ter 2 a 4 letras ou números." });
        if (Object.values(db.guilds).some((g) => g.name.toLowerCase() === name.toLowerCase())) return cb({ ok: false, error: "Já existe uma guilda com esse nome." });
        if (Object.values(db.guilds).some((g) => g.tag === tag)) return cb({ ok: false, error: "Essa sigla já está em uso." });
        const id = "G" + crypto.randomBytes(4).toString("hex").toUpperCase();
        const g = { id, name, tag, leader: me, open: true, motd: "", level: 1, bank: 0, created: Date.now(), members: { [me]: { role: "leader", joined: Date.now(), contrib: 0 } }, chat: [], daily: null };
        db.guilds[id] = g; guildOf[me] = id; save();
        cb({ ok: true, guild: guildPayload(g, me) });
    });
    const joinGuild = (g, me) => { g.members[me] = { role: "member", joined: Date.now(), contrib: 0 }; guildOf[me] = g.id; delete gInvites[me]; save(); guildBroadcast(g); };
    socket.on("guildJoin", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb, 20); if (!me) return;
        if (myGuild(me)) return cb({ ok: false, error: "Você já está em uma guilda." });
        const g = db.guilds[String((data && data.id) || "")];
        if (!g) return cb({ ok: false, error: "Guilda não encontrada." });
        const invited = gInvites[me] && gInvites[me].id === g.id;
        if (!g.open && !invited) return cb({ ok: false, error: "Guilda fechada: peça um convite a um oficial." });
        if (Object.keys(g.members).length >= guildMax(g)) return cb({ ok: false, error: "Guilda cheia." });
        joinGuild(g, me);
        cb({ ok: true, guild: guildPayload(g, me) });
    });
    socket.on("guildInvite", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb, 20); if (!me) return;
        const g = myGuild(me);
        if (!canManage(g, me)) return cb({ ok: false, error: "Só o líder e os oficiais convidam." });
        const target = normCode(data && data.code);
        if (!CODE_RE.test(target) || !db.accounts[target] || target === me) return cb({ ok: false, error: "Jogador inválido." });
        if (guildOf[target]) return cb({ ok: false, error: "Esse jogador já está em uma guilda." });
        if (Object.keys(g.members).length >= guildMax(g)) return cb({ ok: false, error: "Guilda cheia." });
        if (!online[target]) return cb({ ok: false, error: "Esse jogador está offline." });
        gInvites[target] = { id: g.id, at: Date.now() };
        io.to(online[target]).emit("guildInvite", { id: g.id, name: g.name, tag: g.tag, fromName: db.accounts[me].name || "Treinador" });
        cb({ ok: true, name: db.accounts[target].name || "o jogador" });
    });
    socket.on("guildLeave", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb); if (!me) return;
        if (!myGuild(me)) return cb({ ok: false, error: "Você não está em uma guilda." });
        guildDrop(me);
        cb({ ok: true });
    });
    socket.on("guildKick", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb); if (!me) return;
        const g = myGuild(me), target = normCode(data && data.code);
        if (!canManage(g, me) || !g.members[target] || target === me) return cb({ ok: false, error: "Não foi possível expulsar." });
        if (roleRank(g.members[target].role) >= roleRank(g.members[me].role)) return cb({ ok: false, error: "Você só expulsa quem tem cargo menor que o seu." });
        guildDrop(target);
        const sid = online[target]; if (sid) io.to(sid).emit("guildUpdate", { guild: null, kicked: g.name });
        cb({ ok: true });
    });
    socket.on("guildRole", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb); if (!me) return;
        const g = myGuild(me), target = normCode(data && data.code), role = data && data.role;
        if (!g || g.leader !== me || !g.members[target] || target === me) return cb({ ok: false, error: "Só o líder muda cargos." });
        if (role === "leader") { g.members[me].role = "officer"; g.members[target].role = "leader"; g.leader = target; }
        else if (role === "officer" || role === "member") g.members[target].role = role;
        else return cb({ ok: false, error: "Cargo inválido." });
        save(); guildBroadcast(g);
        cb({ ok: true });
    });
    socket.on("guildSet", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb); if (!me) return;
        const g = myGuild(me);
        if (!canManage(g, me)) return cb({ ok: false, error: "Só o líder e os oficiais editam a guilda." });
        if (data && typeof data.motd === "string") g.motd = data.motd.replace(/[\u0000-\u001f<>]/g, "").trim().slice(0, 120);
        if (data && typeof data.open === "boolean") g.open = data.open;
        save(); guildBroadcast(g);
        cb({ ok: true });
    });
    socket.on("guildDonate", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb, 20); if (!me) return;
        const g = myGuild(me), amount = Math.max(0, Math.min(1000000, parseInt(data && data.amount, 10) || 0));
        if (!g || !amount) return cb({ ok: false, error: "Valor inválido." });
        g.bank += amount; g.members[me].contrib = (g.members[me].contrib || 0) + amount;
        save(); guildBroadcast(g);
        cb({ ok: true, guild: guildPayload(g, me) });
    });
    socket.on("guildUpgrade", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb, 10); if (!me) return;
        const g = myGuild(me);
        if (!canManage(g, me)) return cb({ ok: false, error: "Só o líder e os oficiais melhoram a guilda." });
        if (g.level >= GUILD_MAX_LEVEL) return cb({ ok: false, error: "A guilda já está no nível máximo." });
        const cost = guildUpCost(g);
        if (g.bank < cost) return cb({ ok: false, error: "O banco precisa de " + cost + " de ouro." });
        g.bank -= cost; g.level++;
        save(); guildBroadcast(g);
        cb({ ok: true, guild: guildPayload(g, me) });
    });
    socket.on("guildKills", (data) => {
        const me = socket.data.code, g = me && myGuild(me);
        if (!g || !allowN("gk", 30)) return;
        const n = Math.max(0, Math.min(50, parseInt(data && data.n, 10) || 0));
        if (!n) return;
        const d = guildDaily(g);
        d.kills += n; g.members[me].contrib = (g.members[me].contrib || 0) + n;
        save();
        if (d.kills - n < guildGoal(g) && d.kills >= guildGoal(g)) guildBroadcast(g);      // meta batida: avisa a guilda
        else { const sid = online[me]; if (sid) io.to(sid).emit("guildUpdate", { guild: guildPayload(g, me) }); }
    });
    socket.on("guildClaim", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb, 10); if (!me) return;
        const g = myGuild(me), d = g && guildDaily(g);
        if (!g) return cb({ ok: false, error: "Você não está em uma guilda." });
        if (d.kills < guildGoal(g)) return cb({ ok: false, error: "A meta de hoje ainda não foi batida." });
        if (d.claimed[me]) return cb({ ok: false, error: "Você já pegou o prêmio de hoje." });
        d.claimed[me] = true; save();
        cb({ ok: true, gold: 500 + 100 * g.level, guild: guildPayload(g, me) });
    });
    socket.on("guildChat", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb, 20); if (!me) return;
        const g = myGuild(me), text = String((data && data.text) || "").replace(/[\u0000-\u001f<>]/g, "").trim().slice(0, 120);
        if (!g || !text) return cb({ ok: false });
        const msg = { c: me, n: (db.accounts[me] || {}).name || "Treinador", t: text, at: Date.now() };
        g.chat.push(msg); if (g.chat.length > 50) g.chat.shift();
        save();
        for (const c of Object.keys(g.members)) { const sid = online[c]; if (sid) io.to(sid).emit("guildChat", msg); }
        cb({ ok: true });
    });
    socket.on("guildChatHistory", (data, cb) => {
        cb = asFn(cb);
        const me = needGuild(cb, 30); if (!me) return;
        const g = myGuild(me);
        cb({ ok: true, chat: g ? g.chat.slice(-40) : [] });
    });


    // --- CHEFE MUNDIAL ---
    const wbView = (r, me, isPrev) => {
        const rank = wbRanking(r), mine = r.dmg[me] || 0, idx = rank.findIndex((x) => x.code === me);
        return {
            week: r.week, name: r.name, level: r.level, hp: r.hp, maxHp: r.maxHp, defeated: r.defeated, daysLeft: isPrev ? 0 : wbDaysLeft(),
            mine, rank: idx + 1, claimed: !!r.claimed[me], minDmg: WB_MIN_DMG, participants: rank.length,
            canClaim: !r.claimed[me] && mine >= WB_MIN_DMG && (isPrev || r.defeated), prize: mine >= WB_MIN_DMG ? wbPrize(r, me) : null,
            top: rank.slice(0, 10).map((x) => ({ name: (db.accounts[x.code] || {}).name || "Treinador", dmg: x.dmg, me: x.code === me })),
        };
    };
    socket.on("bossInfo", (data, cb) => {
        cb = asFn(cb);
        const me = socket.data.code;
        if (!me || !db.accounts[me]) return cb({ ok: false, error: "Entre com um código de amigo (online) para enfrentar o chefe mundial." });
        if (!allowN("bi", 30)) return cb({ ok: false, error: "Muitas ações seguidas. Aguarde um instante." });
        const cur = wbEnsure(), prev = db.wboss.prev;
        const pv = prev && !prev.claimed[me] && (prev.dmg[me] || 0) >= WB_MIN_DMG ? wbView(prev, me, true) : null;
        cb({ ok: true, cur: wbView(cur, me, false), prev: pv });
    });
    socket.on("bossHit", (data, cb) => {
        cb = asFn(cb);
        const me = socket.data.code;
        if (!me || !db.accounts[me]) return cb({ ok: false });
        if (!allowN("bh", 24)) return cb({ ok: false, error: "slow" });
        const r = wbEnsure();
        const dmg = Math.max(0, Math.min(WB_MAX_HIT, parseInt(data && data.dmg, 10) || 0));
        if (!dmg || r.defeated) return cb({ ok: true, hp: r.hp, maxHp: r.maxHp, defeated: r.defeated, mine: r.dmg[me] || 0 });
        const real = Math.min(dmg, r.hp);
        r.hp -= real;
        r.dmg[me] = (r.dmg[me] || 0) + real;
        if (r.hp <= 0) {
            r.hp = 0; r.defeated = true;
            io.emit("bossDefeated", { name: r.name, week: r.week });
        }
        save();
        cb({ ok: true, hp: r.hp, maxHp: r.maxHp, defeated: r.defeated, mine: r.dmg[me] });
    });
    socket.on("bossClaim", (data, cb) => {
        cb = asFn(cb);
        const me = socket.data.code;
        if (!me || !db.accounts[me]) return cb({ ok: false, error: "Entre com um código de amigo." });
        if (!allowN("bc", 10)) return cb({ ok: false, error: "Muitas ações seguidas." });
        const cur = wbEnsure(), week = parseInt(data && data.week, 10);
        const r = cur.week === week ? cur : db.wboss.prev && db.wboss.prev.week === week ? db.wboss.prev : null;
        if (!r) return cb({ ok: false, error: "Esse chefe já passou." });
        if (r.claimed[me]) return cb({ ok: false, error: "Você já pegou esse prêmio." });
        if ((r.dmg[me] || 0) < WB_MIN_DMG) return cb({ ok: false, error: "Cause pelo menos " + WB_MIN_DMG + " de dano para ter o prêmio." });
        if (r === cur && !r.defeated) return cb({ ok: false, error: "O prêmio sai quando o chefe cair ou a semana acabar." });
        const prize = wbPrize(r, me);
        r.claimed[me] = true; save();
        cb({ ok: true, ...prize, defeated: r.defeated });
    });

    // --- CARTEIRA / PIX ---
    const walletEvent = (name, fn) => socket.on(name, async (data, cb) => {
        cb = asFn(cb);
        try {
            if (!wallet) return cb({ ok: false, error: "Depósitos ainda não estão ativos neste servidor." });
            const au = socket.data.walletAuth;
            if (!au) return cb({ ok: false, error: "Sem identidade online. Reabra o jogo conectado." });
            const t = Date.now(), recent = (socket.data.wTimes || []).filter((x) => t - x < 60000);
            if (recent.length >= 40) return cb({ ok: false, error: "Muitas requisições. Aguarde um instante." });
            recent.push(t); socket.data.wTimes = recent;
            if (!(await wallet.store.auth(au.code, au.hash))) return cb({ ok: false, error: "A carteira desta conta pertence a outro aparelho." });
            cb(await fn(au.code, data || {}));
        } catch (e) { console.error("[carteira]", name, e.message); cb({ ok: false, error: "Erro no servidor." }); }
    });
    walletEvent("walletGet", (code) => wallet.summary(code));
    walletEvent("pixCreate", (code, d) => wallet.createPix(code, d.points));
    walletEvent("pixCheck", (code, d) => wallet.checkPix(code, d.id));
    walletEvent("walletSpend", (code, d) => wallet.spend(code, d.points, d.item));

    // --- ARENA: ranking global (pontos reportados pelo aparelho; o servidor só limita e ordena) ---
    socket.on("arenaScore", (data, cb) => {
        cb = asFn(cb);
        const me = socket.data.code;
        if (!me || !db.accounts[me]) return cb({ ok: false });
        if (!allow(socket)) return cb({ ok: false, error: "Muitas requisições." });
        const acc = db.accounts[me];
        const rp = Math.max(0, Math.min(99999, parseInt(data && data.rp, 10) || 0));
        // limite de plausibilidade: no máximo +60 pontos por envio em relação ao último valor aceito
        const prev = (acc.arena && acc.arena.rp) || 0;
        acc.arena = {
            rp: Math.min(rp, prev + 60),
            wins: Math.max(0, parseInt(data && data.wins, 10) || 0),
            losses: Math.max(0, parseInt(data && data.losses, 10) || 0),
            power: Math.max(0, Math.min(999999, parseInt(data && data.power, 10) || 0)),
            at: Date.now()
        };
        save();
        cb({ ok: true, rp: acc.arena.rp });
    });

    socket.on("arenaTop", (data, cb) => {
        cb = asFn(cb);
        const me = socket.data.code;
        const rows = Object.keys(db.accounts)
            .filter((c) => db.accounts[c].arena && db.accounts[c].arena.rp > 0)
            .map((c) => ({ code: c, name: db.accounts[c].name, ...db.accounts[c].arena }))
            .sort((a, b) => b.rp - a.rp || b.wins - a.wins);
        const idx = me ? rows.findIndex((r) => r.code === me) : -1;
        cb({
            ok: true,
            total: rows.length,
            myRank: idx >= 0 ? idx + 1 : 0,
            top: rows.slice(0, 50).map((r, i) => ({ rank: i + 1, name: r.name, rp: r.rp, wins: r.wins, losses: r.losses, power: r.power, me: r.code === me }))
        });
    });

    // --- SISTEMA DE CO-OP NA TORRE ---
    socket.on("inviteTower", (data) => {
        const targetId = data.targetId;
        if (targetId) {
            io.to(targetId).emit("towerInvitation", {
                fromId: socket.id,
                fromName: players[socket.id] ? players[socket.id].name : "Treinador",
                floor: data.floor || 1
            });
        }
    });

    socket.on("acceptTower", (data) => {
        const hostId = data.hostId;
        if (hostId) {
            io.to(hostId).emit("towerAccepted", {
                friendId: socket.id,
                friendName: players[socket.id] ? players[socket.id].name : "Treinador"
            });
        }
    });

    socket.on("disconnect", () => {
        console.log(`[-] Jogador desconectado: ${socket.id}`);
        const code = socket.data.code;
        if (code && online[code] === socket.id) {
            delete online[code];
            towerLeave(code);
            if (partyOf[code]) partyOff[code] = Date.now();      // fica no grupo por até 10 min (queda de sinal)
            if (db.accounts[code]) { db.accounts[code].lastSeen = Date.now(); save(); }
        }
        delete players[socket.id];
        io.emit("playerLeft", socket.id);
    });
});

server.listen(PORT, () => {
    console.log(`Servidor rodando na porta ${PORT}`);
});

module.exports = { io, db };
