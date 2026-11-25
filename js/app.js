import { parseDeck } from "./deck.js";
import { makeExercise, checkKeys } from "./exercises.js";
import * as store from "./store.js";

const SESSION_SIZE = 10;
const BUNDLED = ["decks/ap1-fisi.md"];

const T = {
  de: {
    start: "Los geht's", cards: "Karten", due: "fällig", streak: "Tage in Folge", xp: "XP",
    decks: "Decks", import: "Deck importieren (.md)", background: "Hintergrundbild wählen",
    removeBg: "Hintergrund entfernen", settings: "Einstellungen", back: "Zurück",
    check: "Prüfen", next: "Weiter", done: "Fertig!", again: "Noch eine Runde", home: "Start",
    right: "Richtig!", wrong: "Nicht ganz.", answer: "Lösung", gapHint: "Tippe das fehlende Wort.",
    chooseHint: "Welche Antwort stimmt?", termsHint: "Tippe alle Begriffe, die in die Antwort gehören.",
    orderHint: "Tippe die Wörter in der richtigen Reihenfolge.", speakHint: "Sag oder schreib die Antwort.",
    hold: "Halten und sprechen", listening: "Ich höre zu…", type: "…oder hier tippen", reset: "Zurücksetzen",
    result: (r, n) => `${r} von ${n} richtig`, problems: "Probleme im Deck", noCards: "Keine Karten aktiv.",
    removeDeck: "Entfernen", saveFail: "Speichern fehlgeschlagen (Speicher voll?)", missing: "Fehlt noch:",
  },
  en: {
    start: "Start", cards: "cards", due: "due", streak: "day streak", xp: "XP",
    decks: "Decks", import: "Import deck (.md)", background: "Choose background image",
    removeBg: "Remove background", settings: "Settings", back: "Back",
    check: "Check", next: "Next", done: "Done!", again: "Another round", home: "Home",
    right: "Correct!", wrong: "Not quite.", answer: "Answer", gapHint: "Tap the missing word.",
    chooseHint: "Which answer is right?", termsHint: "Tap every term that belongs in the answer.",
    orderHint: "Tap the words in the right order.", speakHint: "Say or type the answer.",
    hold: "Hold and speak", listening: "Listening…", type: "…or type here", reset: "Reset",
    result: (r, n) => `${r} of ${n} correct`, problems: "Problems in deck", noCards: "No cards enabled.",
    removeDeck: "Remove", saveFail: "Saving failed (storage full?)", missing: "Still missing:",
  },
};
const t = T[(navigator.language || "de").slice(0, 2)] || T.en;

const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
const $ = sel => document.querySelector(sel);
const app = $("#app");
let state = store.load();
let decks = [];

const el = (tag, attrs = {}, ...kids) => {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === "class") e.className = v;
    else if (k.startsWith("on")) e.addEventListener(k.slice(2), v);
    else e.setAttribute(k, v);
  }
  for (const k of kids.flat()) if (k != null) e.append(k);
  return e;
};

function persist() {
  if (!store.save(state)) toast(t.saveFail);
}

function toast(msg) {
  const n = el("div", { class: "toast" }, msg);
  document.body.append(n);
  setTimeout(() => n.remove(), 2500);
}

function applyBackground() {
  document.body.style.backgroundImage = state.background ? `url(${state.background})` : "";
  document.body.classList.toggle("has-bg", !!state.background);
}

async function loadDecks() {
  decks = [];
  for (const path of BUNDLED) {
    try {
      const res = await fetch(path);
      if (res.ok) decks.push({ ...parseDeck(path.split("/").pop(), await res.text()), file: path, bundled: true });
    } catch { /* offline and not cached yet */ }
  }
  for (const [file, text] of Object.entries(state.decks)) decks.push({ ...parseDeck(file, text), file, bundled: false });
}

const activeCards = () => decks.filter(d => !state.disabled.includes(d.file)).flatMap(d => d.cards);

// ---------- Home ----------

function home() {
  const cards = activeCards();
  const now = Date.now();
  const due = cards.filter(c => !state.progress[c.id] || state.progress[c.id].due <= now).length;
  app.replaceChildren(
    el("div", { class: "box home" },
      el("h1", {}, "StudyDroid"),
      el("div", { class: "stats" },
        stat(state.streak, t.streak), stat(due, t.due), stat(state.xp, t.xp)),
      el("button", { class: "big primary", onclick: () => cards.length ? startSession() : toast(t.noCards) }, t.start),
      el("button", { class: "link", onclick: settings }, t.settings),
    ),
  );
}

const stat = (n, label) => el("div", { class: "stat" }, el("b", {}, String(n)), el("span", {}, label));

// ---------- Settings ----------

function settings() {
  const fileInput = el("input", { type: "file", accept: ".md,text/markdown,text/plain", multiple: "", hidden: "" });
  fileInput.addEventListener("change", async () => {
    for (const f of fileInput.files) state.decks[f.name] = await f.text();
    persist();
    await loadDecks();
    settings();
  });
  const bgInput = el("input", { type: "file", accept: "image/*", hidden: "" });
  bgInput.addEventListener("change", async () => {
    if (!bgInput.files[0]) return;
    state.background = await shrinkImage(bgInput.files[0]);
    persist();
    applyBackground();
  });

  const deckRows = decks.map(d => {
    const on = !state.disabled.includes(d.file);
    return el("div", { class: "deck" },
      el("label", {},
        el("input", { type: "checkbox", ...(on ? { checked: "" } : {}), onchange: e => {
          state.disabled = e.target.checked ? state.disabled.filter(f => f !== d.file) : [...state.disabled, d.file];
          persist();
        } }),
        ` ${d.name} (${d.cards.length} ${t.cards})`),
      d.bundled ? null : el("button", { class: "small", onclick: async () => {
        delete state.decks[d.file];
        persist();
        await loadDecks();
        settings();
      } }, t.removeDeck),
      d.problems.length ? el("details", {}, el("summary", {}, `${t.problems}: ${d.problems.length}`),
        el("ul", {}, d.problems.map(p => el("li", {}, p)))) : null,
    );
  });

  app.replaceChildren(
    el("div", { class: "box" },
      el("h2", {}, t.decks),
      deckRows,
      fileInput,
      el("button", { onclick: () => fileInput.click() }, t.import),
      bgInput,
      el("button", { onclick: () => bgInput.click() }, t.background),
      state.background ? el("button", { onclick: () => { state.background = ""; persist(); applyBackground(); settings(); } }, t.removeBg) : null,
      el("button", { class: "link", onclick: home }, t.back),
    ),
  );
}

// Downscale so the picture fits in localStorage.
function shrinkImage(file) {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => {
      const scale = Math.min(1, 1280 / Math.max(img.width, img.height));
      const c = document.createElement("canvas");
      c.width = Math.round(img.width * scale);
      c.height = Math.round(img.height * scale);
      c.getContext("2d").drawImage(img, 0, 0, c.width, c.height);
      URL.revokeObjectURL(img.src);
      resolve(c.toDataURL("image/jpeg", 0.8));
    };
    img.onerror = reject;
    img.src = URL.createObjectURL(file);
  });
}

// ---------- Session ----------

let session = null;

function startSession() {
  const cards = activeCards();
  session = { queue: store.pickSession(state, cards, SESSION_SIZE), pool: cards, index: 0, right: 0 };
  showExercise();
}

function showExercise() {
  if (session.index >= session.queue.length) return finish();
  const card = session.queue[session.index];
  const ex = makeExercise(card, session.pool, store.cardState(state, card.id).box, !!SpeechRec);
  const progress = el("div", { class: "bar" }, el("div", { style: `width:${(session.index / session.queue.length) * 100}%` }));
  const body = el("div", { class: "exercise" });
  app.replaceChildren(el("div", { class: "box" }, progress, el("p", { class: "question" }, card.question), body));
  ({ gap, choose, terms, order, speak })[ex.type](ex, body);
}

function answered(card, correct, body, detail) {
  store.record(state, card.id, correct);
  if (correct) {
    session.right++;
    state.xp += 10;
  }
  persist();
  if (navigator.vibrate) navigator.vibrate(correct ? 30 : [60, 40, 60]);
  body.querySelectorAll("button").forEach(b => (b.disabled = true));
  body.append(
    el("div", { class: `feedback ${correct ? "ok" : "bad"}` },
      el("b", {}, correct ? t.right : t.wrong),
      detail,
      el("p", {}, el("small", {}, `${t.answer}: `), card.answer),
      el("button", { class: "big primary", onclick: () => { session.index++; showExercise(); } }, t.next),
    ),
  );
  body.lastChild.scrollIntoView({ behavior: "smooth", block: "nearest" });
}

function optionButtons(options, onPick) {
  return el("div", { class: "options" },
    options.map(o => el("button", { class: "option", onclick: e => onPick(o, e.currentTarget) }, o)));
}

function gap(ex, body) {
  const slot = el("span", { class: "slot" }, "____");
  body.append(
    el("p", { class: "hint" }, t.gapHint),
    el("p", { class: "sentence" }, ex.before, slot, ex.after),
    optionButtons(ex.options, (o, btn) => {
      const ok = o === ex.word;
      slot.textContent = ex.word;
      slot.classList.add(ok ? "ok" : "bad");
      btn.classList.add(ok ? "ok" : "bad");
      answered(ex.card, ok, body);
    }),
  );
}

function choose(ex, body) {
  body.append(
    el("p", { class: "hint" }, t.chooseHint),
    optionButtons(ex.options, (o, btn) => {
      const ok = o === ex.correct;
      btn.classList.add(ok ? "ok" : "bad");
      answered(ex.card, ok, body);
    }),
  );
}

function terms(ex, body) {
  const picked = new Set();
  const opts = el("div", { class: "options chips" }, ex.options.map(o => el("button", {
    class: "option chip",
    onclick: e => {
      picked.has(o) ? picked.delete(o) : picked.add(o);
      e.currentTarget.classList.toggle("picked");
    },
  }, o)));
  const check = el("button", { class: "big primary", onclick: () => {
    check.remove();
    const right = new Set(ex.right);
    opts.querySelectorAll("button").forEach(b => {
      const o = b.textContent;
      if (right.has(o)) b.classList.add(picked.has(o) ? "ok" : "missed");
      else if (picked.has(o)) b.classList.add("bad");
    });
    const ok = picked.size === right.size && [...picked].every(p => right.has(p));
    answered(ex.card, ok, body);
  } }, t.check);
  body.append(el("p", { class: "hint" }, t.termsHint), opts, check);
}

function order(ex, body) {
  const built = [];
  const line = el("div", { class: "built" });
  const tiles = el("div", { class: "options chips" });
  const render = () => {
    line.replaceChildren(...built.map((tile, i) => el("button", { class: "chip picked", onclick: () => { built.splice(i, 1); render(); } }, tile.w)));
    tiles.replaceChildren(...ex.tiles.map(tile => el("button", {
      class: "chip", ...(built.includes(tile) ? { disabled: "" } : {}),
      onclick: () => { built.push(tile); render(); if (built.length === ex.tiles.length) check(); },
    }, tile.w)));
  };
  // Compare words, not tile identity, so two equal words in either order both count.
  const check = () => {
    const ok = built.every((tile, i) => tile.w === ex.words[i]);
    line.classList.add(ok ? "ok" : "bad");
    answered(ex.card, ok, body);
    line.querySelectorAll("button").forEach(b => (b.disabled = true));
  };
  render();
  body.append(el("p", { class: "hint" }, t.orderHint), line, tiles);
}

function speak(ex, body) {
  const input = el("textarea", { rows: "3", placeholder: t.type });
  const buttons = [];
  if (SpeechRec) {
    const mic = el("button", { class: "big mic" }, "🎤 " + t.hold);
    let rec = null;
    const stop = () => { if (rec) rec.stop(); };
    mic.addEventListener("pointerdown", e => {
      e.preventDefault();
      rec = new SpeechRec();
      rec.lang = { de: "de-DE", en: "en-US", pl: "pl-PL", sh: "hr-HR" }[ex.card.lang] || "de-DE";
      rec.interimResults = true;
      rec.continuous = true;
      const before = input.value ? input.value + " " : "";
      rec.onresult = r => { input.value = before + [...r.results].map(x => x[0].transcript).join(" "); };
      rec.onend = () => { mic.classList.remove("on"); mic.textContent = "🎤 " + t.hold; rec = null; };
      rec.onerror = () => {};
      rec.start();
      mic.classList.add("on");
      mic.textContent = t.listening;
    });
    mic.addEventListener("pointerup", stop);
    mic.addEventListener("pointerleave", stop);
    mic.addEventListener("contextmenu", e => e.preventDefault());
    buttons.push(mic);
  }
  const check = el("button", { class: "big primary", onclick: () => {
    const { hits, all } = checkKeys(ex.card, input.value);
    input.disabled = true;
    const missing = ex.card.keys.filter((_, i) => !hits[i]).map(g => g[0]);
    answered(ex.card, all, body, missing.length ? el("p", {}, `${t.missing} ${missing.join(", ")}`) : null);
  } }, t.check);
  body.append(el("p", { class: "hint" }, t.speakHint), ...buttons, input, check);
}

function finish() {
  store.touchStreak(state);
  persist();
  app.replaceChildren(
    el("div", { class: "box home" },
      el("h1", {}, t.done),
      el("p", { class: "big-text" }, t.result(session.right, session.queue.length)),
      el("div", { class: "stats" }, stat(state.streak, t.streak), stat(state.xp, t.xp)),
      el("button", { class: "big primary", onclick: startSession }, t.again),
      el("button", { class: "link", onclick: home }, t.home),
    ),
  );
}

// ---------- Boot ----------

applyBackground();
await loadDecks();
home();
if ("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js").catch(() => {});
