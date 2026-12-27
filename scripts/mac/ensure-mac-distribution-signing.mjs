#!/usr/bin/env node
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { execFileSync } from "node:child_process";
import https from "node:https";

const ROOT = path.resolve(import.meta.dirname, "../..");
const MAC_DIR = path.join(ROOT, "mac");
const SIGNING_DIR = path.join(MAC_DIR, ".local-signing");
const BUNDLE_ID = "app.joshlabs.phonexfer.mac";
const TEAM_ID = "YOUR_TEAM_ID";

const ASC_API_KEY_ID = process.env.ASC_API_KEY_ID?.trim() || "YOUR_KEY_ID";
const ASC_API_KEY_ISSUER_ID =
  process.env.ASC_API_KEY_ISSUER_ID?.trim() || "YOUR_ISSUER_ID";
const ASC_API_KEY_PATH =
  process.env.ASC_API_KEY_PATH?.trim() ||
  path.join(os.homedir(), ".appstoreconnect/private_keys/AuthKey_YOUR_KEY_ID.p8");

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
    const url = new URL(`https://api.appstoreconnect.apple.com${apiPath}`);
    const req = https.request(
      url,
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

function ensureDir(dir) {
  fs.mkdirSync(dir, { recursive: true });
}

async function getDistributionCert() {
  const res = await ascRequest("GET", "/v1/certificates?filter[certificateType]=DISTRIBUTION&limit=20");
  const certs = res.body?.data ?? [];
  if (certs.length === 0) return null;
  certs.sort((a, b) => String(b.attributes?.expirationDate).localeCompare(String(a.attributes?.expirationDate)));
  return certs[0];
}

function generateInstallerCsr() {
  const keyPath = path.join(SIGNING_DIR, "installer.key");
  const csrPath = path.join(SIGNING_DIR, "installer.csr");
  if (!fs.existsSync(keyPath)) {
    execFileSync("openssl", ["genrsa", "-out", keyPath, "2048"]);
    fs.chmodSync(keyPath, 0o600);
  }
  if (!fs.existsSync(csrPath)) {
    execFileSync("openssl", [
      "req",
      "-new",
      "-key",
      keyPath,
      "-out",
      csrPath,
      "-subj",
      "/emailAddress=hello@joshlabs.app/CN=Mac Installer Distribution/C=CA",
    ]);
  }
  return { keyPath, csrContent: fs.readFileSync(csrPath, "utf8") };
}

async function getInstallerCert() {
  const res = await ascRequest("GET", "/v1/certificates?filter[certificateType]=MAC_INSTALLER_DISTRIBUTION&limit=20");
  const certs = res.body?.data ?? [];
  if (certs.length === 0) return null;
  certs.sort((a, b) => String(b.attributes?.expirationDate).localeCompare(String(a.attributes?.expirationDate)));
  return certs[0];
}

async function createInstallerCert(csrContent) {
  const res = await ascRequest("POST", "/v1/certificates", {
    data: {
      type: "certificates",
      attributes: { certificateType: "MAC_INSTALLER_DISTRIBUTION", csrContent },
    },
  });
  if (res.status >= 400) {
    throw new Error(`Create Mac installer certificate failed (${res.status}): ${res.raw}`);
  }
  return res.body.data;
}

function importCertificatePair(certBase64, keyPath, certFileName) {
  const certPath = path.join(SIGNING_DIR, certFileName);
  fs.writeFileSync(certPath, Buffer.from(certBase64, "base64"));
  for (const [filePath, label] of [
    [certPath, "certificate"],
    [keyPath, "private key"],
  ]) {
    try {
      execFileSync(
        "security",
        [
          "import",
          filePath,
          "-k",
          `${os.homedir()}/Library/Keychains/login.keychain-db`,
          "-T",
          "/usr/bin/codesign",
          "-T",
          "/usr/bin/productbuild",
        ],
        { stdio: "pipe" },
      );
    } catch (err) {
      const msg = String(err?.stderr ?? err?.message ?? err);
      if (!msg.includes("already exists")) {
        throw err;
      }
    }
  }
}

async function ensureSandboxCapabilities(bundleIdResourceId) {
  const needed = ["APP_SANDBOX", "NETWORK_SERVER", "NETWORK_CLIENT"];
  const res = await ascRequest(
    "GET",
    `/v1/bundleIds/${bundleIdResourceId}/bundleIdCapabilities?limit=50`,
  );
  const existing = new Set((res.body?.data ?? []).map((c) => c.attributes?.capabilityType));
  for (const capabilityType of needed) {
    if (existing.has(capabilityType)) continue;
    const created = await ascRequest("POST", "/v1/bundleIdCapabilities", {
      data: {
        type: "bundleIdCapabilities",
        attributes: { capabilityType, settings: [] },
        relationships: {
          bundleId: { data: { type: "bundleIds", id: bundleIdResourceId } },
        },
      },
    });
    if (created.status >= 400 && !created.raw.includes("already exists")) {
      console.warn(`Capability ${capabilityType}: ${created.status} ${created.raw.slice(0, 200)}`);
    } else {
      console.log(`→ Enabled capability ${capabilityType}`);
    }
  }
}

async function ensureBundleId() {
  const res = await ascRequest("GET", `/v1/bundleIds?filter[identifier]=${encodeURIComponent(BUNDLE_ID)}&limit=5`);
  const item = res.body?.data?.find((entry) => entry.attributes?.identifier === BUNDLE_ID);
  if (item?.id) return item.id;

  const created = await ascRequest("POST", "/v1/bundleIds", {
    data: {
      type: "bundleIds",
      attributes: {
        identifier: BUNDLE_ID,
        name: "PhotoPorter Desktop",
        platform: "MAC_OS",
      },
    },
  });
  if (created.status >= 400) {
    throw new Error(`Create bundle ID failed (${created.status}): ${created.raw}`);
  }
  return created.body.data.id;
}

function installProvisioningProfile(base64Content, profileName) {
  const profilePath = path.join(SIGNING_DIR, `${profileName.replace(/[^\w.-]+/g, "_")}.provisionprofile`);
  const buf = Buffer.from(base64Content, "base64");
  fs.writeFileSync(profilePath, buf);
  const profilesDir = path.join(os.homedir(), "Library/MobileDevice/Provisioning Profiles");
  ensureDir(profilesDir);
  const installedPath = path.join(profilesDir, `${crypto.createHash("md5").update(buf).digest("hex")}.provisionprofile`);
  fs.writeFileSync(installedPath, buf);
  return profilePath;
}

async function createMacAppStoreProfile(bundleIdResourceId, certId) {
  const profileName = `PhotoPorter Desktop ${BUNDLE_ID} AppStore ${new Date().toISOString().replace(/[:.]/g, "-")}`;
  const res = await ascRequest("POST", "/v1/profiles", {
    data: {
      type: "profiles",
      attributes: { name: profileName, profileType: "MAC_APP_STORE" },
      relationships: {
        bundleId: { data: { type: "bundleIds", id: bundleIdResourceId } },
        certificates: { data: [{ type: "certificates", id: certId }] },
      },
    },
  });
  if (res.status >= 400) {
    throw new Error(`Create Mac profile failed (${res.status}): ${res.raw}`);
  }
  return res.body.data;
}

async function resolveMacAppStoreProfile(certificateId, bundleIdResourceId) {
  const res = await ascRequest(
    "GET",
    `/v1/profiles?filter[profileType]=MAC_APP_STORE&limit=50&include=certificates,bundleId`,
  );
  const profiles = res.body?.data ?? [];
  const matching = profiles.filter((p) => {
    const certIds = p.relationships?.certificates?.data?.map((c) => c.id) ?? [];
    const profileBundleId = p.relationships?.bundleId?.data?.id;
    return certIds.includes(certificateId) && profileBundleId === bundleIdResourceId;
  });
  matching.sort((a, b) => String(b.attributes?.createdDate).localeCompare(String(a.attributes?.createdDate)));
  if (matching[0]) return matching[0];
  return createMacAppStoreProfile(bundleIdResourceId, certificateId);
}

async function main() {
  if (!fs.existsSync(ASC_API_KEY_PATH)) {
    throw new Error(`ASC API key not found: ${ASC_API_KEY_PATH}`);
  }
  ensureDir(SIGNING_DIR);

  const manifestPath = path.join(SIGNING_DIR, "manifest.json");
  if (process.env.FORCE_MAC_SIGNING_REFRESH !== "1" && fs.existsSync(manifestPath)) {
    const manifest = JSON.parse(fs.readFileSync(manifestPath, "utf8"));
    if (
      manifest.bundleId === BUNDLE_ID &&
      manifest.profilePath &&
      fs.existsSync(manifest.profilePath) &&
      manifest.sandbox === true
    ) {
      console.log(`→ Reusing Mac App Store profile: ${manifest.profileName}`);
      console.log(JSON.stringify(manifest, null, 2));
      return;
    }
  }

  const cert = await getDistributionCert();
  if (!cert) {
    throw new Error("No Apple Distribution certificate found. Run ios/ensure-ios-distribution-signing.mjs first.");
  }

  let installerCert = await getInstallerCert();
  const { keyPath: installerKeyPath, csrContent: installerCsr } = generateInstallerCsr();
  if (!installerCert) {
    console.log("→ Creating Mac Installer Distribution certificate…");
    installerCert = await createInstallerCert(installerCsr);
  }
  importCertificatePair(installerCert.attributes?.certificateContent, installerKeyPath, "installer.cer");

  const bundleIdResourceId = await ensureBundleId();
  await ensureSandboxCapabilities(bundleIdResourceId);
  const profile = await createMacAppStoreProfile(bundleIdResourceId, cert.id);
  const profilePath = installProvisioningProfile(
    profile.attributes?.profileContent,
    profile.attributes?.name ?? "PhotoPorterMacAppStore",
  );

  const manifest = {
    teamId: TEAM_ID,
    bundleId: BUNDLE_ID,
    certificateId: cert.id,
    installerCertificateId: installerCert.id,
    profileName: profile.attributes?.name,
    profileUuid: profile.attributes?.uuid,
    profilePath,
    sandbox: true,
    updatedAt: new Date().toISOString(),
  };
  fs.writeFileSync(manifestPath, JSON.stringify(manifest, null, 2));
  console.log(JSON.stringify(manifest, null, 2));
}

main().catch((err) => {
  console.error(err?.message ?? err);
  process.exit(1);
});
