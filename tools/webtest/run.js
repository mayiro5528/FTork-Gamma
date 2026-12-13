const puppeteer = require('puppeteer-core');
const A = require('path').resolve(__dirname, '../../app/src/main/assets/index.html');
const sleep = ms => new Promise(r => setTimeout(r, ms));
(async () => {
  const b = await puppeteer.launch({ executablePath: process.env.CHROME || '/usr/bin/google-chrome', args: ['--no-sandbox', '--allow-file-access-from-files'] });
  const errs = [];
  async function fresh(scenario, key) {
    const p = await b.newPage();
    await p.setViewport({ width: 412, height: 915, deviceScaleFactor: 2 });
    p.on('pageerror', e => errs.push(scenario + ': ' + e.message));
    p.on('console', m => { if (m.type() === 'error') errs.push(scenario + ' console: ' + m.text()); });
    await p.evaluateOnNewDocument(require('fs').readFileSync(require('path').join(__dirname, 'stub.js'), 'utf8'));
    await p.evaluateOnNewDocument((s, k) => { window.__init = { s, k }; }, scenario, key);
    await p.goto('file://' + A); await sleep(800);
    await p.evaluate((s, k) => { __S.scenario = s; if (k) __S.gemKey = k; loadAi(); }, scenario, key);
    return p;
  }
  const shot = async (p, n) => { await p.screenshot({ path: require('path').join(__dirname, 'shots', n + '.png') }); console.log('shot', n); };
  require('fs').mkdirSync(require('path').join(__dirname, 'shots'), { recursive: true });

  // 1. settings without key
  let p = await fresh('ok', '');
  await p.evaluate(() => { openSheet('settingsSheet'); });
  await sleep(500);
  await p.evaluate(() => document.querySelector('.ftalk-gemini').scrollIntoView({ block: 'start' }));
  await sleep(300); await shot(p, '1_settings_nokey');
  // save key + test
  await p.type('#gmKey', 'AIzaSyD-example-key-1234abcd');
  await p.click('#gmSave'); await sleep(300);
  await p.click('#gmTest'); await sleep(1200);
  await p.evaluate(() => document.querySelector('.ftalk-gemini').scrollIntoView({ block: 'start' }));
  await sleep(200); await shot(p, '2_settings_key_tested');
  console.log('calls', JSON.stringify(await p.evaluate(() => __S.calls)));
  await p.close();

  // 3. listen
  p = await fresh('ok', 'AIzaSyD-example-key-1234abcd');
  await p.evaluate(() => { setMode('listen'); }); await sleep(300);
  await p.evaluate(() => toggleLive()); await sleep(1800); await shot(p, '3_listen_partial');
  await sleep(4500); await shot(p, '4_listen_lines');
  await p.evaluate(() => toggleLive()); await sleep(600); await shot(p, '5_listen_stopped');
  console.log('calls', JSON.stringify(await p.evaluate(() => __S.calls)));
  await p.close();

  // 6. live conversation
  p = await fresh('ok', 'AIzaSyD-example-key-1234abcd');
  await p.evaluate(() => { setMode('live'); }); await sleep(300);
  await p.evaluate(() => toggleLive()); await sleep(6500); await shot(p, '6_live_conversation');
  console.log('calls', JSON.stringify(await p.evaluate(() => __S.calls)));
  await p.close();

  // 7. fallback
  p = await fresh('fail', 'AIzaSyD-example-key-1234abcd');
  await p.evaluate(() => { setMode('listen'); }); await sleep(300);
  await p.evaluate(() => toggleLive()); await sleep(2200); await shot(p, '7_fallback');
  console.log('calls', JSON.stringify(await p.evaluate(() => __S.calls)));
  await p.close();

  // 8. stall
  p = await fresh('stall', 'AIzaSyD-example-key-1234abcd');
  await p.evaluate(() => { setMode('listen'); }); await sleep(300);
  await p.evaluate(() => toggleLive()); await sleep(1600); await shot(p, '8_stall');
  await p.close();

  // 9. push mode should stay on old path
  p = await fresh('ok', 'AIzaSyD-example-key-1234abcd');
  console.log('push useStream=', await p.evaluate(() => { setMode('push'); return useStream(); }));
  await p.close();
  console.log('ERRORS', JSON.stringify(errs, null, 1));
  await b.close();
})();
