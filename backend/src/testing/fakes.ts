// Test doubles. Excluded from the production build (see tsconfig.build.json).
import type { LogSettings } from "../app.js";
import type { RequestVerifier, VerifiedCaller } from "../auth/verifier.js";
import type { ModelProvider, ModelRequest, ModelSuggestion } from "../models/provider.js";

export const VALID_APP_CHECK = "valid-app-check-token";

export const TEST_CALLERS: ReadonlyMap<string, VerifiedCaller> = new Map<string, VerifiedCaller>([
  ["token-free", { uid: "user-free", plan: "free" }],
  ["token-elite", { uid: "user-elite", plan: "elite" }],
]);

/** Accepts the ID tokens in TEST_CALLERS together with VALID_APP_CHECK. */
export class FakeVerifier implements RequestVerifier {
  verify(idToken: string, appCheckToken: string): Promise<VerifiedCaller> {
    const caller = TEST_CALLERS.get(idToken);
    if (caller === undefined || appCheckToken !== VALID_APP_CHECK) {
      return Promise.reject(new Error("token rejected"));
    }
    return Promise.resolve(caller);
  }
}

type Responder = (request: ModelRequest) => readonly ModelSuggestion[] | Error;

/** Records every request and answers with whatever the test's responder returns. */
export class FakeProvider implements ModelProvider {
  readonly id = "fake-model";
  readonly requests: ModelRequest[] = [];

  constructor(private readonly respond: Responder) {}

  generateReplies(request: ModelRequest): Promise<readonly ModelSuggestion[]> {
    this.requests.push(request);
    const result = this.respond(request);
    return result instanceof Error ? Promise.reject(result) : Promise.resolve(result);
  }
}

/** Log settings that keep every log line in memory. */
export function captureLogs(): { lines: string[]; log: LogSettings } {
  const lines: string[] = [];
  return {
    lines,
    log: {
      level: "debug",
      stream: {
        write: (line: string) => {
          lines.push(line);
        },
      },
    },
  };
}
