import assert from "node:assert/strict";
import { test } from "node:test";
import { finishYouTube, youtubeSearch, youtubeSearchConfigured } from "../src/youtube.mjs";

const endpoint = "https://google.test/youtube/v3";
const account = "account-fixture";
const ask = (query) => new URL("/v1/youtube/search?" + query, "https://onda.test");
const response = (body, status = 200) => Response.json(body, { status });
const item = {
  id: { videoId: "Synthetic01" },
  snippet: {
    title: "Test Artist - Generated Tones (Official Audio)", channelTitle: "Test Artist",
    thumbnails: { medium: { url: "https://i.ytimg.com/vi/Synthetic01/mqdefault.jpg" } },
    liveBroadcastContent: "none",
  },
};

test("public catalogue search uses only the configured key and returns bounded metadata", async (t) => {
  const fetch = t.mock.method(globalThis, "fetch", async (url, options) => {
    assert.equal(url.origin + url.pathname, endpoint + "/search");
    assert.deepEqual(Object.fromEntries(url.searchParams), {
      part: "snippet", type: "video", videoCategoryId: "10", videoEmbeddable: "true",
      maxResults: "20", q: "Generated tones", pageToken: "page_1",
    });
    assert.equal(options.headers["X-Goog-Api-Key"], "test-key");
    assert.equal(options.headers.Authorization, undefined);
    return response({
      items: [
        item, item,
        { id: { videoId: "invalid" }, snippet: item.snippet },
        { id: { videoId: "Synthetic02" }, snippet: { ...item.snippet, liveBroadcastContent: "live" } },
        { id: { videoId: "Synthetic03" }, snippet: { ...item.snippet, title: "" } },
        { id: { videoId: "Synthetic04" }, snippet: {
          ...item.snippet, title: "Writer&#39;s Notes &amp; Generated Tones", channelTitle: "Test &quot;Artist&quot;",
          thumbnails: { medium: { url: "https://unknown.test/file" } },
        } },
      ],
      nextPageToken: "next_2",
    });
  });
  const env = {
    YOUTUBE_API_ENDPOINT: endpoint, YOUTUBE_DATA_API_KEY: " test-key ",
    DB: { prepare() { assert.fail("public search must not access the account's linked tokens"); } },
  };
  assert.equal(youtubeSearchConfigured(env), true);
  const result = await youtubeSearch(ask("q=+Generated+++tones+&page=page_1"), env, account);
  assert.deepEqual(await result.json(), {
    tracks: [
      { videoId: "Synthetic01", title: "Generated Tones", artist: "Test Artist", thumbnail: item.snippet.thumbnails.medium.url },
      { videoId: "Synthetic04", title: "Writer's Notes & Generated Tones", artist: 'Test "Artist"', thumbnail: null },
    ],
    next: "next_2",
  });
  assert.equal(result.headers.get("Cache-Control"), "no-store");
  assert.equal(fetch.mock.callCount(), 1);
});

test("invalid inputs do not spend a search request and quota failures are explicit", async (t) => {
  const env = { YOUTUBE_API_ENDPOINT: endpoint, YOUTUBE_DATA_API_KEY: "test-key" };
  const fetch = t.mock.method(globalThis, "fetch", async () => response({
    error: { errors: [{ reason: "dailyLimitExceeded" }] },
  }, 403));
  assert.equal(youtubeSearchConfigured({}), false);
  await assert.rejects(youtubeSearch(ask("q=x"), env, account), { status: 400, code: "invalid_query" });
  await assert.rejects(youtubeSearch(ask("q=tones&page=bad%20page"), env, account), { status: 400, code: "invalid_page" });
  await assert.rejects(youtubeSearch(ask("q=tones"), {}, account), { status: 503, code: "youtube_unconfigured" });
  assert.equal(fetch.mock.callCount(), 0);
  await assert.rejects(youtubeSearch(ask("q=tones"), env, account), { status: 503, code: "youtube_quota" });
  assert.equal(fetch.mock.callCount(), 1);
});

test("the linked account refreshes once after Google rejects its search token", async (t) => {
  let link;
  const env = {
    GOOGLE_CLIENT_ID: "fixture-client", GOOGLE_CLIENT_SECRET: "fixture-secret",
    GOOGLE_OAUTH_ENDPOINT: "https://oauth.test", YOUTUBE_API_ENDPOINT: endpoint, PUBLIC_ORIGIN: "https://onda.test",
    DB: {
      prepare(sql) {
        return {
          bind(...args) {
            return {
              async first() {
                if (sql.startsWith("DELETE FROM youtube_states")) return { account_id: account };
                assert.match(sql, /^SELECT refresh_token, access_token/);
                return link;
              },
              async run() {
                if (sql.startsWith("INSERT INTO youtube_links")) {
                  link = { refresh_token: args[3], access_token: args[4], access_expires_at: args[5] };
                } else {
                  assert.match(sql, /^UPDATE youtube_links SET access_token/);
                  link = { ...link, access_token: args[0], access_expires_at: args[1] };
                }
              },
            };
          },
        };
      },
    },
  };
  const searchTokens = [];
  let refreshes = 0;
  t.mock.method(globalThis, "fetch", async (input, options) => {
    const url = new URL(input);
    if (url.pathname === "/token") {
      if (options.body.get("grant_type") === "authorization_code") {
        return response({
          access_token: "linked-token", refresh_token: "fixture-refresh",
          scope: "https://www.googleapis.com/auth/youtube.readonly",
        });
      }
      assert.equal(options.body.get("refresh_token"), "fixture-refresh");
      refreshes += 1;
      return response({ access_token: "renewed-token" });
    }
    if (url.pathname === "/youtube/v3/channels") return response({ items: [] });
    assert.equal(url.pathname, "/youtube/v3/search");
    assert.equal(options.headers["X-Goog-Api-Key"], undefined);
    const token = options.headers.Authorization;
    searchTokens.push(token);
    return token === "Bearer linked-token" ? response({}, 401) : response({ items: [item], nextPageToken: "invalid page" });
  });
  assert.equal(youtubeSearchConfigured(env), true);
  assert.equal((await finishYouTube(new URL(`https://onda.test/change?state=${"a".repeat(43)}&code=fixture`), env, account))
    .headers.get("Location"), "/account?youtube=linked");
  const result = await youtubeSearch(ask("q=tones"), env, account);
  assert.equal((await result.json()).next, null);
  assert.deepEqual(searchTokens, ["Bearer linked-token", "Bearer renewed-token"]);
  assert.equal(refreshes, 1);
});
