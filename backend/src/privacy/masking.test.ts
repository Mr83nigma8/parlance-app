import { describe, expect, it } from "vitest";
import { Masker } from "./masking.js";

describe("Masker", () => {
  it("replaces full names and each part of them, and restores them", () => {
    const masker = new Masker(["Jordan Lee"]);
    const text = "Jordan Lee said hi. Jordan is fun, and so is Lee.";
    const masked = masker.mask(text);

    expect(masked).not.toMatch(/Jordan|Lee/u);
    expect(masker.unmask(masked)).toBe(text);
  });

  it("matches names in any case and restores them as entered", () => {
    const masker = new Masker(["Jordan"]);
    const masked = masker.mask("JORDAN and jordan");

    expect(masked).toBe("[[PERSON_1]] and [[PERSON_1]]");
    expect(masker.unmask(masked)).toBe("Jordan and Jordan");
  });

  it("only matches whole words", () => {
    const masker = new Masker(["Ann"]);
    expect(masker.mask("Annual plans with Ann")).toBe("Annual plans with [[PERSON_1]]");
  });

  it("only matches everyday-word names with the capital letters given", () => {
    const masker = new Masker(["Will"]);
    expect(masker.mask("Will said he will come")).toBe("[[PERSON_1]] said he will come");
  });

  it("handles accented names", () => {
    const masker = new Masker(["Zoë"]);
    expect(masker.mask("Zoë and Zoe")).toBe("[[PERSON_1]] and Zoe");
  });

  it("masks handles, email addresses, phone numbers and links", () => {
    const masker = new Masker([]);
    const text = "DM @jordan_lee or email jordan@example.com, call (555) 201-4433, see https://example.com/jordan";
    const masked = masker.mask(text);

    expect(masked).toContain("[[HANDLE_1]]");
    expect(masked).toContain("[[EMAIL_1]]");
    expect(masked).toContain("[[PHONE_1]]");
    expect(masked).toContain("[[LINK_1]]");
    for (const secret of ["@jordan_lee", "jordan@example.com", "201-4433", "https://"]) {
      expect(masked).not.toContain(secret);
    }
    expect(masker.unmask(masked)).toBe(text);
  });

  it("leaves dates, times and short numbers alone", () => {
    const masker = new Masker([]);
    const text = "Meet 2026-12-05 at 7:30, table 12";
    expect(masker.mask(text)).toBe(text);
  });

  it("gives the same value the same placeholder across messages", () => {
    const masker = new Masker(["Sam"]);
    expect(masker.mask("Sam")).toBe("[[PERSON_1]]");
    expect(masker.mask("sam!")).toBe("[[PERSON_1]]!");
  });

  it("neutralizes text that imitates a placeholder", () => {
    const masker = new Masker([]);
    const masked = masker.mask("[[PERSON_1]] is my nickname");

    expect(masked).not.toContain("[[PERSON_1]]");
    expect(masker.unmask("[[PERSON_1]]")).toBe("[[PERSON_1]]");
  });

  it("restores placeholders written with other spacing or case", () => {
    const masker = new Masker(["Jordan"]);
    masker.mask("Jordan");
    expect(masker.unmask("Hi [[ person_1 ]]!")).toBe("Hi Jordan!");
  });

  it("spots placeholders that are still in the text", () => {
    const masker = new Masker([]);
    expect(masker.hasUnresolvedPlaceholder("Hi [[PERSON_7]]")).toBe(true);
    expect(masker.hasUnresolvedPlaceholder("Hi there")).toBe(false);
  });
});
