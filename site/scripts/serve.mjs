// Build the localized site, then serve it.
// npm run dev: the website at http://127.0.0.1:8787, as it is deployed.
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { serve } from "./serve-lib.mjs";

execFileSync(process.execPath, [fileURLToPath(new URL("build.mjs", import.meta.url))], { stdio: "inherit" });
const root = fileURLToPath(new URL("../dist", import.meta.url)).replace(/\/$/, "");
const { url } = await serve(root, Number(process.env.PORT ?? 8787));
console.log(`Seaglass's website: ${url}`);
