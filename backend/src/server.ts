import { buildApp } from "./app.js";
import { FirebaseRequestVerifier } from "./auth/firebase.js";
import { loadConfig } from "./config.js";
import { createVertexClient, GeminiProvider } from "./models/gemini.js";
import { InMemoryQuotaStore } from "./quota/quota.js";

const DAY_MS = 24 * 60 * 60 * 1000;

const config = loadConfig(process.env);

const app = buildApp({
  // NOT YET CONNECTED: needs the service deployed in the parlance-app project.
  verifier: new FirebaseRequestVerifier(config.projectId),
  // "monitor" only for the concept test build; production must enforce App Check.
  appCheck: config.appCheckMode,
  // NOT YET CONNECTED: needs Vertex AI enabled for Gemini in the project.
  provider: new GeminiProvider(
    createVertexClient(config.projectId, config.geminiLocation),
    config.geminiModel,
  ),
  // NOT FOR PRODUCTION: per-instance counts; a shared store comes before launch.
  quota: new InMemoryQuotaStore(DAY_MS),
  limits: { free: config.freeDailyReplies, elite: config.eliteDailyReplies },
});

const shutdown = (): void => {
  void app.close();
};
process.on("SIGTERM", shutdown);
process.on("SIGINT", shutdown);

await app.listen({ host: "0.0.0.0", port: config.port });
