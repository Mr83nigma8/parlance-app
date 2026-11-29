import { describe, expect, it } from "vitest";
import { GeminiProvider, type GenerateContentClient, type GenerateContentRequest } from "./gemini.js";
import { ProviderError } from "./provider.js";

/** Stands in for the Gemini SDK: records each call and returns fixed text. */
function stubClient(text: string | undefined): { client: GenerateContentClient; calls: GenerateContentRequest[] } {
  const calls: GenerateContentRequest[] = [];
  return {
    calls,
    client: {
      generateContent(request) {
        calls.push(request);
        return Promise.resolve({ text });
      },
    },
  };
}

const request = { systemInstruction: "the rules", conversation: "<chat-x>[]</chat-x>", count: 2 };

describe("GeminiProvider", () => {
  it("sends instructions and chat separately, asks for JSON and keeps only the requested number", async () => {
    const { client, calls } = stubClient(
      JSON.stringify({ suggestions: [{ text: "One", why: "first" }, { text: "Two" }, { text: "Three" }] }),
    );
    const provider = new GeminiProvider(client, "gemini-test");

    const suggestions = await provider.generateReplies(request);

    expect(provider.id).toBe("gemini:gemini-test");
    expect(suggestions).toEqual([{ text: "One", why: "first" }, { text: "Two" }]);
    expect(calls).toHaveLength(1);
    expect(calls[0]?.model).toBe("gemini-test");
    expect(calls[0]?.contents).toBe(request.conversation);
    expect(calls[0]?.config.systemInstruction).toBe("the rules");
    expect(calls[0]?.config.responseMimeType).toBe("application/json");
  });

  it("rejects answers that aren't JSON", async () => {
    const provider = new GeminiProvider(stubClient("not json").client, "m");
    await expect(provider.generateReplies(request)).rejects.toBeInstanceOf(ProviderError);
  });

  it("rejects answers in an unexpected shape", async () => {
    const provider = new GeminiProvider(stubClient(JSON.stringify({ replies: [] })).client, "m");
    await expect(provider.generateReplies(request)).rejects.toBeInstanceOf(ProviderError);
  });

  it("rejects empty answers", async () => {
    const provider = new GeminiProvider(stubClient(undefined).client, "m");
    await expect(provider.generateReplies(request)).rejects.toBeInstanceOf(ProviderError);
  });
});
