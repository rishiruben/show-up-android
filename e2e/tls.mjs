// HTTPS in front of `next start`, with one line per request. Tokens never reach the log.
import { readFileSync } from "node:fs";
import http from "node:http";
import https from "node:https";

const [port, target, cert, key] = process.argv.slice(2);
const hide = (url) => url.replace(/\/(u|ingest)\/[^/?]+/g, "/$1/TOKEN").replace(/([?&](state|code)=)[^&]+/g, "$1X");

https
  .createServer({ cert: readFileSync(cert), key: readFileSync(key) }, (req, res) => {
    const who = req.headers["user-agent"] ?? "-";
    const from = /ShowUpApp\/[\d.]+/.exec(who)?.[0] ?? (/Chrome\//.test(who) ? "browser" : who.slice(0, 40));
    const up = http.request(
      { host: "127.0.0.1", port: target, path: req.url, method: req.method, headers: { ...req.headers, "x-forwarded-proto": "https", "x-forwarded-host": req.headers.host } },
      (back) => {
        if (!req.url.startsWith("/_next/")) console.log(new Date().toISOString().slice(11, 19), from, req.method, hide(req.url), back.statusCode, hide(back.headers.location ?? ""));
        res.writeHead(back.statusCode, back.headers);
        back.pipe(res);
      },
    );
    up.on("error", (e) => {
      console.log("upstream", e.code);
      res.writeHead(502).end();
    });
    req.pipe(up);
  })
  .on("tlsClientError", (e) => console.log("tls", e.code))
  .listen(Number(port), "0.0.0.0", () => console.log("listening"));
