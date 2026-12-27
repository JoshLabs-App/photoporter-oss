#!/usr/bin/env node
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import https from "node:https";

const BUNDLE_ID = "app.joshlabs.phonexfer.mac";
const key = fs.readFileSync(
  pathJoin(os.homedir(), ".appstoreconnect/private_keys/AuthKey_YOUR_KEY_ID.p8"),
  "utf8",
);
const kid = "9HDA27WY8C";
const iss = "a56f0624-e4a4-438d-be5d-92403dd9969b";

function pathJoin(...parts) {
  return parts.join("/").replace(/\/+/g, "/");
}

function token() {
  const now = Math.floor(Date.now() / 1000);
  const h = Buffer.from(JSON.stringify({ alg: "ES256", kid, typ: "JWT" })).toString("base64url");
  const p = Buffer.from(JSON.stringify({ iss, iat: now, exp: now + 1200, aud: "appstoreconnect-v1" })).toString(
    "base64url",
  );
  const sig = crypto.sign("sha256", Buffer.from(`${h}.${p}`), { key, dsaEncoding: "ieee-p1363" }).toString("base64url");
  return `${h}.${p}.${sig}`;
}

https.get(
  `https://api.appstoreconnect.apple.com/v1/apps?filter[bundleId]=${encodeURIComponent(BUNDLE_ID)}&limit=1`,
  { headers: { Authorization: `Bearer ${token()}` } },
  (res) => {
    let raw = "";
    res.on("data", (c) => (raw += c));
    res.on("end", () => {
      const app = JSON.parse(raw).data?.[0];
      if (!app) {
        console.error("App not found");
        process.exit(1);
      }
      console.log(
        JSON.stringify(
          {
            name: app.attributes?.name,
            bundleId: app.attributes?.bundleId,
            appleId: app.id,
            appStoreUrl: `https://apps.apple.com/app/id${app.id}`,
          },
          null,
          2,
        ),
      );
    });
  },
);
