import type { IncomingHttpHeaders } from "node:http";
import { AppError } from "../errors.js";

/** Who is calling, once their sign-in and App Check tokens have been verified. */
export interface VerifiedCaller {
  uid: string;
  plan: "free" | "elite";
}

/** Checks a Firebase ID token and a Firebase App Check token. */
export interface RequestVerifier {
  verify(idToken: string, appCheckToken: string): Promise<VerifiedCaller>;
}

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
 * Requires both a Firebase sign-in token (Authorization: Bearer) and an App Check
 * token. Failures never reveal which check failed or why.
 */
export async function authenticate(
  headers: IncomingHttpHeaders,
  verifier: RequestVerifier,
): Promise<VerifiedCaller> {
  const idToken = bearerToken(headers.authorization);
  const appCheckToken = singleHeader(headers[APP_CHECK_HEADER]);
  if (idToken === undefined || appCheckToken === undefined) {
    throw new AppError(401, "unauthenticated", "Sign-in and app verification are required.");
  }
  try {
    return await verifier.verify(idToken, appCheckToken);
  } catch {
    throw new AppError(401, "unauthenticated", "Sign-in or app verification failed.");
  }
}
