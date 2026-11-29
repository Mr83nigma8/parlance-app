/**
 * An error whose status, code and message are safe to show to the caller and to
 * write to logs. It never carries message text from a request.
 */
export class AppError extends Error {
  override readonly name = "AppError";

  constructor(
    readonly statusCode: number,
    readonly code: string,
    readonly publicMessage: string,
    readonly details?: unknown,
    readonly headers?: Readonly<Record<string, string>>,
  ) {
    super(publicMessage);
  }
}
