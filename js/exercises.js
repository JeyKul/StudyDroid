// Builds tap/speak exercises from ordinary StudyCraft cards. No AI involved:
// every exercise has exactly one checkable solution taken from the card.

import { plain } from "./deck.js";

const shuffle = a => {
  const r = a.slice();
  for (let i = r.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [r[i], r[j]] = [r[j], r[i]];
  }
  return r;
};

// ä→ae etc. so "Integritaet" from speech still matches "Integrität".
export function fold(s) {
  return plain(s.replace(/ä/gi, "ae").replace(/ö/gi, "oe").replace(/ü/gi, "ue").replace(/ß/g, "ss"))
    .replace(/[^\p{L}\p{N} ]+/gu, " ").replace(/\s+/g, " ").trim();
}

function allSynonyms(card) {
  return new Set(card.keys.flat().map(fold));
}

// Wrong options: card's own distractors and misconceptions first, then key terms of other cards.
function distractorPool(card, deck, exclude) {
  const own = [...card.distractors, ...card.wrong.map(w => w[0])];
  const others = shuffle(deck.filter(c => c.id !== card.id)).map(c => c.keys[0][0]);
  const seen = new Set(exclude);
  const out = [];
  for (const t of [...shuffle(own), ...others]) {
    const f = fold(t);
    if (!f || seen.has(f)) continue;
    seen.add(f);
    out.push(t);
  }
  return out;
}

// Finds a key term that appears literally in the answer, to blank it out.
function findGap(card) {
  if (card.gap) {
    const m = card.gap.match(/^(.*)\{(.+?)\}(.*)$/);
    if (m) return { before: m[1], word: m[2], after: m[3] };
  }
  const groups = shuffle(card.keys);
  for (const g of groups) {
    for (const syn of g) {
      const esc = syn.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
      const re = new RegExp(`(^|[^\\p{L}])(${esc}[\\p{L}-]*)`, "iu");
      const m = card.answer.match(re);
      if (m) {
        const start = m.index + m[1].length;
        const word = m[2];
        return { before: card.answer.slice(0, start), word, after: card.answer.slice(start + word.length) };
      }
    }
  }
  return null;
}

function gapExercise(card, deck) {
  const gap = findGap(card);
  if (!gap) return null;
  const wrong = distractorPool(card, deck, [...allSynonyms(card), fold(gap.word)]).slice(0, 3);
  if (wrong.length < 2) return null;
  return { type: "gap", card, ...gap, options: shuffle([gap.word, ...wrong]) };
}

function chooseAnswerExercise(card, deck) {
  const others = shuffle(deck.filter(c => c.id !== card.id && c.answer !== card.answer)).slice(0, 3);
  if (others.length < 2) return null;
  return { type: "choose", card, correct: card.answer, options: shuffle([card.answer, ...others.map(c => c.answer)]) };
}

function pickTermsExercise(card, deck) {
  const right = card.keys.slice(0, 4).map(g => g[0]);
  const wrong = distractorPool(card, deck, allSynonyms(card)).slice(0, Math.max(2, 6 - right.length));
  if (wrong.length < 2) return null;
  return { type: "terms", card, right, options: shuffle([...right, ...wrong]) };
}

function orderExercise(card) {
  const words = card.answer.split(/\s+/).filter(Boolean);
  if (words.length < 3 || words.length > 12) return null;
  let tiles = shuffle(words.map((w, i) => ({ w, i })));
  if (tiles.every((t, i) => t.i === i)) tiles = tiles.reverse();
  return { type: "order", card, words, tiles };
}

function speakExercise(card) {
  return { type: "speak", card };
}

// Easier exercises for new cards, harder ones once the card has climbed a few boxes.
export function makeExercise(card, deck, box, canSpeak) {
  const tiers = [
    [chooseAnswerExercise, gapExercise],
    [gapExercise, pickTermsExercise, chooseAnswerExercise],
    [pickTermsExercise, gapExercise, orderExercise],
    [orderExercise, pickTermsExercise, ...(canSpeak ? [speakExercise] : [])],
  ];
  const tier = tiers[Math.min(box, tiers.length - 1)];
  for (const make of shuffle(tier)) {
    const ex = make(card, deck);
    if (ex) return ex;
  }
  return chooseAnswerExercise(card, deck) || speakExercise(card);
}

// Speech/typing check: every key group needs one synonym somewhere in what was said.
export function checkKeys(card, text) {
  const said = " " + fold(text) + " ";
  const hits = card.keys.map(g => g.some(s => said.includes(" " + fold(s))));
  return { hits, all: hits.every(Boolean) };
}
