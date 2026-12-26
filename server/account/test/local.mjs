// A local copy of the Worker and its database for the tests (Miniflare, through Wrangler), with a
// stand-in for Resend's API that keeps the emails. Nothing here reaches Cloudflare or Resend.

import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { mkdtempSync, rmSync } from "node:fs";
import { createServer } from "node:http";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { unstable_startWorker } from "wrangler";

export const root = fileURLToPath(new URL("..", import.meta.url));
export const origin = "https://account.seaglass.test";
export const base64url = (bytes) => Buffer.from(bytes).toString("base64url");
export const text = (value) => ({ type: "plain_text", value });

/** Starts a server on this machine; `address` is where. */
export async function standIn(handler) {
  const server = createServer(handler);
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  return { address: `http://127.0.0.1:${server.address().port}`, close: () => server.close() };
}

/** `secure`: over HTTPS, as the page's cookies need; the rooms' sockets are opened without (Node wouldn't trust the certificate). */
export async function startService(bindings = {}, { secure = true } = {}) {
  const state = mkdtempSync(join(tmpdir(), "seaglass-account-"));
  const wrangler = join(root, "node_modules", ".bin", "wrangler");
  const quiet = { cwd: root, env: { ...process.env, CI: "1" } };
  execFileSync(wrangler, ["d1", "migrations", "apply", "DB", "--local", "--persist-to", state], {
    ...quiet, stdio: ["ignore", "ignore", "inherit"],
  });
  function sql(command) {
    return JSON.parse(execFileSync(wrangler, ["d1", "execute", "DB", "--local", "--persist-to", state, "--json", "--command", command], {
      ...quiet, stdio: ["ignore", "pipe", "inherit"],
    }).toString())[0].results;
  }

  // Resend's API, as far as the Worker can tell: every email it sends lands in `emails`.
  const emails = [];
  const resend = await standIn((request, response) => {
    let body = "";
    request.on("data", (chunk) => { body += chunk; });
    request.on("end", () => {
      const known = request.headers.authorization === "Bearer test-resend";
      if (known) emails.push(JSON.parse(body));
      response.writeHead(known ? 200 : 401, { "Content-Type": "application/json" });
      response.end(JSON.stringify({ id: randomUUID() }));
    });
  });
  process.env.NO_PROXY = [process.env.NO_PROXY, "127.0.0.1", "localhost"].filter(Boolean).join(",");

  const worker = await unstable_startWorker({
    config: join(root, "wrangler.jsonc"),
    bindings: {
      RESEND_API_KEY: text("test-resend"),
      RESEND_ENDPOINT: text(`${resend.address}/emails`),
      AUTH_EMAIL_FROM: text("Seaglass <no-reply@seaglass.test>"),
      AUTH_EMAIL_READY: text("true"),
      ...bindings,
    },
    dev: { persist: state, server: { port: 0, secure }, inspector: false, logLevel: "error" },
  });

  /** A request to the Worker. `cookies` is a jar (Map) that Set-Cookie updates. */
  async function call(method, path, { body, cookies, bearer, origin: from = origin, headers = {}, raw } = {}) {
    const init = { method, redirect: "manual", headers: { ...headers } };
    if (body !== undefined) {
      init.body = raw ? body : JSON.stringify(body);
      if (!raw) init.headers["Content-Type"] = "application/json";
    }
    if (from && method !== "GET") init.headers.Origin = from;
    if (cookies?.size) init.headers.Cookie = [...cookies].map(([name, value]) => `${name}=${value}`).join("; ");
    if (bearer) init.headers.Authorization = `Bearer ${bearer}`;
    const response = await worker.fetch(origin + path, init);
    for (const line of response.headers.getSetCookie?.() ?? []) {
      const [pair] = line.split(";");
      const index = pair.indexOf("=");
      const name = pair.slice(0, index);
      const value = pair.slice(index + 1);
      if (cookies) value && !/Max-Age=0/.test(line) ? cookies.set(name, value) : cookies.delete(name);
    }
    const content = await response.text();
    let data = null;
    try { data = content ? JSON.parse(content) : null; } catch { data = content; }
    return { status: response.status, headers: response.headers, data };
  }

  return {
    call, sql, emails,
    /** Where the Worker listens on this machine. */
    address: async () => (await worker.url).origin,
    lastEmail: () => emails.at(-1),
    async stop() {
      await worker.dispose();
      resend.close();
      rmSync(state, { recursive: true, force: true });
    },
  };
}

/** Counts the checks; `finish` prints how they went and ends the test. */
export function checks() {
  let failures = 0;
  let passed = 0;
  return {
    check(condition, label, detail) {
      if (condition) { passed += 1; return; }
      failures += 1;
      console.error(`✗ ${label}` + (detail === undefined ? "" : `: ${typeof detail === "string" ? detail : JSON.stringify(detail)}`));
    },
    crashed(error) { failures += 1; console.error("✗ crashed:", error); },
    finish() {
      console.log(failures ? `${failures} failed, ${passed} passed` : `All ${passed} checks passed`);
      process.exit(failures ? 1 : 0);
    },
  };
}
