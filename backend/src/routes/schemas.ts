import { z } from "zod";

// Provisional lists; the final goals and tones come from the product design.
export const GOALS = [
  "keep_it_going",
  "ask_them_out",
  "make_plans",
  "flirt",
  "clarify",
  "smooth_things_over",
  "end_kindly",
] as const;
export const TONES = ["playful", "warm", "confident", "direct", "calm"] as const;

export type Goal = (typeof GOALS)[number];
export type Tone = (typeof TONES)[number];

export const MAX_MESSAGES = 40;
export const MAX_MESSAGE_LENGTH = 1000;
export const MAX_SUGGESTION_LENGTH = 500;
export const MAX_WHY_LENGTH = 280;

const name = z.string().trim().min(1).max(60);

export const repliesRequestSchema = z.strictObject({
  conversation: z.strictObject({
    messages: z
      .array(
        z.strictObject({
          from: z.enum(["me", "them"]),
          text: z.string().trim().min(1).max(MAX_MESSAGE_LENGTH),
        }),
      )
      .min(1)
      .max(MAX_MESSAGES),
    myName: name.optional(),
    theirName: name.optional(),
    theirHandle: name.optional(),
  }),
  goal: z.enum(GOALS),
  tone: z.enum(TONES),
  count: z.int().min(1).max(5).default(3),
});

export type RepliesRequest = z.infer<typeof repliesRequestSchema>;

export const repliesResponseSchema = z.strictObject({
  suggestions: z
    .array(
      z.strictObject({
        text: z.string().min(1).max(MAX_SUGGESTION_LENGTH),
        why: z.string().min(1).max(MAX_WHY_LENGTH).optional(),
      }),
    )
    .min(1)
    .max(5),
  model: z.string().min(1),
});

export type RepliesResponse = z.infer<typeof repliesResponseSchema>;
