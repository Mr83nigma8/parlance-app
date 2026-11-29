import { defineConfig } from "vitest/config";

export default defineConfig({
  test: {
    include: ["src/**/*.test.ts"],
    environment: "node",
    // List every test by name, so CI logs show exactly what ran.
    reporters: ["verbose"],
  },
});
