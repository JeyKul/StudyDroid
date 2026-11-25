// Parser for the StudyCraft Markdown deck format (same format as the Minecraft mod,
// see DeckParser.java in JeyKul/studycraft). Broken cards are skipped and reported,
// never thrown, so one typo doesn't take down the whole deck.
//
// Optional fields only used by Pocket (the mod reports them as unknown until it learns them):
//   gap: Ping sendet {ICMP}-Echo-Requests.   sentence with the gap word in {braces}
//   distractors: TCP, UDP, ARP              wrong options for tap exercises

const CARD_FIELDS = new Set(["id", "answer", "keys", "wrong", "source", "image", "imagehint", "gap", "distractors"]);
const NOTES_TITLES = new Set(["notizen", "notes", "notatki", "biljeske", "beleske", "zabiljeske"]);

function splitField(line) {
  const colon = line.indexOf(":");
  if (colon <= 0) return null;
  const name = line.slice(0, colon).trim().toLowerCase();
  if (!/^[a-z]+$/.test(name)) return null;
  return [name, line.slice(colon + 1).trim()];
}

function plain(s) {
  return s.normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase().trim();
}

export function parseDeck(fileName, text) {
  const lines = text.split(/\r?\n/);
  const cards = [];
  const problems = [];
  let deckName = fileName.replace(/\.md$/, "");
  let lang = "de";
  let i = 0;

  if (lines.length && lines[0].trim() === "---") {
    let end = -1;
    for (let j = 1; j < lines.length; j++) {
      if (lines[j].trim() === "---") { end = j; break; }
      const kv = splitField(lines[j]);
      if (kv && kv[0] === "deck" && kv[1]) deckName = kv[1];
      if (kv && kv[0] === "lang" && kv[1]) lang = kv[1].toLowerCase();
    }
    if (end < 0) problems.push(`${fileName}:1: front matter not closed with ---`);
    else i = end + 1;
  }

  let inNotes = false;
  let cur = null;
  let list = null;

  const finish = () => {
    if (!cur) return;
    const missing = [];
    if (!cur.id) missing.push("id");
    if (!cur.answer) missing.push("answer");
    if (!cur.keys.length) missing.push("keys");
    if (missing.length) problems.push(`${fileName}:${cur.line}: card skipped, missing ${missing.join(", ")}`);
    else cards.push({ ...cur, deck: deckName, lang });
    cur = null;
  };

  for (; i < lines.length; i++) {
    const raw = lines[i];
    const line = raw.trim();
    const no = i + 1;

    if (line.startsWith("# ")) {
      finish();
      inNotes = NOTES_TITLES.has(plain(line.slice(2)));
      list = null;
      continue;
    }
    if (inNotes) continue;
    if (line.startsWith("## ")) {
      finish();
      cur = { question: line.slice(3).trim(), line: no, id: "", answer: "", keys: [], wrong: [], distractors: [], gap: "", source: "" };
      list = null;
      continue;
    }
    if (!line) continue;
    if (!cur) {
      const kv = splitField(line);
      if (kv && CARD_FIELDS.has(kv[0])) problems.push(`${fileName}:${no}: field "${kv[0]}" outside a card (missing "## question"?)`);
      continue;
    }
    if (line.startsWith("- ") && list) {
      const concept = line.slice(2).split("|").map(s => s.trim()).filter(Boolean);
      if (!concept.length) problems.push(`${fileName}:${no}: empty list item`);
      else cur[list].push(concept);
      continue;
    }
    const kv = splitField(line);
    if (!kv) { problems.push(`${fileName}:${no}: not understood: ${line}`); continue; }
    list = null;
    const [k, v] = kv;
    switch (k) {
      case "id": cur.id = v; break;
      case "answer": cur.answer = v; break;
      case "gap": cur.gap = v; break;
      case "source": cur.source = v.replace(/^"(.*)"$/, "$1"); break;
      case "distractors": cur.distractors = v.split(",").map(s => s.trim()).filter(Boolean); break;
      case "keys": case "wrong": list = k; break;
      case "image": case "imagehint": break;
      default: problems.push(`${fileName}:${no}: unknown field "${k}"`);
    }
  }
  finish();
  return { name: deckName, lang, cards, problems };
}

export { plain };
