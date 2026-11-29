/** What the gateway sends to a model: instructions, and the delimited chat as data. */
export interface ModelRequest {
  systemInstruction: string;
  conversation: string;
  count: number;
}

export interface ModelSuggestion {
  text: string;
  why?: string | undefined;
}

/** Any AI model the gateway can use. The model bake-off compares implementations. */
export interface ModelProvider {
  readonly id: string;
  generateReplies(request: ModelRequest): Promise<readonly ModelSuggestion[]>;
}

/** A model call failed. The reason is a fixed code, never model or user text. */
export class ProviderError extends Error {
  override readonly name = "ProviderError";

  constructor(readonly reason: string) {
    super(`Model provider failed: ${reason}`);
  }
}
