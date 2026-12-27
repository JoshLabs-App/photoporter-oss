#!/usr/bin/env node
/**
 * PhotoPorter Desktop — fill ASC listing, attach build, submit for review.
 */
import crypto from "node:crypto";
import fs from "node:fs";
import https from "node:https";
import path from "node:path";

const ROOT = path.resolve(import.meta.dirname, "../..");
const BUNDLE_ID = "app.joshlabs.phonexfer.mac";
const VERSION = "1.0";
const BUILD_ID = process.env.MAC_BUILD_ID || "YOUR_ISSUER_ID";
const SCREENSHOT = path.join(ROOT, "dist/store/mac-screenshots/01-receive-1280x800.png");

const ASC_API_KEY_ID = process.env.ASC_API_KEY_ID?.trim() || "YOUR_KEY_ID";
const ASC_API_KEY_ISSUER_ID =
  process.env.ASC_API_KEY_ISSUER_ID?.trim() || "YOUR_ISSUER_ID";
const ASC_API_KEY_PATH =
  process.env.ASC_API_KEY_PATH?.trim() ||
  path.join(process.env.HOME, ".appstoreconnect/private_keys/AuthKey_YOUR_KEY_ID.p8");

const COPY = {
  "en-US": {
    subtitle: "LAN inbox for Android & iPhone",
    description: `PhotoPorter Desktop is the receive inbox on your Mac — part of the same LAN transfer tool as PhotoPorter on Android phones and iPhone. Open it on a Mac, show the QR code, and pair from any sender on your Wi‑Fi or hotspot.

PLATFORMS
• Android — send & receive (phones and other Android inboxes)
• iPhone — send to Android or this Mac inbox
• Mac — receive inbox (this app)

Photos land in Pictures/PhoneInbox, videos in Movies/PhoneInbox, and hand‑picked files in Downloads/PhoneInbox.

HOW IT WORKS
1. Open PhotoPorter Desktop on the inbox Mac
2. On Android or iPhone, open PhotoPorter (Send) and scan the Mac QR code
3. New photos and videos copy while the sender app is open

• Receive only — Android and iPhone send, Mac collects
• Same QR pairing as the phone apps
• SHA‑256 verified before ACK
• No cloud, no account — LAN only
• English & 中文

Privacy: https://joshlabs.app/photo-porter/privacy/
Support: hello@joshlabs.app`,
    keywords: "photo,transfer,wifi,lan,inbox,copy,album,video,sync",
    whatsNew: "Initial Mac release — receive inbox for PhotoPorter senders on your LAN.",
  },
  "zh-Hans": {
    subtitle: "安卓与 iPhone 的 Mac 收箱",
    description: `PhotoPorter Desktop 是 Mac 上的收箱机——与安卓、iPhone 上的 PhotoPorter 同一套局域网传输工具。Mac 上打开 App 显示二维码，Wi‑Fi 或热点上的发送端扫码配对即可。

各端
• 安卓 — 可发可收
• iPhone — 发送到安卓或本 Mac 收箱
• Mac — 收箱机（本 App）

照片落入「图片/PhoneInbox」，视频落入「影片/PhoneInbox」，手选文件落入「下载/PhoneInbox」。

怎么用
1. Mac 打开 PhotoPorter Desktop，进入接收
2. 安卓或 iPhone 打开 PhotoPorter（发送），扫 Mac 二维码
3. 发送端 App 在前台时，新照片新视频自动拷过来

• 仅接收——安卓与 iPhone 发送，Mac 收箱
• 与手机端同一套二维码配对
• SHA‑256 校验通过才 ACK
• 无云、无账号——仅局域网
• 中英随系统

隐私：https://joshlabs.app/photo-porter/privacy/
支持：hello@joshlabs.app`,
    keywords: "相册,传输,WiFi,局域网,收箱,拷贝,照片,视频",
    whatsNew: "Mac 首版——局域网收箱机。",
  },
};

const REVIEW_NOTES = `Demo video (guideline 2.1): https://pub-441767b4801a408bb5e5528a2361c89e.r2.dev/demo-pairing-1.0.mp4
Filmed on physical devices. It shows the app running on a Mac, the initial QR pairing with PhotoPorter on an iPhone, a photo transfer, and the received file opened on the Mac.

This app does not require any dedicated accessory hardware. The other end of the pairing is the user's own iPhone or Android phone running our companion app, over the local network.

The Mac build is a receive-only inbox. Photos land in Pictures/PhoneInbox, videos in Movies/PhoneInbox, hand-picked files in Downloads/PhoneInbox. Transfers stay on the local network; JoshLabs operates no cloud relay. No account or demo login is needed.

To test: open PhotoPorter Desktop on a Mac, open PhotoPorter on an iPhone or Android phone on the same Wi-Fi, scan the QR code shown on the Mac, then send one photo.`;

function b64url(input) {
  return Buffer.from(input).toString("base64url");
}

function ascToken() {
  const header = b64url(JSON.stringify({ alg: "ES256", kid: ASC_API_KEY_ID, typ: "JWT" }));
  const now = Math.floor(Date.now() / 1000);
  const payload = b64url(
    JSON.stringify({ iss: ASC_API_KEY_ISSUER_ID, iat: now, exp: now + 1200, aud: "appstoreconnect-v1" }),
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
  throw new Error(`${label} → ${res.status}: ${String(res.raw).slice(0, 900)}`);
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

async function findApp() {
  const res = await ascRequest("GET", `/v1/apps?filter[bundleId]=${encodeURIComponent(BUNDLE_ID)}&limit=1`);
  if (res.status !== 200) fail("list apps", res);
  const app = res.body?.data?.[0];
  if (!app) throw new Error(`App not found: ${BUNDLE_ID}`);
  return app;
}

async function findVersion(appId) {
  const res = await ascRequest("GET", `/v1/apps/${appId}/appStoreVersions?filter[platform]=MAC_OS&limit=20`);
  if (res.status !== 200) fail("list versions", res);
  const match = (res.body?.data ?? []).find((v) => v.attributes?.versionString === VERSION);
  if (!match) throw new Error(`No Mac version ${VERSION}`);
  return match;
}

async function ensureVersionLocalization(versionId, locale) {
  const res = await ascRequest(
    "GET",
    `/v1/appStoreVersions/${versionId}/appStoreVersionLocalizations?filter[locale]=${encodeURIComponent(locale)}&limit=1`,
  );
  if (res.status !== 200) fail(`list loc ${locale}`, res);
  if (res.body?.data?.[0]) return res.body.data[0];
  const created = await ascRequest("POST", "/v1/appStoreVersionLocalizations", {
    data: {
      type: "appStoreVersionLocalizations",
      attributes: { locale },
      relationships: { appStoreVersion: { data: { type: "appStoreVersions", id: versionId } } },
    },
  });
  if (created.status !== 201) fail(`create loc ${locale}`, created);
  return created.body.data;
}

async function patchVersionLocalization(locId, locale) {
  const text = COPY[locale];
  const res = await ascRequest("PATCH", `/v1/appStoreVersionLocalizations/${locId}`, {
    data: {
      type: "appStoreVersionLocalizations",
      id: locId,
      attributes: {
        description: text.description,
        keywords: text.keywords,
        supportUrl: "https://joshlabs.app/photo-porter/",
        marketingUrl: "https://joshlabs.app/photo-porter/",
      },
    },
  });
  if (res.status !== 200) fail(`patch loc ${locale}`, res);
  console.log(`→ ${locale} listing text updated`);
}

async function findAppInfo(appId) {
  const res = await ascRequest("GET", `/v1/apps/${appId}/appInfos?limit=5`);
  if (res.status !== 200) fail("list app infos", res);
  return res.body?.data?.[0];
}

async function ensureInfoLocalization(infoId, locale) {
  const res = await ascRequest(
    "GET",
    `/v1/appInfos/${infoId}/appInfoLocalizations?filter[locale]=${encodeURIComponent(locale)}&limit=1`,
  );
  if (res.status !== 200) fail(`list info loc ${locale}`, res);
  if (res.body?.data?.[0]) return res.body.data[0];
  const created = await ascRequest("POST", "/v1/appInfoLocalizations", {
    data: {
      type: "appInfoLocalizations",
      attributes: { locale },
      relationships: { appInfo: { data: { type: "appInfos", id: infoId } } },
    },
  });
  if (created.status !== 201) fail(`create info loc ${locale}`, created);
  return created.body.data;
}

async function patchSubtitle(infoLocId, locale) {
  const res = await ascRequest("PATCH", `/v1/appInfoLocalizations/${infoLocId}`, {
    data: {
      type: "appInfoLocalizations",
      id: infoLocId,
      attributes: { subtitle: COPY[locale].subtitle },
    },
  });
  if (res.status !== 200) fail(`patch subtitle ${locale}`, res);
  console.log(`→ ${locale} subtitle updated`);
}

async function ensureScreenshotSet(locId, displayType) {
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
  if (created.status !== 201) fail(`create screenshot set ${displayType}`, created);
  return created.body.data.id;
}

async function clearSet(setId) {
  const list = await ascRequest("GET", `/v1/appScreenshotSets/${setId}/appScreenshots`);
  if (list.status !== 200) fail("list screenshots", list);
  for (const shot of list.body?.data ?? []) {
    await ascRequest("DELETE", `/v1/appScreenshots/${shot.id}`);
  }
}

async function uploadScreenshot(setId, filePath) {
  const buf = fs.readFileSync(filePath);
  const reserve = await ascRequest("POST", "/v1/appScreenshots", {
    data: {
      type: "appScreenshots",
      attributes: { fileName: path.basename(filePath), fileSize: buf.length },
      relationships: { appScreenshotSet: { data: { type: "appScreenshotSets", id: setId } } },
    },
  });
  if (reserve.status !== 201) fail("reserve screenshot", reserve);
  const shot = reserve.body.data;
  const op = shot.attributes.uploadOperations?.[0];
  if (!op?.url) throw new Error("No upload URL");
  const headers = Object.fromEntries((op.requestHeaders ?? []).map((h) => [h.name, h.value]));
  headers["Content-Length"] = String(buf.length);
  const uploaded = await putUpload(op.url, headers, buf);
  if (uploaded.status >= 300) fail("upload bytes", { status: uploaded.status, raw: uploaded.raw });
  const commit = await ascRequest("PATCH", `/v1/appScreenshots/${shot.id}`, {
    data: { type: "appScreenshots", id: shot.id, attributes: { uploaded: true } },
  });
  if (commit.status !== 200) fail("commit screenshot", commit);
  console.log(`→ screenshot uploaded (${path.basename(filePath)})`);
}

async function attachBuild(versionId, buildId) {
  const res = await ascRequest("PATCH", `/v1/appStoreVersions/${versionId}`, {
    data: {
      type: "appStoreVersions",
      id: versionId,
      relationships: { build: { data: { type: "builds", id: buildId } } },
    },
  });
  if (res.status !== 200) fail("attach build", res);
  console.log(`→ build ${buildId} attached`);
}

async function ensureReviewDetail(versionId) {
  const list = await ascRequest("GET", `/v1/appStoreVersions/${versionId}/appStoreReviewDetail`);
  if (list.status === 200 && list.body?.data) {
    const id = list.body.data.id;
    const patch = await ascRequest("PATCH", `/v1/appStoreReviewDetails/${id}`, {
      data: {
        type: "appStoreReviewDetails",
        id,
        attributes: {
          notes: REVIEW_NOTES,
          contactEmail: "hello@joshlabs.app",
          contactFirstName: "Joshua",
          contactLastName: "Zeng",
        },
      },
    });
    if (patch.status === 200) {
      console.log("→ review notes updated");
      return;
    }
  }
  const created = await ascRequest("POST", "/v1/appStoreReviewDetails", {
    data: {
      type: "appStoreReviewDetails",
      attributes: {
        notes: REVIEW_NOTES,
        contactEmail: "hello@joshlabs.app",
        contactFirstName: "Joshua",
        contactLastName: "Zeng",
      },
      relationships: { appStoreVersion: { data: { type: "appStoreVersions", id: versionId } } },
    },
  });
  if (created.status === 201) {
    console.log("→ review notes created");
    return;
  }
  console.log(`→ review notes skip (${created.status})`);
}

async function setEncryption(buildId) {
  const res = await ascRequest("PATCH", `/v1/builds/${buildId}`, {
    data: {
      type: "builds",
      id: buildId,
      attributes: { usesNonExemptEncryption: false },
    },
  });
  if (res.status === 200) {
    console.log("→ export compliance: usesNonExemptEncryption=false");
    return;
  }
  console.log(`→ export compliance skip (${res.status})`);
}

async function setAgeRating(appInfoId) {
  const list = await ascRequest("GET", `/v1/appInfos/${appInfoId}/ageRatingDeclaration`);
  let id = list.body?.data?.id;
  if (!id) {
    const created = await ascRequest("POST", "/v1/ageRatingDeclarations", {
      data: {
        type: "ageRatingDeclarations",
        attributes: {
          alcoholTobaccoOrDrugUseOrReferences: "NONE",
          contests: "NONE",
          gamblingSimulated: "NONE",
          gunsOrOtherWeapons: "NONE",
          horrorOrFearThemes: "NONE",
          matureOrSuggestiveThemes: "NONE",
          medicalOrTreatmentInformation: "NONE",
          profanityOrCrudeHumor: "NONE",
          sexualContentGraphicAndNudity: "NONE",
          sexualContentOrNudity: "NONE",
          violenceCartoonOrFantasy: "NONE",
          violenceRealistic: "NONE",
          violenceRealisticProlongedGraphicOrSadistic: "NONE",
          gambling: false,
          lootBox: false,
          unrestrictedWebAccess: false,
          messagingAndChat: false,
          advertising: false,
          parentalControls: false,
          userGeneratedContent: false,
          healthOrWellnessTopics: false,
        },
        relationships: { appInfo: { data: { type: "appInfos", id: appInfoId } } },
      },
    });
    if (created.status === 201) {
      console.log("→ age rating created");
      return;
    }
    id = created.body?.data?.id;
  }
  if (!id) {
    console.log("→ age rating skip");
    return;
  }
  const patch = await ascRequest("PATCH", `/v1/ageRatingDeclarations/${id}`, {
    data: {
      type: "ageRatingDeclarations",
      id,
      attributes: {
        alcoholTobaccoOrDrugUseOrReferences: "NONE",
        contests: "NONE",
        gamblingSimulated: "NONE",
        gunsOrOtherWeapons: "NONE",
        horrorOrFearThemes: "NONE",
        matureOrSuggestiveThemes: "NONE",
        medicalOrTreatmentInformation: "NONE",
        profanityOrCrudeHumor: "NONE",
        sexualContentGraphicAndNudity: "NONE",
        sexualContentOrNudity: "NONE",
        violenceCartoonOrFantasy: "NONE",
        violenceRealistic: "NONE",
        violenceRealisticProlongedGraphicOrSadistic: "NONE",
        gambling: false,
        lootBox: false,
        unrestrictedWebAccess: false,
        messagingAndChat: false,
        advertising: false,
        parentalControls: false,
        userGeneratedContent: false,
        healthOrWellnessTopics: false,
      },
    },
  });
  if (patch.status === 200) console.log("→ age rating updated");
  else console.log(`→ age rating skip (${patch.status})`);
}

async function submit(appId, versionId) {
  const existing = await ascRequest(
    "GET",
    `/v1/reviewSubmissions?filter[app]=${appId}&filter[platform]=MAC_OS&filter[state]=READY_FOR_REVIEW&limit=1`,
  );
  let submissionId = existing.body?.data?.[0]?.id;
  if (!submissionId) {
    const created = await ascRequest("POST", "/v1/reviewSubmissions", {
      data: {
        type: "reviewSubmissions",
        attributes: { platform: "MAC_OS" },
        relationships: { app: { data: { type: "apps", id: appId } } },
      },
    });
    if (created.status !== 201) {
      console.log(`→ review submission create ${created.status}: ${String(created.raw).slice(0, 400)}`);
      return;
    }
    submissionId = created.body.data.id;
    console.log(`→ review submission ${submissionId}`);
  }

  const item = await ascRequest("POST", "/v1/reviewSubmissionItems", {
    data: {
      type: "reviewSubmissionItems",
      relationships: {
        reviewSubmission: { data: { type: "reviewSubmissions", id: submissionId } },
        appStoreVersion: { data: { type: "appStoreVersions", id: versionId } },
      },
    },
  });
  if (item.status !== 201 && item.status !== 409) {
    console.log(`→ review item ${item.status}: ${String(item.raw).slice(0, 400)}`);
    return;
  }

  const done = await ascRequest("PATCH", `/v1/reviewSubmissions/${submissionId}`, {
    data: {
      type: "reviewSubmissions",
      id: submissionId,
      attributes: { submitted: true },
    },
  });
  if (done.status === 200) {
    console.log(`→ SUBMITTED FOR REVIEW [${done.body?.data?.attributes?.state ?? "submitted"}]`);
    return;
  }
  console.log(`→ submit patch ${done.status}: ${String(done.raw).slice(0, 600)}`);
}

async function uploadScreensForLocale(locId, locale) {
  if (!fs.existsSync(SCREENSHOT)) throw new Error(`Missing screenshot: ${SCREENSHOT}`);
  for (const displayType of ["APP_DESKTOP", "APP_MAC"]) {
    try {
      const setId = await ensureScreenshotSet(locId, displayType);
      await clearSet(setId);
      await uploadScreenshot(setId, SCREENSHOT);
      console.log(`→ ${locale} ${displayType} OK`);
      return;
    } catch (err) {
      console.log(`→ ${displayType} skipped: ${err instanceof Error ? err.message.slice(0, 120) : err}`);
    }
  }
}

async function main() {
  const app = await findApp();
  const version = await findVersion(app.id);
  console.log(`→ ${app.attributes.name} ${version.attributes.versionString} [${version.attributes.appStoreState}]`);

  const info = await findAppInfo(app.id);
  for (const locale of Object.keys(COPY)) {
    const loc = await ensureVersionLocalization(version.id, locale);
    await patchVersionLocalization(loc.id, locale);
    await uploadScreensForLocale(loc.id, locale);
    const infoLoc = await ensureInfoLocalization(info.id, locale);
    await patchSubtitle(infoLoc.id, locale);
  }

  await attachBuild(version.id, BUILD_ID);
  await setEncryption(BUILD_ID);
  await setAgeRating(info.id);
  await ensureReviewDetail(version.id);
  await submit(app.id, version.id);
}

main().catch((err) => {
  console.error(err instanceof Error ? err.message : err);
  process.exit(1);
});
