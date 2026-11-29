import type { FastifyInstance } from "fastify";

export function registerHealthRoutes(app: FastifyInstance): void {
  app.get("/healthz", (_request, reply) => reply.send({ status: "ok" }));
}
