import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import express from "express";
import { fileURLToPath } from "node:url";
import { appOnlyApiMiddleware, registerWebRoutes } from "../server/web-routes.js";

const app = express();
app.use("/api", appOnlyApiMiddleware);
app.post("/api/users", (_req, res) => res.status(201).json({ created: true }));
app.post("/api/admin/login", (_req, res) => res.status(200).json({ authenticated: true }));
registerWebRoutes(app, fileURLToPath(new URL("../public/", import.meta.url)));

let server;
let baseUrl;

before(async () => {
  server = app.listen(0, "127.0.0.1");
  await new Promise((resolve, reject) => {
    server.once("listening", resolve);
    server.once("error", reject);
  });
  baseUrl = `http://127.0.0.1:${server.address().port}`;
});

after(async () => {
  await new Promise((resolve, reject) => {
    server.close((error) => error ? reject(error) : resolve());
  });
});

test("root requires the Android app and the admin dashboard stays available", async () => {
  const [home, admin] = await Promise.all([
    fetch(baseUrl),
    fetch(`${baseUrl}/adminxtream`),
  ]);
  assert.equal(home.status, 200);
  const landing = await home.text();
  assert.match(landing, /Web registration and chat are unavailable/);
  assert.match(landing, /releases\/download\/android-latest\/nuvora\.apk/);
  assert.match(landing, /Download NUVORA for Android/);
  assert.equal(admin.status, 200);
  assert.match(await admin.text(), /Admin access/);
});

test("web chat assets and user-profile routes are not served", async () => {
  for (const route of ["/app.js", "/index.html", "/manifest.webmanifest", "/socket.io/", "/u/123"]) {
    const response = await fetch(`${baseUrl}${route}`);
    assert.equal(response.status, 404, `${route} should not be served`);
    assert.match(await response.text(), /Use the Android app to join/);
  }
});

test("browser API calls are rejected while native API calls remain available", async () => {
  const browserResponse = await fetch(`${baseUrl}/api/users`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Origin: baseUrl },
  });
  assert.equal(browserResponse.status, 403);

  const nativeResponse = await fetch(`${baseUrl}/api/users`, { method: "POST" });
  assert.equal(nativeResponse.status, 201);

  const adminResponse = await fetch(`${baseUrl}/api/admin/login`, {
    method: "POST",
    headers: { Origin: baseUrl },
  });
  assert.equal(adminResponse.status, 200);
});

test("the legacy service worker is replaced by a cache-clearing uninstaller", async () => {
  const response = await fetch(`${baseUrl}/sw.js`);
  assert.equal(response.status, 200);
  assert.equal(response.headers.get("cache-control"), "no-cache");
  const script = await response.text();
  assert.match(script, /caches\.delete/);
  assert.match(script, /registration\.unregister/);
});
