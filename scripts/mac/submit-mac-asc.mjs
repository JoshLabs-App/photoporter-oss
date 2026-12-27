#!/usr/bin/env node
/** Submit PhotoPorter Desktop 1.0 for App Store review (after App Privacy is published). */
import crypto from "node:crypto";
import fs from "node:fs";
import https from "node:https";
import path from "node:path";

const APP_ID = "6805962527";
const VERSION_ID = "dd1d658d-f98e-4fbf-a0ec-c6a8dddbcae5";

const ASC_API_KEY_ID = "YOUR_KEY_ID";
const ASC_API_KEY_ISSUER_ID = "YOUR_ISSUER_ID";
const ASC_API_KEY_PATH = path.join(process.env.HOME, ".appstoreconnect/private_keys/AuthKey_YOUR_KEY_ID.p8");

function token() {
  const key = fs.readFileSync(ASC_API_KEY_PATH, "utf8");
  const now = Math.floor(Date.now() / 1000);
  const h = Buffer.from(JSON.stringify({ alg: "ES256", kid: ASC_API_KEY_ID, typ: "JWT" })).toString("base64url");
  const p = Buffer.from(JSON.stringify({ iss: ASC_API_KEY_ISSUER_ID, iat: now, exp: now + 1200, aud: "appstoreconnect-v1" })).toString("base64url");
  const sig = crypto.sign("sha256", Buffer.from(`${h}.${p}`), { key, dsaEncoding: "ieee-p1363" }).toString("base64url");
  return `${h}.${p}.${sig}`;
}

function api(method, apiPath, body) {
  return new Promise((resolve, reject) => {
    const req = https.request(
      `https://api.appstoreconnect.apple.com${apiPath}`,
      { method, headers: { Authorization: `Bearer ${token()}`, "Content-Type": "application/json" } },
      (res) => {
        let raw = "";
        res.on("data", (c) => (raw += c));
        res.on("end", () => resolve({ status: res.statusCode ?? 0, raw, body: raw ? JSON.parse(raw) : null }));
      },
    );
    req.on("error", reject);
    if (body) req.write(JSON.stringify(body));
    req.end();
  });
}

async function findOpenSubmission() {
  const r = await api("GET", `/v1/apps/${APP_ID}/reviewSubmissions?filter[platform]=MAC_OS&limit=5`);
  const open = (r.body?.data ?? []).find((row) => row.attributes?.state === "READY_FOR_REVIEW");
  return open?.id ?? null;
}

async function submitOnce() {
  let sid = await findOpenSubmission();
  if (!sid) {
    const r = await api("POST", "/v1/reviewSubmissions", {
      data: {
        type: "reviewSubmissions",
        attributes: { platform: "MAC_OS" },
        relationships: { app: { data: { type: "apps", id: APP_ID } } },
      },
    });
    if (r.status !== 201) throw new Error(`create review submission → ${r.status}: ${r.raw.slice(0, 600)}`);
    sid = r.body.data.id;
  }

  let r = await api("POST", "/v1/reviewSubmissionItems", {
    data: {
      type: "reviewSubmissionItems",
      relationships: {
        reviewSubmission: { data: { type: "reviewSubmissions", id: sid } },
        appStoreVersion: { data: { type: "appStoreVersions", id: VERSION_ID } },
      },
    },
  });
  if (r.status !== 201 && r.status !== 409) throw new Error(`review item → ${r.status}: ${r.raw.slice(0, 1200)}`);
  if (r.status === 409) {
    const raw = r.raw ?? "";
    if (raw.includes("APP_DATA_USAGES") || raw.includes("data usages")) {
      return { ok: false, reason: "privacy" };
    }
    throw new Error(`review item blocked → ${r.status}: ${raw.slice(0, 1200)}`);
  }

  r = await api("PATCH", `/v1/reviewSubmissions/${sid}`, {
    data: { type: "reviewSubmissions", id: sid, attributes: { submitted: true } },
  });
  if (r.status !== 200) throw new Error(`submit → ${r.status}: ${r.raw.slice(0, 800)}`);
  return { ok: true, state: r.body?.data?.attributes?.state, sid };
}

const waitMs = Number(process.env.ASC_SUBMIT_WAIT_MS ?? "0");
const intervalMs = Number(process.env.ASC_SUBMIT_POLL_MS ?? "15000");
const deadline = Date.now() + waitMs;

async function main() {
  for (;;) {
    try {
      const result = await submitOnce();
      if (result.ok) {
        console.log(`→ Submitted (state ${result.state}, submission ${result.sid})`);
        return;
      }
      if (result.reason === "privacy") {
        console.log("→ Waiting: publish App Privacy (Data Not Collected) in ASC web UI…");
      }
    } catch (e) {
      console.error(e instanceof Error ? e.message : e);
      process.exit(1);
    }
    if (Date.now() >= deadline) {
      console.log("→ Timed out. Run again after publishing App Privacy.");
      process.exit(2);
    }
    await new Promise((r) => setTimeout(r, intervalMs));
  }
}

main();
