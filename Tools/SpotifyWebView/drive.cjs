// For a try, on CI's emulator: the published app after Spotify's sign-in. Nobody signs in: only the page in the emulator
// is told so, by made-up answers to its own questions, and the app goes on as it would. Prints what the page is and asks.
const { _android } = require('playwright-core');
const { execSync } = require('child_process');
const sh = c => { try { return execSync(c, { encoding: 'utf8', timeout: 60000 }).trim(); } catch (e) { return 'ERR ' + e.message.split('\n')[0]; } };
const start = Date.now(), log = (...a) => console.log(((Date.now() - start) / 1000).toFixed(1).padStart(6), ...a);
const wait = ms => new Promise(r => setTimeout(r, ms));
const HOME = 'https://open.spotify.com/';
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
    try { const j = JSON.parse(b); log('token', r.status, 'anonymous', j.isAnonymous); j.isAnonymous = false; b = JSON.stringify(j); } catch { log('token', r.status, b.slice(0, 120)); }
    await route.fulfill({ status: r.status, contentType: 'application/json', body: b }); } catch (e) { log('token route', e.message.split('\n')[0]); } });
  await context.route(/\/pathfinder\//, async route => { let n = ''; try { n = JSON.parse(route.request().postData() || '{}').operationName; } catch {}
    const say = me => route.fulfill({ status: 200, headers: { 'access-control-allow-origin': 'https://open.spotify.com', 'access-control-allow-credentials': 'true', 'content-type': 'application/json' }, body: JSON.stringify({ data: { me } }) }).catch(() => {});
    if (n === 'accountAttributes') return say({ account: { country: 'IT', product: 'FREE', attributes: { catalogue: 'free' } } });
    if (n === 'profileAttributes') return say({ profile: { uri: 'spotify:user:tester', username: 'tester', name: 'Tester', avatar: null, accountId: null, socialHandle: null } });
    return route.continue().catch(() => {}); });
  // The pages themselves, asked for from here without the made-up sign-in, which Spotify would take back at once.
  await context.route(u => u.hostname === 'open.spotify.com', async route => {
    const r = route.request();
    if (!r.isNavigationRequest() || r.frame() !== page.mainFrame()) return route.fallback();
    const answer = await fetch(r.url(), { headers: { 'user-agent': r.headers()['user-agent'], accept: 'text/html', 'accept-language': 'it-IT' } });
    const body = await answer.text();
    log('PAGE', answer.status, answer.url.slice(0, 80), (body.match(/web-player\/[\w~-]+\.[0-9a-f]+\.js|mobile-web-player[^"']{0,40}/) || [''])[0], body.length);
    await route.fulfill({ status: answer.status, contentType: 'text/html; charset=utf-8', body }).catch(e => log('page route', e.message.split('\n')[0]));
  });
  const state = async what => log(what, JSON.stringify(await page.evaluate(() => ({ url: location.href, title: document.title, ua: navigator.userAgent, inner: innerWidth, hook: !!window.__seaglassSpotifyHook, bridge: typeof window.seaglassSpotify, vis: document.visibilityState, text: document.body.innerText.replace(/\s+/g, ' ').slice(0, 120) })).catch(e => e.message.slice(0, 90))));
  await state('SIGN-IN');
  const cdp = await context.newCDPSession(page);
  log('cookie', JSON.stringify(await cdp.send('Network.setCookie', { name: 'sp_dc', value: 'made-up', domain: '.spotify.com', path: '/', secure: true, httpOnly: true, sameSite: 'None', expires: Date.now() / 1000 + 86400 })));
  // As Spotify's own page does once someone is in.
  await page.evaluate(h => { location.href = h; }, HOME).catch(() => {});
  for (let i = 0; i < 5; i++) { await wait(9000); await state('PLAYER'); }
  sh('adb exec-out screencap -p > first.png');
  const button = sh('adb shell uiautomator dump /sdcard/w.xml >/dev/null; adb shell cat /sdcard/w.xml');
  log('on screen', [...button.matchAll(/text="([^"]+)"/g)].map(m => m[1]).join(' | ').slice(0, 400));
  const at = button.match(/text="(?:Riprova|Try again|Retry)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/);
  if (at) { log('TAP again'); sh(`adb shell input tap ${(+at[1] + +at[3]) / 2} ${(+at[2] + +at[4]) / 2}`);
    await wait(3000); const p2 = await (await device.webView({ pkg: 'com.onda.seaglass' })).page(); if (p2 !== page) watch(p2); await wait(36000); log('again', p2.url()); sh('adb exec-out screencap -p > second.png'); }
  process.exit(0);
})().catch(e => { console.log('failed', e); process.exit(1); });
