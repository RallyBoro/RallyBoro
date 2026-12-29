import type { Request } from "@playwright/test";

export function operation<Variables = unknown>(request: Request) {
  return request.postDataJSON() as { query: string; variables: Variables };
}
