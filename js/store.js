// Progress, decks and settings in localStorage. Card ids are the same as in the mod,
// so progress can be synced with StudyCraft later.

const KEY = "studycraft-pocket-v1";

// Leitner boxes: how long until a card is due again after a right answer.
const MIN = 60 * 1000, DAY = 24 * 60 * MIN;
export const INTERVALS = [0, 10 * MIN, DAY, 3 * DAY, 7 * DAY, 21 * DAY];

function blank() {
  return { progress: {}, decks: {}, xp: 0, streak: 0, lastDay: "", background: "", disabled: [] };
}

export function load() {
  try {
    return { ...blank(), ...JSON.parse(localStorage.getItem(KEY) || "{}") };
  } catch {
    return blank();
  }
}

export function save(state) {
  try {
    localStorage.setItem(KEY, JSON.stringify(state));
    return true;
  } catch {
    return false;
  }
}

export function cardState(state, id) {
  return state.progress[id] || { box: 0, due: 0, seen: 0, right: 0 };
}

export function record(state, id, correct) {
  const s = cardState(state, id);
  s.seen++;
  if (correct) {
    s.right++;
    s.box = Math.min(s.box + 1, INTERVALS.length - 1);
  } else {
    s.box = Math.max(0, s.box - 2);
  }
  s.due = Date.now() + (correct ? INTERVALS[s.box] : MIN);
  state.progress[id] = s;
}

const today = () => new Date().toISOString().slice(0, 10);

export function touchStreak(state) {
  const t = today();
  if (state.lastDay === t) return;
  const y = new Date(Date.now() - 24 * 60 * MIN).toISOString().slice(0, 10);
  state.streak = state.lastDay === y ? state.streak + 1 : 1;
  state.lastDay = t;
}

// Due cards first (most overdue first), then new cards, then whatever comes due soonest.
export function pickSession(state, cards, size, newLimit = 5) {
  const now = Date.now();
  const withState = cards.map(c => ({ c, s: state.progress[c.id] }));
  const due = withState.filter(x => x.s && x.s.due <= now).sort((a, b) => a.s.due - b.s.due);
  const fresh = withState.filter(x => !x.s).slice(0, newLimit);
  const later = withState.filter(x => x.s && x.s.due > now).sort((a, b) => a.s.due - b.s.due);
  return [...due, ...fresh, ...later].slice(0, size).map(x => x.c);
}
