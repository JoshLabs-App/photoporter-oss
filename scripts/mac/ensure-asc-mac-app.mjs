#!/usr/bin/env node
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import https from "node:https";

const BUNDLE_ID = "app.joshlabs.phonexfer.mac";
const ASC_API_KEY_ID = "YOUR_KEY_ID";
const ASC_API_KEY_ISSUER_ID = "YOUR_ISSUER_ID";
const ASC_API_KEY_PATH = pathJoin(os.homedir(), ".appstoreconnect/private_keys/AuthKey_YOUR_KEY_ID.p8");

function pathJoin(...parts) {
  return parts.join("/").replace(/\/+/g, "/");
}

function ascToken() {
  const key = fs.readFileSync(ASC_API_KEY_PATH, "utf8");
  const header = Buffer.from(JSON.stringify({ alg: "ES256", kid: ASC_API_KEY_ID, typ: "JWT" })).toString("base64url");
  const now = Math.floor(Date.now() / 1000);
  const payload = Buffer.from(
    JSON.stringify({ iss: ASC_API_KEY_ISSUER_ID, iat: now, exp: now + 1200, aud: "appstoreconnect-v1" }),
  ).toString("base64url");
  const sig = crypto
    .sign("sha256", Buffer.from(`${header}.${payload}`), { key, dsaEncoding: "ieee-p1363" })
    .toString("base64url");
  return `${header}.${payload}.${sig}`;
}

function ascRequest(method, apiPath, body) {
  return new Promise((resolve, reject) => {
    const req = https.request(
      `https://api.appstoreconnect.apple.com${apiPath}`,
      {
        method,
        headers: {
          Authorization: `Bearer ${ascToken()}`,
          "Content-Type": "application/json",
        },
      },
      (res) => {
        let raw = "";
        res.on("data", (chunk) => {
          raw += chunk;
        });
        res.on("end", () => resolve({ status: res.statusCode ?? 0, raw }));
      },
    );
    req.on("error", reject);
    if (body) req.write(JSON.stringify(body));
    req.end();
  });
}

async function main() {
  const existing = await ascRequest("GET", `/v1/apps?filter[bundleId]=${encodeURIComponent(BUNDLE_ID)}&limit=5`);
  const parsed = JSON.parse(existing.raw);
  const app = parsed.data?.find((entry) => entry.attributes?.bundleId === BUNDLE_ID);
  if (app) {
    console.log(JSON.stringify({ appleId: app.id, name: app.attributes?.name, bundleId: BUNDLE_ID }, null, 2));
    return;
  }

  const bundleRes = await ascRequest("GET", `/v1/bundleIds?filter[identifier]=${encodeURIComponent(BUNDLE_ID)}&limit=1`);
  const bundle = JSON.parse(bundleRes.raw).data?.[0];
  if (!bundle?.id) throw new Error(`Bundle ID not found: ${BUNDLE_ID}`);

  const create = await ascRequest("POST", "/v1/apps", {
    data: {
      type: "apps",
      attributes: {
        name: "PhotoPorter",
        bundleId: BUNDLE_ID,
        sku: "phonexfer-mac-2026",
        primaryLocale: "en-US",
      },
      relationships: {
        bundleId: { data: { type: "bundleIds", id: bundle.id } },
      },
    },
  });
  if (create.status >= 400) {
    throw new Error(`Create Mac app failed (${create.status}): ${create.raw}`);
  }
  const created = JSON.parse(create.raw).data;
  console.log(
    JSON.stringify(
      { appleId: created.id, name: created.attributes?.name, bundleId: created.attributes?.bundleId },
      null,
      2,
    ),
  );
}

main().catch((err) => {
  console.error(err?.message ?? err);
  process.exit(1);
});
