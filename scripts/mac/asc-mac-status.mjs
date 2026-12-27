#!/usr/bin/env node
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import https from "node:https";

const BUNDLE_ID = process.argv[2] || "app.joshlabs.phonexfer.mac";
const keyPath = `${os.homedir()}/.appstoreconnect/private_keys/AuthKey_YOUR_KEY_ID.p8`;
const kid = "9HDA27WY8C";
const iss = "a56f0624-e4a4-438d-be5d-92403dd9969b";

function token() {
  const key = fs.readFileSync(keyPath, "utf8");
  const now = Math.floor(Date.now() / 1000);
  const h = Buffer.from(JSON.stringify({ alg: "ES256", kid, typ: "JWT" })).toString("base64url");
  const p = Buffer.from(JSON.stringify({ iss, iat: now, exp: now + 1200, aud: "appstoreconnect-v1" })).toString(
    "base64url",
  );
  const sig = crypto.sign("sha256", Buffer.from(`${h}.${p}`), { key, dsaEncoding: "ieee-p1363" }).toString("base64url");
  return `${h}.${p}.${sig}`;
}

function get(path) {
  return new Promise((resolve, reject) => {
    https.get(`https://api.appstoreconnect.apple.com${path}`, { headers: { Authorization: `Bearer ${token()}` } }, (res) => {
      let raw = "";
      res.on("data", (c) => (raw += c));
      res.on("end", () => resolve({ status: res.statusCode, body: JSON.parse(raw || "{}") }));
    }).on("error", reject);
  });
}

const appRes = await get(`/v1/apps?filter[bundleId]=${encodeURIComponent(BUNDLE_ID)}&limit=1`);
const app = appRes.body.data?.[0];
console.log("APP", app?.id, app?.attributes?.name, app?.attributes?.bundleId);

const versions = await get(`/v1/apps/${app.id}/appStoreVersions?limit=20`);
console.log("\nVERSIONS:");
for (const v of versions.body.data ?? []) {
  console.log(`  ${v.attributes.platform} ${v.attributes.versionString} [${v.attributes.appStoreState}] id=${v.id}`);
}

const macVersion = (versions.body.data ?? []).find((v) => v.attributes.platform === "MAC_OS");
if (macVersion) {
  const locs = await get(`/v1/appStoreVersions/${macVersion.id}/appStoreVersionLocalizations?limit=10`);
  console.log("\nLOCALIZATIONS:");
  for (const l of locs.body.data ?? []) {
    console.log(`  ${l.attributes.locale}: desc=${!!l.attributes.description} keywords=${l.attributes.keywords ?? ""}`);
    const sets = await get(`/v1/appStoreVersionLocalizations/${l.id}/appScreenshotSets`);
    for (const s of sets.body.data ?? []) {
      const shots = await get(`/v1/appScreenshotSets/${s.id}/appScreenshots`);
      console.log(`    ${s.attributes.screenshotDisplayType}: ${shots.body.data?.length ?? 0} shots`);
    }
  }
  const builds = await get(`/v1/builds?filter[app]=${app.id}&limit=10&sort=-uploadedDate`);
  if ((builds.body.data ?? []).length === 0) {
    const pre = await get(`/v1/apps/${app.id}/preReleaseVersions?filter[platform]=MAC_OS&limit=5`);
    console.log("\nPRE_RELEASE:", JSON.stringify(pre.body.data?.map(d => d.attributes), null, 2));
    for (const pr of pre.body.data ?? []) {
      const b = await get(`/v1/preReleaseVersions/${pr.id}/builds?limit=5`);
      console.log("  builds for", pr.attributes.version, b.body.data?.map(x => x.attributes));
    }
  }
  console.log("\nBUILDS:");
  for (const b of builds.body.data ?? []) {
    console.log(`  ${b.attributes.version} (${b.attributes.uploadedDate}) [${b.attributes.processingState}] id=${b.id}`);
  }
}

const infos = await get(`/v1/apps/${app.id}/appInfos?limit=5`);
console.log("\nAPP INFOS:");
for (const i of infos.body.data ?? []) {
  const locs = await get(`/v1/appInfos/${i.id}/appInfoLocalizations?limit=10`);
  for (const l of locs.body.data ?? []) {
    console.log(`  ${l.attributes.locale}: name=${l.attributes.name} subtitle=${l.attributes.subtitle ?? ""}`);
  }
}
