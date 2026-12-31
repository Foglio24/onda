// Runs the service's tests together, each on its own local copy: `npm test` from server/account.
import { spawn } from "node:child_process";
import { fileURLToPath } from "node:url";

const results = await Promise.all(["run.mjs", "developer.mjs", "data.mjs", "rooms.mjs", "web-jam.mjs",
  "shared-playlists.mjs", "youtube-search.mjs", "web-playback.mjs"].map((file) => new Promise((resolve) => {
  const child = spawn(process.execPath, [fileURLToPath(new URL(file, import.meta.url))], { stdio: ["ignore", "pipe", "pipe"] });
  let output = "";
  child.stdout.on("data", (chunk) => { output += chunk; });
  child.stderr.on("data", (chunk) => { output += chunk; });
  child.on("close", (code) => { console.log(`— ${file}\n${output.trim()}`); resolve(code); });
})));
process.exit(results.every((code) => code === 0) ? 0 : 1);
