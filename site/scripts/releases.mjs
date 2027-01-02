// The Apple release owns GitHub's "latest" permalink. The other platforms have
// their own version sequences and publish a fresh site on each release.
const families = {
  apple: /^v(\d+\.\d+\.\d+)$/,
  android: /^android-v(\d+\.\d+\.\d+)$/,
  windows: /^windows-v(\d+\.\d+\.\d+)$/,
};
const byVersion = new Intl.Collator("en", { numeric: true });

export function resolveDownloads(releases, latestTag) {
  const links = {};
  for (const [platform, pattern] of Object.entries(families)) {
    const stable = releases.filter((r) => !r.draft && !r.prerelease && pattern.test(r.tag_name));
    const newest = platform === "apple"
      ? stable.find((r) => r.tag_name === latestTag)
      : stable.sort((a, b) => byVersion.compare(b.tag_name, a.tag_name))[0];
    if (platform === "apple" && !newest) throw new Error(`GitHub latest ${latestTag} is not a stable Apple release`);
    if (!newest) throw new Error(`No stable release for ${platform}`);
    const tag = newest.tag_name;
    const version = tag.match(pattern)[1];
    const files = {
      apple: { iphone: "Seaglass.ipa", mac: "Seaglass-mac.zip" },
      android: { android: `Seaglass-${version}.apk`, android32: `Seaglass-${version}-32bit.apk` },
      windows: { windows: "Seaglass-Setup.exe" },
    };
    for (const [key, file] of Object.entries(files[platform])) {
      if (!newest.assets.some((a) => a.name === file && a.state === "uploaded" && a.size > 0)) {
        throw new Error(`Missing ${file} on ${tag}`);
      }
      const route = platform === "apple" ? "latest/download" : `download/${tag}`;
      links[key] = `https://github.com/Foglio24/onda/releases/${route}/${file}`;
    }
  }
  return links;
}

export async function publishedDownloads() {
  const request = async (suffix) => {
    const response = await fetch("https://api.github.com/repos/Foglio24/onda/releases" + suffix, {
      headers: {
        Accept: "application/vnd.github+json", "User-Agent": "seaglass-site-build",
        ...(process.env.GITHUB_TOKEN ? { Authorization: `Bearer ${process.env.GITHUB_TOKEN}` } : {}),
      },
      signal: AbortSignal.timeout(15_000),
    });
    if (!response.ok) throw new Error(`GitHub returned ${response.status}`);
    return response.json();
  };
  const [latest, releases] = await Promise.all([request("/latest"), request("?per_page=100")]);
  // One platform may have had many more releases since the others last shipped.
  let page = 1;
  while (releases.length === page * 100 && Object.values(families).some((pattern) =>
    !releases.some((r) => !r.draft && !r.prerelease && pattern.test(r.tag_name)))) {
    releases.push(...await request(`?per_page=100&page=${++page}`));
  }
  return resolveDownloads([latest, ...releases], latest.tag_name);
}
