import { describe, expect, it } from "vitest";
import { InMemoryQuotaStore } from "./quota.js";

describe("InMemoryQuotaStore", () => {
  it("allows requests up to the limit, refuses the next, and resets with the window", async () => {
    let now = 1_000;
    const store = new InMemoryQuotaStore(60_000, () => now);

    expect((await store.consume("user", 2)).allowed).toBe(true);
    expect((await store.consume("user", 2)).remaining).toBe(0);
    const refused = await store.consume("user", 2);
    expect(refused.allowed).toBe(false);
    expect(refused.resetAt).toBe(61_000);

    now = 61_000;
    expect((await store.consume("user", 2)).allowed).toBe(true);
  });

  it("counts each caller separately", async () => {
    const store = new InMemoryQuotaStore(60_000, () => 0);

    expect((await store.consume("a", 1)).allowed).toBe(true);
    expect((await store.consume("b", 1)).allowed).toBe(true);
    expect((await store.consume("a", 1)).allowed).toBe(false);
  });
});
