// Loaded before the site starts: answers in Strava's place, so the connection can be tested without an account.
const real = globalThis.fetch;

globalThis.fetch = async (input, init) => {
  const url = typeof input === "string" ? input : (input.url ?? String(input));
  if (!url.startsWith("https://www.strava.com/")) return real(input, init);
  if (url.includes("/oauth/token")) {
    return Response.json({ access_token: "mock", refresh_token: "mock", expires_at: Math.floor(Date.now() / 1000) + 21600, athlete: { id: 42, firstname: "Test" } });
  }
  return Response.json([]);
};
