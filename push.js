import { createSign } from "node:crypto";

// Sends content-free wake-up pushes through Firebase Cloud Messaging.
let account = null;
try {
  account = JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT || "null");
} catch {
  console.error("FIREBASE_SERVICE_ACCOUNT is not valid JSON; push is off.");
}
let cached = { token: "", expires: 0 };
const encode = (value) => Buffer.from(JSON.stringify(value)).toString("base64url");

async function accessToken() {
  if (Date.now() < cached.expires) return cached.token;
  const now = Math.floor(Date.now() / 1000);
  const unsigned = `${encode({ alg: "RS256", typ: "JWT" })}.${encode({
    iss: account.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  })}`;
  const signature = createSign("RSA-SHA256").update(unsigned).sign(account.private_key, "base64url");
  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: `${unsigned}.${signature}` }),
  });
  if (!response.ok) throw new Error(`Google sign-in failed (${response.status})`);
  const data = await response.json();
  cached = { token: data.access_token, expires: Date.now() + (data.expires_in - 60) * 1000 };
  return cached.token;
}

export async function push(pool, userIds, type) {
  if (!account || !userIds.length) return;
  const { rows } = await pool.query("SELECT token FROM push_tokens WHERE user_id = ANY($1::uuid[])", [userIds]);
  if (!rows.length) return;
  const bearer = await accessToken();
  await Promise.all(rows.map(async ({ token }) => {
    const response = await fetch(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`, {
      method: "POST",
      headers: { Authorization: `Bearer ${bearer}`, "Content-Type": "application/json" },
      body: JSON.stringify({ message: { token, data: { type }, android: { priority: "HIGH", ttl: type === "call" ? "45s" : "86400s" } } }),
    });
    if (response.status === 404) await pool.query("DELETE FROM push_tokens WHERE token = $1", [token]);
  }));
}
