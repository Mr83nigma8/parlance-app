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
      freeDailyReplies: 20,
      eliteDailyReplies: 500,
    });
  });

  it("refuses to start without a model", () => {
    expect(() => loadConfig({ GOOGLE_CLOUD_PROJECT: "parlance-app" })).toThrow("GEMINI_MODEL must be set");
  });

  it("rejects limits that aren't whole numbers", () => {
    expect(() =>
      loadConfig({ GOOGLE_CLOUD_PROJECT: "p", GEMINI_MODEL: "m", FREE_DAILY_REPLY_REQUESTS: "1.5" }),
    ).toThrow("FREE_DAILY_REPLY_REQUESTS must be a whole number");
  });
});
