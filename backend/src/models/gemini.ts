import { GoogleGenAI } from "@google/genai";
import { z } from "zod";
import { ProviderError, type ModelProvider, type ModelRequest, type ModelSuggestion } from "./provider.js";

/** The one call the adapter needs, so tests can stand in for the SDK. */
export interface GenerateContentRequest {
  model: string;
  contents: string;
  config: {
    systemInstruction: string;
    responseMimeType: string;
    responseJsonSchema: unknown;
    temperature: number;
    maxOutputTokens: number;
  };
}

export interface GenerateContentClient {
  generateContent(request: GenerateContentRequest): Promise<{ text: string | undefined }>;
}

/**
 * A client for Gemini on Vertex AI, using the runtime's Google credentials.
 *
 * NOT CONNECTED YET: it needs Vertex AI enabled in the project and the service
 * deployed there. Nothing in the test suite calls a live model.
 */
export function createVertexClient(project: string, location: string): GenerateContentClient {
  const ai = new GoogleGenAI({ vertexai: true, project, location });
  return {
    async generateContent(request) {
      const response = await ai.models.generateContent(request);
      return { text: response.text };
    },
  };
}

const RESPONSE_JSON_SCHEMA = {
  type: "object",
  properties: {
    suggestions: {
      type: "array",
      items: {
        type: "object",
        properties: {
          text: { type: "string" },
          why: { type: "string" },
        },
        required: ["text"],
      },
    },
  },
  required: ["suggestions"],
};

const modelOutputSchema = z.object({
  suggestions: z.array(
    z.object({
      text: z.string(),
      why: z.string().optional(),
    }),
  ),
});

export class GeminiProvider implements ModelProvider {
  readonly id: string;

  constructor(
    private readonly client: GenerateContentClient,
    private readonly model: string,
  ) {
    this.id = `gemini:${model}`;
  }

  async generateReplies(request: ModelRequest): Promise<readonly ModelSuggestion[]> {
    const response = await this.client.generateContent({
      model: this.model,
      contents: request.conversation,
      config: {
        systemInstruction: request.systemInstruction,
        responseMimeType: "application/json",
        responseJsonSchema: RESPONSE_JSON_SCHEMA,
        temperature: 0.9,
        maxOutputTokens: 1024,
      },
    });
    if (response.text === undefined || response.text === "") {
      throw new ProviderError("empty_response");
    }
    let parsed: unknown;
    try {
      parsed = JSON.parse(response.text);
    } catch {
      throw new ProviderError("invalid_json");
    }
    const result = modelOutputSchema.safeParse(parsed);
    if (!result.success) {
      throw new ProviderError("unexpected_shape");
    }
    return result.data.suggestions.slice(0, request.count);
  }
}
