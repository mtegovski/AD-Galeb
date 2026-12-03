import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import url from "node:url";

const root = path.resolve("dist/ad-galeb/browser");
const port = 3000;

const mime = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".svg": "image/svg+xml",
  ".ico": "image/x-icon",
  ".webp": "image/webp",
  ".avif": "image/avif",
  ".woff": "font/woff",
  ".woff2": "font/woff2",
  ".ttf": "font/ttf"
};

function sendFile(res, filePath, status = 200) {
  if (!filePath.startsWith(root) || !fs.existsSync(filePath) || fs.statSync(filePath).isDirectory()) return false;
  const ext = path.extname(filePath).toLowerCase();
  res.writeHead(status, { "Content-Type": mime[ext] || "application/octet-stream" });
  fs.createReadStream(filePath).pipe(res);
  return true;
}

function redirect(res, location) {
  res.writeHead(301, { Location: location });
  res.end();
}

http.createServer((req, res) => {
  const parsed = url.parse(req.url || "/");
  const pathname = decodeURIComponent(parsed.pathname || "/");

  // Default locale for root
  if (pathname === "/") {
    res.writeHead(302, { Location: "/mk/" });
    res.end();
    return;
  }

  // The same addresses as src/root/.htaccess on the live (Apache) server
  const search = parsed.search || "";
  const localeRoot = pathname.match(/^\/(mk|en|sr)$/);
  if (localeRoot) return redirect(res, `/${localeRoot[1]}/${search}`);
  const old = pathname.match(/^\/(mk|en|sr)\/(home|trips-local)\/?$/);
  if (old) return redirect(res, `/${old[1]}/${old[2] === "home" ? "" : "trips/local"}${search}`);
  const slash = pathname.match(/^\/(mk|en|sr)\/(.+)\/$/);
  if (slash) return redirect(res, `/${slash[1]}/${slash[2]}${search}`);

  // Files (js/css/assets), then the prerendered page of that address
  const direct = path.join(root, pathname);
  if (sendFile(res, direct)) return;
  if (sendFile(res, path.join(direct, "index.html"))) return;

  // Anything else: the not-found page in that language, with a real 404 status
  const locale = pathname.match(/^\/(en|sr)\//)?.[1] ?? "mk";
  if (sendFile(res, path.join(root, locale, "404", "index.html"), 404)) return;

  res.writeHead(404);
  res.end("Not found");
}).listen(port, () => {
  console.log(`Serving: ${root}`);
  console.log(`Default: http://localhost:${port}/  (redirects to /mk/)`);
  console.log(`Locales: http://localhost:${port}/mk/, /en/ and /sr/`);
});
