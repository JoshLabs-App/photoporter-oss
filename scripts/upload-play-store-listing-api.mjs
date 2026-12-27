#!/usr/bin/env node
/**
 * Upload Play store listing text + graphics via Android Publisher API.
 *
 * ponytail: POST screenshots append — clear existing images in the edit before upload.
 * Use --text-only when you only changed title/short/full description.
 */
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

const ROOT = path.resolve(import.meta.dirname, "..");
const PACKAGE = "app.joshlabs.phonexfer";
const LOCALES = ["en-US", "zh-CN", "zh-TW"];
const FALLBACK_IMAGE_LOCALE = "en-US";
const META_ROOT = path.join(ROOT, "fastlane/metadata/android");
const MAX_PHONE_SCREENSHOTS = 8;

function imagesDir(locale) {
  const local = path.join(META_ROOT, locale, "images");
  if (fs.existsSync(path.join(local, "phoneScreenshots"))) return local;
  return path.join(META_ROOT, FALLBACK_IMAGE_LOCALE, "images");
}

const KEY_PATH =
  process.env.GOOGLE_SERVICE_ACCOUNT_KEY_PATH ||
  path.join(ROOT, "AA/google-play-service-account.json");

const args = process.argv.slice(2);
const TEXT_ONLY = args.includes("--text-only");
const IMAGES_ONLY = args.includes("--images-only");

function readText(locale, name) {
  return fs.readFileSync(path.join(META_ROOT, locale, name), "utf8").trim();
}

async function getAccessToken(sa) {
  const now = Math.floor(Date.now() / 1000);
  const header = Buffer.from(JSON.stringify({ alg: "RS256", typ: "JWT" })).toString("base64url");
  const claim = Buffer.from(
    JSON.stringify({
      iss: sa.client_email,
      scope: "https://www.googleapis.com/auth/androidpublisher",
      aud: sa.token_uri,
      iat: now,
      exp: now + 3600,
    }),
  ).toString("base64url");
  const input = `${header}.${claim}`;
  const sign = crypto.createSign("RSA-SHA256").update(input).sign(sa.private_key, "base64url");
  const jwt = `${input}.${sign}`;
  const res = await fetch(sa.token_uri, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: `grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer&assertion=${jwt}`,
  });
  const json = await res.json();
  if (!json.access_token) throw new Error(`Auth failed: ${JSON.stringify(json)}`);
  return json.access_token;
}

async function api(token, method, url, body, contentType) {
  const headers = { Authorization: `Bearer ${token}` };
  let payload;
  if (body !== undefined) {
    if (Buffer.isBuffer(body)) {
      headers["Content-Type"] = contentType || "application/octet-stream";
      payload = body;
    } else {
      headers["Content-Type"] = "application/json";
      payload = JSON.stringify(body);
    }
  }
  const res = await fetch(url, { method, headers, body: payload });
  const text = await res.text();
  let json;
  try {
    json = text ? JSON.parse(text) : {};
  } catch {
    json = { raw: text };
  }
  if (!res.ok) {
    throw new Error(`${method} ${url} → ${res.status}: ${text.slice(0, 500)}`);
  }
  return json;
}

function editUrl(editId, suffix) {
  return `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PACKAGE}/edits/${editId}${suffix}`;
}

async function clearListingImages(token, editId, locale, imageType) {
  const listed = await api(token, "GET", editUrl(editId, `/listings/${locale}/${imageType}`));
  const images = listed.images ?? [];
  for (const image of images) {
    if (!image.id) continue;
    await api(token, "DELETE", editUrl(editId, `/listings/${locale}/${imageType}/${image.id}`));
  }
  if (images.length > 0) {
    console.log(`→ Cleared ${images.length} existing ${locale}/${imageType}`);
  }
}

async function uploadImage(token, editId, locale, imageType, filePath) {
  const buf = fs.readFileSync(filePath);
  const url = `https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/${PACKAGE}/edits/${editId}/listings/${locale}/${imageType}?uploadType=media`;
  return api(token, "POST", url, buf, "image/png");
}

async function replaceImagesFromDir(token, editId, locale, imageType, dir, maxCount) {
  if (!fs.existsSync(dir)) return;
  await clearListingImages(token, editId, locale, imageType);
  const files = fs
    .readdirSync(dir)
    .filter((f) => /\.(png|jpe?g|webp)$/i.test(f))
    .sort()
    .slice(0, maxCount ?? Number.POSITIVE_INFINITY);
  for (const file of files) {
    await uploadImage(token, editId, locale, imageType, path.join(dir, file));
  }
  if (files.length > 0) {
    console.log(`→ ${locale}/${imageType}: uploaded ${files.length}`);
  }
}

async function upsertListingText(token, editId, locale) {
  const metaDir = path.join(META_ROOT, locale);
  if (!fs.existsSync(path.join(metaDir, "title.txt"))) {
    console.log(`→ skip listing text ${locale} (missing title.txt)`);
    return;
  }
  await api(token, "PUT", editUrl(editId, `/listings/${locale}`), {
    title: readText(locale, "title.txt"),
    shortDescription: readText(locale, "short_description.txt"),
    fullDescription: readText(locale, "full_description.txt"),
  });
  console.log(`→ Listing text updated (${locale})`);
}

async function main() {
  if (!fs.existsSync(KEY_PATH)) {
    throw new Error(`Missing Play key: ${KEY_PATH}`);
  }
  const sa = JSON.parse(fs.readFileSync(KEY_PATH, "utf8"));
  const token = await getAccessToken(sa);
  const base = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PACKAGE}`;

  const edit = await api(token, "POST", `${base}/edits`, {});
  const editId = edit.id;
  console.log(`→ Edit ${editId}`);

  if (!IMAGES_ONLY) {
    for (const locale of LOCALES) {
      await upsertListingText(token, editId, locale);
    }
  }

  if (!TEXT_ONLY) {
    const localesForImages = LOCALES.filter((locale) =>
      fs.existsSync(path.join(META_ROOT, locale, "title.txt")),
    );
    for (const locale of localesForImages) {
      const images = imagesDir(locale);
      if (fs.existsSync(path.join(images, "icon.png"))) {
        await clearListingImages(token, editId, locale, "icon");
        await uploadImage(token, editId, locale, "icon", path.join(images, "icon.png"));
        console.log(`→ ${locale}/icon uploaded`);
      }
      if (fs.existsSync(path.join(images, "featureGraphic.png"))) {
        await clearListingImages(token, editId, locale, "featureGraphic");
        await uploadImage(
          token,
          editId,
          locale,
          "featureGraphic",
          path.join(images, "featureGraphic.png"),
        );
        console.log(`→ ${locale}/featureGraphic uploaded`);
      }
      await replaceImagesFromDir(
        token,
        editId,
        locale,
        "phoneScreenshots",
        path.join(images, "phoneScreenshots"),
        MAX_PHONE_SCREENSHOTS,
      );
      await replaceImagesFromDir(
        token,
        editId,
        locale,
        "sevenInchScreenshots",
        path.join(images, "sevenInchScreenshots"),
      );
      await replaceImagesFromDir(
        token,
        editId,
        locale,
        "tenInchScreenshots",
        path.join(images, "tenInchScreenshots"),
      );
    }
  }

  // Prefer staging when managed publishing is on; fall back to auto-review.
  try {
    const committed = await api(
      token,
      "POST",
      `${base}/edits/${editId}:commit?changesNotSentForReview=true`,
      {},
    );
    console.log("→ Committed (not sent for review):", committed.id ?? "ok");
  } catch (err) {
    const msg = err instanceof Error ? err.message : String(err);
    if (!msg.includes("changesNotSentForReview")) throw err;
    const committed = await api(token, "POST", `${base}/edits/${editId}:commit`, {});
    console.log("→ Committed:", committed.id ?? "ok");
  }
}

main().catch((err) => {
  console.error(err instanceof Error ? err.message : err);
  process.exit(1);
});
