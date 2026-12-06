import { randomBytes } from "node:crypto";
import type { FastifyInstance } from "fastify";
import type { AppDependencies } from "../app.js";
import { authenticate } from "../auth/verifier.js";
import { AppError } from "../errors.js";
import type { ModelSuggestion } from "../models/provider.js";
import { Masker } from "../privacy/masking.js";
import { buildModelRequest } from "../privacy/prompt.js";
import {
  MAX_SUGGESTION_LENGTH,
  MAX_WHY_LENGTH,
  repliesRequestSchema,
  repliesResponseSchema,
  type RepliesResponse,
} from "./schemas.js";

type Suggestion = RepliesResponse["suggestions"][number];

function defaultNonce(): string {
  return randomBytes(8).toString("hex");
}

/** POST /v1/replies: reply suggestions for the user's next message. */
export function registerReplyRoutes(app: FastifyInstance, deps: AppDependencies): void {
  const makeNonce = deps.nonce ?? defaultNonce;

  app.post("/v1/replies", async (request, reply) => {
    const caller = await authenticate(request.headers, deps.verifier, deps.appCheck ?? "enforce", request.log);

    const parsed = repliesRequestSchema.safeParse(request.body);
    if (!parsed.success) {
      // Only field paths and error codes go back: never the submitted text.
      const issues = parsed.error.issues.map((issue) => ({
        path: issue.path.map(String).join("."),
        code: issue.code,
      }));
      throw new AppError(400, "invalid_request", "The request doesn't match the expected format.", issues);
    }
    const body = parsed.data;

    const limit = caller.plan === "elite" ? deps.limits.elite : deps.limits.free;
    const decision = await deps.quota.consume(caller.uid, limit);
    if (!decision.allowed) {
      const retryAfterSeconds = Math.max(1, Math.ceil((decision.resetAt - Date.now()) / 1000));
      throw new AppError(
        429,
        "quota_exceeded",
        "You've used all your replies for now. Try again later.",
        undefined,
        { "retry-after": String(retryAfterSeconds) },
      );
    }

    const { conversation } = body;
    const names = [conversation.myName, conversation.theirName, conversation.theirHandle].filter(
      (value): value is string => value !== undefined,
    );
    const masker = new Masker(names);
    const modelRequest = buildModelRequest({
      messages: conversation.messages.map((message) => ({
        from: message.from,
        text: masker.mask(message.text),
      })),
      goal: body.goal,
      tone: body.tone,
      count: body.count,
      nonce: makeNonce(),
    });

    let raw: readonly ModelSuggestion[];
    try {
      raw = await deps.provider.generateReplies(modelRequest);
    } catch (error) {
      // The error type only: provider messages could quote the conversation.
      request.log.warn(
        { event: "model_failed", errorType: error instanceof Error ? error.name : "unknown" },
        "model call failed",
      );
      throw new AppError(502, "model_unavailable", "Suggestions aren't available right now. Try again in a moment.");
    }

    const suggestions: Suggestion[] = [];
    for (const item of raw) {
      const text = masker.unmask(item.text).trim();
      const why = item.why === undefined ? "" : masker.unmask(item.why).trim();
      // Drop anything still holding a placeholder: the model invented or broke one.
      if (
        text === "" ||
        text.length > MAX_SUGGESTION_LENGTH ||
        masker.hasUnresolvedPlaceholder(text) ||
        masker.hasUnresolvedPlaceholder(why)
      ) {
        continue;
      }
      suggestions.push(why === "" || why.length > MAX_WHY_LENGTH ? { text } : { text, why });
      if (suggestions.length === body.count) {
        break;
      }
    }

    const response = repliesResponseSchema.safeParse({ suggestions, model: deps.provider.id });
    if (!response.success) {
      throw new AppError(502, "no_usable_suggestions", "No usable suggestions came back. Try again.");
    }
    return reply.send(response.data);
  });
}
