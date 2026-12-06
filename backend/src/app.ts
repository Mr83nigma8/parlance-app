import Fastify, { type FastifyInstance } from "fastify";
import type { AppCheckMode, RequestVerifier } from "./auth/verifier.js";
import { AppError } from "./errors.js";
import type { ModelProvider } from "./models/provider.js";
import type { QuotaStore } from "./quota/quota.js";
import { registerHealthRoutes } from "./routes/health.js";
import { registerReplyRoutes } from "./routes/replies.js";

/** Daily AI request limits per plan. */
export interface PlanLimits {
  free: number;
  elite: number;
}

export interface LogSettings {
  level?: string;
  /** Where log lines go; tests capture them in memory. Defaults to standard output. */
  stream?: { write(line: string): void };
}

export interface AppDependencies {
  verifier: RequestVerifier;
  /** Defaults to "enforce". "monitor" is for the concept test build only. */
  appCheck?: AppCheckMode;
  provider: ModelProvider;
  quota: QuotaStore;
  limits: PlanLimits;
  log?: LogSettings;
  /** Random value for the chat delimiter; tests pass a fixed one. */
  nonce?: () => string;
}

/** Requests larger than this are refused before any processing. */
export const BODY_LIMIT_BYTES = 64 * 1024;

const PUBLIC_MESSAGES: Readonly<Record<number, string>> = {
  400: "The request is malformed.",
  404: "Not found.",
  413: "The request is too large.",
  415: "The content type isn't supported.",
};

function statusOf(error: unknown): number {
  if (error instanceof AppError) {
    return error.statusCode;
  }
  if (typeof error === "object" && error !== null && "statusCode" in error) {
    const status = error.statusCode;
    if (typeof status === "number" && status >= 400 && status < 600) {
      return status;
    }
  }
  return 500;
}

export function buildApp(deps: AppDependencies): FastifyInstance {
  const app = Fastify({
    logger: {
      level: deps.log?.level ?? "info",
      ...(deps.log?.stream === undefined ? {} : { stream: deps.log.stream }),
      // Logs never carry message text: requests are logged as method and route
      // pattern only (no query strings, headers or bodies), and error messages,
      // which parsers and SDKs can fill with input, are dropped.
      serializers: {
        req: (request: { method?: string; routeOptions?: { url?: string | undefined } }) => ({
          method: request.method ?? "unknown",
          url: request.routeOptions?.url ?? "unmatched",
        }),
        err: (error: { name?: string }) => ({
          type: error.name ?? "Error",
          message: "[redacted]",
          stack: "",
        }),
      },
    },
    bodyLimit: BODY_LIMIT_BYTES,
  });

  if (deps.appCheck === "monitor") {
    app.log.warn(
      { event: "app_check_monitor_only" },
      "App Check is monitor-only: requests without a valid App Check token are allowed. Production must enforce it.",
    );
  }

  app.setErrorHandler((error, request, reply) => {
    const status = statusOf(error);
    const code = error instanceof AppError ? error.code : status >= 500 ? "internal" : "bad_request";
    const message =
      error instanceof AppError
        ? error.publicMessage
        : (PUBLIC_MESSAGES[status] ?? "Something went wrong.");
    const errorType = error instanceof Error ? error.name : "unknown";
    request.log.warn({ event: "request_failed", status, code, errorType }, "request failed");
    if (error instanceof AppError && error.headers !== undefined) {
      void reply.headers(error.headers);
    }
    const details = error instanceof AppError ? error.details : undefined;
    return reply
      .status(status)
      .send({ error: details === undefined ? { code, message } : { code, message, details } });
  });

  app.setNotFoundHandler((_request, reply) =>
    reply.status(404).send({ error: { code: "not_found", message: "Not found." } }),
  );

  registerHealthRoutes(app);
  registerReplyRoutes(app, deps);
  return app;
}
