import { createHash, createHmac, randomBytes, randomInt, randomUUID, timingSafeEqual } from "node:crypto";
import { push } from "./push.js";
import { readFile } from "node:fs/promises";
import { createServer } from "node:http";
import { fileURLToPath } from "node:url";
import path from "node:path";
import express from "express";
import pg from "pg";
import { hashPassword, verifyPassword } from "./server/passwords.js";
import { appOnlyApiMiddleware, registerWebRoutes } from "./server/web-routes.js";
import {
  normalizeEmail,
  normalizePhoneNumber,
  normalizeUsername,
  validGroupName,
  validMessage,
  validNativeEnvelope,
  validNativeGroupEnvelopes,
  validNativePublicKey,
  validNickname,
  validPassword,
  validReport,
  validResetCode,
  validUserId,
} from "./server/validation.js";

const { Pool } = pg;
const __dirname = path.dirname(fileURLToPath(import.meta.url));
const port = Number(process.env.PORT || 3000);
const databaseUrl = process.env.DATABASE_URL;

if (!databaseUrl) {
  throw new Error("DATABASE_URL is required. Configure a PostgreSQL database before starting NUVORA.");
}

const pool = new Pool({
  connectionString: databaseUrl,
  ssl: process.env.DATABASE_SSL === "true" ? true : undefined,
});
pool.on("error", (error) => {
  console.error("Unexpected idle database connection error:", error);
});
const app = express();
const server = createServer(app);
const publicDir = path.join(__dirname, "public");
const hashToken = (token) => createHash("sha256").update(token).digest("hex");
const adminLoginAttempts = new Map();
const accountLoginAttempts = new Map();
const resetRequestAttempts = new Map();
const resetCodeAttempts = new Map();
const usernameCheckAttempts = new Map();
const userActionAttempts = new Map();
const nativeMessageAttempts = new Map();
const adminSessionCookie = "nuvora_admin_session";
const adminSessionLifetimeMs = 60 * 60 * 1000;
const mediaTypes = {
  image: new Set(["image/jpeg", "image/png", "image/webp", "image/gif"]),
  voice: new Set(["audio/webm", "audio/ogg", "audio/mp4", "audio/mpeg", "audio/wav"]),
  video: new Set(["video/mp4", "video/webm"]),
};
const maxImageBytes = 2 * 1024 * 1024;
const maxVideoBytes = 10 * 1024 * 1024;
const maxAudioBytes = 2 * 1024 * 1024;

app.disable("x-powered-by");
app.set("trust proxy", 1);
app.use("/api", (_req, res, next) => {
  res.set("Cache-Control", "no-store");
  next();
});
app.use((req, res, next) => {
  res.set({
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
    "X-Frame-Options": "DENY",
    "Permissions-Policy": "camera=(), geolocation=(), payment=()",
    "Content-Security-Policy":
    "default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' data: blob:; media-src 'self' data: blob:; object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'",
  });
  next();
});
app.use(express.json({ limit: "16mb" }));
app.use("/api", appOnlyApiMiddleware);
// Where an invite link lands in a browser.
app.get("/join/:code", (req, res) => {
  if (!/^[A-Za-z0-9_-]{16,64}$/.test(req.params.code)) return res.status(404).send("Invalid invite link.");
  res.send(`<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Join a NUVORA group</title><link rel="stylesheet" href="/home.css"></head><body><main><header>
<img src="/hero.jpg" alt="NUVORA" width="320"><h1>You're invited to a NUVORA group</h1>
<p><a class="download" href="nuvora://join/${req.params.code}">Open in NUVORA</a></p>
<p>No app yet? <a href="https://github.com/mayanja2207/Nuvora/releases/download/android-latest/nuvora.apk">Download it</a>, sign up, then open this link again.</p>
</header></main></body></html>`);
});
// After a message or call is accepted, wake the recipients' phones.
app.use("/api/native", (req, res, next) => {
  if (req.method === "POST") {
    const path = req.path;
    res.on("finish", () => {
      if (res.statusCode >= 300 || !req.user || req.silenced) return;
      let ids = [];
      if (path === "/calls") ids = [req.body?.calleeId];
      else if (/\/messages$/.test(path) || path === "/messages") {
        ids = req.body?.envelopes?.map((entry) => entry.recipientId) ?? [req.body?.recipientId];
      }
      push(pool, ids.filter(validUserId), path === "/calls" ? "call" : "message")
        .catch((error) => console.error("Push failed:", error.message));
    });
  }
  next();
});
// Audit trail: every change attempted through the admin API.
app.use("/api/admin", (req, res, next) => {
  if (req.method !== "GET") {
    const action = `${req.method} ${req.path}`.slice(0, 200);
    res.on("finish", () => {
      pool.query("INSERT INTO admin_audit (action, status) VALUES ($1, $2)", [action, res.statusCode])
        .catch((error) => console.error("Audit log failed:", error.message));
    });
  }
  next();
});

function bearerToken(req) {
  const value = req.get("authorization") || "";
  return value.startsWith("Bearer ") ? value.slice(7) : "";
}

async function findUserByToken(token) {
  if (!token || token.length > 256) return null;
  const { rows } = await pool.query(
    "SELECT id, username, nickname, banned FROM users WHERE token_hash = $1",
    [hashToken(token)],
  );
  return rows[0] || null;
}

async function requireUser(req, res, next) {
  try {
    const user = await findUserByToken(bearerToken(req));
    if (!user) return res.status(401).json({ error: "Your account could not be verified." });
    if (user.banned) return res.status(403).json({ error: "This account has been banned." });
    req.user = user;
    next();
  } catch (error) {
    next(error);
  }
}

function equalSecret(left, right) {
  if (!left || !right) return false;
  const a = Buffer.from(left);
  const b = Buffer.from(right);
  return a.length === b.length && timingSafeEqual(a, b);
}

function hashResetCode(code, email, phone) {
  if (!process.env.ADMIN_KEY) {
    throw new Error("ADMIN_KEY must be configured before using password recovery.");
  }
  return createHmac("sha256", process.env.ADMIN_KEY)
    .update(`${email}:${phone}:${code}`)
    .digest("hex");
}

function getClientKey(req) {
  return req.ip || req.socket.remoteAddress || "unknown";
}

function readMedia(base64, maxBytes) {
  if (typeof base64 !== "string" || base64.length > Math.ceil(maxBytes / 3) * 4 + 4) {
    return null;
  }
  if (!/^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/.test(base64)) {
    return null;
  }
  const media = Buffer.from(base64, "base64");
  return media.length > 0 && media.length <= maxBytes ? media : null;
}

function mediaDataUrl(mediaType, base64) {
  return base64 ? `data:${mediaType};base64,${base64}` : null;
}

function mediaMessageUrl(messageId) {
  return `/api/messages/${encodeURIComponent(messageId)}/media`;
}

function withMediaUrl(row) {
  return {
    ...row,
    media_url: row.media_type ? mediaMessageUrl(row.id) : null,
  };
}

function allowAttempt(store, key, maximum, windowMs) {
  const now = Date.now();
  let entry = store.get(key);
  if (!entry || entry.resetAt <= now) {
    entry = { count: 0, resetAt: now + windowMs };
    store.set(key, entry);
  }
  if (store.size > 10000) {
    for (const [entryKey, value] of store) {
      if (value.resetAt <= now) store.delete(entryKey);
    }
  }
  if (entry.count >= maximum) return false;
  entry.count += 1;
  return true;
}

function loginRateLimit(req, res, next) {
  const now = Date.now();
  const key = getClientKey(req);
  let attempt = adminLoginAttempts.get(key);
  if (!attempt || attempt.resetAt <= now) {
    attempt = { failures: 0, resetAt: now + 15 * 60 * 1000 };
    adminLoginAttempts.set(key, attempt);
  }
  if (adminLoginAttempts.size > 10000) {
    for (const [ip, value] of adminLoginAttempts) {
      if (value.resetAt <= now) adminLoginAttempts.delete(ip);
    }
  }
  if (attempt.failures >= 5) {
    return res.status(429).json({ error: "Too many login attempts. Please wait 15 minutes." });
  }
  req.loginAttempt = attempt;
  next();
}

function sameOrigin(req) {
  const origin = req.get("origin");
  const fetchSite = req.get("sec-fetch-site");
  if (fetchSite && fetchSite !== "same-origin" && fetchSite !== "none") return false;
  if (!origin) return !fetchSite || fetchSite === "same-origin";
  return origin === `${req.protocol}://${req.get("host")}`;
}

async function requireAdmin(req, res, next) {
  if (!sameOrigin(req)) return res.status(403).json({ error: "Cross-origin admin requests are not allowed." });
  const token = getAdminSessionToken(req);
  if (!token || token.length > 128) return res.status(401).json({ error: "Admin authentication is required." });
  try {
    const { rows } = await pool.query(
      "SELECT token_hash, role FROM admin_sessions WHERE token_hash = $1 AND expires_at > NOW()",
      [hashToken(token)],
    );
    if (!rows[0]) return res.status(401).json({ error: "Admin session expired. Please sign in again." });
    req.adminSessionHash = rows[0].token_hash;
    // Moderators can read and handle reports, and sign out. Everything else needs the owner.
    const path = req.originalUrl.split("?")[0];
    if (rows[0].role === "moderator" && req.method !== "GET" && !/\/(support|reports|logout)(\/|$)/.test(path)) {
      return res.status(403).json({ error: "Moderators can't do that. Ask the owner." });
    }
    next();
  } catch (error) {
    next(error);
  }
}

function sendAdminCookie(res, token) {
  const secure = process.env.NODE_ENV === "production" ? "; Secure" : "";
  res.set(
    "Set-Cookie",
    `${adminSessionCookie}=${token}; HttpOnly; SameSite=Strict; Path=/api/admin; Max-Age=3600${secure}`,
  );
}

function clearAdminCookie(res) {
  const secure = process.env.NODE_ENV === "production" ? "; Secure" : "";
  res.set(
    "Set-Cookie",
    `${adminSessionCookie}=; HttpOnly; SameSite=Strict; Path=/api/admin; Max-Age=0${secure}`,
  );
}

function getAdminSessionToken(req) {
  return (req.get("cookie") || "")
    .split(";")
    .map((part) => part.trim())
    .find((part) => part.startsWith(`${adminSessionCookie}=`))
    ?.slice(adminSessionCookie.length + 1);
}

app.get("/api/health", async (_req, res, next) => {
  try {
    await pool.query("SELECT 1");
    res.json({ status: "ok" });
  } catch (error) {
    next(error);
  }
});

app.get("/api/admin/session", async (req, res, next) => {
  if (!sameOrigin(req)) return res.status(403).json({ authenticated: false });
  const token = getAdminSessionToken(req);
  if (!token || token.length > 128) return res.json({ authenticated: false });
  try {
    const { rows } = await pool.query(
      "SELECT 1 FROM admin_sessions WHERE token_hash = $1 AND expires_at > NOW()",
      [hashToken(token)],
    );
    res.json({ authenticated: rows.length > 0 });
  } catch (error) {
    next(error);
  }
});

app.post("/api/admin/login", loginRateLimit, async (req, res, next) => {
  if (!sameOrigin(req)) return res.status(403).json({ error: "Cross-origin admin requests are not allowed." });
  const phone = typeof req.body?.phone === "string"
    ? req.body.phone.replace(/[^\d+]/g, "")
    : "";
  const email = typeof req.body?.email === "string"
    ? req.body.email.trim().toLowerCase()
    : "";
  const key = typeof req.body?.key === "string" ? req.body.key : "";
  const configuredPhone = (process.env.ADMIN_PHONE || "").replace(/[^\d+]/g, "");
  const configuredEmail = (process.env.ADMIN_EMAIL || "").trim().toLowerCase();
  const configuredKey = process.env.ADMIN_KEY || "";

  if (!configuredPhone || !configuredEmail || !configuredKey) {
    return res.status(503).json({ error: "Admin login is not configured on this server." });
  }

  const moderatorKey = process.env.MODERATOR_KEY || "";
  const moderatorEmail = (process.env.MODERATOR_EMAIL || "").trim().toLowerCase();
  const isModerator = Boolean(moderatorKey && moderatorEmail) &&
    equalSecret(email, moderatorEmail) && equalSecret(key, moderatorKey);
  const valid = isModerator || (
    equalSecret(phone, configuredPhone) &&
    equalSecret(email, configuredEmail) &&
    equalSecret(key, configuredKey));
  if (!valid) {
    req.loginAttempt.failures += 1;
    return res.status(401).json({ error: "The phone, email, or admin key is incorrect." });
  }

  req.loginAttempt.failures = 0;
  try {
    await pool.query("DELETE FROM admin_sessions WHERE expires_at <= NOW()");
    const token = randomBytes(32).toString("base64url");
    await pool.query(
      "INSERT INTO admin_sessions (token_hash, expires_at) VALUES ($1, NOW() + ($2 * INTERVAL '1 millisecond'))",
      [hashToken(token), adminSessionLifetimeMs],
    );
    if (isModerator) await pool.query("UPDATE admin_sessions SET role = 'moderator' WHERE token_hash = $1", [hashToken(token)]);
    sendAdminCookie(res, token);
    res.json({ authenticated: true });
  } catch (error) {
    next(error);
  }
});

app.post("/api/admin/logout", requireAdmin, async (req, res, next) => {
  try {
    await pool.query("DELETE FROM admin_sessions WHERE token_hash = $1", [req.adminSessionHash]);
    clearAdminCookie(res);
    res.json({ authenticated: false });
  } catch (error) {
    next(error);
  }
});

app.post("/api/login", async (req, res, next) => {
  const phoneNumber = normalizePhoneNumber(req.body?.phoneNumber);
  const email = normalizeEmail(req.body?.email);
  const password = typeof req.body?.password === "string" ? req.body.password : "";
  const key = `${getClientKey(req)}:${phoneNumber || "invalid"}`;
  if (!allowAttempt(accountLoginAttempts, key, 8, 15 * 60 * 1000)) {
    return res.status(429).json({ error: "Too many sign-in attempts. Please wait 15 minutes." });
  }
  if (!phoneNumber || !email || password.length > 128) {
    await verifyPassword(password.slice(0, 128), null);
    return res.status(401).json({ error: "Phone number, email, or password is incorrect." });
  }
  try {
    const { rows } = await pool.query(
      `SELECT id, username, nickname, banned, password_hash, profile_photo_type,
              encode(profile_photo_data, 'base64') AS profile_photo_base64
       FROM users WHERE phone_number = $1 AND LOWER(email_address) = $2`,
      [phoneNumber, email],
    );
    const user = rows[0];
    const passwordMatches = await verifyPassword(password, user?.password_hash);
    if (user && passwordMatches && user.banned) {
      return res.status(403).json({ error: "This account has been banned." });
    }
    if (!user || !passwordMatches) {
      return res.status(401).json({ error: "Phone number, email, or password is incorrect." });
    }
    const token = randomBytes(32).toString("base64url");
    await pool.query(
      "UPDATE users SET token_hash = $2, last_seen_at = NOW() - INTERVAL '2 minutes' WHERE id = $1",
      [user.id, hashToken(token)],
    );
    accountLoginAttempts.delete(key);
    res.json({
      id: user.id,
      username: user.username,
      nickname: user.nickname,
      photo_url: mediaDataUrl(user.profile_photo_type, user.profile_photo_base64),
      token,
    });
  } catch (error) {
    next(error);
  }
});

app.post("/api/password-reset-requests", async (req, res, next) => {
  const recoveryEmail = normalizeEmail(req.body?.recoveryEmail);
  const recoveryPhone = normalizePhoneNumber(req.body?.recoveryPhone);
  const recoveryUsername = normalizeUsername(req.body?.username);
  const details = typeof req.body?.details === "string" ? req.body.details.trim().slice(0, 1000) : "";
  if (!allowAttempt(resetRequestAttempts, getClientKey(req), 3, 60 * 60 * 1000)) {
    return res.status(429).json({ error: "Too many recovery requests. Try again later." });
  }
  if (!recoveryEmail || !recoveryPhone) {
    return res.status(400).json({ error: "Enter the email address and international phone number used to register." });
  }
  try {
    let { rows } = await pool.query(
      "SELECT id FROM users WHERE LOWER(email_address) = $1 AND phone_number = $2 AND banned = FALSE",
      [recoveryEmail, recoveryPhone],
    );
    if (!rows[0] && recoveryUsername) {
      rows = (await pool.query(
        `SELECT id FROM users
         WHERE LOWER(username) = $1 AND email_address IS NULL
           AND phone_number IS NULL AND banned = FALSE`,
        [recoveryUsername],
      )).rows;
    }
    if (rows[0]) {
      await pool.query(
        `INSERT INTO password_reset_requests
           (id, user_id, recovery_email, recovery_phone, details)
         VALUES ($1, $2, $3, $4, $5)`,
        [randomUUID(), rows[0].id, recoveryEmail, recoveryPhone, details || null],
      );
    }
    res.status(202).json({
      message: "If the account exists, your recovery request has been sent for administrator review.",
    });
  } catch (error) {
    next(error);
  }
});

app.post("/api/password-reset", async (req, res, next) => {
  if (!allowAttempt(resetCodeAttempts, `reset-ip:${getClientKey(req)}`, 30, 60 * 60 * 1000)) {
    return res.status(429).json({ error: "Too many reset attempts. Try again later." });
  }
  const email = normalizeEmail(req.body?.email);
  const phone = normalizePhoneNumber(req.body?.phoneNumber);
  const resetCode = typeof req.body?.resetCode === "string" ? req.body.resetCode : "";
  const password = validPassword(req.body?.password);
  if (!email || !phone || !validResetCode(resetCode) || !password) {
    return res.status(400).json({ error: "Enter the registered email, phone, four-digit reset code, and a valid new password." });
  }
  if (!allowAttempt(resetCodeAttempts, `reset-account:${email}:${phone}`, 6, 60 * 60 * 1000)) {
    return res.status(429).json({ error: "Too many reset attempts for this account. Try again later." });
  }
  if (!process.env.ADMIN_KEY) {
    return res.status(503).json({ error: "Password recovery is temporarily unavailable. Contact support." });
  }
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    const { rows } = await client.query(
      `SELECT r.id AS request_id, u.id AS user_id, u.nickname,
              u.username,
              u.profile_photo_type,
              encode(u.profile_photo_data, 'base64') AS profile_photo_base64
       FROM password_reset_requests r
       JOIN users u ON u.id = r.user_id
       WHERE LOWER(r.recovery_email) = $1 AND r.recovery_phone = $2
         AND ((LOWER(u.email_address) = $1 AND u.phone_number = $2)
              OR (u.email_address IS NULL AND u.phone_number IS NULL))
         AND r.reset_token_hash = $3
         AND r.status = 'approved' AND r.token_expires_at > NOW() AND u.banned = FALSE
       FOR UPDATE OF r, u`,
      [email, phone, hashResetCode(resetCode, email, phone)],
    );
    if (!rows[0]) {
      await client.query("ROLLBACK");
      return res.status(400).json({ error: "That recovery code is invalid or expired. Contact support if you need help." });
    }
    const token = randomBytes(32).toString("base64url");
    const passwordHash = await hashPassword(password);
    try {
      await client.query(
        `UPDATE users
         SET password_hash = $2, token_hash = $3,
             email_address = COALESCE(email_address, $4),
             phone_number = COALESCE(phone_number, $5)
         WHERE id = $1`,
        [rows[0].user_id, passwordHash, hashToken(token), email, phone],
      );
    } catch (error) {
      if (error.code === "23505" && (error.constraint?.includes("email") || error.constraint?.includes("phone"))) {
        await client.query("ROLLBACK");
        return res.status(409).json({ error: "Those recovery credentials are already linked to another account. Contact support." });
      }
      throw error;
    }
    await client.query(
      `UPDATE password_reset_requests
       SET status = 'used', used_at = NOW(), reset_token_hash = NULL, reviewed_at = NOW()
       WHERE id = $1`,
      [rows[0].request_id],
    );
    await client.query(
      `UPDATE password_reset_requests
       SET status = 'denied', reset_token_hash = NULL,
           token_expires_at = NULL, reviewed_at = NOW()
       WHERE user_id = $1 AND id <> $2 AND status = 'approved'`,
      [rows[0].user_id, rows[0].request_id],
    );
    await client.query("COMMIT");
    res.json({
      id: rows[0].user_id,
      username: rows[0].username,
      nickname: rows[0].nickname,
      photo_url: mediaDataUrl(rows[0].profile_photo_type, rows[0].profile_photo_base64),
      token,
    });
  } catch (error) {
    await client.query("ROLLBACK");
    next(error);
  } finally {
    client.release();
  }
});

app.post("/api/account/upgrade", async (req, res, next) => {
  const username = normalizeUsername(req.body?.username);
  const phoneNumber = normalizePhoneNumber(req.body?.phoneNumber);
  const email = normalizeEmail(req.body?.email);
  const password = typeof req.body?.password === "string" ? req.body.password : "";
  const attemptKey = `upgrade:${getClientKey(req)}:${username || "invalid"}`;
  if (!allowAttempt(userActionAttempts, attemptKey, 8, 15 * 60 * 1000)) {
    return res.status(429).json({ error: "Too many account-upgrade attempts. Try again later." });
  }
  if (!username || !phoneNumber || !email || password.length > 128) {
    await verifyPassword(password.slice(0, 128), null);
    return res.status(400).json({ error: "Enter your existing username and password, plus a valid email and international phone number." });
  }
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    const { rows } = await client.query(
      `SELECT id, nickname, banned, password_hash, phone_number, email_address
       FROM users WHERE LOWER(username) = $1 FOR UPDATE`,
      [username],
    );
    const user = rows[0];
    const passwordMatches = await verifyPassword(password, user?.password_hash);
    if (user && passwordMatches && user.banned) {
      await client.query("ROLLBACK");
      return res.status(403).json({ error: "This account has been banned." });
    }
    if (!user || !passwordMatches) {
      await client.query("ROLLBACK");
      return res.status(401).json({ error: "Username or password is incorrect." });
    }
    if (user.phone_number || user.email_address) {
      await client.query("ROLLBACK");
      return res.status(409).json({ error: "This account already has phone and email credentials. Sign in with them instead." });
    }
    const token = randomBytes(32).toString("base64url");
    try {
      await client.query(
        `UPDATE users
         SET phone_number = $2, email_address = $3, token_hash = $4,
             last_seen_at = NOW() - INTERVAL '2 minutes'
         WHERE id = $1`,
        [user.id, phoneNumber, email, hashToken(token)],
      );
    } catch (error) {
      if (error.code === "23505" && error.constraint?.includes("phone")) {
        await client.query("ROLLBACK");
        return res.status(409).json({ error: "That phone number is already registered." });
      }
      if (error.code === "23505" && error.constraint?.includes("email")) {
        await client.query("ROLLBACK");
        return res.status(409).json({ error: "That email address is already registered." });
      }
      throw error;
    }
    await client.query("COMMIT");
    userActionAttempts.delete(attemptKey);
    res.json({ id: user.id, username, nickname: user.nickname, token });
  } catch (error) {
    await client.query("ROLLBACK");
    next(error);
  } finally {
    client.release();
  }
});

app.post("/api/users", async (req, res, next) => {
  try {
    if (!allowAttempt(userActionAttempts, `register:${getClientKey(req)}`, 10, 60 * 60 * 1000)) {
      return res.status(429).json({ error: "Too many registration attempts. Please try again later." });
    }
    const nickname = validNickname(req.body?.nickname);
    const username = normalizeUsername(req.body?.username);
    const phoneNumber = normalizePhoneNumber(req.body?.phoneNumber);
    const email = normalizeEmail(req.body?.email);
    const password = validPassword(req.body?.password);
    const termsAccepted = req.body?.termsAccepted === true;
    const privacyAccepted = req.body?.privacyAccepted === true;
    const guidelinesAccepted = req.body?.guidelinesAccepted === true;
    if (!nickname) {
      return res.status(400).json({ error: "Choose a nickname between 2 and 32 characters." });
    }
    if (!username) {
      return res.status(400).json({
        error: "Username must start with at least 4 letters, contain at least one number, and be 5–32 characters.",
      });
    }
    if (!phoneNumber || !email) {
      return res.status(400).json({
        error: "Enter a valid email address and international phone number with country code (for example +256...).",
      });
    }
    if (!password) {
      return res.status(400).json({
        error: "Password must be at least 6 characters and include at least one special character.",
      });
    }
    if (!termsAccepted || !privacyAccepted || !guidelinesAccepted) {
      return res.status(400).json({ error: "Accept the Terms, Privacy Policy, and Community Guidelines first." });
    }

    const id = randomUUID();
    const token = randomBytes(32).toString("base64url");
    const passwordHash = await hashPassword(password);
    try {
      await pool.query(
        `INSERT INTO users
         (id, username, nickname, phone_number, email_address, token_hash, password_hash,
          terms_accepted_at, privacy_accepted_at, guidelines_accepted_at)
         VALUES ($1, $2, $3, $4, $5, $6, $7, NOW(), NOW(), NOW())`,
        [id, username, nickname, phoneNumber, email, hashToken(token), passwordHash],
      );
    } catch (error) {
      if (error.code === "23505" && error.constraint?.includes("username")) {
        return res.status(409).json({ error: "That username is already taken." });
      }
      if (error.code === "23505" && error.constraint?.includes("phone")) {
        return res.status(409).json({ error: "That phone number is already registered." });
      }
      if (error.code === "23505" && error.constraint?.includes("email")) {
        return res.status(409).json({ error: "That email address is already registered." });
      }
      throw error;
    }
    res.status(201).json({ id, username, nickname, token });
  } catch (error) {
    next(error);
  }
});

app.post("/api/logout", requireUser, async (req, res, next) => {
  try {
    await pool.query(
      "UPDATE users SET token_hash = $2, last_seen_at = NOW() WHERE id = $1",
      [req.user.id, hashToken(randomBytes(32).toString("base64url"))],
    );
    res.json({ authenticated: false });
  } catch (error) {
    next(error);
  }
});

app.get("/api/me", requireUser, async (req, res, next) => {
  try {
    const { rows } = await pool.query(
      `SELECT id, username, nickname, phone_number, profile_photo_type, show_last_seen,
              last_seen_at > NOW() - INTERVAL '90 seconds' AS online,
              CASE WHEN show_last_seen THEN last_seen_at ELSE NULL END AS last_seen_at,
              encode(profile_photo_data, 'base64') AS profile_photo_base64
       FROM users WHERE id = $1`,
      [req.user.id],
    );
    const profile = rows[0];
    res.json({
      id: profile.id,
      username: profile.username,
      nickname: profile.nickname,
      phone_number: profile.phone_number,
      photo_url: mediaDataUrl(profile.profile_photo_type, profile.profile_photo_base64),
      online: profile.show_last_seen ? profile.online : null,
      last_seen_at: profile.last_seen_at,
      show_last_seen: profile.show_last_seen,
    });
  } catch (error) {
    next(error);
  }
});

app.put("/api/me/photo", requireUser, async (req, res, next) => {
  const mediaType = req.body?.mediaType;
  const base64 = req.body?.base64;
  const media = readMedia(base64, maxImageBytes);
  if (!media || !mediaTypes.image.has(mediaType)) {
    return res.status(400).json({ error: "Choose a supported image up to 2 MB." });
  }
  try {
    await pool.query(
      "UPDATE users SET profile_photo_type = $2, profile_photo_data = $3 WHERE id = $1",
      [req.user.id, mediaType, media],
    );
    const photoUrl = mediaDataUrl(mediaType, base64);
    res.json({ photo_url: photoUrl });
  } catch (error) {
    next(error);
  }
});

app.get("/api/native/settings", requireUser, async (req, res, next) => {
  try {
    const { rows } = await pool.query(
      "SELECT show_last_seen FROM users WHERE id = $1",
      [req.user.id],
    );
    if (!rows[0]) return res.status(404).json({ error: "Account was not found." });
    res.json({ show_last_seen: rows[0].show_last_seen });
  } catch (error) {
    next(error);
  }
});

app.patch("/api/native/settings", requireUser, async (req, res, next) => {
  if (typeof req.body?.showLastSeen !== "boolean") {
    return res.status(400).json({ error: "Choose whether last-seen visibility is enabled." });
  }
  try {
    const { rows } = await pool.query(
      "UPDATE users SET show_last_seen = $2 WHERE id = $1 RETURNING show_last_seen",
      [req.user.id, req.body.showLastSeen],
    );
    if (!rows[0]) return res.status(404).json({ error: "Account was not found." });
    res.json({ show_last_seen: rows[0].show_last_seen });
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/contacts/lookup", requireUser, async (req, res, next) => {
  const phoneNumbers = req.body?.phoneNumbers;
  if (!Array.isArray(phoneNumbers) || phoneNumbers.length > 250) {
    return res.status(400).json({ error: "Provide up to 250 international phone numbers." });
  }
  const normalized = phoneNumbers.map(normalizePhoneNumber);
  if (normalized.some((number) => !number)) {
    return res.status(400).json({ error: "Contact numbers must include a valid international country code." });
  }
  if (!allowAttempt(userActionAttempts, `contact-lookup:${req.user.id}`, 20, 60 * 60 * 1000)) {
    return res.status(429).json({ error: "Contact matching is temporarily rate limited. Try again later." });
  }
  try {
    const { rows } = await pool.query(
      `SELECT id, username, nickname,
              native_public_key IS NOT NULL AS native_key_registered
       FROM users
       WHERE phone_number = ANY($1::varchar[]) AND id <> $2 AND banned = FALSE
       LIMIT 250`,
      [Array.from(new Set(normalized)), req.user.id],
    );
    res.json(rows.map((user) => ({
      id: user.id,
      username: user.username,
      nickname: user.nickname,
      native_key_registered: user.native_key_registered,
    })));
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/presence", requireUser, async (req, res, next) => {
  try {
    await pool.query("UPDATE users SET last_seen_at = NOW() WHERE id = $1", [req.user.id]);
    res.json({ status: "ok" });
  } catch (error) {
    next(error);
  }
});

app.put("/api/native/key", requireUser, async (req, res, next) => {
  const publicKey = req.body?.publicKey;
  if (!validNativePublicKey(publicKey)) {
    return res.status(400).json({ error: "A valid RSA public key is required." });
  }
  try {
    await pool.query("UPDATE users SET native_public_key = $2 WHERE id = $1", [req.user.id, publicKey]);
    res.json({ registered: true });
  } catch (error) {
    next(error);
  }
});

app.get("/api/native/users/:userId/key", requireUser, async (req, res, next) => {
  if (!validUserId(req.params.userId)) return res.status(400).json({ error: "Invalid user ID." });
  try {
    const { rows } = await pool.query(
      `SELECT native_public_key, show_last_seen,
              last_seen_at > NOW() - INTERVAL '90 seconds' AS online,
              CASE WHEN show_last_seen THEN last_seen_at ELSE NULL END AS last_seen_at
       FROM users WHERE id = $1 AND banned = FALSE`,
      [req.params.userId],
    );
    if (!rows[0]) return res.status(404).json({ error: "That account is unavailable." });
    if (!rows[0].native_public_key) {
      return res.status(409).json({ error: "This account has not registered a native encryption key yet." });
    }
    res.json({
      public_key: rows[0].native_public_key,
      online: rows[0].show_last_seen ? rows[0].online : null,
      last_seen_at: rows[0].last_seen_at,
    });
  } catch (error) {
    next(error);
  }
});

// The person who blocked is asked to unblock first. The blocked person is never told:
// their message or call appears to go out, and nothing arrives.
async function notBlocked(req, res, next) {
  const other = String(req.body?.recipientId || req.body?.calleeId || "");
  if (!validUserId(other)) return next();
  try {
    const { rows } = await pool.query(
      "SELECT blocker_id FROM native_blocks WHERE (blocker_id = $1 AND blocked_id = $2) OR (blocker_id = $2 AND blocked_id = $1)",
      [req.user.id, other]);
    if (rows.some((row) => row.blocker_id === req.user.id)) return res.status(403).json({ error: "Unblock this person first." });
    req.silenced = rows.length > 0;
    next();
  } catch (error) {
    next(error);
  }
}

app.get("/api/native/blocks", requireUser, async (req, res, next) => {
  try {
    const { rows } = await pool.query("SELECT blocked_id FROM native_blocks WHERE blocker_id = $1", [req.user.id]);
    res.json({ ids: rows.map((row) => row.blocked_id) });
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/block", requireUser, async (req, res, next) => {
  const other = String(req.body?.userId || "");
  if (!validUserId(other) || other === req.user.id) return res.status(400).json({ error: "Invalid user." });
  try {
    await pool.query(req.body.blocked
      ? "INSERT INTO native_blocks (blocker_id, blocked_id) VALUES ($1, $2) ON CONFLICT DO NOTHING"
      : "DELETE FROM native_blocks WHERE blocker_id = $1 AND blocked_id = $2", [req.user.id, other]);
    res.json({});
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/messages", requireUser, notBlocked, async (req, res, next) => {
  const { messageId, recipientId, envelope } = req.body || {};
  if (!validUserId(messageId) || !validUserId(recipientId) ||
      recipientId === req.user.id || !validNativeEnvelope(envelope) || envelope.context_id != null) {
    return res.status(400).json({ error: "A valid recipient and encrypted message envelope are required." });
  }
  if (!allowAttempt(nativeMessageAttempts, req.user.id, 60, 60 * 1000)) {
    return res.status(429).json({ error: "Too many messages. Please wait before sending more." });
  }
  if (req.silenced) return res.status(202).json({ id: messageId, created_at: new Date().toISOString(), status: "queued" });
  try {
    const { rows: senders } = await pool.query(
      "SELECT id FROM users WHERE id = $1 AND native_public_key IS NOT NULL",
      [req.user.id],
    );
    if (!senders[0]) return res.status(409).json({ error: "Register this device's encryption key before sending messages." });
    const { rows: recipients } = await pool.query(
      "SELECT id FROM users WHERE id = $1 AND banned = FALSE AND native_public_key IS NOT NULL",
      [recipientId],
    );
    if (!recipients[0]) return res.status(409).json({ error: "The recipient cannot receive native encrypted messages yet." });
    const { rows: usage } = await pool.query(
      `SELECT COALESCE(SUM(pg_column_size(encrypted_envelope)), 0)::bigint AS pending_bytes
       FROM native_inbox
       WHERE recipient_id = $1 AND encrypted_envelope IS NOT NULL AND expires_at > NOW()`,
      [recipientId],
    );
    const envelopeSize = Buffer.byteLength(JSON.stringify(envelope));
    if (Number(usage[0].pending_bytes) + envelopeSize > 32 * 1024 * 1024) {
      return res.status(429).json({ error: "The recipient's offline inbox is full. Try again later." });
    }
    const { rows } = await pool.query(
      `INSERT INTO native_inbox (id, sender_id, recipient_id, encrypted_envelope)
       VALUES ($1, $2, $3, $4::jsonb)
       ON CONFLICT (id, recipient_id) DO UPDATE SET id = EXCLUDED.id
         WHERE native_inbox.sender_id = EXCLUDED.sender_id
           AND native_inbox.conversation_id IS NULL
       RETURNING id, created_at,
         CASE WHEN encrypted_envelope IS NULL THEN 'delivered' ELSE 'queued' END AS status`,
      [messageId, req.user.id, recipientId, JSON.stringify(envelope)],
    );
    if (!rows[0]) return res.status(409).json({ error: "That message ID has already been used." });
    res.status(202).json({
      id: rows[0].id,
      created_at: rows[0].created_at,
      status: rows[0].status,
    });
  } catch (error) {
    next(error);
  }
});

// An administrator can suspend a group or channel: nothing new can be posted in it.
function notSuspended(table, param) {
  return async (req, res, next) => {
    if (!validUserId(req.params[param])) return next();
    try {
      const { rows } = await pool.query(`SELECT suspended FROM ${table} WHERE id = $1`, [req.params[param]]);
      if (rows[0]?.suspended) return res.status(403).json({ error: "This has been suspended by an administrator." });
      next();
    } catch (error) {
      next(error);
    }
  };
}
app.use("/api/native/groups/:groupId/messages", notSuspended("chat_groups", "groupId"));
app.use("/api/native/channels/:channelId/messages", notSuspended("channels", "channelId"));

app.post("/api/native/groups/:groupId/messages", requireUser, async (req, res, next) => {
  const { groupId } = req.params;
  const { messageId, envelopes } = req.body || {};
  if (!validUserId(groupId) || !validUserId(messageId) ||
      !validNativeGroupEnvelopes(groupId, envelopes) ||
      envelopes.some(({ envelope }) => Buffer.byteLength(JSON.stringify(envelope)) > 64 * 1024)) {
    return res.status(400).json({ error: "A valid group and recipient-specific encrypted envelopes are required." });
  }
  if (!allowAttempt(nativeMessageAttempts, req.user.id, 60, 60 * 1000)) {
    return res.status(429).json({ error: "Too many messages. Please wait before sending more." });
  }

  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    const { rows: members } = await client.query(
      `SELECT gm.user_id, u.native_public_key
       FROM group_members gm
       JOIN users u ON u.id = gm.user_id AND u.banned = FALSE
       WHERE gm.group_id = $1
       FOR SHARE OF gm, u`,
      [groupId],
    );
    const blocked = await client.query(
      `SELECT 1 FROM chat_groups g JOIN group_members m ON m.group_id = g.id AND m.user_id = $2
       WHERE g.id = $1 AND g.admins_only AND g.owner_id <> $2 AND m.role <> 'admin'`, [groupId, req.user.id]);
    if (blocked.rows[0]) {
      await client.query("ROLLBACK");
      return res.status(403).json({ error: "Only admins can send in this group." });
    }
    if (!members.some(({ user_id }) => user_id === req.user.id)) {
      await client.query("ROLLBACK");
      return res.status(403).json({ error: "Join this group before sending encrypted messages." });
    }
    const recipients = members.filter(({ user_id }) => user_id !== req.user.id);
    if (recipients.length < 1 || recipients.length !== envelopes.length) {
      await client.query("ROLLBACK");
      return res.status(409).json({ error: "Refresh the group member list and retry the message." });
    }
    const envelopeByRecipient = new Map(envelopes.map((entry) => [entry.recipientId, entry.envelope]));
    if (recipients.some(({ user_id, native_public_key }) =>
      !native_public_key || !envelopeByRecipient.has(user_id))) {
      await client.query("ROLLBACK");
      return res.status(409).json({ error: "Every group member needs a registered native encryption key." });
    }

    const recipientIds = recipients.map(({ user_id }) => user_id);
    const { rows: usage } = await client.query(
      `SELECT recipient_id, COALESCE(SUM(pg_column_size(encrypted_envelope)), 0)::bigint AS pending_bytes
       FROM native_inbox
       WHERE recipient_id = ANY($1::uuid[]) AND encrypted_envelope IS NOT NULL AND expires_at > NOW()
       GROUP BY recipient_id`,
      [recipientIds],
    );
    const pendingByRecipient = new Map(usage.map((row) => [row.recipient_id, Number(row.pending_bytes)]));
    for (const recipientId of recipientIds) {
      const envelope = envelopeByRecipient.get(recipientId);
      if ((pendingByRecipient.get(recipientId) || 0) + Buffer.byteLength(JSON.stringify(envelope)) > 32 * 1024 * 1024) {
        await client.query("ROLLBACK");
        return res.status(429).json({ error: "A group member's offline inbox is full. Try again later." });
      }
      const { rows } = await client.query(
        `INSERT INTO native_inbox (id, sender_id, recipient_id, conversation_id, encrypted_envelope)
         VALUES ($1, $2, $3, $4, $5::jsonb)
         ON CONFLICT (id, recipient_id) DO UPDATE SET id = EXCLUDED.id
           WHERE native_inbox.sender_id = EXCLUDED.sender_id
             AND native_inbox.conversation_id = EXCLUDED.conversation_id
         RETURNING id`,
        [messageId, req.user.id, recipientId, groupId, JSON.stringify(envelope)],
      );
      if (!rows[0]) {
        await client.query("ROLLBACK");
        return res.status(409).json({ error: "That message ID has already been used." });
      }
    }
    await client.query("COMMIT");
    res.status(202).json({ id: messageId, status: "queued" });
  } catch (error) {
    await client.query("ROLLBACK");
    next(error);
  } finally {
    client.release();
  }
});

app.post("/api/native/channels/:channelId/messages", requireUser, async (req, res, next) => {
  const { channelId } = req.params;
  const { messageId, envelopes } = req.body || {};
  if (!validUserId(channelId) || !validUserId(messageId) ||
      !validNativeGroupEnvelopes(channelId, envelopes) ||
      envelopes.some(({ envelope }) => Buffer.byteLength(JSON.stringify(envelope)) > 64 * 1024)) {
    return res.status(400).json({ error: "A valid channel and recipient-specific encrypted envelopes are required." });
  }
  if (!allowAttempt(nativeMessageAttempts, req.user.id, 60, 60 * 1000)) {
    return res.status(429).json({ error: "Too many messages. Please wait before sending more." });
  }
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    const { rows: channelRows } = await client.query(
      `SELECT c.id, c.owner_id, cs.role
       FROM channels c
       LEFT JOIN channel_subscriptions cs ON cs.channel_id = c.id AND cs.user_id = $2
       WHERE c.id = $1
       FOR SHARE OF c`,
      [channelId, req.user.id],
    );
    const channel = channelRows[0];
    if (!channel) {
      await client.query("ROLLBACK");
      return res.status(404).json({ error: "That channel was not found." });
    }
    if (channel.role !== "owner" && channel.role !== "admin") {
      await client.query("ROLLBACK");
      return res.status(403).json({ error: "Only channel administrators can publish." });
    }
    const { rows: members } = await client.query(
      `SELECT cs.user_id, u.native_public_key
       FROM channel_subscriptions cs
       JOIN users u ON u.id = cs.user_id AND u.banned = FALSE
       WHERE cs.channel_id = $1
       FOR SHARE OF cs, u`,
      [channelId],
    );
    const recipients = members.filter(({ user_id }) => user_id !== req.user.id);
    if (recipients.length < 1 || recipients.length !== envelopes.length) {
      await client.query("ROLLBACK");
      return res.status(409).json({ error: "Refresh channel subscribers and retry the post." });
    }
    const envelopeByRecipient = new Map(envelopes.map((entry) => [entry.recipientId, entry.envelope]));
    if (recipients.some(({ user_id, native_public_key }) =>
      !native_public_key || !envelopeByRecipient.has(user_id))) {
      await client.query("ROLLBACK");
      return res.status(409).json({ error: "Every subscriber needs a registered native encryption key." });
    }
    const recipientIds = recipients.map(({ user_id }) => user_id);
    const { rows: usage } = await client.query(
      `SELECT recipient_id, COALESCE(SUM(pg_column_size(encrypted_envelope)), 0)::bigint AS pending_bytes
       FROM native_inbox
       WHERE recipient_id = ANY($1::uuid[]) AND encrypted_envelope IS NOT NULL AND expires_at > NOW()
       GROUP BY recipient_id`,
      [recipientIds],
    );
    const pendingByRecipient = new Map(usage.map((row) => [row.recipient_id, Number(row.pending_bytes)]));
    for (const recipientId of recipientIds) {
      const envelope = envelopeByRecipient.get(recipientId);
      if ((pendingByRecipient.get(recipientId) || 0) + Buffer.byteLength(JSON.stringify(envelope)) > 32 * 1024 * 1024) {
        await client.query("ROLLBACK");
        return res.status(429).json({ error: "A subscriber's offline inbox is full. Try again later." });
      }
      const { rows } = await client.query(
        `INSERT INTO native_inbox (id, sender_id, recipient_id, conversation_id, encrypted_envelope)
         VALUES ($1, $2, $3, $4, $5::jsonb)
         ON CONFLICT (id, recipient_id) DO UPDATE SET id = EXCLUDED.id
           WHERE native_inbox.sender_id = EXCLUDED.sender_id
             AND native_inbox.conversation_id = EXCLUDED.conversation_id
         RETURNING id`,
        [messageId, req.user.id, recipientId, channelId, JSON.stringify(envelope)],
      );
      if (!rows[0]) {
        await client.query("ROLLBACK");
        return res.status(409).json({ error: "That message ID has already been used." });
      }
    }
    await client.query("COMMIT");
    res.status(202).json({ id: messageId, status: "queued" });
  } catch (error) {
    await client.query("ROLLBACK");
    next(error);
  } finally {
    client.release();
  }
});

app.get("/api/native/inbox", requireUser, async (req, res, next) => {
  try {
    await pool.query("DELETE FROM native_inbox WHERE expires_at <= NOW()");
    const { rows } = await pool.query(
      `SELECT id, sender_id, conversation_id,
              CASE WHEN conversation_id IS NULL THEN 'direct'
                   WHEN EXISTS (SELECT 1 FROM channels c WHERE c.id = native_inbox.conversation_id)
                   THEN 'channel' ELSE 'group' END AS conversation_type,
              encrypted_envelope, created_at
       FROM native_inbox
       WHERE recipient_id = $1 AND encrypted_envelope IS NOT NULL AND expires_at > NOW()
       ORDER BY created_at
       LIMIT 100`,
      [req.user.id],
    );
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/messages/:messageId/delivered", requireUser, async (req, res, next) => {
  if (!validUserId(req.params.messageId)) return res.status(400).json({ error: "Invalid message ID." });
  try {
    const { rows } = await pool.query(
      `UPDATE native_inbox
       SET encrypted_envelope = NULL, delivered_at = COALESCE(delivered_at, NOW())
       WHERE id = $1 AND recipient_id = $2
       RETURNING id, sender_id, delivered_at`,
      [req.params.messageId, req.user.id],
    );
    if (!rows[0]) return res.status(404).json({ error: "That pending message was not found." });
    res.json({ delivered: true });
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/messages/:messageId/read", requireUser, async (req, res, next) => {
  if (!validUserId(req.params.messageId)) return res.status(400).json({ error: "Invalid message ID." });
  try {
    const { rows } = await pool.query(
      `UPDATE native_inbox
       SET read_at = COALESCE(read_at, NOW())
       WHERE id = $1 AND recipient_id = $2 AND delivered_at IS NOT NULL
       RETURNING id, sender_id, read_at`,
      [req.params.messageId, req.user.id],
    );
    if (!rows[0]) return res.status(404).json({ error: "That delivered message was not found." });
    res.json({ read: true });
  } catch (error) {
    next(error);
  }
});

app.get("/api/native/receipts", requireUser, async (req, res, next) => {
  try {
    const { rows } = await pool.query(
      `SELECT i.id AS message_id, MIN(i.recipient_id::text)::uuid AS recipient_id,
              CASE WHEN BOOL_AND(i.read_at IS NOT NULL) AND BOOL_AND(reader.read_receipts)
                        AND BOOL_AND(me.read_receipts OR me.premium) THEN 'read' ELSE 'delivered' END AS status,
              MAX(COALESCE(i.read_at, i.delivered_at)) AS at
       FROM native_inbox i
       JOIN users reader ON reader.id::text = i.recipient_id::text
       JOIN users me ON me.id::text = i.sender_id::text
       WHERE i.sender_id = $1
       GROUP BY i.id
       HAVING BOOL_AND(delivered_at IS NOT NULL)
         AND (BOOL_OR(delivered_at IS NOT NULL AND NOT sender_saw_delivery)
           OR BOOL_OR(read_at IS NOT NULL AND NOT sender_saw_read))
       ORDER BY MAX(i.created_at)`,
      [req.user.id],
    );
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/receipts/ack", requireUser, async (req, res, next) => {
  const messageIds = req.body?.messageIds;
  if (!Array.isArray(messageIds) || messageIds.length > 100 ||
      messageIds.some((id) => !validUserId(id))) {
    return res.status(400).json({ error: "Provide up to 100 valid message IDs." });
  }
  try {
    await pool.query(
      `UPDATE native_inbox
       SET sender_saw_delivery = TRUE,
           sender_saw_read = CASE WHEN read_at IS NOT NULL THEN TRUE ELSE sender_saw_read END
       WHERE sender_id = $1 AND id = ANY($2::uuid[])`,
      [req.user.id, messageIds],
    );
    res.json({ acknowledged: messageIds.length });
  } catch (error) {
    next(error);
  }
});

// Voice call setup. Calls live in memory only; audio never passes through this server.
const calls = new Map();
const validSdp = (value) => typeof value === "string" && value.startsWith("v=0") && value.length < 100000;
function liveCall(id) {
  for (const [key, call] of calls) {
    const limit = call.ended ? 60000 : call.answer ? 4 * 3600000 : 60000;
    if (Date.now() - call.at > limit) calls.delete(key);
  }
  return calls.get(id);
}
const isMember = (call, user) => call && (call.from === String(user.id) || call.to === String(user.id));

app.post("/api/native/calls", requireUser, notBlocked, (req, res) => {
  const to = String(req.body?.calleeId || "");
  const from = String(req.user.id);
  if (!to || to === from || !validSdp(req.body?.offer)) return res.status(400).json({ error: "Invalid call." });
  liveCall();
  for (const [key, call] of calls) if (call.from === from) calls.delete(key);
  const id = String(Date.now()) + Math.random().toString(36).slice(2, 10);
  calls.set(id, { from, to: req.silenced ? "nobody" : to, name: req.user.nickname || req.user.username || "NUVORA user", offer: req.body.offer, at: Date.now() });
  res.json({ id });
});

app.get("/api/native/calls/incoming", requireUser, async (req, res) => {
  liveCall();
  for (const [id, call] of calls) {
    if (call.to === String(req.user.id) && !call.answer && !call.ended) {
      let photo = "";
      try {
        const { rows } = await pool.query("SELECT profile_photo_type, encode(profile_photo_data, 'base64') AS photo FROM users WHERE id = $1", [call.from]);
        if (rows[0]) photo = mediaDataUrl(rows[0].profile_photo_type, rows[0].photo?.replace(/\n/g, "")) || "";
      } catch (error) {
        console.error("Caller photo unavailable:", error.message);
      }
      return res.json({ id, name: call.name, from: call.from, offer: call.offer, photo });
    }
  }
  res.json({});
});

// Relay (TURN) settings for networks that block direct calls. Empty when not configured.
app.get("/api/native/calls/relay", requireUser, (_req, res) => {
  res.json({
    url: process.env.TURN_URL || "",
    username: process.env.TURN_USERNAME || "",
    credential: process.env.TURN_CREDENTIAL || "",
  });
});

app.get("/api/native/calls/:id", requireUser, (req, res) => {
  const call = liveCall(req.params.id);
  if (!isMember(call, req.user)) return res.json({ ended: true });
  res.json({ ended: Boolean(call.ended), answer: call.answer });
});

app.post("/api/native/calls/:id/answer", requireUser, (req, res) => {
  const call = liveCall(req.params.id);
  if (!call || call.to !== String(req.user.id) || call.ended || !validSdp(req.body?.answer)) {
    return res.status(409).json({ error: "This call is no longer available." });
  }
  call.answer = req.body.answer;
  call.at = Date.now();
  res.json({});
});

app.post("/api/native/calls/:id/end", requireUser, (req, res) => {
  const call = liveCall(req.params.id);
  if (isMember(call, req.user)) { call.ended = true; call.at = Date.now(); }
  res.json({});
});

// Temporary relay for files already encrypted on the sender's phone. Removed after 3 days.
app.post("/api/native/files", requireUser, express.raw({ type: "application/octet-stream", limit: "11mb" }), async (req, res, next) => {
  const to = String(req.query.to || "");
  if (!validUserId(to) || !Buffer.isBuffer(req.body) || !req.body.length) {
    return res.status(400).json({ error: "Invalid file." });
  }
  try {
    await pool.query("DELETE FROM native_files WHERE created_at < NOW() - INTERVAL '3 days'");
    // Keep the small free database from filling up.
    const { rows } = await pool.query("SELECT COALESCE(SUM(octet_length(data)), 0) AS used FROM native_files");
    if (Number(rows[0].used) + req.body.length > 300 * 1024 * 1024) {
      return res.status(507).json({ error: "File storage is full. Try again later." });
    }
    const id = randomUUID();
    await pool.query("INSERT INTO native_files (id, owner_id, recipient_id, data) VALUES ($1, $2, $3, $4)",
      [id, String(req.user.id), to, req.body]);
    res.status(201).json({ id });
  } catch (error) {
    next(error);
  }
});

app.get("/api/native/files/:id", requireUser, async (req, res, next) => {
  try {
    const { rows } = await pool.query(
      `SELECT f.data FROM native_files f WHERE f.id = $1 AND (f.owner_id = $2 OR f.recipient_id = $2
         OR EXISTS (SELECT 1 FROM group_members g WHERE g.group_id::text = f.recipient_id AND g.user_id::text = $2)
         OR EXISTS (SELECT 1 FROM channel_subscriptions c WHERE c.channel_id::text = f.recipient_id AND c.user_id::text = $2))`,
      [req.params.id, String(req.user.id)],
    );
    if (!rows[0]) return res.status(404).json({ error: "File not found." });
    res.type("application/octet-stream").send(rows[0].data);
  } catch (error) {
    next(error);
  }
});

app.get("/api/native/search", requireUser, async (req, res, next) => {
  const term = String(req.query.q || "").trim().toLowerCase().slice(0, 30);
  if (term.length < 3) return res.json([]);
  const pattern = term.replace(/[\\%_]/g, "\\$&") + "%";
  try {
    const { rows } = await pool.query(
      `SELECT id, username, nickname FROM users
       WHERE banned = FALSE AND id <> $2 AND (LOWER(username) LIKE $1 OR LOWER(nickname) LIKE $1)
       ORDER BY LOWER(username) LIMIT 10`,
      [pattern, req.user.id],
    );
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

async function privacyOf(userId) {
  const { rows } = await pool.query("SELECT read_receipts, premium, tier FROM users WHERE id = $1", [userId]);
  return { readReceipts: rows[0].read_receipts, premium: rows[0].premium, tier: rows[0].tier };
}
const handled = (handler) => (req, res, next) => handler(req, res).catch(next);

app.get("/api/native/privacy", requireUser, handled(async (req, res) => res.json(await privacyOf(req.user.id))));

app.patch("/api/native/privacy", requireUser, handled(async (req, res) => {
  if (typeof req.body?.readReceipts !== "boolean") return res.status(400).json({ error: "Invalid setting." });
  await pool.query("UPDATE users SET read_receipts = $2 WHERE id = $1", [req.user.id, req.body.readReceipts]);
  res.json({});
}));

const freshStatus = "s.created_at > NOW() - INTERVAL '24 hours' AND (s.user_id = $1 OR $1 = ANY(s.audience))";

// Contacts chosen by the app, plus everyone this person has a direct chat with.
async function statusAudience(userId, chosen) {
  const { rows } = await pool.query(
    `SELECT CASE WHEN sender_id = $1 THEN recipient_id ELSE sender_id END AS id FROM native_inbox
     WHERE (sender_id = $1 OR recipient_id = $1) AND conversation_id IS NULL
     UNION
     SELECT CASE WHEN sender_id = $1 THEN recipient_id ELSE sender_id END FROM messages
     WHERE sender_id = $1 OR recipient_id = $1`, [userId]);
  return [...new Set([...chosen.map(String), ...rows.map((row) => String(row.id))])];
}

app.post("/api/native/statuses", requireUser, handled(async (req, res) => {
  const text = String(req.body?.text || "").slice(0, 500);
  const photo = req.body?.photo ? String(req.body.photo) : null;
  const video = typeof req.body?.video === "string" && req.body.video.length <= 8.5 * 1024 * 1024 &&
    /^[A-Za-z0-9+/=]+$/.test(req.body.video) ? req.body.video : null;
  const audience = Array.isArray(req.body?.audience) ? req.body.audience.filter(validUserId).slice(0, 1000) : [];
  if ((!text && !photo && !video) || (photo && !readMedia(photo, maxImageBytes))) {
    return res.status(400).json({ error: "Add some text or a smaller photo." });
  }
  await pool.query("DELETE FROM native_statuses WHERE created_at < NOW() - INTERVAL '24 hours'");
  const count = await pool.query("SELECT COUNT(*) AS n FROM native_statuses WHERE user_id = $1", [String(req.user.id)]);
  if (Number(count.rows[0].n) >= 10) return res.status(429).json({ error: "You can have 10 statuses at a time." });
  await pool.query("INSERT INTO native_statuses (id, user_id, body, photo, audience, video, background) VALUES ($1, $2, $3, $4, $5, $6, $7)",
    [randomUUID(), String(req.user.id), text, photo, req.body?.only ? audience.map(String) : await statusAudience(req.user.id, audience), video,
      Math.min(Math.max(Number.parseInt(req.body?.background, 10) || 0, 0), 4)]);
  res.status(201).json({});
}));

app.get("/api/native/statuses", requireUser, handled(async (req, res) => {
  const me = String(req.user.id);
  const { rows } = await pool.query(
    `SELECT s.id, s.user_id, s.background, s.body, s.photo IS NOT NULL AS has_photo, u.nickname
     FROM native_statuses s JOIN users u ON u.id::text = s.user_id
     WHERE ${freshStatus} AND u.banned = FALSE ORDER BY s.created_at DESC LIMIT 100`, [me]);
  res.json(rows.map((r) => ({ id: r.id, name: r.nickname, text: r.body, background: r.background, userId: r.user_id, hasPhoto: r.has_photo, mine: r.user_id === me })));
}));

app.get("/api/native/statuses/:id", requireUser, handled(async (req, res) => {
  const me = String(req.user.id);
  const { rows } = await pool.query(
    `SELECT s.user_id, s.photo, s.video FROM native_statuses s WHERE ${freshStatus} AND s.id = $2`, [me, req.params.id]);
  if (!rows[0]) return res.status(404).json({ error: "That status has expired." });
  const privacy = await privacyOf(req.user.id);
  const result = { photo: rows[0].photo || "", video: rows[0].video || "" };
  if (rows[0].user_id !== me) {
    if (privacy.readReceipts) {
      await pool.query("INSERT INTO native_status_views (status_id, viewer_id) VALUES ($1, $2) ON CONFLICT DO NOTHING", [req.params.id, me]);
    }
  } else if (privacy.readReceipts || privacy.premium) {
    const viewers = await pool.query(
      `SELECT u.nickname FROM native_status_views v JOIN users u ON u.id::text = v.viewer_id WHERE v.status_id = $1`,
      [req.params.id]);
    result.viewers = viewers.rows.map((r) => r.nickname);
  }
  res.json(result);
}));

app.delete("/api/native/statuses/:id", requireUser, handled(async (req, res) => {
  await pool.query("DELETE FROM native_statuses WHERE id = $1 AND user_id = $2", [req.params.id, String(req.user.id)]);
  res.json({});
}));

app.get("/api/admin/health", requireAdmin, async (_req, res, next) => {
  try {
    const started = Date.now();
    const { rows } = await pool.query(
      `SELECT (SELECT COUNT(*)::int FROM users) AS users,
              (SELECT COUNT(*)::int FROM users WHERE last_seen_at > NOW() - INTERVAL '1 day') AS active_today,
              (SELECT COUNT(*)::int FROM native_inbox) AS waiting_messages,
              (SELECT COUNT(*)::int FROM chat_groups) AS groups,
              (SELECT COUNT(*)::int FROM users WHERE tier <> 'free') AS paid_members,
              (SELECT COALESCE(SUM(octet_length(data)), 0)::bigint FROM native_files) AS file_bytes,
              pg_database_size(current_database()) AS database_bytes`);
    res.json({
      ...rows[0],
      database_ms: Date.now() - started,
      uptime_minutes: Math.round(process.uptime() / 60),
      memory_mb: Math.round(process.memoryUsage().rss / 1048576),
      push_configured: Boolean(process.env.FIREBASE_SERVICE_ACCOUNT),
      relay_configured: Boolean(process.env.TURN_URL),
    });
  } catch (error) {
    next(error);
  }
});

app.get("/api/admin/spaces", requireAdmin, async (_req, res, next) => {
  try {
    const { rows } = await pool.query(
      `SELECT 'group' AS kind, g.id, g.name, g.suspended,
              (SELECT COUNT(*)::int FROM group_members m WHERE m.group_id = g.id) AS members
       FROM chat_groups g
       UNION ALL
       SELECT 'channel', c.id, c.name, c.suspended,
              (SELECT COUNT(*)::int FROM channel_subscriptions s WHERE s.channel_id = c.id)
       FROM channels c
       ORDER BY members DESC LIMIT 200`);
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

app.patch("/api/admin/spaces/:kind/:id", requireAdmin, async (req, res, next) => {
  const table = { group: "chat_groups", channel: "channels" }[req.params.kind];
  if (!table || !validUserId(req.params.id) || typeof req.body?.suspended !== "boolean") {
    return res.status(400).json({ error: "Invalid request." });
  }
  try {
    await pool.query(`UPDATE ${table} SET suspended = $2 WHERE id = $1`, [req.params.id, req.body.suspended]);
    res.json({});
  } catch (error) {
    next(error);
  }
});

app.get("/api/admin/audit", requireAdmin, async (_req, res, next) => {
  try {
    const { rows } = await pool.query("SELECT action, status, created_at FROM admin_audit ORDER BY id DESC LIMIT 100");
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

const manageKinds = {
  group: { table: "chat_groups", members: "group_members", key: "group_id", plain: "member" },
  channel: { table: "channels", members: "channel_subscriptions", key: "channel_id", plain: "subscriber" },
};

async function manageState(kind, id, userId) {
  const k = manageKinds[kind];
  const adminsOnly = kind === "group" ? "t.admins_only" : "FALSE";
  const extra = kind === "group" ? "t.invite_code, t.invite_approval, t.pinned_id" : "NULL AS invite_code, FALSE AS invite_approval, t.pinned_id";
  const { rows } = await pool.query(
    `SELECT t.name, ${adminsOnly} AS admins_only, ${extra}, u.id AS user_id, u.nickname,
            CASE WHEN t.owner_id = u.id THEN 'owner' ELSE m.role END AS role
     FROM ${k.table} t JOIN ${k.members} m ON m.${k.key} = t.id JOIN users u ON u.id = m.user_id
     WHERE t.id = $1 ORDER BY u.nickname LIMIT 500`, [id]);
  const mine = rows.find((row) => row.user_id === userId);
  if (!mine) return null;
  const manager = mine.role === "owner" || mine.role === "admin";
  // Channel subscribers can't list each other.
  const visible = kind === "group" || manager ? rows : [mine];
  let requests = [];
  if (manager && kind === "group") {
    requests = (await pool.query(
      "SELECT u.id, u.nickname AS name FROM group_join_requests r JOIN users u ON u.id = r.user_id WHERE r.group_id = $1 LIMIT 100", [id])).rows;
  }
  return {
    pinned: rows[0].pinned_id || "", invite: manager ? rows[0].invite_code || "" : "", approval: rows[0].invite_approval, requests,
    name: rows[0].name, adminsOnly: rows[0].admins_only, role: mine.role, count: rows.length,
    members: visible.map((row) => ({ id: row.user_id, name: row.nickname, role: row.role })),
  };
}

app.all("/api/native/manage/:kind/:id", requireUser, async (req, res, next) => {
  const { kind, id } = req.params;
  const k = Object.hasOwn(manageKinds, kind) ? manageKinds[kind] : null;
  if (!k || !validUserId(id) || !["GET", "POST"].includes(req.method)) return res.status(400).json({ error: "Invalid request." });
  try {
    let state = await manageState(kind, id, req.user.id);
    if (!state) return res.status(404).json({ error: "You are not a member." });
    if (req.method === "POST") {
      const { action, userId, value } = req.body || {};
      const manager = state.role === "owner" || state.role === "admin";
      const target = state.members.find((member) => member.id === userId);
      const denied = () => res.status(403).json({ error: "You don't have permission to do that." });
      if (action === "leave") {
        if (state.role === "owner") return denied();
        await pool.query(`DELETE FROM ${k.members} WHERE ${k.key} = $1 AND user_id = $2`, [id, req.user.id]);
        return res.json(state);
      }
      if (!manager) return denied();
      if (action === "rename") {
        const name = String(value || "").trim().slice(0, 48);
        if (!name) return res.status(400).json({ error: "Enter a name." });
        await pool.query(`UPDATE ${k.table} SET name = $2 WHERE id = $1`, [id, name]);
      } else if (action === "adminsOnly" && kind === "group") {
        await pool.query("UPDATE chat_groups SET admins_only = $2 WHERE id = $1", [id, value === "true"]);
      } else if (action === "pin") {
        const pinned = /^[0-9a-fA-F-]{0,40}$/.test(String(value || "")) ? String(value || "") : "";
        await pool.query(`UPDATE ${k.table} SET pinned_id = $2 WHERE id = $1`, [id, pinned || null]);
      } else if (kind === "group" && (action === "invite" || action === "revoke")) {
        await pool.query("UPDATE chat_groups SET invite_code = $2 WHERE id = $1",
          [id, action === "invite" ? randomBytes(16).toString("base64url") : null]);
      } else if (kind === "group" && action === "approval") {
        await pool.query("UPDATE chat_groups SET invite_approval = $2 WHERE id = $1", [id, value === "true"]);
      } else if (kind === "group" && (action === "approveJoin" || action === "rejectJoin") && validUserId(userId)) {
        const asked = await pool.query("DELETE FROM group_join_requests WHERE group_id = $1 AND user_id = $2 RETURNING user_id", [id, userId]);
        if (action === "approveJoin" && asked.rows[0]) {
          await pool.query("INSERT INTO group_members (group_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING", [id, userId]);
        }
      } else if (action === "add") {
        const found = await pool.query("SELECT id FROM users WHERE LOWER(username) = $1 AND banned = FALSE",
          [String(value || "").replace(/^@/, "").toLowerCase()]);
        if (!found.rows[0]) return res.status(404).json({ error: "No user with that username." });
        await pool.query(`INSERT INTO ${k.members} (${k.key}, user_id, role) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING`,
          [id, found.rows[0].id, k.plain]);
      } else if (action === "promote" || action === "demote") {
        if (state.role !== "owner" || !target || target.role === "owner") return denied();
        await pool.query(`UPDATE ${k.members} SET role = $3 WHERE ${k.key} = $1 AND user_id = $2`,
          [id, userId, action === "promote" ? "admin" : k.plain]);
      } else if (action === "remove") {
        if (!target || target.role === "owner" || (target.role === "admin" && state.role !== "owner")) return denied();
        await pool.query(`DELETE FROM ${k.members} WHERE ${k.key} = $1 AND user_id = $2`, [id, userId]);
      } else {
        return res.status(400).json({ error: "Unknown action." });
      }
      state = await manageState(kind, id, req.user.id);
    }
    res.json(state);
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/push-token", requireUser, async (req, res, next) => {
  const token = String(req.body?.token || "");
  if (token.length < 20 || token.length > 4096) return res.status(400).json({ error: "Invalid device token." });
  try {
    await pool.query(
      `INSERT INTO push_tokens (token, user_id) VALUES ($1, $2)
       ON CONFLICT (token) DO UPDATE SET user_id = EXCLUDED.user_id`, [token, req.user.id]);
    res.json({});
  } catch (error) {
    next(error);
  }
});

const communityHandled = (handler) => (req, res, next) => handler(req, res).catch(next);

app.get("/api/native/communities", requireUser, communityHandled(async (req, res) => {
  const { rows } = await pool.query(
    `SELECT c.id, c.name, c.category, c.approval, COUNT(m.user_id)::int AS members, BOOL_OR(m.user_id = $1) AS joined,
            EXISTS (SELECT 1 FROM community_requests r WHERE r.community_id = c.id AND r.user_id = $1) AS requested
     FROM communities c JOIN community_members m ON m.community_id = c.id
     GROUP BY c.id ORDER BY c.name LIMIT 100`, [req.user.id]);
  res.json(rows);
}));

app.post("/api/native/communities", requireUser, communityHandled(async (req, res) => {
  const name = String(req.body?.name || "").trim().slice(0, 48);
  if (!name) return res.status(400).json({ error: "Enter a name." });
  const id = randomUUID();
  await pool.query(
    `WITH made AS (INSERT INTO communities (id, name, description, owner_id, category, approval) VALUES ($1, $2, $3, $4, $5, $6) RETURNING id, owner_id)
     INSERT INTO community_members (community_id, user_id) SELECT id, owner_id FROM made`,
    [id, name, String(req.body?.description || "").slice(0, 280), req.user.id,
      String(req.body?.category || "General").slice(0, 20), req.body?.approval === true]);
  res.status(201).json({ id });
}));

async function communityDetail(id, userId) {
  const { rows } = await pool.query(
    `SELECT c.id, c.name, c.description, c.owner_id FROM communities c
     JOIN community_members m ON m.community_id = c.id AND m.user_id = $2 WHERE c.id = $1`, [id, userId]);
  if (!rows[0]) return null;
  const links = await pool.query(
    `SELECT l.kind, COALESCE(g.name, ch.name) AS name FROM community_links l
     LEFT JOIN chat_groups g ON l.kind = 'group' AND g.id = l.target_id
     LEFT JOIN channels ch ON l.kind = 'channel' AND ch.id = l.target_id
     WHERE l.community_id = $1`, [id]);
  const owner = rows[0].owner_id === userId;
  const detail = { id, name: rows[0].name, description: rows[0].description, owner, links: links.rows };
  if (owner) {
    const people = async (table) => (await pool.query(
      `SELECT u.id, u.nickname AS name FROM ${table} t JOIN users u ON u.id = t.user_id WHERE t.community_id = $1 ORDER BY u.nickname LIMIT 500`,
      [id])).rows;
    detail.members = (await people("community_members")).map((person) => ({ ...person, owner: person.id === userId }));
    detail.requests = await people("community_requests");
  }
  return detail;
}

app.get("/api/native/communities/:id", requireUser, communityHandled(async (req, res) => {
  const detail = validUserId(req.params.id) && await communityDetail(req.params.id, req.user.id);
  if (!detail) return res.status(404).json({ error: "Join this community first." });
  res.json(detail);
}));

// Gives community members access to everything linked to it.
async function addToLinked(id) {
  await pool.query(
    `INSERT INTO group_members (group_id, user_id)
     SELECT l.target_id, m.user_id FROM community_links l JOIN community_members m ON m.community_id = l.community_id
     WHERE l.community_id = $1 AND l.kind = 'group' ON CONFLICT DO NOTHING`, [id]);
  await pool.query(
    `INSERT INTO channel_subscriptions (channel_id, user_id, role)
     SELECT l.target_id, m.user_id, 'subscriber' FROM community_links l JOIN community_members m ON m.community_id = l.community_id
     WHERE l.community_id = $1 AND l.kind = 'channel' ON CONFLICT DO NOTHING`, [id]);
}

app.post("/api/native/communities/:id", requireUser, communityHandled(async (req, res) => {
  const { id } = req.params;
  const { action, kind, targetId } = req.body || {};
  if (!validUserId(id)) return res.status(400).json({ error: "Invalid community." });
  const found = await pool.query("SELECT owner_id, approval FROM communities WHERE id = $1", [id]);
  if (!found.rows[0]) return res.status(404).json({ error: "Community not found." });
  const owner = found.rows[0].owner_id === req.user.id;
  if (action === "join" && !owner && found.rows[0].approval) {
    await pool.query(
      `INSERT INTO community_requests (community_id, user_id) SELECT $1, $2
       WHERE NOT EXISTS (SELECT 1 FROM community_members WHERE community_id = $1 AND user_id = $2) ON CONFLICT DO NOTHING`,
      [id, req.user.id]);
  } else if ((action === "approve" || action === "reject") && owner && validUserId(targetId)) {
    const asked = await pool.query("DELETE FROM community_requests WHERE community_id = $1 AND user_id = $2 RETURNING user_id", [id, targetId]);
    if (action === "approve" && asked.rows[0]) {
      await pool.query("INSERT INTO community_members (community_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING", [id, targetId]);
    }
  } else if (action === "remove" && owner && validUserId(targetId) && targetId !== req.user.id) {
    await pool.query("DELETE FROM community_members WHERE community_id = $1 AND user_id = $2", [id, targetId]);
    await pool.query(
      `DELETE FROM group_members WHERE user_id = $2 AND group_id IN
         (SELECT target_id FROM community_links WHERE community_id = $1 AND kind = 'group')`, [id, targetId]);
    await pool.query(
      `DELETE FROM channel_subscriptions WHERE user_id = $2 AND role <> 'owner' AND channel_id IN
         (SELECT target_id FROM community_links WHERE community_id = $1 AND kind = 'channel')`, [id, targetId]);
  } else if (action === "edit" && owner) {
    const name = String(req.body?.name || "").trim().slice(0, 48);
    if (!name) return res.status(400).json({ error: "Enter a name." });
    await pool.query("UPDATE communities SET name = $2, description = $3 WHERE id = $1",
      [id, name, String(req.body?.description || "").slice(0, 280)]);
  } else if (action === "join") {
    await pool.query("INSERT INTO community_members (community_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING", [id, req.user.id]);
  } else if (action === "leave" && !owner) {
    await pool.query("DELETE FROM community_members WHERE community_id = $1 AND user_id = $2", [id, req.user.id]);
  } else if (action === "link" && owner && ["group", "channel"].includes(kind) && validUserId(targetId)) {
    const table = kind === "group" ? "chat_groups" : "channels";
    const mine = await pool.query(`SELECT 1 FROM ${table} WHERE id = $1 AND owner_id = $2`, [targetId, req.user.id]);
    if (!mine.rows[0]) return res.status(403).json({ error: "You can only link groups and channels you own." });
    await pool.query("INSERT INTO community_links (community_id, kind, target_id) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING", [id, kind, targetId]);
  } else {
    return res.status(403).json({ error: "You can't do that." });
  }
  await addToLinked(id);
  res.json({});
}));

// Group voice calls. Rooms live in memory; audio goes phone to phone.
const rooms = new Map();
function liveRoom(groupId) {
  const room = rooms.get(groupId) || new Map();
  for (const [id, member] of room) if (Date.now() - member.seen > 12000) room.delete(id);
  rooms.set(groupId, room);
  return room;
}

app.post("/api/native/rooms/:groupId/:action", requireUser, async (req, res, next) => {
  const { groupId, action } = req.params;
  const me = String(req.user.id);
  if (!validUserId(groupId)) return res.status(400).json({ error: "Invalid group." });
  try {
    const found = await pool.query("SELECT 1 FROM group_members WHERE group_id = $1 AND user_id = $2", [groupId, req.user.id]);
    if (!found.rows[0]) return res.status(403).json({ error: "You are not in this group." });
    const room = liveRoom(groupId);
    if (action === "join") {
      if (!room.has(me) && room.size >= 4) return res.status(409).json({ error: "This call is full (4 people)." });
      const others = [...room.keys()].filter((id) => id !== me);
      room.set(me, { name: req.user.nickname || req.user.username || "Member", seen: Date.now(), mail: [] });
      return res.json({ others });
    }
    if (action === "leave") {
      room.delete(me);
      return res.json({});
    }
    const self = room.get(me);
    if (!self) return res.status(409).json({ error: "You left this call. Join again." });
    self.seen = Date.now();
    if (action === "signal") {
      const { to, type, sdp } = req.body || {};
      const target = room.get(String(to));
      if (target && ["offer", "answer"].includes(type) && typeof sdp === "string" && sdp.length < 100000 && target.mail.length < 20) {
        target.mail.push({ from: me, type, sdp });
      }
      return res.json({});
    }
    res.json({ members: [...room].map(([id, member]) => ({ id, name: member.name })), signals: self.mail.splice(0) });
  } catch (error) {
    next(error);
  }
});

// Paid plans. Payments are confirmed by hand, then recorded here by the owner.
const tiers = ["free", "elite", "grand", "sponsor"];
async function expirePlans() {
  try {
    await pool.query("UPDATE users SET tier = 'free', premium = FALSE, tier_until = NULL WHERE tier_until < NOW()");
    // A badge used as a profile photo is taken back once the plan is gone or changed; the old photo returns.
    await pool.query(
      `UPDATE users SET profile_photo_type = previous_photo_type, profile_photo_data = previous_photo_data,
         badge_tier = NULL, badge_photo_hash = NULL, previous_photo_type = NULL, previous_photo_data = NULL
       WHERE badge_tier IS NOT NULL AND badge_tier <> tier AND md5(profile_photo_data) = badge_photo_hash`);
  } catch (error) {
    console.error("Plan expiry failed:", error.message);
  }
}
setInterval(expirePlans, 3600000).unref();

// The only source of badges: people whose paid plan is active right now.
app.get("/api/native/badges", requireUser, async (_req, res, next) => {
  try {
    const { rows } = await pool.query(
      "SELECT id, tier FROM users WHERE tier <> 'free' AND (tier_until IS NULL OR tier_until > NOW()) LIMIT 5000");
    res.json(Object.fromEntries(rows.map((row) => [row.id, row.tier])));
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/badge-photo", requireUser, async (req, res, next) => {
  try {
    await expirePlans();
    const { rows } = await pool.query("SELECT tier FROM users WHERE id = $1", [req.user.id]);
    const tier = rows[0]?.tier;
    if (!["elite", "grand", "sponsor"].includes(tier)) return res.status(403).json({ error: "This picture is for paid members." });
    const picture = await readFile(path.join(__dirname, "server/badges", `${tier}.png`));
    await pool.query(
      `UPDATE users SET
         previous_photo_type = CASE WHEN badge_tier IS NULL THEN profile_photo_type ELSE previous_photo_type END,
         previous_photo_data = CASE WHEN badge_tier IS NULL THEN profile_photo_data ELSE previous_photo_data END,
         profile_photo_type = 'image/png', profile_photo_data = $2::bytea, badge_tier = $3, badge_photo_hash = md5($2::bytea)
       WHERE id = $1`, [req.user.id, picture, tier]);
    res.json({});
  } catch (error) {
    next(error);
  }
});

app.get("/api/native/plan/:userId", requireUser, async (req, res, next) => {
  if (!validUserId(req.params.userId)) return res.status(400).json({ error: "Invalid user." });
  try {
    const { rows } = await pool.query("SELECT tier FROM users WHERE id = $1", [req.params.userId]);
    res.json({ tier: rows[0]?.tier || "free" });
  } catch (error) {
    next(error);
  }
});

app.get("/api/admin/plans", requireAdmin, async (_req, res, next) => {
  try {
    await expirePlans();
    const { rows } = await pool.query(
      "SELECT username, nickname, tier, tier_until FROM users WHERE tier <> 'free' ORDER BY tier_until LIMIT 500");
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

app.patch("/api/admin/plan", requireAdmin, async (req, res, next) => {
  const username = String(req.body?.username || "").trim().replace(/^@/, "").toLowerCase();
  const tier = req.body?.tier;
  const months = Number.parseInt(req.body?.months, 10);
  if (!username || !tiers.includes(tier) || (tier !== "free" && !(months >= 1 && months <= 36))) {
    return res.status(400).json({ error: "Enter a username, plan and number of months." });
  }
  try {
    const { rowCount } = await pool.query(
      `UPDATE users SET tier = $2::varchar, premium = $2::varchar <> 'free',
         tier_until = CASE WHEN $2::varchar = 'free' THEN NULL ELSE NOW() + make_interval(months => $3::int) END
       WHERE LOWER(username) = $1`, [username, tier, tier === "free" ? 0 : months]);
    if (!rowCount) return res.status(404).json({ error: "No user with that username." });
    res.json({});
  } catch (error) {
    next(error);
  }
});

// NUVORA Assistant: a support chat between the team and each user. Not end-to-end encrypted.
const handle = (work) => (req, res, next) => work(req, res).catch(next);
const assistantText = (value) => String(value || "").trim().slice(0, 2000);

app.get("/api/native/assistant/unread", requireUser, handle(async (req, res) => {
  const { rows } = await pool.query(
    "SELECT COUNT(*)::int AS unread FROM assistant_messages WHERE user_id = $1 AND from_admin AND read_at IS NULL", [req.user.id]);
  res.json(rows[0]);
}));

app.get("/api/native/assistant", requireUser, handle(async (req, res) => {
  const { rows } = await pool.query(
    `SELECT id::text AS id, from_admin AS "fromAdmin", announcement, body FROM
       (SELECT * FROM assistant_messages WHERE user_id = $1 ORDER BY id DESC LIMIT 200) recent ORDER BY recent.id`, [req.user.id]);
  await pool.query("UPDATE assistant_messages SET read_at = NOW() WHERE user_id = $1 AND from_admin AND read_at IS NULL", [req.user.id]);
  res.json(rows);
}));

app.post("/api/native/assistant", requireUser, handle(async (req, res) => {
  const body = assistantText(req.body?.body);
  if (!body) return res.status(400).json({ error: "Write a message first." });
  const recent = await pool.query(
    "SELECT COUNT(*)::int AS n FROM assistant_messages WHERE user_id = $1 AND NOT from_admin AND created_at > NOW() - INTERVAL '1 hour'",
    [req.user.id]);
  if (recent.rows[0].n >= 30) return res.status(429).json({ error: "Too many messages. Try again later." });
  await pool.query("INSERT INTO assistant_messages (user_id, from_admin, body) VALUES ($1, FALSE, $2)", [req.user.id, body]);
  res.status(201).json({});
}));

async function tellUser(userId, body) {
  await pool.query("INSERT INTO assistant_messages (user_id, from_admin, body) VALUES ($1, TRUE, $2)", [userId, body]);
  push(pool, [userId], "assistant").catch((error) => console.error("Push failed:", error.message));
}

app.post("/api/native/plan-request", requireUser, handle(async (req, res) => {
  const tier = req.body?.tier;
  if (!["elite", "grand", "sponsor"].includes(tier)) return res.status(400).json({ error: "Choose a paid plan." });
  const open = await pool.query("SELECT 1 FROM plan_requests WHERE user_id = $1 AND status = 'pending'", [req.user.id]);
  if (open.rows[0]) return res.status(409).json({ error: "You already have a request waiting." });
  await pool.query("INSERT INTO plan_requests (user_id, tier) VALUES ($1, $2)", [req.user.id, tier]);
  await tellUser(req.user.id, "We received your upgrade request. We'll send payment instructions here. Please don't pay anyone who contacts you elsewhere.");
  res.status(201).json({});
}));

app.get("/api/admin/plan-requests", requireAdmin, handle(async (_req, res) => {
  const { rows } = await pool.query(
    `SELECT r.id::text AS id, r.tier, r.status, r.created_at, u.id AS user_id, u.username
     FROM plan_requests r JOIN users u ON u.id = r.user_id ORDER BY (r.status = 'pending') DESC, r.id DESC LIMIT 200`);
  res.json(rows);
}));

app.patch("/api/admin/plan-requests/:id", requireAdmin, handle(async (req, res) => {
  if (!/^\d{1,15}$/.test(req.params.id) || typeof req.body?.approve !== "boolean") {
    return res.status(400).json({ error: "Invalid request." });
  }
  const { rows } = await pool.query(
    "UPDATE plan_requests SET status = $2 WHERE id = $1 AND status = 'pending' RETURNING user_id, tier",
    [req.params.id, req.body.approve ? "approved" : "rejected"]);
  if (!rows[0]) return res.status(409).json({ error: "That request was already handled." });
  const { user_id: userId, tier } = rows[0];
  if (req.body.approve) {
    await pool.query(
      "UPDATE users SET tier = $2, premium = TRUE, tier_until = NOW() + make_interval(months => $3::int) WHERE id = $1",
      [userId, tier, tier === "sponsor" ? 12 : 1]);
  }
  await tellUser(userId, req.body.approve
    ? "Your upgrade is approved and active. Thank you for supporting NUVORA!"
    : "Your upgrade request wasn't approved. Reply here if you have questions.");
  res.json({});
}));

app.get("/api/admin/assistant", requireAdmin, handle(async (_req, res) => {
  const { rows } = await pool.query(
    `SELECT u.id, u.username, u.tier, MAX(m.created_at) AS at,
            COUNT(*) FILTER (WHERE NOT m.from_admin AND m.read_at IS NULL)::int AS unread
     FROM assistant_messages m JOIN users u ON u.id = m.user_id
     GROUP BY u.id HAVING BOOL_OR(NOT m.from_admin)
     ORDER BY (u.tier IN ('grand', 'sponsor')) DESC, unread DESC, at DESC LIMIT 200`);
  res.json(rows);
}));

app.get("/api/admin/assistant/:userId", requireAdmin, handle(async (req, res) => {
  if (!validUserId(req.params.userId)) return res.status(400).json({ error: "Invalid user." });
  const { rows } = await pool.query(
    "SELECT from_admin, body, created_at FROM assistant_messages WHERE user_id = $1 ORDER BY id DESC LIMIT 100", [req.params.userId]);
  await pool.query("UPDATE assistant_messages SET read_at = NOW() WHERE user_id = $1 AND NOT from_admin AND read_at IS NULL", [req.params.userId]);
  res.json(rows.reverse());
}));

app.post("/api/admin/assistant", requireAdmin, handle(async (req, res) => {
  const body = assistantText(req.body?.body);
  const username = String(req.body?.username || "").trim().replace(/^@/, "").toLowerCase();
  const found = await pool.query("SELECT id FROM users WHERE LOWER(username) = $1", [username]);
  if (!body || !found.rows[0]) return res.status(400).json({ error: "Enter an existing username and a message." });
  await tellUser(found.rows[0].id, body);
  res.status(201).json({});
}));

app.post("/api/admin/broadcast", requireAdmin, handle(async (req, res) => {
  const body = assistantText(req.body?.body);
  if (!body) return res.status(400).json({ error: "Write the announcement first." });
  const { rows } = await pool.query(
    `INSERT INTO assistant_messages (user_id, from_admin, announcement, body)
     SELECT id, TRUE, TRUE, $1 FROM users WHERE banned = FALSE RETURNING user_id`, [body]);
  const ids = rows.map((row) => row.user_id);
  for (let start = 0; start < ids.length; start += 200) {
    await push(pool, ids.slice(start, start + 200), "assistant").catch((error) => console.error("Push failed:", error.message));
  }
  res.status(201).json({ sent: ids.length });
}));

let latest = { build: 0, checked: 0 };
app.get("/api/native/version", async (_req, res) => {
  if (Date.now() - latest.checked > 600000) {
    latest.checked = Date.now();
    try {
      const response = await fetch("https://api.github.com/repos/mayanja2207/Nuvora/releases/tags/android-latest",
        { headers: { Accept: "application/vnd.github+json", "User-Agent": "nuvora-server" }, signal: AbortSignal.timeout(5000) });
      if (response.ok) latest.build = Number((await response.json()).body?.match(/build:(\d+)/)?.[1] || 0);
    } catch (error) {
      console.error("Version check failed:", error.message);
    }
  }
  // FORCE_UPDATE=off in the server settings stops blocking older apps.
  res.json({
    build: process.env.FORCE_UPDATE === "off" ? 0 : latest.build,
    url: "https://github.com/mayanja2207/Nuvora/releases/download/android-latest/nuvora.apk",
  });
});

async function inviteGroup(code) {
  if (!/^[A-Za-z0-9_-]{16,64}$/.test(code)) return null;
  const { rows } = await pool.query(
    `SELECT g.id, g.name, g.invite_approval, g.suspended,
            (SELECT COUNT(*)::int FROM group_members m WHERE m.group_id = g.id) AS members
     FROM chat_groups g WHERE g.invite_code = $1`, [code]);
  return rows[0] && !rows[0].suspended ? rows[0] : null;
}

app.get("/api/native/invite/:code", requireUser, async (req, res, next) => {
  try {
    const group = await inviteGroup(req.params.code);
    if (!group) return res.status(404).json({ error: "This invite link is no longer active." });
    res.json({ name: group.name, members: group.members, approval: group.invite_approval });
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/invite/:code", requireUser, async (req, res, next) => {
  try {
    const group = await inviteGroup(req.params.code);
    if (!group) return res.status(404).json({ error: "This invite link is no longer active." });
    const member = await pool.query("SELECT 1 FROM group_members WHERE group_id = $1 AND user_id = $2", [group.id, req.user.id]);
    if (member.rows[0]) return res.json({ joined: true });
    if (group.members >= 256) return res.status(409).json({ error: "This group is full." });
    const table = group.invite_approval ? "group_join_requests" : "group_members";
    await pool.query(`INSERT INTO ${table} (group_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING`, [group.id, req.user.id]);
    res.json({ joined: !group.invite_approval });
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/account/password", requireUser, async (req, res, next) => {
  if (!allowAttempt(passwordAttempts, req.user.id, 5, 15 * 60 * 1000)) {
    return res.status(429).json({ error: "Too many attempts. Try again in 15 minutes." });
  }
  const password = validPassword(req.body?.password);
  if (!password) return res.status(400).json({ error: "New password: at least 6 characters, including a symbol." });
  try {
    const { rows } = await pool.query("SELECT password_hash FROM users WHERE id = $1", [req.user.id]);
    if (!await verifyPassword(String(req.body?.current || "").slice(0, 128), rows[0]?.password_hash)) {
      return res.status(400).json({ error: "Current password is wrong." });
    }
    await pool.query("UPDATE users SET password_hash = $2 WHERE id = $1", [req.user.id, await hashPassword(password)]);
    res.json({});
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/account/delete", requireUser, async (req, res, next) => {
  if (!allowAttempt(passwordAttempts, req.user.id, 5, 15 * 60 * 1000)) {
    return res.status(429).json({ error: "Too many attempts. Try again in 15 minutes." });
  }
  let client;
  try {
    client = await pool.connect();
    const { rows } = await client.query("SELECT password_hash FROM users WHERE id = $1", [req.user.id]);
    if (!await verifyPassword(String(req.body?.password || "").slice(0, 128), rows[0]?.password_hash)) {
      return res.status(400).json({ error: "Password is wrong." });
    }
    const id = req.user.id;
    await client.query("BEGIN");
    // Hand owned groups and channels to another member, preferring an admin.
    for (const [table, members, key] of [["chat_groups", "group_members", "group_id"], ["channels", "channel_subscriptions", "channel_id"]]) {
      await client.query(
        `UPDATE ${table} t SET owner_id = (SELECT m.user_id FROM ${members} m WHERE m.${key} = t.id AND m.user_id <> $1
           ORDER BY (m.role = 'admin') DESC LIMIT 1)
         WHERE t.owner_id = $1 AND EXISTS (SELECT 1 FROM ${members} m WHERE m.${key} = t.id AND m.user_id <> $1)`, [id]);
      await client.query(`DELETE FROM ${members} WHERE user_id = $1`, [id]);
    }
    for (const statement of [
      "DELETE FROM messages WHERE sender_id = $1 OR recipient_id = $1",
      "DELETE FROM native_inbox WHERE sender_id = $1 OR recipient_id = $1",
      "DELETE FROM assistant_messages WHERE user_id = $1",
      "DELETE FROM push_tokens WHERE user_id = $1",
      "DELETE FROM community_members WHERE user_id = $1",
      "DELETE FROM native_blocks WHERE blocker_id = $1 OR blocked_id = $1",
    ]) await client.query(statement, [id]);
    await client.query("DELETE FROM native_statuses WHERE user_id = $1", [String(id)]);
    await client.query("DELETE FROM native_files WHERE owner_id = $1", [String(id)]);
    // The row stays, emptied, so other people's history still points somewhere.
    await client.query(
      `UPDATE users SET nickname = 'Deleted account', username = 'deleted_' || LEFT(REPLACE(id::text, '-', ''), 20),
         phone_number = NULL, email_address = NULL, password_hash = NULL, token_hash = $2, native_public_key = NULL,
         profile_photo_type = NULL, profile_photo_data = NULL, previous_photo_type = NULL, previous_photo_data = NULL,
         badge_tier = NULL, tier = 'free', premium = FALSE, tier_until = NULL, banned = TRUE
       WHERE id = $1`, [id, randomBytes(32).toString("hex")]);
    await client.query("COMMIT");
    res.json({});
  } catch (error) {
    await client?.query("ROLLBACK").catch(() => {});
    next(error);
  } finally {
    client?.release();
  }
});

app.get("/api/channels", requireUser, async (req, res, next) => {
  try {
    const { rows } = await pool.query(
      `SELECT c.id, c.name, c.description, c.is_public, c.owner_id, cs.role,
              COUNT(all_subs.user_id)::int AS subscriber_count
       FROM channel_subscriptions mine
       JOIN channels c ON c.id = mine.channel_id
       JOIN channel_subscriptions all_subs ON all_subs.channel_id = c.id
       JOIN users u ON u.id = all_subs.user_id AND u.banned = FALSE
       JOIN channel_subscriptions cs ON cs.channel_id = c.id AND cs.user_id = $1
       WHERE mine.user_id = $1
       GROUP BY c.id, cs.role
       ORDER BY c.created_at DESC`,
      [req.user.id],
    );
    res.json(rows.map((row) => ({
      id: row.id,
      name: row.name,
      description: row.description,
      is_public: row.is_public,
      owner_id: row.owner_id,
      role: row.role,
      subscriber_count: row.subscriber_count,
    })));
  } catch (error) {
    next(error);
  }
});

app.get("/api/channels/search", requireUser, async (req, res, next) => {
  const query = typeof req.query.name === "string" ? req.query.name.trim().slice(0, 48) : "";
  if (query.length < 2) return res.status(400).json({ error: "Enter at least 2 characters to search channels." });
  try {
    const { rows } = await pool.query(
      `SELECT c.id, c.name, c.description, c.owner_id,
              COUNT(cs.user_id)::int AS subscriber_count,
              BOOL_OR(cs.user_id = $2) AS is_subscribed
       FROM channels c
       JOIN channel_subscriptions cs ON cs.channel_id = c.id
       JOIN users u ON u.id = cs.user_id AND u.banned = FALSE
       WHERE c.is_public AND POSITION(LOWER($1) IN LOWER(c.name)) > 0
       GROUP BY c.id
       ORDER BY LOWER(c.name), c.created_at DESC`,
      [query, req.user.id],
    );
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

app.post("/api/channels", requireUser, async (req, res, next) => {
  const name = validGroupName(req.body?.name);
  const description = typeof req.body?.description === "string"
    ? req.body.description.trim()
    : "";
  const isPublic = req.body?.isPublic === true;
  const requestedMembers = req.body?.memberIds ?? [];
  if (!name) return res.status(400).json({ error: "Channel names must be 2–48 characters." });
  if (description.length > 500 || /[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/u.test(description)) {
    return res.status(400).json({ error: "Channel descriptions must be at most 500 safe characters." });
  }
  if (!Array.isArray(requestedMembers) || requestedMembers.length > 49 ||
      requestedMembers.some((id) => !validUserId(id) || id === req.user.id) ||
      new Set(requestedMembers).size !== requestedMembers.length ||
      (isPublic && requestedMembers.length)) {
    return res.status(400).json({ error: "Choose up to 49 unique invitees for a private channel." });
  }
  const channelId = randomUUID();
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    const { rows: invitees } = await client.query(
      "SELECT id FROM users WHERE id = ANY($1::uuid[]) AND banned = FALSE AND native_public_key IS NOT NULL",
      [requestedMembers],
    );
    if (invitees.length !== requestedMembers.length) {
      await client.query("ROLLBACK");
      return res.status(400).json({ error: "One or more invitees are unavailable or have not registered a native encryption key." });
    }
    await client.query(
      "INSERT INTO channels (id, name, description, is_public, owner_id) VALUES ($1, $2, $3, $4, $5)",
      [channelId, name, description, isPublic, req.user.id],
    );
    await client.query(
      `INSERT INTO channel_subscriptions (channel_id, user_id, role)
       SELECT $1::uuid, $2::uuid, 'owner'
       UNION ALL
       SELECT $1::uuid, unnest($3::uuid[]), 'subscriber'`,
      [channelId, req.user.id, requestedMembers],
    );
    await client.query("COMMIT");
    res.status(201).json({
      id: channelId,
      name,
      description,
      is_public: isPublic,
      owner_id: req.user.id,
      role: "owner",
      subscriber_count: requestedMembers.length + 1,
    });
  } catch (error) {
    await client.query("ROLLBACK");
    next(error);
  } finally {
    client.release();
  }
});

app.post("/api/channels/:channelId/subscribe", requireUser, async (req, res, next) => {
  const { channelId } = req.params;
  if (!validUserId(channelId)) return res.status(400).json({ error: "Choose a valid channel." });
  try {
    const { rows } = await pool.query(
      `INSERT INTO channel_subscriptions (channel_id, user_id)
       SELECT id, $2 FROM channels WHERE id = $1 AND is_public = TRUE
       ON CONFLICT (channel_id, user_id) DO NOTHING
       RETURNING channel_id`,
      [channelId, req.user.id],
    );
    const { rows: channel } = await pool.query(
      `SELECT c.id, c.name, c.description, c.is_public, c.owner_id,
              COUNT(cs.user_id)::int AS subscriber_count
       FROM channels c JOIN channel_subscriptions cs ON cs.channel_id = c.id
       WHERE c.id = $1 GROUP BY c.id`,
      [channelId],
    );
    if (!channel[0]) return res.status(404).json({ error: "That public channel was not found." });
    if (!channel[0].is_public) return res.status(403).json({ error: "This channel is private; request an invitation from an administrator." });
    res.json({ ...channel[0], role: "subscriber" });
  } catch (error) {
    next(error);
  }
});

app.post("/api/channels/:channelId/invitations", requireUser, async (req, res, next) => {
  const { channelId } = req.params;
  const userIds = req.body?.userIds;
  if (!validUserId(channelId) || !Array.isArray(userIds) || userIds.length < 1 || userIds.length > 49 ||
      userIds.some((id) => !validUserId(id) || id === req.user.id) || new Set(userIds).size !== userIds.length) {
    return res.status(400).json({ error: "Choose 1–49 unique account IDs to invite." });
  }
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    const { rows: roles } = await client.query(
      "SELECT role FROM channel_subscriptions WHERE channel_id = $1 AND user_id = $2 FOR SHARE",
      [channelId, req.user.id],
    );
    if (!roles[0] || !["owner", "admin"].includes(roles[0].role)) {
      await client.query("ROLLBACK");
      return res.status(403).json({ error: "Only channel administrators can invite subscribers." });
    }
    const { rows: users } = await client.query(
      "SELECT id FROM users WHERE id = ANY($1::uuid[]) AND banned = FALSE AND native_public_key IS NOT NULL",
      [userIds],
    );
    if (users.length !== userIds.length) {
      await client.query("ROLLBACK");
      return res.status(400).json({ error: "One or more selected accounts are unavailable or have not registered a native encryption key." });
    }
    await client.query(
      `INSERT INTO channel_subscriptions (channel_id, user_id)
       SELECT $1, unnest($2::uuid[]) ON CONFLICT DO NOTHING`,
      [channelId, userIds],
    );
    await client.query("COMMIT");
    res.json({ invited: userIds.length });
  } catch (error) {
    await client.query("ROLLBACK");
    next(error);
  } finally {
    client.release();
  }
});

app.get("/api/channels/:channelId/members", requireUser, async (req, res, next) => {
  const { channelId } = req.params;
  if (!validUserId(channelId)) return res.status(400).json({ error: "Choose a valid channel." });
  try {
    const { rows } = await pool.query(
      `SELECT u.id, u.username, u.nickname, u.profile_photo_type AS media_type,
              encode(u.profile_photo_data, 'base64') AS photo_base64,
              CASE WHEN u.show_last_seen THEN u.last_seen_at > NOW() - INTERVAL '90 seconds' END AS online,
              CASE WHEN u.show_last_seen THEN u.last_seen_at ELSE NULL END AS last_seen_at,
              (u.native_public_key IS NOT NULL) AS native_key_registered,
              cs.role
       FROM channel_subscriptions cs
       JOIN users u ON u.id = cs.user_id AND u.banned = FALSE
       WHERE cs.channel_id = $1 AND EXISTS (
         SELECT 1 FROM channel_subscriptions self
         WHERE self.channel_id = cs.channel_id AND self.user_id = $2
       )
       ORDER BY CASE cs.role WHEN 'owner' THEN 0 WHEN 'admin' THEN 1 ELSE 2 END, cs.joined_at`,
      [channelId, req.user.id],
    );
    if (!rows.length) {
      const { rows: channel } = await pool.query("SELECT 1 FROM channels WHERE id = $1", [channelId]);
      return res.status(channel.length ? 403 : 404).json({
        error: channel.length ? "Subscribe to this channel to view its members." : "That channel was not found.",
      });
    }
    res.json(rows.map((row) => ({
      id: row.id,
      username: row.username,
      nickname: row.nickname,
      photo_url: mediaDataUrl(row.media_type, row.photo_base64),
      online: row.online,
      last_seen_at: row.last_seen_at,
      native_key_registered: row.native_key_registered,
      role: row.role,
    })));
  } catch (error) {
    next(error);
  }
});

app.get("/api/groups", requireUser, async (req, res, next) => {
  try {
    const { rows } = await pool.query(
      `SELECT g.id, g.name, g.owner_id,
              encode(g.photo_data, 'base64') AS photo_base64,
              g.photo_type AS media_type, COUNT(DISTINCT gm_all.user_id)::int AS member_count,
              GREATEST(
                MAX(m.created_at),
                (SELECT MAX(ni.created_at) FROM native_inbox ni
                 WHERE ni.conversation_id = g.id AND ni.expires_at > NOW())
              ) AS last_message_at
       FROM group_members mine
       JOIN chat_groups g ON g.id = mine.group_id
       JOIN group_members gm_all ON gm_all.group_id = g.id
       LEFT JOIN group_messages m ON m.group_id = g.id
       WHERE mine.user_id = $1
       GROUP BY g.id, g.name, g.owner_id, g.photo_data, g.photo_type, g.created_at
       ORDER BY last_message_at DESC NULLS LAST, g.created_at DESC`,
      [req.user.id],
    );
    res.json(rows.map((row) => ({
      id: row.id,
      name: row.name,
      owner_id: row.owner_id,
      member_count: row.member_count,
      last_message_at: row.last_message_at,
      photo_url: mediaDataUrl(row.media_type, row.photo_base64),
      type: "group",
    })));
  } catch (error) {
    next(error);
  }
});

app.get("/api/groups/search", requireUser, async (req, res, next) => {
  const query = typeof req.query.name === "string" ? req.query.name.trim().slice(0, 48) : "";
  if (query.length < 2) {
    return res.status(400).json({ error: "Enter at least 2 characters to search group names." });
  }
  try {
    const { rows } = await pool.query(
      `SELECT g.id, g.name, encode(g.photo_data, 'base64') AS photo_base64,
              g.photo_type AS media_type, COUNT(gm.user_id)::int AS member_count,
              BOOL_OR(gm.user_id = $2) AS is_member
       FROM chat_groups g
       JOIN group_members gm ON gm.group_id = g.id
       WHERE POSITION(LOWER($1) IN LOWER(g.name)) > 0
       GROUP BY g.id
       ORDER BY LOWER(g.name), g.created_at DESC`,
      [query, req.user.id],
    );
    res.json(rows.map((row) => ({
      id: row.id,
      name: row.name,
      member_count: row.member_count,
      is_member: row.is_member,
      photo_url: mediaDataUrl(row.media_type, row.photo_base64),
    })));
  } catch (error) {
    next(error);
  }
});

app.post("/api/groups", requireUser, async (req, res, next) => {
  const name = validGroupName(req.body?.name);
  const mediaType = req.body?.photoType;
  const photoBase64 = req.body?.photoBase64;
  const photo = readMedia(photoBase64, maxImageBytes);
  const requestedMembers = req.body?.memberIds;
  if (!name) {
    return res.status(400).json({ error: "Group names must be 2–48 characters." });
  }
  if (!photo || !mediaTypes.image.has(mediaType)) {
    return res.status(400).json({ error: "Choose a group photo up to 2 MB." });
  }
  if (!Array.isArray(requestedMembers)) {
    return res.status(400).json({ error: "Select at least one other member for the group." });
  }
  const memberIds = [...new Set(requestedMembers)];
  if (memberIds.length < 1 || memberIds.length > 49 ||
      memberIds.some((id) => !validUserId(id) || id === req.user.id)) {
    return res.status(400).json({ error: "Choose 1–49 valid members other than yourself." });
  }
  const client = await pool.connect();
  const groupId = randomUUID();
  try {
    await client.query("BEGIN");
    const { rows: members } = await client.query(
      "SELECT id FROM users WHERE id = ANY($1::uuid[]) AND banned = FALSE",
      [memberIds],
    );
    if (members.length !== memberIds.length) {
      await client.query("ROLLBACK");
      return res.status(400).json({ error: "One or more selected accounts are unavailable." });
    }
    await client.query(
      "INSERT INTO chat_groups (id, name, photo_type, photo_data, owner_id) VALUES ($1, $2, $3, $4, $5)",
      [groupId, name, mediaType, photo, req.user.id],
    );
    await client.query(
      `INSERT INTO group_members (group_id, user_id)
       SELECT $1, unnest($2::uuid[])`,
      [groupId, [req.user.id, ...memberIds]],
    );
    await client.query("COMMIT");
    const group = {
      id: groupId,
      name,
      owner_id: req.user.id,
      member_count: memberIds.length + 1,
      photo_url: mediaDataUrl(mediaType, photoBase64),
      type: "group",
    };
    res.status(201).json(group);
  } catch (error) {
    await client.query("ROLLBACK");
    next(error);
  } finally {
    client.release();
  }
});

app.post("/api/groups/:groupId/join", requireUser, async (req, res, next) => {
  const { groupId } = req.params;
  if (!validUserId(groupId)) return res.status(400).json({ error: "Choose a valid group." });
  try {
    const { rows } = await pool.query(
      "SELECT group_id FROM group_members WHERE group_id = $1 AND user_id = $2",
      [groupId, req.user.id],
    );
    if (!rows[0]) return res.status(403).json({ error: "Ask a group admin to add you." });
    const { rows: groups } = await pool.query(
      `SELECT g.id, g.name, g.owner_id, g.photo_type AS media_type,
              encode(g.photo_data, 'base64') AS photo_base64,
              (SELECT COUNT(*)::int FROM group_members WHERE group_id = g.id) AS member_count
       FROM chat_groups g WHERE g.id = $1`,
      [groupId],
    );
    if (!groups[0]) return res.status(404).json({ error: "That group was not found." });
    const group = {
      id: groups[0].id,
      name: groups[0].name,
      owner_id: groups[0].owner_id,
      member_count: groups[0].member_count,
      photo_url: mediaDataUrl(groups[0].media_type, groups[0].photo_base64),
      type: "group",
    };
    res.json(group);
  } catch (error) {
    next(error);
  }
});

app.get("/api/groups/:groupId/members", requireUser, async (req, res, next) => {
  const { groupId } = req.params;
  if (!validUserId(groupId)) return res.status(400).json({ error: "Choose a valid group." });
  try {
    const { rows } = await pool.query(
      `SELECT u.id, u.username, u.nickname, u.profile_photo_type AS media_type,
              encode(u.profile_photo_data, 'base64') AS photo_base64,
              CASE WHEN u.show_last_seen THEN u.last_seen_at > NOW() - INTERVAL '90 seconds' END AS online,
              CASE WHEN u.show_last_seen THEN u.last_seen_at ELSE NULL END AS last_seen_at,
              (u.native_public_key IS NOT NULL) AS native_key_registered
       FROM group_members gm
       JOIN users u ON u.id = gm.user_id AND u.banned = FALSE
       WHERE gm.group_id = $1 AND EXISTS (
         SELECT 1 FROM group_members self
         WHERE self.group_id = gm.group_id AND self.user_id = $2
       )
       ORDER BY gm.joined_at, u.nickname`,
      [groupId, req.user.id],
    );
    if (!rows.length) {
      const { rows: group } = await pool.query("SELECT 1 FROM chat_groups WHERE id = $1", [groupId]);
      return res.status(group.length ? 403 : 404).json({
        error: group.length ? "Join this group to view its members." : "That group was not found.",
      });
    }
    res.json(rows.map((row) => ({
      id: row.id,
      username: row.username,
      nickname: row.nickname,
      photo_url: mediaDataUrl(row.media_type, row.photo_base64),
      online: row.online,
      last_seen_at: row.last_seen_at,
      native_key_registered: row.native_key_registered,
    })));
  } catch (error) {
    next(error);
  }
});

app.get("/api/groups/:groupId/messages", requireUser, async (req, res, next) => {
  const { groupId } = req.params;
  if (!validUserId(groupId)) return res.status(400).json({ error: "Choose a valid group." });
  try {
    const { rows: memberships } = await pool.query(
      "SELECT 1 FROM group_members WHERE group_id = $1 AND user_id = $2",
      [groupId, req.user.id],
    );
    if (!memberships[0]) return res.status(403).json({ error: "Join this group to view its messages." });
    const { rows } = await pool.query(
      `SELECT m.id, m.group_id, m.sender_id, u.nickname AS sender_nickname,
              m.body, m.kind, m.media_type, m.created_at
       FROM group_messages m
       JOIN users u ON u.id = m.sender_id
       WHERE m.group_id = $1
       ORDER BY m.created_at DESC LIMIT 100`,
      [groupId, req.user.id],
    );
    res.json(rows.reverse().map((row) => withMediaUrl(row)));
  } catch (error) {
    next(error);
  }
});

app.post("/api/groups/:groupId/media", requireUser, async (req, res, next) => {
  const { groupId } = req.params;
  const kind = req.body?.kind;
  const mediaType = req.body?.mediaType;
  const base64 = req.body?.base64;
  if (!validUserId(groupId) || !["image", "voice", "video"].includes(kind) ||
      !mediaTypes[kind]?.has(mediaType)) {
    return res.status(400).json({ error: "This group attachment is not supported." });
  }
  const maxBytes = kind === "video" ? maxVideoBytes : kind === "image" ? maxImageBytes : maxAudioBytes;
  const media = readMedia(base64, maxBytes);
  if (!media) return res.status(400).json({ error: `Attachments must be ${maxBytes / 1024 / 1024} MB or smaller.` });
  try {
    const { rows: memberships } = await pool.query(
      `SELECT 1 FROM group_members gm JOIN chat_groups g ON g.id = gm.group_id
       WHERE gm.group_id = $1 AND gm.user_id = $2`,
      [groupId, req.user.id],
    );
    if (!memberships[0]) return res.status(403).json({ error: "Join this group before sending a message." });
    const { rows } = await pool.query(
      `INSERT INTO group_messages (id, group_id, sender_id, kind, media_type, media_data)
       VALUES ($1, $2, $3, $4, $5, $6)
       RETURNING id, group_id, sender_id, kind, media_type, created_at`,
      [randomUUID(), groupId, req.user.id, kind, mediaType, media],
    );
    const saved = {
      ...rows[0],
      sender_nickname: req.user.nickname,
      media_url: mediaMessageUrl(rows[0].id),
    };
    res.status(201).json(saved);
  } catch (error) {
    next(error);
  }
});

app.get("/api/users/check-username/:username", async (req, res) => {
  if (!allowAttempt(usernameCheckAttempts, getClientKey(req), 60, 15 * 60 * 1000)) {
    return res.status(429).json({ error: "Too many username checks. Try again later." });
  }
  const username = normalizeUsername(req.params.username);
  if (!username) {
    return res.status(400).json({
      available: false,
      error: "Start with at least 4 letters, add at least one number, and use 5–32 characters.",
    });
  }
  const { rows } = await pool.query(
    "SELECT 1 FROM users WHERE LOWER(username) = $1 LIMIT 1",
    [username],
  );
  res.json({ available: rows.length === 0, username });
});

app.get("/api/users/search/:username", requireUser, async (req, res) => {
  const username = normalizeUsername(req.params.username);
  if (!username) return res.status(400).json({ error: "Enter a valid NUVORA username." });
  const { rows } = await pool.query(
    `SELECT id, username, nickname, profile_photo_type, show_last_seen,
            last_seen_at > NOW() - INTERVAL '90 seconds' AS online,
            CASE WHEN show_last_seen THEN last_seen_at ELSE NULL END AS last_seen_at,
            encode(profile_photo_data, 'base64') AS profile_photo_base64
     FROM users WHERE LOWER(username) = $1 AND banned = FALSE`,
    [username],
  );
  if (!rows[0]) return res.status(404).json({ error: "No active NUVORA account was found." });
  if (rows[0].id === req.user.id) return res.status(409).json({ error: "That is your own account." });
  res.json({
    id: rows[0].id,
    username: rows[0].username,
    nickname: rows[0].nickname,
    photo_url: mediaDataUrl(rows[0].profile_photo_type, rows[0].profile_photo_base64),
    online: rows[0].show_last_seen ? rows[0].online : null,
    last_seen_at: rows[0].last_seen_at,
    type: "user",
  });
});

app.get("/api/users/:id", requireUser, async (req, res, next) => {
  if (!validUserId(req.params.id)) return res.status(400).json({ error: "Enter a valid NUVORA account ID." });
  try {
    const { rows } = await pool.query(
      `SELECT id, username, nickname, profile_photo_type, show_last_seen,
              last_seen_at > NOW() - INTERVAL '90 seconds' AS online,
              CASE WHEN show_last_seen THEN last_seen_at ELSE NULL END AS last_seen_at,
              encode(profile_photo_data, 'base64') AS profile_photo_base64
       FROM users WHERE id = $1 AND banned = FALSE`,
      [req.params.id],
    );
    if (!rows[0]) return res.status(404).json({ error: "No active NUVORA user was found." });
    res.json({
      id: rows[0].id,
      username: rows[0].username,
      nickname: rows[0].nickname,
      photo_url: mediaDataUrl(rows[0].profile_photo_type, rows[0].profile_photo_base64),
      online: rows[0].show_last_seen ? rows[0].online : null,
      last_seen_at: rows[0].last_seen_at,
      type: "user",
    });
  } catch (error) {
    next(error);
  }
});

app.get("/api/conversations", requireUser, async (req, res, next) => {
  try {
    const { rows } = await pool.query(
      `WITH peers AS (
         SELECT CASE WHEN sender_id = $1 THEN recipient_id ELSE sender_id END AS peer_id,
                created_at
         FROM messages
         WHERE sender_id = $1 OR recipient_id = $1
         UNION ALL
         SELECT CASE WHEN sender_id = $1 THEN recipient_id ELSE sender_id END AS peer_id,
                created_at
         FROM native_inbox
         WHERE (sender_id = $1 OR recipient_id = $1)
           AND conversation_id IS NULL AND expires_at > NOW()
       ), latest AS (
         SELECT peer_id, MAX(created_at) AS last_message_at
         FROM peers
         GROUP BY peer_id
       )
       SELECT u.id, u.username, u.nickname, u.profile_photo_type, u.show_last_seen,
              encode(u.profile_photo_data, 'base64') AS profile_photo_base64,
              u.last_seen_at > NOW() - INTERVAL '90 seconds' AS online,
              CASE WHEN u.show_last_seen THEN u.last_seen_at ELSE NULL END AS last_seen_at,
              latest.last_message_at
       FROM latest
       JOIN users u ON u.id = latest.peer_id
       WHERE u.banned = FALSE
       ORDER BY latest.last_message_at DESC`,
      [req.user.id],
    );
    res.json(rows.map((row) => ({
      id: row.id,
      username: row.username,
      nickname: row.nickname,
      last_message_at: row.last_message_at,
      photo_url: mediaDataUrl(row.profile_photo_type, row.profile_photo_base64),
      online: row.show_last_seen ? row.online : null,
      last_seen_at: row.last_seen_at,
      type: "user",
    })));
  } catch (error) {
    next(error);
  }
});

app.get("/api/notifications", requireUser, async (req, res, next) => {
  try {
    const { rows } = await pool.query(
      `UPDATE notifications
       SET read_at = NOW()
       WHERE user_id = $1 AND read_at IS NULL
       RETURNING id, body, created_at`,
      [req.user.id],
    );
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

app.get("/api/conversations/:peerId/messages", requireUser, async (req, res, next) => {
  if (!validUserId(req.params.peerId)) return res.status(400).json({ error: "Invalid chat link." });
  try {
    const { rows } = await pool.query(
      `SELECT id, sender_id, recipient_id, body, kind, media_type, created_at
       FROM messages
       WHERE (sender_id = $1 AND recipient_id = $2)
          OR (sender_id = $2 AND recipient_id = $1)
       ORDER BY created_at DESC
       LIMIT 100`,
      [req.user.id, req.params.peerId],
    );
    res.json(rows.reverse().map((message) => withMediaUrl(message)));
  } catch (error) {
    next(error);
  }
});

app.get("/api/messages/:messageId/media", requireUser, async (req, res, next) => {
  const { messageId } = req.params;
  if (!validUserId(messageId)) {
    return res.status(400).json({ error: "Invalid message attachment." });
  }
  try {
    const { rows } = await pool.query(
      `SELECT media_type, media_data FROM messages
       WHERE id = $1 AND media_data IS NOT NULL AND (sender_id = $2 OR recipient_id = $2)
       UNION ALL
       SELECT m.media_type, m.media_data FROM group_messages m
       JOIN group_members gm ON gm.group_id = m.group_id
       WHERE m.id = $1 AND m.media_data IS NOT NULL AND gm.user_id = $2
       LIMIT 1`,
      [messageId, req.user.id],
    );
    if (!rows[0]) return res.status(404).json({ error: "That attachment was not found." });
    res.set({ "Cache-Control": "private, no-store", "X-Content-Type-Options": "nosniff" })
      .type(rows[0].media_type)
      .send(rows[0].media_data);
  } catch (error) {
    next(error);
  }
});

app.post("/api/conversations/:peerId/media", requireUser, async (req, res, next) => {
  const recipientId = req.params.peerId;
  const kind = req.body?.kind;
  const mediaType = req.body?.mediaType;
  const base64 = req.body?.base64;
  if (!validUserId(recipientId) || recipientId === req.user.id) {
    return res.status(400).json({ error: "Invalid recipient." });
  }
  if (!["image", "voice", "video"].includes(kind) || typeof base64 !== "string" ||
      !mediaTypes[kind]?.has(mediaType)) {
    return res.status(400).json({ error: "The attachment is too large or unsupported." });
  }
  const maxBytes = kind === "video" ? maxVideoBytes : kind === "image" ? maxImageBytes : maxAudioBytes;
  const media = readMedia(base64, maxBytes);
  if (!media) return res.status(400).json({ error: `Attachments must be ${maxBytes / 1024 / 1024} MB or smaller.` });
  try {
    const { rows: recipients } = await pool.query(
      "SELECT id FROM users WHERE id = $1 AND banned = FALSE",
      [recipientId],
    );
    if (!recipients[0]) return res.status(404).json({ error: "That user is unavailable." });
    const { rows } = await pool.query(
      `INSERT INTO messages
       (id, sender_id, recipient_id, kind, media_type, media_data)
       VALUES ($1, $2, $3, $4, $5, $6)
       RETURNING id, sender_id, recipient_id, kind, media_type, created_at`,
      [randomUUID(), req.user.id, recipientId, kind, mediaType, media],
    );
    const saved = rows[0];
    saved.media_url = mediaMessageUrl(saved.id);
    res.status(201).json(saved);
  } catch (error) {
    next(error);
  }
});

app.post("/api/native/support", requireUser, async (req, res, next) => {
  const category = ["Bug", "Login", "Messaging", "Safety"].includes(req.body?.category) ? req.body.category : "Bug";
  const body = validReport(req.body?.body);
  if (!body) return res.status(400).json({ error: "Describe the problem in 10 to 2,000 characters." });
  try {
    const recent = await pool.query(
      "SELECT COUNT(*) AS n FROM support_reports WHERE user_id = $1 AND created_at > NOW() - INTERVAL '1 day'", [req.user.id]);
    if (Number(recent.rows[0].n) >= 3) return res.status(429).json({ error: "Too many reports. Try again later." });
    const id = randomUUID();
    await pool.query("INSERT INTO support_reports (id, user_id, category, body) VALUES ($1, $2, $3, $4)", [id, req.user.id, category, body]);
    res.status(201).json({ id });
  } catch (error) {
    next(error);
  }
});

app.get("/api/native/support", requireUser, async (req, res, next) => {
  try {
    const { rows } = await pool.query(
      "SELECT id, status, reply FROM support_reports WHERE user_id = $1 ORDER BY created_at DESC LIMIT 20", [req.user.id]);
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

app.get("/api/admin/support", requireAdmin, async (_req, res, next) => {
  try {
    const { rows } = await pool.query(
      `SELECT s.id, s.category, s.body, s.status, s.reply, s.assignee, s.note, s.created_at, u.username
       FROM support_reports s JOIN users u ON u.id = s.user_id ORDER BY s.created_at DESC LIMIT 100`);
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

app.patch("/api/admin/support/:id", requireAdmin, async (req, res, next) => {
  const status = req.body?.status;
  if (!validUserId(req.params.id) || !["New", "In Progress", "Resolved"].includes(status)) {
    return res.status(400).json({ error: "Invalid update." });
  }
  try {
    await pool.query("UPDATE support_reports SET status = $2, reply = $3, assignee = $4, note = $5, updated_at = NOW() WHERE id = $1",
      [req.params.id, status, String(req.body?.reply || "").slice(0, 2000),
        String(req.body?.assignee || "").slice(0, 60), String(req.body?.note || "").slice(0, 2000)]);
    res.json({});
  } catch (error) {
    next(error);
  }
});

const reportCounts = new Map();
const passwordAttempts = new Map();
app.post("/api/reports", requireUser, async (req, res, next) => {
  const day = `${req.user.id}:${new Date().toISOString().slice(0, 10)}`;
  if ((reportCounts.get(day) || 0) >= 3) return res.status(429).json({ error: "You can send 3 user reports a day." });
  if (reportCounts.size > 10000) reportCounts.clear();
  reportCounts.set(day, (reportCounts.get(day) || 0) + 1);
  const reportedUserId = req.body?.reportedUserId;
  const body = validReport(req.body?.body);
  if (!validUserId(reportedUserId) || reportedUserId === req.user.id) {
    return res.status(400).json({ error: "Choose a valid account to report." });
  }
  if (!body) return res.status(400).json({ error: "Describe the report in 10–2,000 characters." });
  try {
    const { rows } = await pool.query(
      "SELECT id FROM users WHERE id = $1",
      [reportedUserId],
    );
    if (!rows[0]) return res.status(404).json({ error: "The reported account was not found." });
    const result = await pool.query(
      `INSERT INTO reports (id, reporter_id, reported_user_id, body)
       VALUES ($1, $2, $3, $4)
       RETURNING id, status, created_at`,
      [randomUUID(), req.user.id, reportedUserId, body],
    );
    res.status(201).json(result.rows[0]);
  } catch (error) {
    next(error);
  }
});

app.get("/api/admin/users", requireAdmin, async (_req, res, next) => {
  try {
    const { rows } = await pool.query(
      `SELECT id, username, nickname, banned, premium, read_receipts, created_at, last_seen_at,
              last_seen_at > NOW() - INTERVAL '90 seconds' AS online
       FROM users
       ORDER BY last_seen_at DESC NULLS LAST, created_at DESC
       LIMIT 500`,
    );
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

app.get("/api/admin/users/:id/messages", requireAdmin, async (req, res, next) => {
  if (!validUserId(req.params.id)) return res.status(400).json({ error: "Invalid user ID." });
  try {
    const { rows } = await pool.query(
      `SELECT m.id, m.sender_id, sender.nickname AS sender_nickname,
              m.recipient_id, recipient.nickname AS recipient_nickname,
              m.body, m.kind, m.media_type,
              encode(m.media_data, 'base64') AS media_base64, m.created_at
       FROM messages m
       JOIN users sender ON sender.id = m.sender_id
       JOIN users recipient ON recipient.id = m.recipient_id
       WHERE m.sender_id = $1 OR m.recipient_id = $1
       ORDER BY m.created_at DESC
       LIMIT 200`,
      [req.params.id],
    );
    res.json(rows.reverse().map((message) => ({
      ...message,
      media_url: message.media_base64
        ? `data:${message.media_type};base64,${message.media_base64}`
        : null,
      media_base64: undefined,
    })));
  } catch (error) {
    next(error);
  }
});

app.post("/api/admin/users/:id/notifications", requireAdmin, async (req, res, next) => {
  if (!validUserId(req.params.id)) return res.status(400).json({ error: "Invalid user ID." });
  const body = typeof req.body?.body === "string" ? req.body.body.trim() : "";
  if (!body || body.length > 500) {
    return res.status(400).json({ error: "Notification must be between 1 and 500 characters." });
  }
  try {
    const { rows: users } = await pool.query(
      "SELECT id FROM users WHERE id = $1 AND banned = FALSE",
      [req.params.id],
    );
    if (!users[0]) return res.status(404).json({ error: "Active user not found." });
    const { rows } = await pool.query(
      `INSERT INTO notifications (id, user_id, body)
       VALUES ($1, $2, $3)
       RETURNING id, user_id, body, created_at`,
      [randomUUID(), req.params.id, body],
    );
    res.status(201).json(rows[0]);
  } catch (error) {
    next(error);
  }
});

app.get("/api/admin/reports", requireAdmin, async (_req, res, next) => {
  try {
    const { rows } = await pool.query(
      `SELECT r.id, r.reporter_id, reporter.username AS reporter_username,
              reporter.nickname AS reporter_nickname,
              r.reported_user_id, reported.username AS reported_username,
              reported.nickname AS reported_nickname, r.body, r.status,
              r.admin_reply, r.created_at, r.replied_at
       FROM reports r
       JOIN users reporter ON reporter.id = r.reporter_id
       JOIN users reported ON reported.id = r.reported_user_id
       ORDER BY r.created_at DESC
       LIMIT 300`,
    );
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

app.get("/api/admin/password-reset-requests", requireAdmin, async (_req, res, next) => {
  try {
    const { rows } = await pool.query(
      `SELECT r.id, r.recovery_email, r.recovery_phone, r.details,
              CASE WHEN r.status = 'approved'
                        AND (r.token_expires_at IS NULL OR r.token_expires_at <= NOW())
                   THEN 'expired' ELSE r.status END AS status,
              r.created_at, r.reviewed_at, r.used_at, r.token_expires_at,
              u.username, u.nickname, u.email_address, u.phone_number
       FROM password_reset_requests r
       JOIN users u ON u.id = r.user_id
       ORDER BY CASE WHEN r.status = 'pending' THEN 0 ELSE 1 END, r.created_at DESC
       LIMIT 200`,
    );
    res.json(rows);
  } catch (error) {
    next(error);
  }
});

app.post("/api/admin/password-reset-requests/:id/approve", requireAdmin, async (req, res, next) => {
  if (!validUserId(req.params.id)) return res.status(400).json({ error: "Invalid recovery request." });
  if (!process.env.ADMIN_KEY) {
    return res.status(503).json({ error: "Set ADMIN_KEY before issuing password recovery codes." });
  }
  const resetCode = String(randomInt(0, 10000)).padStart(4, "0");
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    const { rows } = await client.query(
      `SELECT r.id, r.status, r.token_expires_at,
              r.recovery_email, r.recovery_phone
       FROM password_reset_requests r
       JOIN users u ON u.id = r.user_id
       WHERE r.id = $1
       FOR UPDATE OF r, u`,
      [req.params.id],
    );
    const request = rows[0];
    if (!request || !["pending", "approved"].includes(request.status) ||
        (request.status === "approved" && new Date(request.token_expires_at) > new Date())) {
      await client.query("ROLLBACK");
      return res.status(404).json({ error: "Pending or expired recovery request not found." });
    }
    if (!request.recovery_email || !request.recovery_phone) {
      await client.query("ROLLBACK");
      return res.status(409).json({ error: "This recovery request is missing contact details." });
    }
    await client.query(
      `UPDATE password_reset_requests
       SET status = 'approved', reset_token_hash = $2,
           token_expires_at = NOW() + INTERVAL '24 hours',
           reviewed_at = NOW(), used_at = NULL
       WHERE id = $1`,
      [
        req.params.id,
        hashResetCode(resetCode, request.recovery_email.toLowerCase(), request.recovery_phone),
      ],
    );
    await client.query("COMMIT");
    res.json({
      resetCode,
      expiresInHours: 24,
      instruction: "Verify the requester independently, then share this one-time code through a trusted channel.",
    });
  } catch (error) {
    await client.query("ROLLBACK");
    next(error);
  } finally {
    client.release();
  }
});

app.patch("/api/admin/password-reset-requests/:id", requireAdmin, async (req, res, next) => {
  if (!validUserId(req.params.id) || req.body?.status !== "denied") {
    return res.status(400).json({ error: "A valid request and denied status are required." });
  }
  try {
    const { rows } = await pool.query(
      `UPDATE password_reset_requests
       SET status = 'denied', reset_token_hash = NULL,
           token_expires_at = NULL, reviewed_at = NOW()
       WHERE id = $1 AND status IN ('pending', 'approved')
       RETURNING id, status`,
      [req.params.id],
    );
    if (!rows[0]) return res.status(404).json({ error: "Recovery request not found." });
    res.json(rows[0]);
  } catch (error) {
    next(error);
  }
});

app.patch("/api/admin/reports/:id", requireAdmin, async (req, res, next) => {
  if (!validUserId(req.params.id)) return res.status(400).json({ error: "Invalid report ID." });
  const reply = typeof req.body?.reply === "string" ? req.body.reply.trim() : "";
  const status = ["open", "replied", "closed"].includes(req.body?.status)
    ? req.body.status
    : null;
  if (reply.length > 2000 || (reply && reply.length < 2)) {
    return res.status(400).json({ error: "Reply must be between 2 and 2,000 characters." });
  }
  if (!status) return res.status(400).json({ error: "Choose a valid report status." });
  try {
    const { rows } = await pool.query(
      `UPDATE reports
       SET admin_reply = NULLIF($2, ''), status = $3,
           replied_at = CASE WHEN NULLIF($2, '') IS NULL THEN replied_at ELSE NOW() END
       WHERE id = $1
       RETURNING id, reporter_id, reported_user_id, status, admin_reply, replied_at`,
      [req.params.id, reply, status],
    );
    if (!rows[0]) return res.status(404).json({ error: "Report not found." });
    res.json(rows[0]);
  } catch (error) {
    next(error);
  }
});

app.delete("/api/admin/messages/:id", requireAdmin, async (req, res, next) => {
  if (!validUserId(req.params.id)) return res.status(400).json({ error: "Invalid message ID." });
  try {
    const { rows } = await pool.query(
      "DELETE FROM messages WHERE id = $1 RETURNING id, sender_id, recipient_id",
      [req.params.id],
    );
    if (!rows[0]) return res.status(404).json({ error: "Message not found." });
    res.json({ id: rows[0].id });
  } catch (error) {
    next(error);
  }
});

app.patch("/api/admin/users/:id/premium", requireAdmin, async (req, res, next) => {
  if (typeof req.body?.premium !== "boolean" || !validUserId(req.params.id)) {
    return res.status(400).json({ error: "Invalid request." });
  }
  try {
    await pool.query("UPDATE users SET premium = $2 WHERE id = $1", [req.params.id, req.body.premium]);
    res.json({ premium: req.body.premium });
  } catch (error) {
    next(error);
  }
});

app.patch("/api/admin/users/:id/ban", requireAdmin, async (req, res, next) => {
  if (!validUserId(req.params.id) || typeof req.body?.banned !== "boolean") {
    return res.status(400).json({ error: "Provide a valid user ID and a banned boolean." });
  }
  try {
    const { rows } = await pool.query(
      "UPDATE users SET banned = $2 WHERE id = $1 RETURNING id, banned",
      [req.params.id, req.body.banned],
    );
    if (!rows[0]) return res.status(404).json({ error: "User not found." });
    res.json(rows[0]);
  } catch (error) {
    next(error);
  }
});

registerWebRoutes(app, publicDir);
app.use((error, _req, res, _next) => {
  const requestId = randomUUID();
  console.error("Request failed:", { requestId, code: error.code, message: error.message, stack: error.stack });
  if (res.headersSent) return;
  const unavailable = error.code === "ECONNREFUSED" ||
    error.code === "ETIMEDOUT" ||
    error.code === "ENOTFOUND" ||
    error.code === "57P03" ||
    error.code === "53300";
  res.status(unavailable ? 503 : 500).json({
    error: unavailable
      ? "The database is temporarily unavailable. Please retry in a moment."
      : "The server could not complete that request. Please contact support if this continues.",
    reference: requestId,
  });
});

async function start() {
  const schema = await readFile(path.join(__dirname, "db/schema.sql"), "utf8");
  await pool.query(schema);
  await pool.query("DELETE FROM native_inbox WHERE expires_at <= NOW()");
  const inboxCleanup = setInterval(() => {
    pool.query("DELETE FROM native_inbox WHERE expires_at <= NOW()")
      .catch((error) => console.error("Could not expire native encrypted inbox entries:", error));
  }, 60 * 60 * 1000);
  inboxCleanup.unref();
  server.listen(port, () => {
    console.log(`NUVORA is listening on port ${port}`);
  });
}

start().catch((error) => {
  console.error("NUVORA could not start:", error);
  process.exitCode = 1;
});

for (const signal of ["SIGINT", "SIGTERM"]) {
  process.on(signal, async () => {
    await new Promise((resolve) => server.close(resolve));
    await pool.end();
    process.exit(0);
  });
}
