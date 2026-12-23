// Google Play from the command line. Needs Node 18 or newer and a service account key (section 7.4)
// node play-release.mjs status  --key KEY.json --app PACKAGE
// node play-release.mjs publish --key KEY.json --app PACKAGE --aab FILE --track TRACK [--rollout 20|full] [--priority 5] [--notes FILE] [--hold]
// node play-release.mjs halt    --key KEY.json --app PACKAGE --track production
import fs from "node:fs";
import crypto from "node:crypto";

const [cmd, ...rest] = process.argv.slice(2);
const o = {};
for (let i = 0; i < rest.length; i++) {
  if (!rest[i].startsWith("--")) die("Unexpected word: " + rest[i]);
  const k = rest[i].slice(2);
  o[k] = rest[i + 1] && !rest[i + 1].startsWith("--") ? rest[++i] : true;
}
function die(m) { console.error("STOPPED: " + m); process.exit(1); }
if (!["status", "publish", "halt"].includes(cmd)) die("the first word must be status, publish or halt");
for (const k of ["key", "app"]) if (typeof o[k] !== "string") die("missing --" + k);
if (cmd !== "status" && typeof o.track !== "string") die("missing --track");

let fraction = null, status = "draft", priority = 0, notes = "";
if (cmd === "publish") {
  if (typeof o.aab !== "string" || !fs.existsSync(o.aab)) die("no such file: --aab " + o.aab);
  if (o.rollout === "full") status = "completed";
  else if (o.rollout !== undefined) {
    fraction = Number(o.rollout) / 100;
    if (!(fraction > 0 && fraction < 1)) die("--rollout must be a number from 1 to 99, or the word full");
    status = "inProgress";
  }
  if (o.priority !== undefined) priority = Number(o.priority);
  if (!Number.isInteger(priority) || priority < 0 || priority > 5) die("--priority must be from 0 to 5");
  if (o.notes) notes = fs.readFileSync(o.notes, "utf8").replace(/^\uFEFF/, "").trim();
  if ([...notes].length > 500) die("the release notes are longer than 500 characters");
}

const key = JSON.parse(fs.readFileSync(o.key, "utf8").replace(/^\uFEFF/, ""));
const HOST = process.env.PLAY_API || "https://androidpublisher.googleapis.com";
const TOKEN = process.env.PLAY_TOKEN_URL || "https://oauth2.googleapis.com/token";

async function send(url, init) {
  const r = await fetch(url, init);
  const t = await r.text();
  let j = {};
  try { j = t ? JSON.parse(t) : {}; } catch { j = { raw: t.slice(0, 300) }; }
  if (!r.ok) {
    const e = new Error(r.status + " " + (j.error?.message || j.error_description || j.raw || "unknown error"));
    e.status = r.status;
    throw e;
  }
  return j;
}
async function login() {
  const b = (x) => Buffer.from(JSON.stringify(x)).toString("base64url");
  const now = Math.floor(Date.now() / 1000);
  const head = b({ alg: "RS256", typ: "JWT" }) + "." + b({
    iss: key.client_email, scope: "https://www.googleapis.com/auth/androidpublisher",
    aud: "https://oauth2.googleapis.com/token", iat: now, exp: now + 3000 });
  const jwt = head + "." + crypto.sign("sha256", Buffer.from(head), key.private_key).toString("base64url");
  const r = await send(TOKEN, { method: "POST", headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: jwt }) });
  return r.access_token;
}

let edit = null, base = "", auth = {};
const call = (method, path, body) => send(base + path, { method,
  headers: { ...auth, ...(body ? { "content-type": "application/json" } : {}) }, body: body ? JSON.stringify(body) : undefined });

function show(tracks) {
  for (const t of tracks) {
    console.log(t.track);
    for (const r of t.releases || []) {
      const part = r.userFraction ? " " + Math.round(r.userFraction * 100) + "%" : "";
      console.log(`  ${(r.status + part).padEnd(16)} code ${(r.versionCodes || []).join(", ") || "-"}  ${r.name || ""}  priority ${r.inAppUpdatePriority || 0}`);
    }
  }
}

try {
  auth = { authorization: "Bearer " + await login() };
  base = `${HOST}/androidpublisher/v3/applications/${encodeURIComponent(o.app)}/edits`;
  edit = (await call("POST", "", {})).id;
  const all = (await call("GET", `/${edit}/tracks`)).tracks || [];
  if (cmd === "status") {
    show(all);
  } else {
    const mine = all.find((t) => t.track === o.track);
    if (!mine) throw new Error(`no track named "${o.track}". The names: ` + all.map((t) => t.track).join(", "));
    const live = (mine.releases || []).filter((r) => r.status === "completed");
    let releases;
    if (cmd === "halt") {
      const target = (mine.releases || []).find((r) => r.status === "inProgress") || live[0];
      if (!target) throw new Error("nothing is live on this track");
      releases = [{ ...target, status: "halted" }, ...live.filter((r) => r !== target)];
    } else {
      const up = await send(`${HOST}/upload/androidpublisher/v3/applications/${encodeURIComponent(o.app)}/edits/${edit}/bundles?uploadType=media`,
        { method: "POST", headers: { ...auth, "content-type": "application/octet-stream" }, body: fs.readFileSync(o.aab) });
      console.log("Uploaded: code " + up.versionCode);
      const r = { versionCodes: [String(up.versionCode)], status, inAppUpdatePriority: priority };
      if (fraction) r.userFraction = fraction;
      if (notes) r.releaseNotes = [{ language: typeof o.lang === "string" ? o.lang : "ar", text: notes }];
      releases = status === "completed" ? [r] : [r, ...live];
    }
    await call("PUT", `/${edit}/tracks/${encodeURIComponent(o.track)}`, { track: o.track, releases });
    await call("POST", `/${edit}:commit` + (o.hold ? "?changesNotSentForReview=true" : ""));
    edit = null;
    console.log(cmd === "halt" ? "Halted." : status === "draft"
      ? "Saved as a DRAFT. Finish it in Play Console." : "Sent. Follow it in Publishing overview.");
  }
} catch (e) {
  console.error("FAILED: " + e.message);
  if (/changesNotSentForReview/.test(e.message)) console.error("Run it again with --hold, then send the changes from Publishing overview.");
  else if (/already been used/.test(e.message)) console.error("Raise versionCode and build again.");
  else if (e.status === 401 || e.status === 403) console.error("The service account has no permission for this app: section 7.4");
  process.exitCode = 1;
} finally {
  // An edit that is not committed changes nothing. Delete it anyway
  if (edit) await call("DELETE", `/${edit}`).catch(() => {});
}
