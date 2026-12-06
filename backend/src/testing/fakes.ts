// Test doubles. Excluded from the production build (see tsconfig.build.json).
import type { LogSettings } from "../app.js";
import type { RequestVerifier, VerifiedCaller } from "../auth/verifier.js";
import type { ModelProvider, ModelRequest, ModelSuggestion } from "../models/provider.js";

export const VALID_APP_CHECK = "valid-app-check-token";

export const TEST_CALLERS: ReadonlyMap<string, VerifiedCaller> = new Map<string, VerifiedCaller>([
  ["token-free", { uid: "user-free", plan: "free" }],
  ["token-elite", { uid: "user-elite", plan: "elite" }],
]);

/** Accepts VALID_APP_CHECK and the ID tokens in TEST_CALLERS. */
export class FakeVerifier implements RequestVerifier {
  verifyAppCheck(appCheckToken: string): Promise<void> {
    return appCheckToken === VALID_APP_CHECK
      ? Promise.resolve()
      : Promise.reject(new Error("App Check token rejected"));
  }

  verifyIdToken(idToken: string): Promise<VerifiedCaller> {
    const caller = TEST_CALLERS.get(idToken);
    return caller === undefined ? Promise.reject(new Error("ID token rejected")) : Promise.resolve(caller);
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
