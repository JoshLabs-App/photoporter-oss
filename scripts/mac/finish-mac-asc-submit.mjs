#!/usr/bin/env node
/** Fill remaining Mac ASC metadata and submit for review. */
import crypto from "node:crypto";
import fs from "node:fs";
import https from "node:https";
import path from "node:path";

const APP_ID = "6805962527";
const VERSION_ID = "dd1d658d-f98e-4fbf-a0ec-c6a8dddbcae5";
const INFO_ID = "c93eacd7-2edd-463a-9ecb-8ccd04299ad1";
const BUILD_ID = "bed3fabc-4877-4d0d-aeed-5a0a0f509eae";
const INFO_LOCS = {
  "en-US": "ff19b406-005d-4a3e-9030-ba2431281fd4",
  "zh-Hans": "e6b3788c-59da-4eac-afa8-6f6daf642982",
};
const REVIEW_NOTES =
  "Mac build is receive-only (inbox). Pair by scanning the Mac QR from PhotoPorter Send on a phone on the same Wi‑Fi. No cloud relay.";
const REVIEW_CONTACT = {
  contactEmail: "hello@joshlabs.app",
  contactFirstName: "Joshua",
  contactLastName: "Zeng",
  contactPhone: "+12898885550",
  demoAccountRequired: false,
};
const BASE_TERRITORY = "USA";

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

const AGE = {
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
  ageAssurance: false,
  advertising: false,
  parentalControls: false,
  userGeneratedContent: false,
  healthOrWellnessTopics: false,
};

async function step(label, fn) {
  try {
    await fn();
  } catch (e) {
    console.log(`→ ${label} error: ${e.message?.slice(0, 120) ?? e}`);
  }
}

await step("content rights", async () => {
  const r = await api("PATCH", `/v1/apps/${APP_ID}`, {
    data: { type: "apps", id: APP_ID, attributes: { contentRightsDeclaration: "DOES_NOT_USE_THIRD_PARTY_CONTENT" } },
  });
  console.log(`→ content rights ${r.status}`);
});

await step("copyright", async () => {
  const r = await api("PATCH", `/v1/appStoreVersions/${VERSION_ID}`, {
    data: { type: "appStoreVersions", id: VERSION_ID, attributes: { copyright: "2026 Joshua Zeng" } },
  });
  console.log(`→ copyright ${r.status}`);
});

await step("primary category", async () => {
  const r = await api("PATCH", `/v1/appInfos/${INFO_ID}`, {
    data: {
      type: "appInfos",
      id: INFO_ID,
      relationships: { primaryCategory: { data: { type: "appCategories", id: "PHOTO_AND_VIDEO" } } },
    },
  });
  console.log(`→ primary category ${r.status}`);
});

for (const [locale, id] of Object.entries(INFO_LOCS)) {
  await step(`privacy url ${locale}`, async () => {
    const r = await api("PATCH", `/v1/appInfoLocalizations/${id}`, {
      data: {
        type: "appInfoLocalizations",
        id,
        attributes: { privacyPolicyUrl: "https://joshlabs.app/photo-porter/privacy/" },
      },
    });
    console.log(`→ privacy url ${locale} ${r.status}`);
  });
}

await step("age rating appInfo", async () => {
  let r = await api("GET", `/v1/appInfos/${INFO_ID}/ageRatingDeclaration`);
  let id = r.body?.data?.id;
  if (!id) {
    r = await api("POST", "/v1/ageRatingDeclarations", {
      data: {
        type: "ageRatingDeclarations",
        attributes: AGE,
        relationships: { appInfo: { data: { type: "appInfos", id: INFO_ID } } },
      },
    });
    console.log(`→ age rating create ${r.status}`);
    return;
  }
  r = await api("PATCH", `/v1/ageRatingDeclarations/${id}`, {
    data: { type: "ageRatingDeclarations", id, attributes: AGE },
  });
  console.log(`→ age rating patch ${r.status}`);
});

await step("age rating version", async () => {
  let r = await api("GET", `/v1/appStoreVersions/${VERSION_ID}/ageRatingDeclaration`);
  let id = r.body?.data?.id;
  if (!id) {
    r = await api("POST", "/v1/ageRatingDeclarations", {
      data: {
        type: "ageRatingDeclarations",
        attributes: AGE,
        relationships: { appStoreVersion: { data: { type: "appStoreVersions", id: VERSION_ID } } },
      },
    });
    console.log(`→ version age create ${r.status}`);
    return;
  }
  r = await api("PATCH", `/v1/ageRatingDeclarations/${id}`, {
    data: { type: "ageRatingDeclarations", id, attributes: AGE },
  });
  console.log(`→ version age patch ${r.status}`);
});

await step("review detail", async () => {
  let r = await api("GET", `/v1/appStoreVersions/${VERSION_ID}/appStoreReviewDetail`);
  if (r.body?.data?.id) {
    r = await api("PATCH", `/v1/appStoreReviewDetails/${r.body.data.id}`, {
      data: {
        type: "appStoreReviewDetails",
        id: r.body.data.id,
        attributes: { notes: REVIEW_NOTES, ...REVIEW_CONTACT },
      },
    });
    console.log(`→ review detail patch ${r.status}`);
    return;
  }
  r = await api("POST", "/v1/appStoreReviewDetails", {
    data: {
      type: "appStoreReviewDetails",
      attributes: { notes: REVIEW_NOTES, ...REVIEW_CONTACT },
      relationships: { appStoreVersion: { data: { type: "appStoreVersions", id: VERSION_ID } } },
    },
  });
  console.log(`→ review detail create ${r.status}`);
});

await step("build attach", async () => {
  const r = await api("PATCH", `/v1/appStoreVersions/${VERSION_ID}`, {
    data: {
      type: "appStoreVersions",
      id: VERSION_ID,
      relationships: { build: { data: { type: "builds", id: BUILD_ID } } },
    },
  });
  console.log(`→ build attach ${r.status}`);
});

await step("encryption", async () => {
  const r = await api("PATCH", `/v1/builds/${BUILD_ID}`, {
    data: { type: "builds", id: BUILD_ID, attributes: { usesNonExemptEncryption: false } },
  });
  console.log(`→ encryption ${r.status}`);
});

await step("pricing", async () => {
  const points = await api(
    "GET",
    `/v1/apps/${APP_ID}/appPricePoints?filter[territory]=${encodeURIComponent(BASE_TERRITORY)}&limit=200`,
  );
  const free = (points.body?.data ?? []).find((row) => row.attributes?.customerPrice === "0.0");
  if (!free) {
    console.log("→ pricing skip: no free price point");
    return;
  }
  const priceId = "${free-price-0}";
  const r = await api("POST", "/v1/appPriceSchedules", {
    data: {
      type: "appPriceSchedules",
      relationships: {
        app: { data: { type: "apps", id: APP_ID } },
        baseTerritory: { data: { type: "territories", id: BASE_TERRITORY } },
        manualPrices: { data: [{ type: "appPrices", id: priceId }] },
      },
    },
    included: [
      {
        id: priceId,
        type: "appPrices",
        attributes: { startDate: null },
        relationships: { appPricePoint: { data: { type: "appPricePoints", id: free.id } } },
      },
    ],
  });
  console.log(`→ pricing ${r.status}`, r.raw.slice(0, 200));
});

await step("app privacy", async () => {
  console.log(
    "→ app privacy: no public API — set App Privacy → Data Not Collected → Publish in ASC web UI, then re-run submit.",
  );
});

await step("submit", async () => {
  let r = await api("POST", "/v1/reviewSubmissions", {
    data: {
      type: "reviewSubmissions",
      attributes: { platform: "MAC_OS" },
      relationships: { app: { data: { type: "apps", id: APP_ID } } },
    },
  });
  const sid = r.body?.data?.id ?? "28825827-11aa-49fb-b8c7-7f9a11097078";
  if (r.status === 201) console.log(`→ review submission ${sid}`);

  r = await api("POST", "/v1/reviewSubmissionItems", {
    data: {
      type: "reviewSubmissionItems",
      relationships: {
        reviewSubmission: { data: { type: "reviewSubmissions", id: sid } },
        appStoreVersion: { data: { type: "appStoreVersions", id: VERSION_ID } },
      },
    },
  });
  console.log(`→ review item ${r.status}`);
  if (r.status !== 201 && r.status !== 409) {
    console.log(r.raw.slice(0, 1200));
    return;
  }

  r = await api("PATCH", `/v1/reviewSubmissions/${sid}`, {
    data: { type: "reviewSubmissions", id: sid, attributes: { submitted: true } },
  });
  console.log(`→ submit ${r.status}`, r.body?.data?.attributes?.state ?? r.raw.slice(0, 400));
});
