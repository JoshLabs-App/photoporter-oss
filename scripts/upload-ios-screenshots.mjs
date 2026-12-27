#!/usr/bin/env node
/**
 * Replace App Store screenshots for the current version localizations.
 * Reads PNG files from the given directories.
 */
import crypto from "node:crypto";
import fs from "node:fs";
import https from "node:https";
import path from "node:path";

const ROOT = path.resolve(import.meta.dirname, "..");
const BUNDLE_ID = "app.joshlabs.phonexfer";
const LOCALES = [
  { locale: "en-US", dir: path.join(ROOT, "dist/store/ios-screenshots-1290x2796") },
  { locale: "zh-Hans", dir: path.join(ROOT, "dist/store/ios-screenshots-1290x2796") },
];

const ASC_API_KEY_ID = process.env.ASC_API_KEY_ID?.trim() || "YOUR_KEY_ID";
const ASC_API_KEY_ISSUER_ID =
  process.env.ASC_API_KEY_ISSUER_ID?.trim() || "YOUR_ISSUER_ID";
const ASC_API_KEY_PATH =
  process.env.ASC_API_KEY_PATH?.trim() ||
  path.join(ROOT, "../01AskBible/AA/AuthKey_YOUR_KEY_ID.p8");

function b64url(input) {
  return Buffer.from(input).toString("base64url");
}

function ascToken() {
  const header = b64url(JSON.stringify({ alg: "ES256", kid: ASC_API_KEY_ID, typ: "JWT" }));
  const now = Math.floor(Date.now() / 1000);
  const payload = b64url(
    JSON.stringify({
      iss: ASC_API_KEY_ISSUER_ID,
      iat: now,
      exp: now + 1200,
      aud: "appstoreconnect-v1",
    }),
  );
  const data = `${header}.${payload}`;
  const key = fs.readFileSync(ASC_API_KEY_PATH, "utf8");
  const sig = crypto.sign("sha256", Buffer.from(data), { key, dsaEncoding: "ieee-p1363" });
  return `${data}.${sig.toString("base64url")}`;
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
        res.on("end", () => {
          let parsed = null;
          try {
            parsed = raw ? JSON.parse(raw) : null;
          } catch {
            parsed = raw;
          }
          resolve({ status: res.statusCode ?? 0, body: parsed, raw });
        });
      },
    );
    req.on("error", reject);
    if (body) req.write(JSON.stringify(body));
    req.end();
  });
}

function fail(label, res) {
  throw new Error(
    `${label} → ${res.status}: ${typeof res.raw === "string" ? res.raw.slice(0, 800) : JSON.stringify(res.body)}`,
  );
}

function listPngs(dir) {
  if (!fs.existsSync(dir)) return [];
  return fs
    .readdirSync(dir)
    .filter((f) => /\.png$/i.test(f))
    .sort()
    .map((f) => path.join(dir, f));
}

async function findApp() {
  const res = await ascRequest("GET", `/v1/apps?filter[bundleId]=${encodeURIComponent(BUNDLE_ID)}&limit=1`);
  if (res.status !== 200) fail("list apps", res);
  const app = res.body?.data?.[0];
  if (!app) throw new Error(`App not found: ${BUNDLE_ID}`);
  return app;
}

async function findVersion(appId) {
  const target = "1.0.3";
  const res = await ascRequest("GET", `/v1/apps/${appId}/appStoreVersions?filter[platform]=IOS&limit=20`);
  if (res.status !== 200) fail("list versions", res);
  const match = (res.body?.data ?? []).find((v) => v.attributes?.versionString === target);
  if (!match) throw new Error(`No App Store version ${target}`);
  return match;
}

async function findLocalization(versionId, locale) {
  const res = await ascRequest(
    "GET",
    `/v1/appStoreVersions/${versionId}/appStoreVersionLocalizations?filter[locale]=${encodeURIComponent(locale)}&limit=1`,
  );
  if (res.status !== 200) fail(`list loc ${locale}`, res);
  return res.body?.data?.[0] ?? null;
}

async function ensureSet(locId, displayType) {
  const list = await ascRequest("GET", `/v1/appStoreVersionLocalizations/${locId}/appScreenshotSets`);
  if (list.status !== 200) fail("list screenshot sets", list);
  const existing = (list.body?.data ?? []).find((s) => s.attributes?.screenshotDisplayType === displayType);
  if (existing) return existing.id;
  const created = await ascRequest("POST", "/v1/appScreenshotSets", {
    data: {
      type: "appScreenshotSets",
      attributes: { screenshotDisplayType: displayType },
      relationships: {
        appStoreVersionLocalization: { data: { type: "appStoreVersionLocalizations", id: locId } },
      },
    },
  });
  if (created.status !== 201) fail(`create set ${displayType}`, created);
  return created.body.data.id;
}

async function clearSet(setId) {
  const list = await ascRequest("GET", `/v1/appScreenshotSets/${setId}/appScreenshots`);
  if (list.status !== 200) fail("list screenshots", list);
  for (const shot of list.body?.data ?? []) {
    const del = await ascRequest("DELETE", `/v1/appScreenshots/${shot.id}`);
    if (del.status !== 204 && del.status !== 200) fail(`delete screenshot ${shot.id}`, del);
  }
}

function putUpload(url, headers, body) {
  return new Promise((resolve, reject) => {
    const req = https.request(url, { method: "PUT", headers }, (res) => {
      let raw = "";
      res.on("data", (chunk) => {
        raw += chunk;
      });
      res.on("end", () => resolve({ status: res.statusCode ?? 0, raw }));
    });
    req.on("error", reject);
    req.write(body);
    req.end();
  });
}

async function uploadShot(setId, filePath) {
  const buf = fs.readFileSync(filePath);
  const reserve = await ascRequest("POST", "/v1/appScreenshots", {
    data: {
      type: "appScreenshots",
      attributes: { fileName: path.basename(filePath), fileSize: buf.length },
      relationships: { appScreenshotSet: { data: { type: "appScreenshotSets", id: setId } } },
    },
  });
  if (reserve.status !== 201) fail(`reserve ${path.basename(filePath)}`, reserve);
  const shot = reserve.body.data;
  const op = shot.attributes.uploadOperations?.[0];
  if (!op?.url) throw new Error(`No upload URL for ${filePath}`);
  const headers = Object.fromEntries((op.requestHeaders ?? []).map((h) => [h.name, h.value]));
  headers["Content-Length"] = String(buf.length);
  const uploaded = await putUpload(op.url, headers, buf);
  if (uploaded.status >= 300) {
    throw new Error(`upload ${path.basename(filePath)} → ${uploaded.status}: ${uploaded.raw.slice(0, 300)}`);
  }
  const commit = await ascRequest("PATCH", `/v1/appScreenshots/${shot.id}`, {
    data: {
      type: "appScreenshots",
      id: shot.id,
      attributes: { uploaded: true },
    },
  });
  if (commit.status !== 200) fail(`commit ${path.basename(filePath)}`, commit);
  console.log(`   uploaded ${path.basename(filePath)}`);
}

async function replaceSet(locId, displayType, files) {
  if (!files.length) return;
  const setId = await ensureSet(locId, displayType);
  await clearSet(setId);
  for (const file of files) {
    await uploadShot(setId, file);
  }
  console.log(`→ ${displayType}: ${files.length} screenshots`);
}

async function tryReplaceSet(locId, displayType, files) {
  if (!files.length) return;
  try {
    await replaceSet(locId, displayType, files);
  } catch (err) {
    const message = err instanceof Error ? err.message : String(err);
    console.log(`→ ${displayType} skipped: ${message.slice(0, 180)}`);
  }
}

async function main() {
  const app = await findApp();
  const version = await findVersion(app.id);
  console.log(`→ ${version.attributes.versionString} [${version.attributes.appStoreState}]`);

  for (const { locale, dir } of LOCALES) {
    const loc = await findLocalization(version.id, locale);
    if (!loc) {
      console.log(`→ skip ${locale} (no localization)`);
      continue;
    }
    const iphone61 = listPngs(path.join(dir, "iphone61"));
    const iphone65 = listPngs(path.join(dir, "iphone65"));
    const iphone69 = listPngs(path.join(dir, "iphone69"));
    const ipad = listPngs(path.join(dir, "ipad"));
    if (!iphone61.length && !iphone65.length && !iphone69.length && !ipad.length) {
      throw new Error(`No screenshots for ${locale} in ${dir}`);
    }
    console.log(`→ ${locale}`);
    await tryReplaceSet(loc.id, "APP_IPHONE_61", iphone61);
    await tryReplaceSet(loc.id, "APP_IPHONE_65", iphone65);
    await tryReplaceSet(loc.id, "APP_IPAD_PRO_3GEN_129", ipad);
  }
  console.log("Done. App Store screenshots updated.");
}

main().catch((err) => {
  console.error(err instanceof Error ? err.message : err);
  process.exit(1);
});
