// The test itself: installs, links, permission screens and pages, the way a person meets them.
// usage: node drive.mjs <work dir> <out dir>
import { execFileSync } from "node:child_process";
import { writeFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";

const [work, out] = process.argv.slice(2);
const APP = "com.rishiruben.showup";
const CHROME = "com.android.chrome";
const SITE = "https://10.0.2.2:8443";
const HOST = "10.0.2.2:8443";

// ---- Small tools ---------------------------------------------------------------------------------

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const adb = (...args) => execFileSync("adb", args, { encoding: "utf8", timeout: 120_000, maxBuffer: 64e6, stdio: ["ignore", "pipe", "pipe"] });
const sh = (cmd) => adb("shell", cmd).replaceAll("\r", "").trim();
const attempt = (fn, otherwise) => {
  try {
    return fn();
  } catch {
    return otherwise;
  }
};
const t0 = Date.now();
const log = (...a) => console.log(`[${String(Math.round((Date.now() - t0) / 1000)).padStart(4)}s]`, ...a);

async function until(what, fn, timeout = 30_000) {
  const end = Date.now() + timeout;
  let last;
  for (;;) {
    try {
      const v = await fn();
      if (v) return v;
      last = null;
    } catch (e) {
      last = e;
    }
    if (Date.now() > end) throw new Error(`never happened: ${what}${last ? ` (${String(last.message).slice(0, 300)})` : ""}`);
    await sleep(400);
  }
}

// ---- The screen ----------------------------------------------------------------------------------

const entity = { "&amp;": "&", "&lt;": "<", "&gt;": ">", "&quot;": '"', "&apos;": "'", "&#10;": "\n" };

function ui() {
  const xml = sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml > /dev/null 2>&1; cat /sdcard/u.xml");
  return [...xml.matchAll(/<node ([^>]*?)\/?>/g)].map(([, raw]) => {
    const a = Object.fromEntries([...raw.matchAll(/([\w-]+)="([^"]*)"/g)].map(([, k, v]) => [k, v.replace(/&(amp|lt|gt|quot|apos|#10);/g, (m) => entity[m])]));
    const [l, t, r, b] = a.bounds?.match(/-?\d+/g)?.map(Number) ?? [0, 0, 0, 0];
    return { text: a.text || a["content-desc"] || "", cls: a.class ?? "", pkg: a.package, on: a.checked === "true", enabled: a.enabled === "true", x: (l + r) / 2, y: (t + b) / 2 };
  });
}
const words = (nodes) =>
  nodes
    .map((n) => n.text)
    .filter(Boolean)
    .join(" | ")
    .slice(0, 900);
const tap = ({ x, y }) => sh(`input tap ${Math.round(x)} ${Math.round(y)}`);
const key = (name) => sh(`input keyevent ${name}`);
/** What's in front. Between two screens there's a moment with nothing, so this waits for the next one. */
const top = () => sh("for i in 1 2 3 4 5 6 7 8 9 10; do dumpsys activity activities | grep -m1 topResumedActivity=ActivityRecord && break; sleep 0.3; done");
const inApp = () => top().includes(`${APP}/`);
/** Health Connect is asking something. */
const asking = () => /PermissionsActivity|OnboardingActivity/.test(top());

async function see(what, timeout = 30_000) {
  let nodes = [];
  try {
    return await until(`"${what}" on screen`, () => {
      nodes = ui();
      return nodes.find((n) => (what instanceof RegExp ? what.test(n.text) : n.text === what));
    }, timeout);
  } catch (e) {
    throw new Error(`${e.message}. On screen: ${words(nodes)}`);
  }
}
async function press(what, timeout) {
  tap(await see(what, timeout));
  await sleep(700);
}

let shots = 0;
async function shot(name, settle = 900) {
  await sleep(settle);
  const png = execFileSync("adb", ["exec-out", "screencap", "-p"], { maxBuffer: 64e6, timeout: 60_000 });
  writeFileSync(`${out}/shots/${String(++shots).padStart(2, "0")}-${name}.png`, png);
}

// ---- Pages, in the app and in Chrome --------------------------------------------------------------

const PORT = { app: 9301, chrome: 9302 };

async function pages(where) {
  const socket = where === "app" ? `webview_devtools_remote_${sh(`pidof ${APP}`)}` : "chrome_devtools_remote";
  adb("forward", `tcp:${PORT[where]}`, `localabstract:${socket}`);
  const res = await fetch(`http://127.0.0.1:${PORT[where]}/json/list`, { signal: AbortSignal.timeout(8000) });
  const list = (await res.json()).filter((t) => t.type === "page" && t.webSocketDebuggerUrl);
  if (where === "chrome") return list;
  return list.map((t) => ({ ...t, view: JSON.parse(t.description) })).filter((t) => t.view.attached && !t.view.empty);
}

function evaluate(page, expression, gesture) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(page.webSocketDebuggerUrl);
    const timer = setTimeout(() => done(reject, new Error("no answer from the page")), 15_000);
    const done = (end, value) => {
      clearTimeout(timer);
      ws.close();
      end(value);
    };
    ws.onerror = () => done(reject, new Error("no connection to the page"));
    ws.onopen = () => ws.send(JSON.stringify({ id: 1, method: "Runtime.evaluate", params: { expression, returnByValue: true, awaitPromise: true, userGesture: gesture } }));
    ws.onmessage = ({ data }) => {
      const m = JSON.parse(data);
      if (m.id !== 1) return;
      const wrong = m.error?.message ?? m.result.exceptionDetails?.exception?.description;
      if (wrong) done(reject, new Error(wrong));
      else done(resolve, m.result.result.value);
    };
  });
}

async function js(where, expression, gesture = false) {
  const list = await pages(where);
  if (where === "app") {
    if (!list[0]) throw new Error("the app shows no page");
    return evaluate(list[0], expression, gesture);
  }
  for (const p of list) if ((await attempt(() => evaluate(p, "document.visibilityState", false))) === "visible") return evaluate(p, expression, gesture);
  throw new Error("no visible tab");
}

const find = (css, text) => `[...document.querySelectorAll(${JSON.stringify(css)})].find((e) => e.getClientRects().length && ${text}.test((e.innerText ?? "").trim()))`;
const has = (where, css, text = /(?:)/) => js(where, `Boolean(${find(css, text)})`);
const path = (where) => js(where, "location.pathname + location.search");
const arrive = (where, wanted) => until(`${where} at ${wanted}`, async () => (await js(where, "document.readyState === 'complete' && Boolean(document.querySelector('main, h1'))")) && wanted.test(await path(where)), 45_000);

/** A real touch at the element's place on the screen, so anything lying over it is noticed. */
async function touch(css, text = /(?:)/) {
  await until("the app in front", inApp, 10_000);
  const measure = `(() => {
    const e = ${find(css, text)};
    if (!e) return null;
    const r = e.getBoundingClientRect(), x = r.x + r.width / 2, y = r.y + r.height / 2, hit = document.elementFromPoint(x, y);
    return { x: x * devicePixelRatio, y: y * devicePixelRatio, clear: Boolean(hit) && (e.contains(hit) || hit.contains(e)) };
  })()`;
  await until(`${css} ${text} in the app`, () => js("app", measure));
  await js("app", `void ${find(css, text)}.scrollIntoView({ block: "center", behavior: "instant" })`);
  await sleep(400);
  const at = await js("app", measure);
  if (!at?.clear) throw new Error(`${css} ${text} is covered or off the screen`);
  const [{ view }] = await pages("app");
  tap({ x: view.screenX + at.x, y: view.screenY + at.y });
  await sleep(600);
}
const click = (where, css, text) => js(where, `void ${find(css, text)}.click()`, true);
const goto = async (to) => {
  await until("the app in front", inApp, 10_000);
  await js("app", `void location.assign(${JSON.stringify(to)})`);
  await arrive("app", new RegExp(`^${to.replace(/[?/]/g, "\\$&")}`));
};

// ---- What people do ------------------------------------------------------------------------------

const start = (args) => sh(`am start ${args}`);
const launch = () => start(`-a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${APP}/.MainActivity`);
const reopen = async () => {
  launch();
  await until("the app in front again", inApp);
};
/** Swiped away from the recent apps, so the next opening is a fresh start. Android won't close an app it still counts as in use, so this keeps asking. */
async function swipeAway() {
  await until("the app in front", inApp, 10_000);
  const task = top().match(/ t(\d+)\}/)[1];
  key("HOME");
  await until("the home screen", () => !inApp());
  sh(`am stack remove ${task}`);
  await until("the app closed", () => {
    sh(`am kill ${APP}`);
    return !attempt(() => sh(`pidof ${APP}`), "");
  });
}
/** Chrome hands a link on inside itself before its own window comes up, so being in front isn't enough. */
const inChrome = (address) =>
  until(`${address} in Chrome`, async () => top().includes("ChromeTabbedActivity") && (await pages("chrome")).map((p) => p.url).find((u) => u.startsWith(address)));
const link = (url) => start(`-a android.intent.action.VIEW -d 'showup://open?url=${encodeURIComponent(url)}' -p ${APP}`);
const browse = (url) => start(`-a android.intent.action.VIEW -d '${url}' --es com.android.browser.application_id e2e -p ${CHROME}`);
const install = (version) => {
  const said = adb("install", "-r", `${work}/${version}.apk`);
  if (!said.includes("Success")) throw new Error(said);
};
const reinstall = () => {
  attempt(() => adb("uninstall", APP));
  install("v2");
};

/** Health Connect's own screens: an introduction the first time, then the switches, then any extra access. */
async function health(answer, name) {
  await until("Health Connect asks", asking, 30_000);
  const seen = new Set();
  const end = Date.now() + 90_000;
  // Looks twice before calling it over, because the app behind can show for a moment between two of its screens.
  while (asking() || (await sleep(700), asking())) {
    if (Date.now() > end) throw new Error(`stuck in Health Connect: ${words(ui())}`);
    const nodes = attempt(ui, []);
    const by = (re) => nodes.find((n) => re.test(n.text) && n.enabled);
    const title = words(nodes).slice(0, 60);
    if (name && title && !seen.has(title)) await shot(`health-${name}-${seen.size + 1}`, 300);
    seen.add(title);
    const begin = by(/^(Get started|Continue|Next)$/i);
    const all = by(/^Allow all$/i);
    const on = nodes.find((n) => n.cls.endsWith("Switch"))?.on;
    const next = begin ?? (answer === "allow" ? (all && !on ? all : by(/^Allow$/i)) : by(/^Don.t allow$/i));
    if (next) tap(next);
    await sleep(1200);
  }
  log(`Health Connect showed ${seen.size} screen(s)`);
}

/** Today's steps on the phone, from the fitness app's own count, so a part that stops halfway can't leave a wrong total behind. */
const walked = () => Number(attempt(() => sh("cat /data/data/com.example.seeder/shared_prefs/steps.xml"), "").match(/value="(\d+)"/)?.[1] ?? 0);
/** Another fitness app on the phone saves steps: now, and if asked yesterday's run and some at 9 PM yesterday, saved in UTC. */
async function walk(steps, run = false, evening = 0) {
  const before = walked();
  start(`-n com.example.seeder/.Main --ei steps ${steps} --ez run ${run} --ei evening ${evening}`);
  await until("the fitness app saved its steps", async () => {
    if (asking()) await health("allow");
    return walked() === before + steps;
  }, 60_000);
}

/** The schedule's next turn. The clock moves on first, because WorkManager won't start early. */
const jobs = () => {
  // "JOB #u0a190/3: …" or, when WorkManager keeps its jobs in a space of their own, "JOB <space>:u0a190/3: …".
  const found = [...sh("dumpsys jobscheduler").matchAll(new RegExp(`JOB (?:#|(\\S+):)u0a\\d+/(\\d+): .*${APP}/`, "g"))];
  return [...new Set(found.map(([, space, id]) => `${space ? `-n ${space} ` : ""}${APP} ${id}`))];
};
async function nextTurn() {
  await until("a scheduled sync", () => jobs().length > 0, 15_000);
  sh(`settings put global auto_time 0; date @${Number(sh("date +%s")) + 32 * 60}`);
  await sleep(1000);
  // Android has often started the sync by itself by now. Then this job has gone, or it's the next turn's and starting it does nothing.
  for (const job of jobs()) log(`    ${job}: ${sh(`cmd jobscheduler run -f ${job} 2>&1 || true`)}`);
}

// ---- The website's side --------------------------------------------------------------------------

const db = new DatabaseSync(`${work}/site/data/qa-app.db`, { readOnly: true });
const rows = (sql, ...args) => db.prepare(sql).all(...args);
const person = (name) => rows('SELECT id, name, loginToken, syncToken FROM "User" WHERE name = ?', name)[0];
const signInLink = (p) => `${SITE}/u/${p.loginToken}`;
/** All of today's steps on the phone are on the site too. */
const arrived = (p) => {
  const steps = walked();
  return until(`${steps} steps for ${p.name} on the site`, () => rows('SELECT sourceKey FROM "StepEntry" WHERE userId = ? GROUP BY sourceKey, localDate HAVING SUM(count) = ?', p.id, steps)[0], 60_000);
};
/** What the site has from the app for a day, counted back from today on the phone. */
const stepsOn = (p, ago) => {
  const day = new Date(Date.parse(sh("date +%F")) - ago * 864e5).toISOString().slice(0, 10);
  return rows('SELECT count FROM "StepEntry" WHERE userId = ? AND sourceKey = \'android:health_connect\' AND localDate = ?', p.id, day)[0]?.count ?? 0;
};
const syncs = (p) => rows('SELECT COUNT(*) n FROM "SyncEvent" WHERE userId = ?', p.id)[0].n;

const results = [];
async function section(name, fn) {
  log(`--- ${name}`);
  try {
    await fn();
    results.push({ name, ok: true });
    log("    ok");
  } catch (e) {
    results.push({ name, ok: false });
    log(`    NOT OK: ${e.message}`);
    const slug = name.replace(/\W+/g, "-").toLowerCase();
    try {
      await shot(`FAILED-${slug}`, 0);
      const page = await js("app", "location.pathname + '\\n' + document.body.innerText").catch((x) => x.message);
      const scheduled = attempt(() => sh(`dumpsys jobscheduler | grep -A 2 'JOB .*${APP}'`), "no scheduled jobs");
      writeFileSync(`${out}/FAILED-${slug}.txt`, `${e.stack}\n\n${top()}\n\n${words(attempt(ui, []))}\n\n${scheduled}\n\n${page}`);
    } catch (x) {
      log(`    (no picture: ${x.message.slice(0, 200)})`);
    }
    attempt(() => sh("cmd connectivity airplane-mode disable; cmd uimode night no; settings put system user_rotation 0"));
    // The next part starts from a freshly opened app, whatever this one left on the screen.
    attempt(() => sh(`am force-stop ${APP}`));
    attempt(launch);
    await sleep(4000);
  }
  writeFileSync(`${out}/result`, `fail: stopped after "${name}"`);
}
const check = (ok, what) => {
  if (!ok) throw new Error(what);
};

// ---- The test ------------------------------------------------------------------------------------

sh("logcat -G 16M; wm size 720x1600; wm density 280; settings put global hide_error_dialogs 1; settings put system accelerometer_rotation 0");
log(sh("getprop ro.build.fingerprint"), "| Chrome", sh(`dumpsys package ${CHROME} | grep -m1 versionName`), "| WebView", sh("dumpsys package com.google.android.webview | grep -m1 versionName"));
writeFileSync(`${work}/chrome-flags`, '_ --disable-fre --no-first-run --no-default-browser-check --host-resolver-rules="MAP www.strava.com ~NOTFOUND"');
adb("push", `${work}/chrome-flags`, "/data/local/tmp/chrome-command-line");
sh(`chmod 644 /data/local/tmp/chrome-command-line; am set-debug-app --persistent ${CHROME}; pm grant ${CHROME} android.permission.POST_NOTIFICATIONS`);
adb("install", "-r", `${work}/seeder.apk`);

const rishi = person("Rishi");
const arjun = person("Arjun");

await section("Browser without the app", async () => {
  browse(signInLink(rishi));
  await arrive("chrome", /^\/$/);
  await shot("browser-board", 2500);
  browse(`${SITE}/sync`);
  await arrive("chrome", /^\/sync/);
  await shot("browser-sync");
  check(await has("chrome", "a", /^Open Show Up$/), "Open Show Up isn't visible on the Sync page");
  await js("chrome", `void ${find("a", /^Open Show Up$/)}.scrollIntoView({ block: "center" })`);
  await shot("browser-sync-steps");
  await click("chrome", "a", /^Open Show Up$/);
  await until("the page that says the app is missing", async () => (await path("chrome")).includes("app=missing"));
  await shot("browser-app-missing");
});

await section("Version 1 connects and syncs", async () => {
  install("v1");
  start(`-a android.intent.action.VIEW -d 'showup://connect?url=${encodeURIComponent(`${SITE}/api/ingest/${rishi.syncToken}`)}' -p ${APP}`);
  await press("Connect");
  await press("Allow access");
  await health("allow", "v1");
  await walk(4321, true);
  launch();
  await press("Sync now");
  await arrived(rishi);
  await shot("v1");
  // Version 1 went by the clock saved with each record, so 9 PM yesterday counted for today when it was saved in UTC.
  await walk(200, false, 900);
  launch();
  await press("Sync now");
  await until("version 1's mistake with last night's steps", () => stepsOn(rishi, 0) === walked() + 900 && stepsOn(rishi, 1) === 5600);
  // Version 1 starts its schedule on a fresh start only: not when access is allowed, nor when it comes back to the front.
  check(jobs().length === 0, "version 1 has a schedule already, so this part no longer shows what people had to do");
  await swipeAway();
  await reopen();
  await until("version 1's schedule", () => jobs().length > 0);
});

await section("Version 2 installs over it and keeps syncing", async () => {
  install("v2");
  await walk(1000);
  await nextTurn();
  await arrived(rishi);
  // It sends the last days again, which moves last night's steps back to yesterday.
  check(stepsOn(rishi, 0) === walked() && stepsOn(rishi, 1) === 5600 + 900, `the site has ${stepsOn(rishi, 0)} steps today and ${stepsOn(rishi, 1)} yesterday`);
  const run = rows('SELECT type, durationSec, distanceM, title FROM "Activity" WHERE userId = ? AND distanceM = 5200', rishi.id)[0];
  check(run?.durationSec === 1860, `yesterday's run is ${JSON.stringify(run)}`);
});

await section("After the update it asks for the browser, then signs in", async () => {
  launch();
  await see("One more step");
  await shot("update-one-more-step");
  await press("Open the Sync page");
  await until("Chrome", () => top().includes(CHROME));
  await arrive("chrome", /^\/sync/);
  await click("chrome", "a", /^Open Show Up$/);
  await see("Continue as Rishi?");
  await shot("continue-as");
  await press("Continue as Rishi");
  await arrive("app", /^\/$/);
  await shot("app-board", 3000);
  const page = await js("app", `({ ua: navigator.userAgent, bridge: typeof window.showUpApp, width: innerWidth, nav: Boolean(${find('.bottom-nav a[href="/me"]', /(?:)/)}), wide: document.documentElement.scrollWidth })`);
  log(`    ${JSON.stringify(page)}`);
  check(/ShowUpApp\/\d+\.\d+\.\d+/.test(page.ua) && page.bridge === "object", "the page doesn't know it is in the app");
  check(page.width > 380 && page.width < 440 && page.wide <= page.width, "the page isn't as wide as the phone");
  check(page.nav, "not signed in");
});

await section("Pages and the back button", async () => {
  for (const [name, to] of [["Me", "/me"], ["Sync", "/sync"], ["Points", "/rules"]]) {
    await touch(".bottom-nav a", new RegExp(`^${name}$`, "i"));
    await arrive("app", new RegExp(`^${to}$`));
    await shot(`app-${name.toLowerCase()}`);
  }
  await until("steps in the app's own words", async () => { await goto("/sync"); return has("app", ".device .pill", /^Working$/); }, 30_000);
  const trail = [];
  for (let i = 0; i < 8 && inApp(); i++) {
    trail.push(await path("app").catch(() => "?"));
    key("BACK");
    await sleep(1200);
  }
  log(`    back went through ${trail.join(" ")}`);
  check(!inApp(), "back never leaves the app");
  check(trail.at(-1) === "/", "back should leave from the Board");
  launch();
  await arrive("app", /^\/$/);
});

await section("Sharing and questions", async () => {
  const comp = rows('SELECT id, name FROM "Competition" WHERE name = ?', "Pongal Boys Fitness")[0];
  await goto(`/compete/${comp.id}/ready`);
  await shot("invite", 2500);
  await touch("button", /^Share invite$/);
  await until("Android's share sheet", () => /Chooser|Resolver/i.test(top()));
  await shot("share-sheet");
  key("BACK");
  await until("the app again", inApp);
  await goto(`/compete/${comp.id}/edit`);
  await touch("summary", /^Delete this competition$/);
  await touch("button", /^Delete /);
  await see(/Delete Pongal Boys Fitness for all/);
  await shot("delete-question");
  await press(/^cancel$/i);
  check(rows('SELECT id FROM "Competition" WHERE id = ?', comp.id).length === 1, "Cancel deleted the competition");
  await goto("/");
});

await section("Light and dark", async () => {
  await goto("/me");
  const colour = () => js("app", "getComputedStyle(document.body).backgroundColor");
  const light = await colour();
  sh("cmd uimode night yes");
  await until("a dark page", async () => (await js("app", 'matchMedia("(prefers-color-scheme: dark)").matches')) && (await colour()) !== light);
  await arrive("app", /^\/me/);
  await shot("dark-me", 1500);
  await goto("/");
  await shot("dark-board", 3000);
  await goto("/sync");
  await shot("dark-sync");
  sh("cmd uimode night no");
  await until("a light page", async () => (await colour()) === light);
});

await section("Rotation and keyboard", async () => {
  await goto("/me");
  await js("app", "window.__same = true");
  sh("settings put system user_rotation 1");
  await until("a wide page", () => js("app", "innerWidth > innerHeight"));
  await shot("landscape");
  sh("settings put system user_rotation 0");
  await until("a tall page", () => js("app", "innerWidth < innerHeight"));
  check(await js("app", "window.__same === true"), "turning the phone reloaded the page");
  const tall = await js("app", "innerHeight");
  await touch("summary", /^Enter steps/);
  await touch("input[name=steps]");
  await until("the page making room for the keyboard", async () => (await js("app", "innerHeight")) < tall - 100);
  await sleep(1200);
  const field = await js("app", "({ y: document.activeElement.getBoundingClientRect().bottom, h: innerHeight, name: document.activeElement.name })");
  await shot("keyboard");
  log(`    ${JSON.stringify(field)}, ${tall} without the keyboard`);
  check(field.name === "steps" && field.y <= field.h && field.h < tall - 100, "the keyboard covers the field");
  sh("input text 1234");
  check((await js("app", "document.activeElement.value")).replace(/\D/g, "") === "1234", "typing didn't reach the field");
  key("BACK");
  await sleep(800);
  check(inApp() && (await path("app")) === "/me", "back should only close the keyboard");
});

await section("Sync while the app is closed", async () => {
  await swipeAway();
  await walk(700);
  sh(`am kill ${APP}`);
  await nextTurn();
  await arrived(rishi);
});

await section("Offline, then back", async () => {
  sh(`am force-stop ${APP}; cmd connectivity airplane-mode enable`);
  await sleep(2000);
  launch();
  await see("Can't reach Show Up", 45_000);
  await shot("offline");
  await press("Try again");
  await see("Try again", 45_000);
  sh("cmd connectivity airplane-mode disable");
  await until("the network", () => /network: \d/.test(sh("dumpsys connectivity | grep -m1 'Active default network'")), 60_000);
  await sleep(1500);
  await press("Try again");
  await arrive("app", /^\/$/);
  check(await has("app", '.bottom-nav a[href="/me"]'), "not signed in after being offline");
  await shot("online-again", 2500);
});

await section("Privacy page and battery question", async () => {
  await goto("/sync");
  await touch("button", /^What the app reads/);
  await see("What Show Up reads");
  await shot("privacy");
  await press("Done");
  check((await js("app", 'document.querySelectorAll(".todo li").length')) === 1, "the Sync page asks for more than the battery");
  await touch(".todo button", /^Allow$/);
  await see(/always run in background/i);
  await shot("battery-question");
  await press(/^Allow$/i);
  await until("the Sync page asking for nothing", async () => !(await has("app", ".todo")));
  await shot("sync-all-set");
});

await section("Links to other sites open in the browser", async () => {
  const before = await path("app");
  await js("app", `(() => { const a = document.createElement("a"); a.href = "https://example.com/"; a.target = "_blank"; document.body.append(a); a.click(); a.remove(); })()`, true);
  await inChrome("https://example.com/");
  await reopen();
  check((await path("app")) === before, "the link moved the app's own page");
});

await section("Strava", async () => {
  await goto("/sync");
  await touch("a.strava");
  const asked = await inChrome("https://www.strava.com/oauth/authorize");
  const state = new URL(asked).searchParams.get("state");
  check(state.startsWith("app."), "the request doesn't say it came from the app");
  browse(`${SITE}/api/strava/callback?state=${encodeURIComponent(state)}&code=abc&scope=read,activity:read_all`);
  await arrive("chrome", /^\/strava-return/);
  await shot("strava-return");
  await click("chrome", "a", /^Open Show Up$/);
  await arrive("app", /^\/sync\?strava=/);
  await shot("strava-connected");
  check((await path("app")).includes("strava=connected"), `Strava ended at ${await path("app")}`);
  check(rows('SELECT stravaRefreshToken t FROM "User" WHERE id = ?', rishi.id)[0].t === "mock", "Strava isn't saved");
});

await section("Links that shouldn't work", async () => {
  await goto("/me");
  for (const bad of [`http://${HOST}/`, `${SITE}/settings`, `${SITE}/api/app`, "javascript:alert(1)"]) {
    link(bad);
    await see("That isn't a Show Up link");
    await press("Cancel");
  }
  await shot("after-bad-links");
  check((await path("app")) === "/me", "a refused link moved the page");
  link("https://example.com/join/abcd");
  await see("Open this Show Up site?");
  await see("example.com");
  await shot("other-site");
  await press("Cancel");
  check((await path("app")) === "/me", "a cancelled link moved the page");
  link(signInLink(arjun));
  await see("Continue as Arjun?");
  await press("Cancel");
  await goto("/me");
  check(await has("app", "h1", /^Rishi$/), "a cancelled sign-in changed the person");
  // Their own link again needs no question.
  link(signInLink(rishi));
  await arrive("app", /^\/$/);
});

await section("Signing out stops the sync", async () => {
  check(jobs().length > 0, "nothing was scheduled before signing out");
  await goto("/me");
  await touch("button", /^Sign out$/);
  await arrive("app", /^\/$/);
  await until("no scheduled sync", () => jobs().length === 0, 15_000);
  await shot("signed-out");
  const before = syncs(rishi);
  await walk(500);
  launch();
  await sleep(6000);
  check(syncs(rishi) === before, "steps were still sent after signing out");
});

await section("First install, access refused twice", async () => {
  reinstall();
  launch();
  await see("Open Show Up from your browser");
  await shot("first-start");
  browse(`${SITE}/sync`);
  await arrive("chrome", /^\/sync/);
  await click("chrome", "a", /^Open Show Up$/);
  await press("Continue as Rishi");
  await health("refuse", "refused");
  await arrive("app", /^\/$/);
  await touch(".bottom-nav a", /^Sync$/i);
  await arrive("app", /^\/sync/);
  await until("Allow access", () => has("app", "button", /^Allow access$/));
  await shot("sync-not-allowed");
  await touch("button", /^Allow access$/);
  await health("refuse");
  await touch("button", /^Allow access$/);
  await until("Health Connect's settings", () => /health/i.test(top()) && !/PermissionsActivity/.test(top()));
  await shot("health-settings");
  log(`    ${top()}`);
  for (const p of ["READ_STEPS", "READ_EXERCISE", "READ_DISTANCE"]) sh(`pm grant ${APP} android.permission.health.${p}`);
  launch();
  await until("a sync", () => has("app", ".device .pill", /^Working$/), 45_000);
  await arrived(rishi);
  await shot("sync-allowed-later");
});

await section("Joining inside the app from a chat link", async () => {
  reinstall();
  launch();
  await see("Open Show Up from your browser");
  link(`${SITE}/join/demo123`);
  await see("Open this Show Up site?");
  await see(HOST);
  await shot("open-on-host");
  await press("Continue");
  await arrive("app", /^\/join/);
  await shot("join");
  await touch("input[name=name]");
  sh("input text Newcomer");
  await sleep(500);
  await touch("button", /^Join$/);
  await arrive("app", /^\/sync\?welcome=1/);
  await until("Allow access", () => has("app", "button", /^Allow access$/));
  await shot("welcome");
  await touch("button", /^Allow access$/);
  await health("allow", "joined");
  const newcomer = await until("Newcomer on the site", () => person("Newcomer"));
  await arrived(newcomer);
  await until("the page saying so", () => has("app", ".device .pill", /^Working$/));
  await shot("joined");
});

await section("Pasting the sign-in link", async () => {
  reinstall();
  browse(`${SITE}/me`);
  await arrive("chrome", /^\/me/);
  await click("chrome", "summary", /^Sign in on another device/);
  await sleep(500);
  await click("chrome", "button", /^Copy$/);
  await until("Copied", () => has("chrome", "button", /^Copied$/));
  // Android shows what was copied over the bottom of the screen for a few seconds.
  await sleep(8000);
  launch();
  await press("Paste my link");
  await see("Continue as Rishi?");
  await press("Continue as Rishi");
  await health("allow");
  await arrive("app", /^\/$/);
  await shot("pasted");
});

await section("Nothing crashed", async () => {
  const crash = sh("logcat -d -b crash").split("\n").filter((l) => l.includes(APP));
  check(crash.length === 0, crash.slice(0, 5).join("\n"));
});

const table = (sql) => rows(sql).map((r) => Object.values(r).join(" | ")).join("\n");
writeFileSync(
  `${out}/site-data.txt`,
  `${table('SELECT u.name, e.source, e.ok, e.summary, e.createdAt FROM "SyncEvent" e JOIN "User" u ON u.id = e.userId ORDER BY e.createdAt DESC LIMIT 60')}\n\n${table('SELECT u.name, s.sourceKey, s.localDate, SUM(s.count) FROM "StepEntry" s JOIN "User" u ON u.id = s.userId GROUP BY 1, 2, 3 ORDER BY 1, 2, 3')}\n`,
);
const bad = results.filter((r) => !r.ok).map((r) => r.name);
writeFileSync(`${out}/result`, bad.length ? `fail: ${bad.join("; ")}` : "ok");
log(`${results.length - bad.length} of ${results.length} parts passed`);
process.exit(0);
