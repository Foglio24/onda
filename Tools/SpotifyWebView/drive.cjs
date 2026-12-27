// For a try, on CI's emulator: the published app after Spotify's sign-in. Nobody signs in: only the page in the emulator
// is told so, by made-up answers to its own questions, and the app goes on as it would. Prints what the page is and asks.
const { _android } = require('playwright-core');
const { execSync } = require('child_process');
const sh = c => { try { return execSync(c, { encoding: 'utf8', timeout: 60000 }).trim(); } catch (e) { return 'ERR ' + e.message.split('\n')[0]; } };
const start = Date.now(), log = (...a) => console.log(((Date.now() - start) / 1000).toFixed(1).padStart(6), ...a);
const wait = ms => new Promise(r => setTimeout(r, ms));
const HOME = 'https://open.spotify.com/';
// late: the first token of the computer's player is nobody's, as right after a sign-in; nobody: they all are; slow: its
// script takes 40 s to come; lost: the library's page is asked for and nothing comes the first time; never: nor after.
const kase = process.argv[2]; let tokens = 0, held = false, asked = 0;
const texts = () => { sh('adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS'); const x = sh('adb shell uiautomator dump /sdcard/w.xml >/dev/null; adb shell cat /sdcard/w.xml'); return [...x.matchAll(/text="([^"]+)"/g)].map(m => m[1]).join(' | '); };
(async () => {
  const [device] = await _android.devices();
  device.setDefaultTimeout(60000);
  const view = await device.webView({ pkg: 'com.onda.seaglass' });
  const page = await view.page(), context = page.context();
  const watch = p => {
    p.on('request', r => {
      const u = r.url();
      if (r.isNavigationRequest() && r.frame() === p.mainFrame()) log('GO', u.slice(0, 110), '| UA', (r.headers()['user-agent'] || '').slice(0, 95), '| mobile', r.headers()['sec-ch-ua-mobile']);
      if (u.includes('/pathfinder/')) { let n = ''; try { n = JSON.parse(r.postData() || '{}').operationName; } catch {} log('ask', n, 'auth' in r.headers() ? '' : '', r.headers().authorization ? 'with token' : 'NO TOKEN'); }
    });
    p.on('response', r => { if (/api\/token/.test(r.url())) log('token', r.status()); });
    p.on('pageerror', e => log('pageerror', e.message.slice(0, 200)));
    p.on('console', m => { if (m.type() === 'error') log('console', m.text().slice(0, 200)); });
    p.on('framenavigated', f => { if (f === p.mainFrame()) log('AT', f.url().slice(0, 110)); });
  };
  watch(page);
  await context.route(/\/api\/token|get_access_token/, async route => { try {
    const q = route.request(), h = { ...q.headers() }; delete h.cookie;
    const r = await fetch(q.url(), { headers: h }); let b = await r.text();
    try { const j = JSON.parse(b); const computer = /X11/.test(h['user-agent'] || ''); if (computer) tokens++;
      j.isAnonymous = kase === 'nobody' || (kase === 'late' && computer && tokens === 1); log('token', r.status, computer ? 'computer' : 'phone', 'anonymous', j.isAnonymous); b = JSON.stringify(j); } catch { log('token', r.status, b.slice(0, 120)); }
    await route.fulfill({ status: r.status, contentType: 'application/json', body: b }); } catch (e) { log('token route', e.message.split('\n')[0]); } });
  await context.route(/\/pathfinder\//, async route => { let n = ''; try { n = JSON.parse(route.request().postData() || '{}').operationName; } catch {}
    const say = me => route.fulfill({ status: 200, headers: { 'access-control-allow-origin': 'https://open.spotify.com', 'access-control-allow-credentials': 'true', 'content-type': 'application/json' }, body: JSON.stringify({ data: { me } }) }).catch(() => {});
    if (n === 'accountAttributes') return say({ account: { country: 'IT', product: 'FREE', attributes: { catalogue: 'free' } } });
    if (n === 'profileAttributes') return say({ profile: { uri: 'spotify:user:tester', username: 'tester', name: 'Tester', avatar: null, accountId: null, socialHandle: null } });
    if (n === 'libraryV3') return say({ libraryV3: { __typename: 'LibraryPage', totalCount: 1, items: [{ item: { data: { __typename: 'Playlist', uri: 'spotify:playlist:37i9dQZF1DXcBWIGoYBM5M', name: 'Prova del sito', ownerV2: { data: { name: 'Tester' } }, images: { items: [] } } } }] } });
    return route.continue().catch(() => {}); });
  await context.route(/web-player\/web-player\.[0-9a-f]+\.js/, async route => { if (kase === 'slow' && !held) { held = true; log('script held'); await wait(40000); log('script let go'); } await route.continue().catch(() => {}); });
  // The pages themselves, asked for from here without the made-up sign-in, which Spotify would take back at once.
  await context.route(u => u.hostname === 'open.spotify.com', async route => {
    const r = route.request();
    if (!r.isNavigationRequest() || r.frame() !== page.mainFrame()) return route.fallback();
    if (r.url().includes('/collection/') && (kase === 'never' || kase === 'lost' && ++asked === 1)) return log('no answer to', r.url());
    const answer = await fetch(r.url(), { headers: { 'user-agent': r.headers()['user-agent'], accept: 'text/html', 'accept-language': 'it-IT' } });
    const body = await answer.text();
    log('PAGE', answer.status, answer.url.slice(0, 80), (body.match(/web-player\/[\w~-]+\.[0-9a-f]+\.js|mobile-web-player[^"']{0,40}/) || [''])[0], body.length);
    await route.fulfill({ status: answer.status, contentType: 'text/html; charset=utf-8', body }).catch(e => log('page route', e.message.split('\n')[0]));
  });
  const state = async what => log(what, JSON.stringify(await Promise.race([wait(3000).then(() => 'no answer'), page.evaluate(() => ({ url: location.href, title: document.title, ua: navigator.userAgent, inner: innerWidth, hook: !!window.__seaglassSpotifyHook, bridge: typeof window.seaglassSpotify, vis: document.visibilityState, text: document.body.innerText.replace(/\s+/g, ' ').slice(0, 120) })).catch(e => e.message.slice(0, 90))])));
  await state('SIGN-IN');
  const cdp = await context.newCDPSession(page);
  log('cookie', JSON.stringify(await cdp.send('Network.setCookie', { name: 'sp_dc', value: 'made-up', domain: '.spotify.com', path: '/', secure: true, httpOnly: true, sameSite: 'None', expires: Date.now() / 1000 + 86400 })));
  // As Spotify's own page does once someone is in.
  await page.evaluate(h => { location.href = h; }, HOME).catch(() => {});
  let seen = '';
  for (let i = 0; i < 26; i++) { await wait(5000); await state('PLAYER'); seen = texts(); if (/libraryV3|Prova del sito|Riprova|riprova|ry again/.test(seen)) break; }
  sh(`adb exec-out screencap -p > ${kase}.png`);
  log('RESULT', kase, '|', seen.slice(0, 500));
  process.exit(0);
})().catch(e => { console.log('failed', e); process.exit(1); });
