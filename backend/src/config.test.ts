import { describe, expect, it } from "vitest";
import { loadConfig } from "./config.js";

describe("loadConfig", () => {
  it("reads the required settings and fills in the defaults", () => {
    const config = loadConfig({ GOOGLE_CLOUD_PROJECT: "parlance-app", GEMINI_MODEL: "gemini-x" });

    expect(config).toEqual({
      port: 8080,
      projectId: "parlance-app",
      geminiLocation: "global",
      geminiModel: "gemini-x",
      appCheckMode: "enforce",
      freeDailyReplies: 20,
      eliteDailyReplies: 500,
    });
  });

  it("reads the Vertex AI settings the deploy job sets", () => {
    const config = loadConfig({
      GOOGLE_CLOUD_PROJECT: "parlance-app",
      GEMINI_LOCATION: "us-central1",
      GEMINI_MODEL: "gemini-3.8-flash",
      APP_CHECK_MODE: "monitor",
    });

    expect(config.projectId).toBe("parlance-app");
    expect(config.geminiLocation).toBe("us-central1");
    expect(config.geminiModel).toBe("gemini-3.8-flash");
    expect(config.appCheckMode).toBe("monitor");
  });

  it("refuses to start without a project or a model", () => {
    expect(() => loadConfig({ GEMINI_MODEL: "m" })).toThrow("GOOGLE_CLOUD_PROJECT must be set");
    expect(() => loadConfig({ GOOGLE_CLOUD_PROJECT: "parlance-app" })).toThrow("GEMINI_MODEL must be set");
  });

  it("enforces App Check unless told otherwise, and rejects unknown modes", () => {
    expect(loadConfig({ GOOGLE_CLOUD_PROJECT: "p", GEMINI_MODEL: "m", APP_CHECK_MODE: "" }).appCheckMode).toBe("enforce");
    expect(loadConfig({ GOOGLE_CLOUD_PROJECT: "p", GEMINI_MODEL: "m", APP_CHECK_MODE: "enforce" }).appCheckMode).toBe(
      "enforce",
    );
    expect(() => loadConfig({ GOOGLE_CLOUD_PROJECT: "p", GEMINI_MODEL: "m", APP_CHECK_MODE: "off" })).toThrow(
      'APP_CHECK_MODE must be "enforce" or "monitor"',
    );
  });

  it("rejects limits that aren't whole numbers", () => {
    expect(() =>
      loadConfig({ GOOGLE_CLOUD_PROJECT: "p", GEMINI_MODEL: "m", FREE_DAILY_REPLY_REQUESTS: "1.5" }),
    ).toThrow("FREE_DAILY_REPLY_REQUESTS must be a whole number");
  });
});
