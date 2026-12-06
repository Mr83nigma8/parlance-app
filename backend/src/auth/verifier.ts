import type { IncomingHttpHeaders } from "node:http";
import type { FastifyBaseLogger } from "fastify";
import { AppError } from "../errors.js";

/** Who is calling, once their sign-in and App Check tokens have been verified. */
export interface VerifiedCaller {
  uid: string;
  plan: "free" | "elite";
}

/** Checks Firebase App Check tokens and Firebase ID tokens. */
export interface RequestVerifier {
  /** Resolves when the App Check token is genuine; rejects otherwise. */
  verifyAppCheck(appCheckToken: string): Promise<void>;
  /** Resolves with the caller when the ID token is valid; rejects otherwise. */
  verifyIdToken(idToken: string): Promise<VerifiedCaller>;
}

/**
 * How the gateway treats App Check.
 * - "enforce" (the default): requests without a valid App Check token are refused.
 * - "monitor": they're allowed, and each one is logged. FOR THE CONCEPT TEST BUILD
 *   ONLY: its test installs come from App Distribution, not Google Play, so they
 *   can't pass Play Integrity. Production must enforce App Check.
 * Sign-in is required in both modes.
 */
export type AppCheckMode = "enforce" | "monitor";

export const APP_CHECK_HEADER = "x-firebase-appcheck";

function bearerToken(header: string | undefined): string | undefined {
  if (header === undefined) {
    return undefined;
  }
  const match = /^Bearer ([A-Za-z0-9._~+/=-]+)$/u.exec(header);
  return match?.[1];
}

function singleHeader(value: string | string[] | undefined): string | undefined {
  return typeof value === "string" && value !== "" ? value : undefined;
}

/**
 * Requires a Firebase sign-in token (Authorization: Bearer) and, unless App Check
 * is monitor-only, an App Check token. Failures never reveal which check failed or
 * why, and logs never hold either token.
 */
export async function authenticate(
  headers: IncomingHttpHeaders,
  verifier: RequestVerifier,
  appCheckMode: AppCheckMode,
  log: FastifyBaseLogger,
): Promise<VerifiedCaller> {
  const idToken = bearerToken(headers.authorization);
  const appCheckToken = singleHeader(headers[APP_CHECK_HEADER]);

  if (appCheckMode === "enforce") {
    if (idToken === undefined || appCheckToken === undefined) {
      throw new AppError(401, "unauthenticated", "Sign-in and app verification are required.");
    }
    try {
      // App Check first: it rejects calls that don't come from the genuine app.
      await verifier.verifyAppCheck(appCheckToken);
      return await verifier.verifyIdToken(idToken);
    } catch {
      throw new AppError(401, "unauthenticated", "Sign-in or app verification failed.");
    }
  }

  // Monitor-only: sign-in is still required; App Check problems are only logged.
  if (idToken === undefined) {
    throw new AppError(401, "unauthenticated", "Sign-in is required.");
  }
  if (appCheckToken === undefined) {
    log.warn({ event: "app_check_missing" }, "allowed a request without an App Check token (monitor-only mode)");
  } else {
    try {
      await verifier.verifyAppCheck(appCheckToken);
    } catch {
      log.warn({ event: "app_check_invalid" }, "allowed a request with an invalid App Check token (monitor-only mode)");
    }
  }
  try {
    return await verifier.verifyIdToken(idToken);
  } catch {
    throw new AppError(401, "unauthenticated", "Sign-in failed.");
  }
}
