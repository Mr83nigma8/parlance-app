/**
 * Replaces names, handles, email addresses, phone numbers and links with
 * placeholders such as [[PERSON_1]] before text goes to an AI model, and puts
 * them back in the model's answer. Use one Masker per request, so the same value
 * always gets the same placeholder.
 */
export type PlaceholderKind = "PERSON" | "HANDLE" | "EMAIL" | "PHONE" | "LINK";

const PLACEHOLDER = /\[\[\s*(PERSON|HANDLE|EMAIL|PHONE|LINK)_(\d+)\s*\]\]/giu;
const ANY_PLACEHOLDER = /\[\[\s*(?:PERSON|HANDLE|EMAIL|PHONE|LINK)_\d+\s*\]\]/iu;

const EMAIL = /[\p{L}\p{N}._%+-]+@[\p{L}\p{N}.-]+\.\p{L}{2,}/gu;
const LINK = /\b(?:https?:\/\/|www\.)[^\s<>"]+/giu;
const HANDLE = /(?<![\p{L}\p{N}_@.])@[\p{L}\p{N}_.]{2,30}/gu;
const PHONE = /(?<!\p{N})(?:\+?\d|\(\d)[\d\s().-]{6,}\d(?!\p{N})/gu;

// Name parts that are also everyday words are only matched with the capital
// letters given, so "I will" stays intact for someone named Will.
const COMMON_WORDS = new Set([
  "amber", "april", "art", "august", "bill", "chance", "dawn", "eve", "faith", "frank",
  "gene", "grace", "honey", "hope", "jack", "joy", "june", "mark", "max", "may", "page",
  "pat", "ray", "rich", "rose", "ruby", "sky", "summer", "sunny", "will",
]);

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/gu, "\\$&");
}

function codePointLength(value: string): number {
  return [...value].length;
}

/** Stops text that already looks like a placeholder from being mistaken for one. */
function neutralizeBrackets(text: string): string {
  let out = text;
  while (out.includes("[[")) {
    out = out.replaceAll("[[", "[ [");
  }
  while (out.includes("]]")) {
    out = out.replaceAll("]]", "] ]");
  }
  return out;
}

interface NamePattern {
  pattern: RegExp;
  canonical: string;
}

function buildNamePatterns(names: readonly string[]): NamePattern[] {
  const candidates = new Map<string, string>();
  const add = (value: string): void => {
    const key = value.toLowerCase();
    if (codePointLength(value) >= 2 && !candidates.has(key)) {
      candidates.set(key, value);
    }
  };
  for (const raw of names) {
    const name = raw.trim().replace(/^@/u, "").replace(/\s+/gu, " ");
    add(name);
    for (const part of name.split(" ")) {
      add(part);
    }
  }
  return [...candidates.values()]
    .sort((a, b) => codePointLength(b) - codePointLength(a))
    .map((canonical) => ({
      canonical,
      pattern: new RegExp(
        `(?<![\\p{L}\\p{N}_])${escapeRegExp(canonical)}(?![\\p{L}\\p{N}_])`,
        COMMON_WORDS.has(canonical.toLowerCase()) ? "gu" : "giu",
      ),
    }));
}

export class Masker {
  private readonly tokensByValue = new Map<string, string>();
  private readonly originalsByToken = new Map<string, string>();
  private readonly counts: Record<PlaceholderKind, number> = {
    PERSON: 0,
    HANDLE: 0,
    EMAIL: 0,
    PHONE: 0,
    LINK: 0,
  };
  private readonly namePatterns: readonly NamePattern[];

  /** @param names the people in the chat, as the user entered them */
  constructor(names: readonly string[]) {
    this.namePatterns = buildNamePatterns(names);
  }

  mask(text: string): string {
    let out = neutralizeBrackets(text);
    out = out.replace(EMAIL, (match: string) => this.placeholder("EMAIL", match.toLowerCase(), match));
    out = out.replace(LINK, (match: string) => this.placeholder("LINK", match.toLowerCase(), match));
    out = out.replace(HANDLE, (match: string) => this.placeholder("HANDLE", match.toLowerCase(), match));
    out = out.replace(PHONE, (match: string) => {
      const digits = match.replace(/\D/gu, "");
      return digits.length >= 10 && digits.length <= 15
        ? this.placeholder("PHONE", digits, match)
        : match;
    });
    for (const { pattern, canonical } of this.namePatterns) {
      out = out.replace(pattern, () => this.placeholder("PERSON", canonical.toLowerCase(), canonical));
    }
    return out;
  }

  /** Puts the real values back. Placeholders this request never issued are left as they are. */
  unmask(text: string): string {
    return text.replace(PLACEHOLDER, (match: string, kind: string, index: string) => {
      return this.originalsByToken.get(`${kind.toUpperCase()}_${index}`) ?? match;
    });
  }

  /** True if the text still contains something that looks like a placeholder. */
  hasUnresolvedPlaceholder(text: string): boolean {
    return ANY_PLACEHOLDER.test(text);
  }

  private placeholder(kind: PlaceholderKind, key: string, original: string): string {
    const mapKey = `${kind}:${key}`;
    const existing = this.tokensByValue.get(mapKey);
    if (existing !== undefined) {
      return existing;
    }
    this.counts[kind] += 1;
    const id = `${kind}_${String(this.counts[kind])}`;
    const token = `[[${id}]]`;
    this.tokensByValue.set(mapKey, token);
    this.originalsByToken.set(id, original);
    return token;
  }
}
