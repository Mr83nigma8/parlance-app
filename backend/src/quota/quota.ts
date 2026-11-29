export interface QuotaDecision {
  allowed: boolean;
  remaining: number;
  /** When the current window ends, in milliseconds since the epoch. */
  resetAt: number;
}

/** Counts AI requests per caller within a time window. */
export interface QuotaStore {
  consume(key: string, limit: number): Promise<QuotaDecision>;
}

/**
 * A fixed-window counter kept in memory.
 *
 * NOT FOR PRODUCTION: counts live in one server instance and reset when it
 * restarts, so limits aren't enforced across Cloud Run instances. A shared store
 * (not built yet) replaces it before launch.
 */
export class InMemoryQuotaStore implements QuotaStore {
  private readonly windows = new Map<string, { start: number; used: number }>();

  constructor(
    private readonly windowMs: number,
    private readonly now: () => number = () => Date.now(),
  ) {}

  consume(key: string, limit: number): Promise<QuotaDecision> {
    const time = this.now();
    let window = this.windows.get(key);
    if (window === undefined || time - window.start >= this.windowMs) {
      window = { start: time, used: 0 };
      this.windows.set(key, window);
    }
    const resetAt = window.start + this.windowMs;
    if (window.used >= limit) {
      return Promise.resolve({ allowed: false, remaining: 0, resetAt });
    }
    window.used += 1;
    return Promise.resolve({ allowed: true, remaining: limit - window.used, resetAt });
  }
}
