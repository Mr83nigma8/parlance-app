import { getApps, initializeApp, type App } from "firebase-admin/app";
import { getAppCheck } from "firebase-admin/app-check";
import { getAuth } from "firebase-admin/auth";
import type { RequestVerifier, VerifiedCaller } from "./verifier.js";

/**
 * Verifies Firebase sign-in and App Check tokens with the Firebase Admin SDK.
 *
 * NOT YET CONNECTED: it relies on the default Google credentials of the runtime,
 * so it only works once the service is deployed in the parlance-app project.
 * Tests use a fake verifier instead.
 */
export class FirebaseRequestVerifier implements RequestVerifier {
  private readonly app: App;

  constructor(projectId: string) {
    this.app = getApps()[0] ?? initializeApp({ projectId });
  }

  async verify(idToken: string, appCheckToken: string): Promise<VerifiedCaller> {
    // App Check first: it rejects calls that don't come from the genuine app.
    await getAppCheck(this.app).verifyToken(appCheckToken);
    // checkRevoked: a signed-out or disabled account is refused immediately.
    const decoded = await getAuth(this.app).verifyIdToken(idToken, true);
    // The plan comes from a custom claim set by the billing backend (not built yet).
    return { uid: decoded.uid, plan: decoded["plan"] === "elite" ? "elite" : "free" };
  }
}
