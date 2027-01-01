import path from "node:path";

const publicAssets = new Map([
  ["/sw.js", "sw.js"],
  ["/home.css", "home.css"],
  ["/privacy.html", "privacy.html"],
  ["/hero.jpg", "hero.jpg"],
  ["/admin.js", "admin.js"],
  ["/styles.css", "styles.css"],
  ["/favicon.png", "favicon.png"],
  ["/apple-touch-icon.png", "apple-touch-icon.png"],
  ["/app-icon-192.png", "app-icon-192.png"],
  ["/app-icon-512.png", "app-icon-512.png"],
]);

export function appOnlyApiMiddleware(req, res, next) {
  if (req.path.startsWith("/admin/")) return next();
  if (req.get("origin") || req.get("sec-fetch-site")) {
    return res.status(403).json({
      error: "User accounts and messaging are available in the NUVORA Android app only.",
    });
  }
  next();
}

export function registerWebRoutes(app, publicDir) {
  app.get("/", (_req, res) => res.sendFile(path.join(publicDir, "app-required.html")));
  app.get("/adminxtream", (_req, res) => res.sendFile(path.join(publicDir, "admin.html")));

  for (const [route, filename] of publicAssets) {
    app.get(route, (_req, res) => {
      if (route === "/sw.js") {
        res.set({
          "Cache-Control": "no-cache",
          "Service-Worker-Allowed": "/",
        });
      }
      res.sendFile(path.join(publicDir, filename));
    });
  }

  app.use((req, res) => {
    if (req.path === "/api" || req.path.startsWith("/api/")) {
      return res.status(404).json({ error: "API endpoint not found." });
    }
    res.status(404).sendFile(path.join(publicDir, "app-required.html"));
  });
}
