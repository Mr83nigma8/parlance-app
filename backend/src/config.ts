import type { AppCheckMode } from "./auth/verifier.js";

/** Settings read from environment variables when the service starts. */
export interface Config {
  port: number;
  projectId: string;
  geminiLocation: string;
  geminiModel: string;
  appCheckMode: AppCheckMode;
  freeDailyReplies: number;
  eliteDailyReplies: number;
}

function readString(env: NodeJS.ProcessEnv, name: string, fallback?: string): string {
  const value = env[name];
  if (value !== undefined && value !== "") {
    return value;
  }
  if (fallback !== undefined) {
    return fallback;
  }
  throw new Error(`${name} must be set`);
}

function readWholeNumber(env: NodeJS.ProcessEnv, name: string, fallback: number): number {
  const raw = env[name];
  if (raw === undefined || raw === "") {
    return fallback;
  }
  const value = Number(raw);
  if (!Number.isSafeInteger(value) || value < 0) {
    throw new Error(`${name} must be a whole number`);
  }
  return value;
}

function readAppCheckMode(env: NodeJS.ProcessEnv): AppCheckMode {
  const raw = readString(env, "APP_CHECK_MODE", "enforce");
  if (raw === "enforce" || raw === "monitor") {
    return raw;
  }
  throw new Error('APP_CHECK_MODE must be "enforce" or "monitor"');
}

export function loadConfig(env: NodeJS.ProcessEnv): Config {
  return {
    // Cloud Run sets PORT.
    port: readWholeNumber(env, "PORT", 8080),
    // The Google Cloud project for Firebase and Vertex AI. Cloud Run doesn't set
    // this for services, so the deploy job does (.github/workflows/backend.yml).
    projectId: readString(env, "GOOGLE_CLOUD_PROJECT"),
    geminiLocation: readString(env, "GEMINI_LOCATION", "global"),
    // Chosen at deploy time; the model bake-off in the review picks the long-term one.
    geminiModel: readString(env, "GEMINI_MODEL"),
    // "enforce" unless set otherwise. Only the concept test build uses "monitor".
    appCheckMode: readAppCheckMode(env),
    // Placeholder limits until the owner sets the real plan limits.
    freeDailyReplies: readWholeNumber(env, "FREE_DAILY_REPLY_REQUESTS", 20),
    eliteDailyReplies: readWholeNumber(env, "ELITE_DAILY_REPLY_REQUESTS", 500),
  };
}
