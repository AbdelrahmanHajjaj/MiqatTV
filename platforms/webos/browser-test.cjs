const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const http = require('node:http');
const { chromium } = require('playwright');
const base = path.join(__dirname, 'build/app');
const voices = JSON.parse(fs.readFileSync(path.join(__dirname, '../../shared/data/voices.json')));
const sacred = JSON.parse(fs.readFileSync(path.join(__dirname, '../../shared/data/sacred-text.json')));
const strings = require('../../shared/data/strings.json');
const appearance = require('../../shared/design/appearance.json');
const tileDesign = require('../../shared/design/background-tile.json');
const validateUi = require('./ui-validator');
const contract = require('./build/app/Miqat-core.js').tv.miqat.core.UiContract;
const appVersion = require('./build/app/appinfo.json').version;
const shots = path.resolve(__dirname, '../../state/webos-port');
const capture=process.argv.includes('--capture');
if(capture)fs.mkdirSync(shots, { recursive: true });
const server = http.createServer((req, res) => {
  const file = path.resolve(base, '.' + (req.url === '/' ? '/index.html' : req.url));
  if (!file.startsWith(base + path.sep) || !fs.existsSync(file)) { res.writeHead(404); res.end(); return; }
  const types = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.ttf': 'font/ttf', '.svg': 'image/svg+xml'};
  res.setHeader('Content-Type', types[path.extname(file)] || 'application/octet-stream');
  res.end(fs.readFileSync(file));
});
(async () => {
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  let browser, page;
  try {
    browser = await chromium.launch({channel: 'msedge', headless: true});
    page = await browser.newPage({viewport: {width: 1920, height: 1080}});
    await page.clock.install();
    const originalPress = page.keyboard.press.bind(page.keyboard);
    page.keyboard.press = async (...args) => { await originalPress(...args); await page.waitForFunction(() => document.querySelector('#screen')?.getAttribute('aria-busy') !== 'true'); };
    const locatorPrototype=Object.getPrototypeOf(page.locator('body')), originalClick=locatorPrototype.click;
    locatorPrototype.click=async function(...args) { await originalClick.apply(this,args); await page.waitForFunction(() => document.querySelector('#screen')?.getAttribute('aria-busy') !== 'true'); };
    const identity=await new Promise((resolve,reject)=>require('./build/service/companion-identity').load({read:()=>null,write(){}},(error,value)=>error?reject(error):resolve(value)));
    const qrFixture={type:'miqat-tv-pair',version:4,protocolVersion:2,url:'https://192.168.1.5:45761',pin:identity.pin,token:require('./service/companion-pairing').token()};
    await page.addInitScript(qrFixture => {
      // Mock the TV boundary and decoder events; the physical LG validates actual picture/sound.
      window.mediaCalls = [];
      window.volumeCalls = [];
      window.preferenceSaves = 0;
      window.hiddenReports = [];
      window.onlineCalls = [];
      window.systemFormatReports = [];
      window.systemFormatBridge = null;
      window.publishSystemFormats = () => {
        const bridge = window.systemFormatBridge;
        const fixture = JSON.parse(sessionStorage.getItem('system-format-fixture') || 'null');
        const reply = fixture ? {returnValue:true, settings:{localeInfo:fixture}} : {returnValue:false};
        const finish = () => bridge.onservicecallback(JSON.stringify(reply));
        if (window.deferSystemFormat) (window.systemFormatReplies ||= []).push(finish);
        else setTimeout(finish, 5);
      };
      window.updateCalls = []; window.updateReplies = [];
      window.closeCount = 0; window.close = () => { window.closeCount++; };
      window.companionCalls=[]; window.companionState={supported:true,starting:false,failure:'',phones:[],open:false,pending:null,approved:false,ownsPairing:false,qr:null};
      window.publishCompanion=(extra={})=>window.companionBridge?.onservicecallback(JSON.stringify({returnValue:true,subscribed:true,session:'owned-frontend',companion:window.companionState,...extra}));
      window.companionRequest=(name='Home phone')=>{
        window.companionState.pending={name,nonce:'N'.repeat(43),code:'123456'};window.publishCompanion();
      };
      window.companionComplete=()=>{
        if(!window.companionState.approved)throw Error('Fixture approval required');
        window.companionState.phones.push({id:'P'.repeat(43),name:window.companionState.pending.name});
        Object.assign(window.companionState,{open:false,pending:null,approved:false,ownsPairing:false,qr:null});window.publishCompanion();
      };
      HTMLMediaElement.prototype.load = function () { window.mediaCalls.push({op: 'load', tag: this.tagName, src: this.getAttribute('src'), children: this.children.length}); };
      HTMLMediaElement.prototype.pause = function () { window.mediaCalls.push({op: 'pause', tag: this.tagName}); };
      HTMLMediaElement.prototype.play = function () {
        const inputVideo = document.getElementById('input-video');
        window.mediaCalls.push({op: 'play', tag: this.tagName, src: this.getAttribute('src'), masterVolume: window.mockMasterVolume === undefined ? 50 : window.mockMasterVolume, elementVolume: this.volume,
          inputSource: inputVideo.querySelector('source')?.getAttribute('src')});
        setTimeout(() => this.dispatchEvent(new Event('playing')), 0); return Promise.resolve();
      };
      window.PalmServiceBridge = function () {
        this.cancel=()=>{
          if(window.systemFormatBridge===this) {window.systemFormatBridge=null;return;}
          window.companionCalls.push({action:'bridge-cancel'});if(window.companionBridge===this)window.companionBridge=null;
        };
        this.call = (uri, raw) => {
          const p = JSON.parse(raw), method = uri.split('/').pop();
          if (uri === 'luna://com.webos.settingsservice/getSystemSettings') {
            if (!Array.isArray(p.keys) || p.keys.join(',') !== 'localeInfo' || p.subscribe !== true || window.systemFormatBridge) throw Error('Unexpected locale subscription');
            window.systemFormatBridge = this;
            window.publishSystemFormats();
            return;
          }
          if (method === 'report' && p.systemFormats) window.systemFormatReports.push({...p.systemFormats, view:p.view});
          if (method === 'checkUpdates') {
            window.updateCalls.push(p);
            window.updateReplies.push(reply => this.onservicecallback(JSON.stringify(reply)));
            return;
          }
          if(method.startsWith('companion')) {
            window.companionCalls.push({method,...p});const fixture=window.companionState;
            const respond=(ok=true)=>setTimeout(()=>this.onservicecallback(JSON.stringify({returnValue:ok})),5);
            if(method==='companionForeground'){window.companionBridge=this;setTimeout(()=>window.publishCompanion(),5);return;}
            if(method==='companionLeave'){Object.assign(fixture,{open:false,pending:null,approved:false,ownsPairing:false,qr:null});respond();return;}
            if(method==='companionUi') {
              window.companionEditing=p.editing;window.companionPage=p.pairingPage;
              if(!p.pairingPage&&fixture.open){Object.assign(fixture,{open:false,pending:null,approved:false,ownsPairing:false,qr:null});setTimeout(()=>window.publishCompanion(),5);}
              respond();return;
            }
            if(method==='companionPairing') {
              if(window.failCompanion||!window.companionPage||!fixture.supported){respond(false);return;}
              if(p.action==='open')Object.assign(fixture,{open:true,pending:null,approved:false,ownsPairing:true,qr:qrFixture,attempt:p.attempt});
              else if(p.action==='approve'){if(p.nonce!==fixture.pending?.nonce){respond(false);return;}fixture.approved=true;}
              else if(p.action==='reject'||p.action==='cancel')Object.assign(fixture,{open:false,pending:null,approved:false,ownsPairing:false,qr:null});
              else if(p.action==='revoke')fixture.phones=fixture.phones.filter(phone=>phone.id!==p.id);
              else {respond(false);return;}
              setTimeout(()=>{this.onservicecallback(JSON.stringify({returnValue:true}));window.publishCompanion();},5);return;
            }
          }
          const state = JSON.parse(localStorage.getItem('fixture') || '{}');
          if (method === 'status' && state.input !== null && sessionStorage.getItem('exercise-input')) {
            state.prefs = window.Miqat.prefs({...state.prefs, bootToInput: true, bootInput: state.input || 'HDMI_1'});
            state.input ||= 'HDMI_1';
            state.startup ||= {enabled: false};
          }
          if (method === 'savePrefs') {
            window.preferenceSaves++;
            const merged = window.Miqat.mergePrefs(state.prefs, p.expected, p.prefs);
            if (merged.conflicts.length) {
              setTimeout(() => this.onservicecallback(JSON.stringify({returnValue: false, conflicts: merged.conflicts, prefs: merged.prefs})), 5); return;
            }
            state.prefs = merged.prefs;
          }
          if (method === 'setStartup') state.startup = {enabled: p.enabled};
          if (method === 'selectInput') state.input = p.id;
          if (method === 'media') state.media = p;
          if (method === 'report' && document.hidden) window.hiddenReports.push(p.view);
          if (method === 'launchApp') state.launchedApp = p.id;
          localStorage.setItem('fixture', JSON.stringify(state));
          const reply = {returnValue: true, state, prefs: state.prefs, enabled: state.startup && state.startup.enabled,
            current: state.input === null ? null : window.Miqat.input(state.input || 'HDMI_1'),
            inputs: (state.inputInventory || (sessionStorage.getItem('full-input-inventory')
              ? ['HDMI_1', 'HDMI_2', 'HDMI_3', 'HDMI_4', 'DTV', 'ATV', 'AV_1', 'AV_2', 'COMP_1']
              : [...new Set(['HDMI_1', 'HDMI_2', 'HDMI_3', 'DTV', state.input || 'HDMI_1'])])).map(window.Miqat.input)};
          if (method === 'status' || method === 'inputs') window.reportedInputs = reply.inputs.map(item => item.id);
          if (method === 'onlinePrayer') {
            window.onlineCalls.push(p);
            if (p.action === 'check') {
              const finish = () => {
                reply.returnValue = !window.failOnline;
                const prefs = window.Miqat.prefs(state.prefs), times = window.Miqat.day(new Date(), prefs).times;
                const differences = [0, 1, -1, 1, 0, 0];
                reply.comparison = {date: '12-11-2026', timezone: 'Africa/Cairo', calculated: times,
                  reference: times.map((t, i) => t + differences[i] * 60000), differences};
                this.onservicecallback(JSON.stringify(reply));
              };
              if (window.deferOnline) (window.onlineReplies ||= []).push(finish);
              else setTimeout(finish, 5);
              return;
            }
          }
          if (method === 'audioVolume') {
            window.volumeCalls.push(p);
            const finish = () => {
              reply.mode = window.legacyVolume ? 'tv' : 'element';
              if (window.failVolume && p.action === 'prepare') {
                reply.returnValue = false; reply.errorText = 'Fixture volume failure';
              } else if (window.legacyVolume) {
                const owner = window.mockVolumeOwner;
                if (p.action === 'prepare') {
                  const original = owner && window.mockMasterVolume === owner.applied ? owner.original : window.mockMasterVolume;
                  const applied = state.prefs.volume;
                  window.mockMasterVolume = applied; window.mockVolumeOwner = {id: p.id, original, applied};
                } else if (p.action === 'release' && owner && owner.id === p.id) {
                  if (window.mockMasterVolume === owner.applied) window.mockMasterVolume = owner.original;
                  window.mockVolumeOwner = null;
                }
              }
              this.onservicecallback(JSON.stringify(reply));
            };
            if (window.deferVolume && p.action === 'prepare') { (window.volumeReplies ||= []).push(finish); }
            else setTimeout(finish, 5);
            return;
          }
          if (method === 'savePrefs' && window.deferSave) {
            delete window.deferSave;
            window.finishSave = () => this.onservicecallback(JSON.stringify(reply));
            return;
          }
          if (method === 'takeAlert') { reply.alert = state.pendingAlert; if (state.expiredAlert) { reply.returnValue = false; } }
          if (method === 'launchApp' && window.failAppLaunch) { reply.returnValue = false; reply.errorText = 'App unavailable'; }
          if (method === 'savePrefs' && window.interruptRoomSave) {
            const mode = window.interruptRoomSave; window.interruptRoomSave = '';
            state.pendingAlert = {id: 'room-bearing:' + mode + ':' + Date.now(), mode, prayer: 0};
            localStorage.setItem('fixture', JSON.stringify(state));
            const overlay = document.getElementById('overlay');
            const afterAlert = new MutationObserver(() => {
              if (!overlay.querySelector('[data-action=dismiss-alert]')) return;
              afterAlert.disconnect();
              this.onservicecallback(JSON.stringify(reply));
            });
            afterAlert.observe(overlay, {childList:true});
            setTimeout(() => document.dispatchEvent(new CustomEvent('webOSRelaunch', {
              detail:{alertId:state.pendingAlert.id}
            })), 0);
            return;
          }
          setTimeout(() => this.onservicecallback(JSON.stringify(reply)), 5);
        };
      };
    },qrFixture);
    async function inputRestored() {
      await page.waitForFunction(() => {
        const video = document.getElementById('input-video'), source = video.querySelector('source');
        return source && video.volume === 1 && !video.muted && !source.type.includes('mediaOption=') && !document.querySelector('audio');
      });
    }
    async function muteHdmiDuringAdhan() {
      const video = page.locator('#input-video');
      const source = video.locator('source');
      const sound = page.locator('[data-action=quiet-input]');
      await sound.waitFor();
      const input = await source.getAttribute('src');
      assert.ok(input, 'Adhan has a picture to retain');
      assert.equal(await video.evaluate(el => el.muted), false, 'Adhan starts with HDMI audible');
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'dismiss-alert');
      await page.keyboard.press('ArrowDown');
      assert.ok(await sound.evaluate(el => el === document.activeElement), 'the remote reaches the HDMI sound action');
      await page.keyboard.press('Enter');
      assert.equal(await video.evaluate(el => el.muted), true, 'the HDMI sound action mutes the input');
      assert.equal(await source.getAttribute('src'), input, 'mute retains the HDMI picture');
    }
    const errors = []; page.on('pageerror', e => errors.push(e.message));
    // Observe startup before app initialization, independent of the runner's speed.
    let resumeStartup;
    const startupGate=new Promise(resolve=>{resumeStartup=resolve;});
    const holdStartup=async route=>{await startupGate;await route.continue();};
    await page.route('**/app.js',holdStartup);
    await page.goto('http://127.0.0.1:' + server.address().port, {waitUntil: 'commit'});
    await page.locator('#splash').waitFor({state:'visible'});
    assert.equal(await page.locator('#splash').isVisible(), true, 'startup artwork is visible before the first screen');
    assert.equal(await page.locator('#screen').evaluate(screen=>screen.childElementCount),0,'startup precedes the first screen');
    assert.equal(await page.locator('#splash').evaluate(async element=>{
      const image=new Image();image.src=getComputedStyle(element).backgroundImage.match(/url\(["']?(.*?)["']?\)/)[1];
      await image.decode();return image.naturalWidth>0&&image.naturalHeight>0;
    }),true,'startup artwork decodes');
    resumeStartup();await page.waitForLoadState('domcontentloaded');
    await page.unroute('**/app.js',holdStartup);
    await page.locator('#splash').waitFor({state:'hidden'});
    assert.notEqual(await page.locator('#stage').getAttribute('data-layout'),null,'startup hands off to the initialized layout');
    assert.match(await page.title(), /^Miqat/);
    await page.evaluate(() => document.fonts.ready);
    await page.locator('.home-quick').waitFor();
    assert.equal(await page.locator('#input-video source').count(), 0, 'fresh startup opens silent Miqat Home');
    await page.waitForFunction(() => JSON.parse(localStorage.getItem('fixture')).startup?.enabled === true);
    await page.locator('[data-action=settings]').click();
    await page.locator('[data-action=section][data-value=device]').click();
    const bootToggle = page.locator('[data-action=bootToInput]');
    assert.equal(await bootToggle.getAttribute('aria-checked'), 'false');
    await bootToggle.click();
    await page.locator('[data-action=bootInput]').click();
    await page.locator('[data-action=choose][data-value=HDMI_2]').click();
    await page.waitForFunction(() => JSON.parse(localStorage.getItem('fixture')).prefs.bootInput === 'HDMI_2');
    await page.reload(); await inputRestored();
    assert.equal(await page.locator('#input-video source').getAttribute('src'), 'ext://hdmi:2');
    assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).input), undefined,
      'changing startup input does not change the manually watched input');
    await page.evaluate(() => {
      const state = JSON.parse(localStorage.getItem('fixture'));
      state.inputInventory = ['HDMI_1', 'DTV'];
      localStorage.setItem('fixture', JSON.stringify(state));
    });
    await page.reload(); await page.locator('.home-quick').waitFor();
    assert.equal(await page.locator('#input-video source').count(), 0, 'missing startup input falls back to Home');
    await page.locator('[data-action=settings]').click();
    await page.locator('[data-action=section][data-value=device]').click();
    await bootToggle.click();
    await page.waitForFunction(() => JSON.parse(localStorage.getItem('fixture')).prefs.bootToInput === false);
    await page.reload(); await page.locator('.home-quick').waitFor();
    assert.equal(await page.locator('#input-video source').count(), 0, 'disabling startup input returns to Home on next launch');
    // The remaining cases exercise navigation and playback from an already configured input.
    await page.evaluate(() => {
      localStorage.removeItem('fixture');
      sessionStorage.setItem('exercise-input', 'true');
      sessionStorage.setItem('full-input-inventory', 'true');
    });
    await page.addInitScript(() => {
      const engine = sessionStorage.getItem('fixture-engine');
      if (engine) Object.defineProperty(navigator, 'userAgent', {get: () => engine});
    });
    for (const [engine, moves] of [['Mozilla/5.0 (Web0S) AppleWebKit/538.2 Safari/538.2', 'false'],
      ['Mozilla/5.0 (Web0S) AppleWebKit/537.36 Chrome/38.0.2125.122', 'false'], ['Mozilla/5.0 (Web0S) AppleWebKit/537.36 Chrome/53.0.2785.34', 'true']]) {
      await page.evaluate(value => {
        sessionStorage.setItem('fixture-engine', value);
        localStorage.removeItem('miqat-older-tv-still');
        const state = JSON.parse(localStorage.getItem('fixture') || '{}');
        state.prefs = window.Miqat.prefs({...state.prefs, skyMotion: true, prayerGlow: true});
        localStorage.setItem('fixture', JSON.stringify(state));
      }, engine);
      const motion = async expected => {
        await page.waitForFunction(value => {
          const stage = document.getElementById('stage'), saved = JSON.parse(localStorage.getItem('fixture')).prefs;
          return stage.getAttribute('data-sky-motion') === value[0] && stage.getAttribute('data-prayer-glow') === value[1]
            && String(saved.skyMotion) === value[0] && String(saved.prayerGlow) === value[1];
        }, expected, {timeout: 5000});
      };
      await page.reload(); await inputRestored(); await motion([moves, moves]);
      // The viewer's own choice then wins, also after a restart.
      await page.evaluate(() => {
        const state = JSON.parse(localStorage.getItem('fixture'));
        state.prefs.skyMotion = true; localStorage.setItem('fixture', JSON.stringify(state));
      });
      await page.reload(); await inputRestored(); await motion(['true', moves]);
    }
    await page.evaluate(() => { sessionStorage.removeItem('fixture-engine'); localStorage.removeItem('fixture'); });
    await page.reload();
    await inputRestored();
    const beforeSpacing = await page.evaluate(() => localStorage.getItem('fixture'));
    const settingsReview = process.argv.includes('--settings-review');
    if (settingsReview || process.argv.includes('--adhan-frames')) {
      for (const lang of ['ar','en']) for (const uiScale of [80,90,100,110,120,130,140,150]) {
        await page.evaluate(({lang,uiScale}) => localStorage.setItem('fixture', JSON.stringify({
          prefs:window.Miqat.prefs({lang,uiScale,background:'miqat_signature'}),input:'HDMI_1'
        })), {lang,uiScale});
        await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
        await page.locator('[data-action=settings]').click();
        if (settingsReview) {
          if (![80,100,150].includes(uiScale)) continue;
          const sections = page.locator('[data-action=section]');
          const count = await sections.count();
          assert.ok(count > 0);
          for (let i = 0; i < count; i++) {
            const name = await sections.nth(i).getAttribute('data-value');
            await sections.nth(i).click();
            await page.evaluate(() => document.fonts.ready);
            const rows = page.locator('.settings-rows button:enabled:visible');
            for (const end of ['first','last']) {
              if (await rows.count()) await rows[end]().focus();
              await page.waitForTimeout(250);
              assert.ok(await page.locator('.settings-nav .selected').evaluate(el => {
                const rail = el.parentElement.getBoundingClientRect(), item = el.getBoundingClientRect();
                return item.top >= rail.top - 1 && item.bottom <= rail.bottom + 1;
              }), 'Active section clipped: ' + [lang,uiScale,name,end].join('-'));
              if (capture) await page.screenshot({path:path.join(shots, ['section',lang,uiScale,i,name,end].join('-')+'.png')});
            }
            if (name === 'reminders') {
              for (const action of ['offsets','adhan-screen']) {
                await page.locator('[data-action=' + action + ']').click();
                await page.waitForTimeout(250);
                if (capture) await page.screenshot({path:path.join(shots,['section',lang,uiScale,'sub',action].join('-')+'.png')});
                await page.keyboard.press('Escape');
                assert.equal(await page.locator(':focus').getAttribute('data-action'),action);
              }
            }
          }
          console.log('Captured Settings',lang,uiScale,count);
          continue;
        }
        for (const circle of [false,true]) {
          await page.locator('[data-action=section][data-value=reminders]').click();
          await page.locator('[data-action=adhan-screen]').click();
          const setting = page.locator('[data-ui="reminders.adhan-circle"]');
          const current = await page.evaluate(() => localStorage.getItem('miqat-adhan-frame') === 'circle');
          if (circle !== current) await setting.click();
          assert.equal(await setting.getAttribute('aria-checked'), String(circle));
          await page.locator('[data-action=section][data-value=tests]').click();
          await page.locator('[data-action=test-adhan]').click();
          await page.waitForFunction(() => document.querySelector('audio')?.getAttribute('src'));
          await page.evaluate(() => document.fonts.ready);
          const label = [lang,uiScale,circle ? 'circle' : 'mihrab'].join('-');
          assert.equal(await page.locator('.call-art').getAttribute('data-round'),String(circle),label);
          assert.equal(await page.locator('.call-verse').innerText(),sacred.adhanCall);
          assert.match(await page.locator('#overlay').evaluate(el => getComputedStyle(el).backgroundColor), /^rgb\(/, label);
          assert.match(await page.locator('.adhan-overlay .alert-content').evaluate(el => getComputedStyle(el).backgroundImage), /svg/, label);
          assert.equal(await page.locator('.call-column button').count(), 1, label);
          await fits('.call-column button,.call-verse,.call-name,.call-time,.call-status');
          assert.ok((await page.locator('.call-frame').boundingBox()).y >= 40, label + ' crown stays visible');
          if (capture) await page.screenshot({path:path.join(shots,'player-' + label + '.png')});
          await page.locator('.call-dismiss').focus();
          await page.keyboard.press('Enter');
          await inputRestored();
          assert.equal(await page.locator('.call-frame').count(),0);
        }
        console.log('PASS: both Adhan frames',lang,uiScale);
      }
      assert.deepEqual(errors,[]);
      return;
    }
    if (process.argv.includes('--visual-matrix')) {
      // Rotate settings across the complete theme and background catalogs in each language.
      const themes = require('../../shared/design/themes.json').filter(theme => theme !== 'custom');
      const backgrounds = ['theme', ...appearance.proceduralBackgrounds, ...appearance.patterns, ...appearance.scenes]
        .map(id => id === 'solid' ? 'plain' : id);
      const variants = [
        {homeLayout:'mihrab', archSide:'auto'}, {homeLayout:'mihrab', archSide:'left'},
        {homeLayout:'mihrab', archSide:'right'}, {homeLayout:'compact', homeBar:'top'},
        {homeLayout:'compact', homeBar:'bottom'}, {homeLayout:'hidden'}
      ];
      const cases = backgrounds.map((background, index) => ({
        theme: themes[index % themes.length], background, uiScale: 80 + (index % 8) * 10,
        ...variants[index % variants.length], quickLabels: index % 2 === 0,
        prayerMode: ['all','both','next','current','none'][index % 5],
        clock: index % 2 ? '24' : '12', digits: index % 3 ? 'western' : 'eastern'
      }));
      for (const uiScale of [80,100,110,120,150]) {
        cases.push({theme:'mihrab', background:'miqat_signature', ...variants[0], uiScale, prayerMode:'all'});
      }
      for (const variant of variants.slice(1, 3)) {
        cases.push({theme:'mihrab', background:'miqat_signature', ...variant, uiScale:100, prayerMode:'all'});
      }
      for (const lang of ['ar','en']) for (const variant of cases) {
        const label = [lang, variant.theme, variant.background, variant.uiScale, variant.homeLayout].join('-');
        const suffix = variant.archSide && variant.archSide !== 'auto' ? '-' + variant.archSide : '';
        await page.evaluate(({lang, variant}) => {
          const prefs = window.Miqat.prefs({...variant, lang, reduceMotion:true});
          localStorage.setItem('fixture', JSON.stringify({input:'HDMI_1', prefs}));
        }, {lang, variant});
        await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
        await page.locator('[data-action=home]').click();
        await page.locator('.home').waitFor();
        await page.evaluate(() => document.fonts.ready);
        const actual = await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs);
        for (const [id, value] of Object.entries(variant)) assert.equal(actual[id], value, label + ' ' + id);
        const centered = variant.uiScale <= 110 && variant.favouriteRows !== 'classic' &&
          (variant.homeLayout !== 'mihrab' || variant.background === 'miqat_signature' && variant.archSide === 'auto');
        if (centered) {
          assert.equal(await page.locator('.signature-title').innerText(), lang === 'ar' ? 'ميقات' : 'Miqat', label);
          const apps = page.locator('.home-apps button');
          await apps.first().focus();
          await page.keyboard.press(lang === 'ar' ? 'ArrowLeft' : 'ArrowRight');
          assert.ok(await apps.nth(1).evaluate(el => el === document.activeElement), label + ' dock traversal');
          await page.keyboard.press('ArrowDown');
          assert.ok(await apps.nth(1).evaluate(el => el === document.activeElement), label + ' dock stays on favourites');
        }
        if (variant.background !== 'theme') assert.equal(await page.locator('#stage').getAttribute('data-centered'), String(centered), label);
        assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), 1920, label);
        if (variant.homeLayout !== 'hidden') assert.ok(await page.locator('.home .countdown').isVisible(), label);
        if (capture) await page.screenshot({path:path.join(shots,'matrix-' + label + suffix + '.png')});
        if (variant.background === 'miqat_signature') {
          await page.locator('[data-action=settings]').click();
          await page.locator('.settings-nav [data-value=appearance]').click();
          const circle = page.locator('[data-ui="appearance.presets"] .current svg circle');
          assert.equal(await circle.count(), variant.homeLayout === 'mihrab' ? 1 : 0, label + ' preview matches Home');
          if (await circle.count()) {
            const x = Number(await circle.getAttribute('cx'));
            const right = variant.archSide === 'right' || variant.archSide === 'auto' && lang === 'ar';
            assert.ok(centered ? x === 960 : right ? x > 960 : x < 960, label + suffix + ' dial position');
          }
          if (capture) await page.screenshot({path:path.join(shots,'preview-' + label + suffix + '.png')});
        }
        console.log('PASS: ' + label);
      }
      assert.deepEqual(errors, []);
      return;
    }
    const smoke = process.argv.includes('--smoke');
    if (!smoke && (process.argv.includes('--palette') || !process.argv.some(arg => arg.startsWith('--') && arg !== '--capture'))) {
      await checkLocalPalette();
      if (process.argv.includes('--palette')) { assert.deepEqual(errors, []); return; }
    }
    async function checkLocalPalette() {
      const saved = () => page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs);
      const focused = () => page.locator(':focus').getAttribute('data-action');
      async function down(action) {
        await page.keyboard.press('ArrowDown');
        assert.equal(await focused(), action, 'remote Down reaches ' + action);
      }
      async function open(lang, presetKey) {
        await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
        await page.locator('[data-action=home]').click(); await page.locator('[data-action=settings]').click();
        await page.locator('[data-action=section][data-value=appearance]').focus();
        await page.keyboard.press('Enter'); assert.equal(await focused(), 'mode', 'OK enters the first row'); await down('carousel');
        if (presetKey) await page.keyboard.press(presetKey);
        await down('appearance-customize'); await page.keyboard.press('Enter'); await down('carousel');
      }
      for (const lang of ['ar', 'en']) {
        const next = lang === 'ar' ? 'ArrowLeft' : 'ArrowRight';
        await page.evaluate(lang => localStorage.setItem('fixture', JSON.stringify({input: 'HDMI_1',
          prefs: window.Miqat.prefs({lang, preset: 'brass', theme: 'brass', background: 'theme'})})), lang);
        await open(lang, next);
        assert.equal(await page.locator('[data-ui="appearance.presets"] .current').getAttribute('data-card'), 'mosaic');
        await page.keyboard.press(next);
        assert.equal(await page.locator(':focus .current').getAttribute('data-card'), 'custom');
        const chooser = await chooseBackground('theme', lang);
        const woven = await page.evaluate(() => window.MiqatThemeStyle.pattern(window.MiqatThemeTemplate.patterns.mashrabiya,
          window.MiqatData.palettes.mosaic['gold-400'], 35, window.MiqatThemeTemplate.tokens));
        const showsWoven = locator => locator.evaluate((el, svg) => decodeURIComponent(getComputedStyle(el).backgroundImage).includes(svg), woven);
        assert.ok(await showsWoven(chooser.locator('.current .carousel-art')), 'Theme card paints Mosaic artwork with Custom colours');
        assert.ok(await showsWoven(page.locator('.page-landscape')), 'the whole page tries the new Mosaic preset');
        assert.equal((await saved()).preset, 'brass');
        if (capture) await page.screenshot({path: path.join(shots, 'browser-lg-palette-mosaic-' + lang + '-preview.png')});
        await page.keyboard.press('Enter'); assert.equal(await focused(), 'appearance-apply', 'OK on a card moves to Apply');
        await page.keyboard.press('Enter');
        const applied = await saved();
        assert.deepEqual([applied.preset, applied.theme, applied.background], ['mosaic', 'custom', 'theme']);
        await page.keyboard.press('Escape'); await page.keyboard.press('Escape');
        assert.ok(await showsWoven(page.locator('.home')), 'Apply paints the previewed artwork on Home');
        await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
        await page.locator('[data-action=home]').click();
        assert.equal(await page.locator('#stage').getAttribute('data-pattern'), 'mashrabiya');
        assert.ok(await showsWoven(page.locator('.home')), 'reloaded Home retains the tinted Mosaic artwork');
        if (capture) await page.screenshot({path: path.join(shots, 'browser-lg-palette-mosaic-' + lang + '-home.png')});
      }
      for (const lang of ['ar','en']) for (const uiScale of [80,100,150]) {
        const next = lang === 'ar' ? 'ArrowLeft' : 'ArrowRight', previous = lang === 'ar' ? 'ArrowRight' : 'ArrowLeft';
        await page.evaluate(({lang,uiScale}) => localStorage.setItem('fixture', JSON.stringify({input:'HDMI_1',
          prefs:window.Miqat.prefs({lang,uiScale,theme:'mosaic',background:'plain'})})), {lang,uiScale});
        await open(lang); await down('carousel'); await down('palette-own'); await page.keyboard.press('Enter');
        assert.equal(await focused(), 'palette-accent', 'Make your own opens on the accent colours');
        assert.equal(await page.locator('[data-ui="appearance.palette"]').count(), 0, 'the pickers replace their opener');
        assert.deepEqual(await page.locator('[data-ui-parent="appearance.palette"]').evaluateAll(items => items.map(item => item.getAttribute('data-action'))),
          ['palette-accent', 'palette-accent-hue', 'palette-page', 'palette-page-hue']);
        const paint = selector => page.locator(selector).evaluate(el => getComputedStyle(el).backgroundColor);
        const mosaic = await page.evaluate(() => window.MiqatData.palettes.mosaic);
        for (const [id, label, painted] of [['accent', 'paletteAccent', '[data-action=appearance-apply]'], ['page', 'palettePage', '.settings-nav .selected']]) {
          if (id === 'page') await down('palette-page');
          const swatches = page.locator(':focus .swatch');
          assert.equal(await page.locator(':focus .row-label').textContent(), strings[label][lang]);
          assert.equal(await swatches.count(), 8);
          for (let i = 0; i < 9; i++) await page.keyboard.press(previous);
          for (let i = 0; i < 9; i++) {
            const at = Math.min(i, 7);
            assert.equal(await page.locator(':focus .swatch.selected').getAttribute('data-swatch'), String(at), 'swatches move one at a time and clamp');
            if (id === 'accent') assert.equal(await paint(':focus .swatch.selected'), await paint(painted), 'a swatch shows the colour the page uses');
            await page.keyboard.press(next);
          }
          await swatches.nth(2).click();
          assert.equal(await page.locator(':focus .swatch.selected').getAttribute('data-swatch'), '2', 'the pointer picks a swatch');
          await down('palette-' + id + '-hue');
          const before = await paint(':focus .hue-thumb');
          await page.keyboard.press(next);
          assert.notEqual(await paint(':focus .hue-thumb'), before, 'the hue slider moves with Left and Right');
          assert.equal(await page.locator(':focus').getAttribute('data-action'), 'palette-' + id + '-hue');
          const bounds = await page.locator(':focus').boundingBox();
          assert.ok(bounds.x >= 0 && bounds.x + bounds.width <= 1921 && bounds.y >= 0 && bounds.y + bounds.height <= 1081, JSON.stringify(bounds));
          await fits('.appearance-bar button');
          await page.locator('[data-action=palette-' + id + '-hue]').focus();
        }
        if (capture) await page.screenshot({path:path.join(shots,'browser-lg-palette-'+lang+'-'+uiScale+'.png')});
        assert.equal((await saved()).customPalette, null, 'trying colours saves nothing');
        await page.keyboard.press('Enter'); assert.equal(await focused(), 'appearance-apply');
        await page.keyboard.press(previous); assert.equal(await focused(), 'appearance-cancel');
        await page.keyboard.press('ArrowDown'); assert.equal(await focused(), 'mode', 'Down leaves the bar for the first row');
        await page.keyboard.press('ArrowUp'); assert.equal(await focused(), 'appearance-apply', 'Up from the first row reaches Apply');
        await page.keyboard.press('Enter');
        const custom = await saved();
        assert.equal(custom.theme, 'custom');
        assert.ok(await page.evaluate(colors => window.Miqat.validPalette(colors), custom.customPalette), 'picked colours stay readable');
        assert.notEqual(custom.customPalette['lapis-900'], mosaic['lapis-900']);
        assert.equal(await page.locator('.appearance-bar').isVisible(), false, 'Apply closes the bar');
        await page.locator('[data-action=palette-accent]').focus(); await page.keyboard.press(next);
        assert.equal(await page.locator('.appearance-bar').isVisible(), true);
        await page.keyboard.press('Escape');
        assert.equal(await page.locator('.appearance-bar').isVisible(), false, 'Back drops the draft');
        assert.equal(await focused(), 'palette-accent', 'Back keeps the row in focus');
        assert.deepEqual(await saved(), custom);
        await page.keyboard.press(next); await page.locator('[data-action=appearance-cancel]').click();
        assert.deepEqual(await saved(), custom, 'Cancel saves nothing');
        await chooseBackground('eight_point_stars', lang);
        assert.match(await page.locator('.page-landscape').evaluate(el => getComputedStyle(el).backgroundImage), /url\("data:image\/svg\+xml,/);
        await page.keyboard.press('Enter'); await page.keyboard.press('Enter');
        assert.equal((await saved()).background, 'eight_point_stars');
        await page.keyboard.press('Escape'); await page.keyboard.press('Escape');
        const artwork = await page.locator('.home').evaluate(async home => {
          const css = getComputedStyle(home).backgroundImage, image = new Image();
          image.src = css.match(/url\(["']?([^)"']+)/)[1];
          await image.decode();
          return [decodeURIComponent(image.src), image.naturalWidth];
        });
        assert.ok(artwork[0].includes(custom.customPalette['gold-400']) && artwork[1] > 0, 'Home artwork uses the picked accent');
      }
      async function showPalette(lang, colors, settings) {
        await page.evaluate(({lang, colors, settings}) => {
          const customPalette = Object.fromEntries(window.MiqatData.paletteRoles.map(role =>
            [role, colors[role] || (role.startsWith('lapis-') ? colors.ground : colors.ink)]));
          localStorage.setItem('fixture', JSON.stringify({input: 'HDMI_1', prefs: window.Miqat.prefs({
            lang, theme: 'custom', customPalette, background: 'plain', reduceMotion: true, ...settings,
          })}));
        }, {lang, colors, settings});
        await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
        await page.locator('[data-action=home]').click();
      }
      async function contrastAt(label, xFraction, yFraction = .5) {
        const sample = await label.evaluate((el, position) => {
          const box = el.getBoundingClientRect();
          const ink = getComputedStyle(el).color;
          el.style.color = 'transparent';
          return {x: Math.round(box.left + box.width * position.x), y: Math.round(box.top + box.height * position.y), ink};
        }, {x: xFraction, y: yFraction});
        const pixel = await page.screenshot({clip: {x: sample.x, y: sample.y, width: 1, height: 1}});
        const ratio = await page.evaluate(async ({png, ink}) => {
          const image = new Image();
          image.src = 'data:image/png;base64,' + png;
          await image.decode();
          const context = document.createElement('canvas').getContext('2d');
          context.drawImage(image, 0, 0);
          const rgb = (channels) => (channels[0] << 16) | (channels[1] << 8) | channels[2];
          return window['tv.miqat:core'].tv.miqat.core.ThemeContrast.ratio(
            rgb(context.getImageData(0, 0, 1, 1).data), rgb(ink.match(/\d+/g).map(Number)));
        }, {png: pixel.toString('base64'), ink: sample.ink});
        await label.evaluate(el => el.style.removeProperty('color'));
        return ratio;
      }
      const contrast = [];
      for (const lang of ['ar', 'en']) {
        for (const [background, lighting] of [['plain', -1], ['eight_point_stars', 100]]) {
          await showPalette(lang, {ground: '#000000', ink: '#FFFFFF', 'mist-400': '#757575'}, {
            background, lighting, focusLighting: true,
          });
          await page.locator('.home-apps [data-value="com.webos.app.browser"]').focus();
          assert.match(await page.locator('.home-focus-light').evaluate(el => getComputedStyle(el).backgroundColor), /rgba\(255, 255, 255, 0\./);
          contrast.push([lang + ' ' + background + ' with focus lighting',
            await contrastAt(page.locator('.home-actions > .eyebrow'), lang === 'ar' ? .98 : .02)]);
        }
        await showPalette(lang, {ground: '#000000', ink: '#FFFFFF', 'gold-400': '#757575'}, {});
        await page.locator('[data-action=settings]').click();
        await page.locator('[data-action=section][data-value=display]').click();
        const clock = page.locator('[data-ui="display.clock"]');
        await clock.focus();
        contrast.push([lang + ' focused clock choice', await contrastAt(clock.locator('.segment:not(.selected)').first(), .5)]);
        await page.locator('[data-action=section][data-value=appearance]').click();
        const presets = page.locator('[data-ui="appearance.presets"]');
        await presets.focus();
        contrast.push([lang + ' focused preset heading', await contrastAt(presets.locator('.row-label'), .5)]);

        await showPalette(lang, {ground: '#008900', ink: '#000000', 'lapis-800': '#EE0000'}, {mihrabOpacity: 50});
        contrast.push([lang + ' 50% mihrab', await contrastAt(page.locator('.home .arch .eyebrow'), .5)]);
        contrast.push([lang + ' next prayer', await contrastAt(page.locator('.home-prayers .prayer.next .prayer-label'), .5)]);

        for (const [theme, background] of [['mihrab', 'miqat_signature'], ['neon', 'theme'], ['rose', 'golden_coast'], ['custom', 'miqat_signature']]) {
          await showPalette(lang, {ground: '#000000', ink: '#FFFFFF'}, {mode: 'light', theme, background});
          const name = [lang, 'light', theme, background].join(' ');
          assert.equal(await page.locator('#stage').getAttribute('data-light'), 'true');
          assert.ok(await page.locator('.home').evaluate(el => /^rgb\((2\d\d), (2\d\d), (2\d\d)\)$/.test(el.style.backgroundColor)), name + ' has a light ground');
          for (const label of ['.home-clock .muted', '.home .countdown', '.home-prayers .prayer.next .prayer-label', '.home-prayers .prayer:not(.next) .prayer-label'])
            contrast.push([name + ' ' + label, await contrastAt(page.locator(label).first(), .02, .1)]);
          await page.locator('[data-action=apps]').click();
          contrast.push([name + ' All apps', await contrastAt(page.locator('.apps-count'), .02, .1)]);
          assert.equal(await page.locator('#stage').getAttribute('data-light'), 'true');
          await page.keyboard.press('Escape');
        }
        await showPalette(lang, {ground: '#000000', ink: '#757575'}, {
          uiScale: 150, background: 'golden_coast', mihrabOpacity: 50, lighting: 100, focusLighting: false,
        });
        await page.locator('.home [data-action=apps]').focus();
        const countdown = page.locator('.home .arch .countdown');
        const visiblePart = await countdown.evaluate(el => {
          const home = el.closest('.home');
          const viewport = home.getBoundingClientRect(), label = el.getBoundingClientRect();
          const firstPageEnd = viewport.bottom - home.scrollTop * viewport.height / home.clientHeight;
          const first = Math.max(viewport.top, label.top, firstPageEnd);
          const last = Math.min(viewport.bottom, label.bottom);
          return {top: home.scrollTop, first, last, relative: ((first + last) / 2 - label.top) / label.height};
        });
        assert.ok(visiblePart.top > 0 && visiblePart.last - visiblePart.first >= 4, JSON.stringify(visiblePart));
        contrast.push([lang + ' scrolled 150% countdown', await contrastAt(countdown, .5, visiblePart.relative)]);
      }
      assert.deepEqual(contrast.filter(([, ratio]) => ratio < 4.5), [], 'Custom surface text must keep a 4.5:1 ratio');
      console.log('PASS: LG TV colour pickers, pending bar, readable custom and light colours, English and Arabic at 80/100/150%.');
    }
    const radioPlaybackOnly = process.argv.includes('--radio-playback');
    async function checkRadioPlayback(lang, size, hasInput = true) {
      const inputSource = hasInput ? await page.locator('#input-video source').getAttribute('src') : null;
      await page.locator('[data-action=section][data-value=radio]').click();
      const playback = page.getByRole('switch', {name:lang === 'ar' ? 'الإذاعة' : 'Radio', exact:true});
      await page.locator('[data-ui="radio.station"]').focus(); await page.keyboard.press('ArrowDown');
      async function expectPlayback(checked) {
        assert.equal(await page.locator('.settings-nav [data-value=radio].selected').count(), 1, 'Radio Settings stays open');
        assert.equal(await playback.getAttribute('aria-checked'), String(checked));
        assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'radio.playback');
      }
      await expectPlayback(false);
      await fits('[data-ui="radio.playback"]');
      const radioStatus = page.locator('[data-radio-status]');
      for (const [surface, outcome] of [
        ['settings', 'stop'], ['settings', 'error'], ['settings', 'ended'],
        ['radio', 'stop'], ['radio', 'error'], ['radio', 'ended']
      ]) {
        await page.keyboard.press('Enter');
        await page.waitForFunction(() => {
          const media = JSON.parse(localStorage.getItem('fixture')).media;
          return media?.kind === 'radio' && media.event === 'playing';
        });
        const audio = page.locator('audio[src]');
        await expectPlayback(true);
        if (surface === 'radio') {
          await page.locator('[data-action=settings-back]').click();
          await page.locator('.home-quick [data-action=radio]').click();
          assert.equal(await radioStatus.textContent(), lang === 'ar' ? 'جارٍ التشغيل' : 'Playing');
        }
        if (outcome === 'stop') {
          if (capture && hasInput && [80,100,150].includes(size)) await page.screenshot({path:path.join(shots,'browser-radio-playback-' + lang + '-' + size + '.png')});
          if (surface === 'radio') await page.locator('[data-action=radio-stop]').focus();
          await page.keyboard.press('Enter');
        } else {
          await audio.evaluate((el, event) => {
            if (event === 'error') Object.defineProperty(el, 'error', {value:{code:4}});
            el.dispatchEvent(new Event(event));
          }, outcome);
        }
        if (hasInput) {
          await inputRestored();
          assert.equal(await page.locator('#input-video source').getAttribute('src'), inputSource);
        } else {
          await page.clock.runFor(650);
          assert.equal(await audio.count(), 0);
          assert.equal(await page.locator('#input-video source').count(), 0);
        }
        if (surface === 'radio') {
          assert.equal(await radioStatus.isVisible(), true, 'Radio stays open after ' + outcome);
          assert.equal(await radioStatus.textContent(), lang === 'ar' ? 'متوقفة' : 'Stopped',
            'Radio shows Stopped after ' + outcome);
          assert.equal(await page.locator('[data-radio-toggle] button').getAttribute('data-action'), 'radio-play', 'one button plays and stops');
          assert.equal(await page.locator('[data-action=radio-stop]').count(), 0);
          if (outcome === 'stop') assert.equal(await page.locator(':focus').getAttribute('data-action'), 'radio-play', 'the button keeps focus');
          await page.keyboard.press('Escape');
          await page.locator('.home-quick [data-action=settings]').click();
          await page.locator('[data-action=section][data-value=radio]').click();
          await playback.focus();
        }
        await expectPlayback(false);
      }
    }
    const formatsOnly = process.argv.includes('--system-formats');
    async function checkSystemFormats(lang, uiScale) {
      const other = lang === 'ar' ? 'en' : 'ar';
      const locale = language => language === 'ar' ? 'ar_EG' : 'en-GB';
      const stored = () => page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs);
      const tvSettings = async (language, clock, formatLocale, expected, legacy = false) => {
        await page.evaluate(({ui, clock, formatLocale, legacy}) => {
          if (legacy) window.Intl = undefined;
          sessionStorage.setItem('system-format-fixture', JSON.stringify({locales:{UI:ui,FMT:formatLocale}, clock}));
          window.systemFormatReports = [];
          if (window.systemFormatBridge) window.publishSystemFormats();
          else document.dispatchEvent(new Event('webOSLocaleChange'));
        }, {ui:locale(language),clock,formatLocale,legacy});
        await page.waitForFunction(({language,clock}) =>
          window.systemFormatReports.some(report => report.language === language && report.clock === clock), {language,clock:expected});
      };
      const display = () => page.locator('.settings-nav [data-value=display]').click();
      const homeClock = page.locator('.home-clock [data-clock]');
      const markers = / (AM|PM|ص|م)$/;
      const assertClock = async hour12 => assert.equal(markers.test((await homeClock.textContent()).trim()), hour12);
      const queueLocale = async (language, clock) => {
        await page.evaluate(({ui, clock}) => {
          window.deferSystemFormat = true;
          window.systemFormatReports = [];
          sessionStorage.setItem('system-format-fixture', JSON.stringify({locales:{UI:ui,FMT:ui},clock}));
          window.publishSystemFormats();
        }, {ui:locale(language),clock});
        await page.waitForFunction(() => window.systemFormatReplies?.length === 1);
      };
      await tvSettings(other, '24', 'en-US', '24');
      assert.equal(await page.locator('html').getAttribute('lang'), lang, 'explicit language takes priority over the native locale');
      await display();
      assert.deepEqual(JSON.parse(await page.locator('[data-ui="display.language"]').getAttribute('data-ui-values')), ['system','ar','en']);
      assert.deepEqual(JSON.parse(await page.locator('[data-ui="display.clock"]').getAttribute('data-ui-values')), ['system','12','24']);
      await selectInlineChoice('language', 'system');
      assert.equal(await page.locator('html').getAttribute('lang'), other);
      assert.equal(await page.locator('html').getAttribute('dir'), other === 'ar' ? 'rtl' : 'ltr');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'display.language');
      await page.keyboard.press('Escape');
      await page.keyboard.press(other === 'ar' ? 'ArrowLeft' : 'ArrowRight');
      assert.equal(await page.locator(':focus').evaluate(el => !!el.closest('.settings-rows')), true);
      for (let i = 0; i < 3 && await page.locator(':focus').getAttribute('data-ui') !== 'display.language'; i++)
        await page.keyboard.press('ArrowUp');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'display.language');
      await page.keyboard.press('ArrowDown');
      await page.keyboard.press('ArrowDown');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'display.clock');
      await selectInlineChoice('clock', 'system');
      await fits('[data-ui="display.language"] .segments, [data-ui="display.clock"] .segments');
      if (capture) await page.screenshot({path:path.join(shots, 'browser-system-formats-' + other + '-' + uiScale + '.png')});
      await page.locator('[data-ui="display.quick-labels"]').click();
      assert.equal((await stored()).lang, 'system');
      assert.equal((await stored()).clock, 'system');
      await page.locator('[data-action=settings-back]').click();
      await assertClock(false);
      await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
      await page.locator('[data-action=home]').click();
      assert.equal(await page.locator('html').getAttribute('lang'), other);
      await assertClock(false);
      await page.evaluate(() => {
        const info = JSON.parse(sessionStorage.getItem('system-format-fixture'));
        info.clock = '12';
        sessionStorage.setItem('system-format-fixture', JSON.stringify(info));
        window.systemFormatReports = [];
        window.publishSystemFormats();
      });
      await page.waitForFunction(() => window.systemFormatReports.some(report => report.view === 'home' && report.clock === '12'));
      await assertClock(true);
      const report = await page.evaluate(() => window.systemFormatReports.at(-1));
      const snapshot = require('./build/service/companion-settings').snapshot({prefs:await stored()}, report);
      assert.equal(snapshot.values['display.clock'], 'system');
      assert.equal(snapshot.values['display.language'], 'system');
      assert.equal(snapshot.systemClock, '12');
      assert.equal(snapshot.systemLanguage, other);
      assert.equal((await stored()).clock, 'system');
      await queueLocale(lang, '12');
      await page.evaluate(() => {
        window.oldSystemFormatCallback = window.systemFormatBridge.onservicecallback;
        Object.defineProperty(document, 'hidden', {configurable:true,value:true});
        document.dispatchEvent(new Event('visibilitychange'));
        window.systemFormatReplies.shift()();
      });
      assert.equal(await page.evaluate(() => window.systemFormatBridge === null), true, 'hiding cancels the OS subscription');
      assert.deepEqual(await page.evaluate(() => window.systemFormatReports), [{language:other,clock:'12',view:'hidden'}],
        'a pending locale reply preserves the last hidden service report');
      await page.evaluate(() => {
        window.deferSystemFormat = false;
        Object.defineProperty(document, 'hidden', {configurable:true,value:false});
        document.dispatchEvent(new Event('visibilitychange'));
      });
      await page.waitForFunction(language => window.systemFormatReports.some(report => report.view === 'home' &&
        report.language === language && report.clock === '12'), lang);
      await page.evaluate(() => {
        window.oldSystemFormatCallback(JSON.stringify({returnValue:true,settings:{localeInfo:{clock:'24'}}}));
      });
      assert.equal(await page.locator('html').getAttribute('lang'), lang);
      assert.equal(await page.locator('html').getAttribute('dir'), lang === 'ar' ? 'rtl' : 'ltr');
      await assertClock(true);
      await page.evaluate(() => {
        const state = JSON.parse(localStorage.getItem('fixture'));
        state.pendingAlert = {id:'system-formats:adhan:' + Date.now(), mode:'adhan', prayer:0, test:true};
        localStorage.setItem('fixture', JSON.stringify(state));
        document.dispatchEvent(new CustomEvent('webOSRelaunch', {detail:{alertId:state.pendingAlert.id}}));
      });
      const dismiss = page.locator('#overlay [data-action=dismiss-alert]');
      await dismiss.waitFor({state:'visible'});
      await queueLocale(other, '24');
      await page.evaluate(() => { window.deferSystemFormat = false; window.systemFormatReplies.shift()(); });
      assert.equal(await page.locator('html').getAttribute('lang'), lang, 'a locale reply leaves the active alert in its original layout');
      assert.equal(await dismiss.evaluate(el => document.activeElement === el), true, 'the active alert keeps remote focus');
      await page.keyboard.press('Escape');
      await dismiss.waitFor({state:'detached'});
      assert.equal(await page.locator('html').getAttribute('lang'), other, 'dismissal applies the pending locale');
      await assertClock(false);
      await page.evaluate(() => {
        const state = JSON.parse(localStorage.getItem('fixture'));
        delete state.pendingAlert;
        localStorage.setItem('fixture', JSON.stringify(state));
      });
      if (uiScale === 100) {
        const day = page.locator('.home-quick [data-action=prayer-day]');
        const details = page.locator('.day-details');
        const room = details.locator('[data-ui="prayer.facing"]');
        await day.click();
        assert.equal(await details.evaluate(el => el.style[document.documentElement.dir === 'rtl' ? 'left' : 'right']), '96px');
        await room.click();
        await page.keyboard.press('ArrowRight');
        await scheduledAlert('adhan');
        await queueLocale(lang, '12');
        await page.evaluate(() => { window.deferSystemFormat = false; window.systemFormatReplies.shift()(); });
        assert.equal(await page.locator('html').getAttribute('lang'), other, 'Room direction keeps the active alert layout');
        await page.keyboard.press('Escape');
        await dismiss.waitFor({state:'detached'});
        assert.equal(await page.locator('html').getAttribute('lang'), lang);
        assert.ok((await page.locator('.room-value').textContent()).startsWith(lang === 'ar' ? '\u0665' : '5'));
        assert.equal(await page.locator(':focus').getAttribute('data-action'), 'room-confirm');
        assert.equal((await stored()).facing, -1, 'Changing the TV locale leaves the room bearing unsaved');
        await page.keyboard.press('Escape');
        assert.equal(await room.evaluate(el => el === document.activeElement), true);
        assert.equal(await details.evaluate(el => el.style[document.documentElement.dir === 'rtl' ? 'left' : 'right']), '96px');
        await page.keyboard.press('Escape');
      }
      await tvSettings(lang, 'locale', 'en-US', '12');
      assert.equal(await page.locator('html').getAttribute('lang'), lang);
      await assertClock(true);
      await page.evaluate(() => {
        Object.defineProperty(navigator, 'language', {configurable:true, value:'en-GB'});
      });
      await tvSettings(lang, 'locale', 'zz-ZZ', '24');
      assert.equal(await page.locator('html').getAttribute('lang'), lang, 'the browser clock fallback preserves the TV language');
      await assertClock(false);
      await tvSettings(other, '24', 'en-GB', '24', true);
      await assertClock(false);
      await tvSettings(other, 'locale', 'en-GB', '12', true);
      await assertClock(true);
      await page.locator('.home-quick [data-action=settings]').click();
      await display();
      assert.equal(await page.locator('[data-ui="display.clock"] .segment.selected').textContent(),
        strings.tvClockFallback[other]);
      await fits('[data-ui="display.clock"] .segments');
      await selectInlineChoice('language', lang);
      await selectInlineChoice('clock', '24');
      assert.equal((await stored()).lang, lang);
      assert.equal((await stored()).clock, '24');
      await page.locator('[data-action=settings-back]').click();
      await assertClock(false);
      assert.equal(await page.evaluate(() => {
        if (!window.systemFormatBridge) throw Error('Missing resumed settings subscription');
        window.dispatchEvent(new Event('pagehide'));
        sessionStorage.removeItem('system-format-fixture');
        return window.systemFormatBridge === null;
      }), true, 'page teardown cancels the OS subscription');
    }
    const appearanceControlsOnly = process.argv.includes('--appearance-controls');
    const focusMotionOnly = process.argv.includes('--focus-motion');
    async function checkFocusMotion(lang, size) {
      const appearance = () => page.locator('.settings-nav [data-value=appearance]').click();
      const goHome = () => page.locator('[data-action=settings-back]').click();
      const settings = () => page.locator('.home-quick [data-action=settings]').click();
      const light = page.locator('.home-focus-light');
      const focus = page.locator('[data-ui="appearance.focus-lighting"]');
      const motion = page.locator('[data-ui="appearance.reduce-motion"]');
      const next = lang === 'ar' ? 'ArrowLeft' : 'ArrowRight';
      const shortcut = id => page.locator('.home-apps [data-value="' + id + '"]');
      const toggle = async row => { await row.focus(); await page.keyboard.press('Enter'); };
      const prefs = () => page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs);
      const rgb = color => color.match(/\d+/g).slice(0, 3).map(Number);
      const alpha = color => Number(color.match(/[\d.]+/g)[3] ?? 1);
      const color = () => light.evaluate(el => getComputedStyle(el).backgroundColor);
      const settled = () => page.waitForFunction(() => {
        const light = document.querySelector('.home-focus-light');
        if (!light) return false;
        const target = light.style.backgroundColor === 'transparent' ? 'rgba(0, 0, 0, 0)' : light.style.backgroundColor;
        return getComputedStyle(light).backgroundColor === target;
      });
      async function checkFade(move, peak, target, description) {
        await light.evaluate(el => {
          el.midFadeColor = '';
          el.addEventListener('transitionrun', () => {
            const transition = el.getAnimations().find(animation => animation.transitionProperty === 'background-color');
            transition.pause();
            transition.currentTime = 140;
            el.midFadeColor = getComputedStyle(el).backgroundColor;
          }, {once:true});
        });
        await move();
        await page.waitForFunction(() => document.querySelector('.home-focus-light')?.midFadeColor, undefined, {timeout:2000});
        const midpoint = alpha(await light.evaluate(el => el.midFadeColor));
        assert.ok(midpoint > 0 && midpoint < peak, description + ' renders partial alpha during the transition');
        assert.equal(await light.evaluate(el => getComputedStyle(el).visibility), 'visible', description + ' keeps the transition visible');
        await light.evaluate(el => el.getAnimations().forEach(animation => animation.finish()));
        await settled();
        assert.equal(alpha(await color()), target, description + ' reaches its target alpha');
      }
      await appearance();
      assert.equal(await focus.getAttribute('aria-checked'), 'false');
      assert.equal(await motion.getAttribute('aria-checked'), 'false');
      await fits('[data-ui="appearance.focus-lighting"], [data-ui="appearance.reduce-motion"]');
      await goHome(); await shortcut('netflix').focus();
      assert.equal(await light.count(), 0, 'focus lighting starts off');
      await settings(); await appearance(); await toggle(focus);
      assert.equal((await prefs()).focusLighting, true);
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'appearance.focus-lighting');
      await goHome(); await shortcut('netflix').focus(); await settled();
      assert.equal(await light.evaluate(el => getComputedStyle(el).visibility), 'visible');
      assert.deepEqual(rgb(await light.evaluate(el => getComputedStyle(el).backgroundColor)), [229, 9, 20]);
      assert.equal(await light.evaluate(el => getComputedStyle(el).transitionDuration), '0.28s');
      assert.match(await light.evaluate(el => getComputedStyle(el).maskImage), lang === 'ar' ? /at 25% 50%/ : /at 75% 50%/);
      await page.keyboard.press(next); await settled();
      assert.equal(await page.locator(':focus').getAttribute('data-value'), 'amazon.global');
      assert.deepEqual(rgb(await color()), [0, 168, 225]);
      const peak = alpha(await color());
      await checkFade(() => page.keyboard.press('ArrowUp'), peak, 0, 'D-pad leaving an app');
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'tv-settings');
      await checkFade(() => page.keyboard.press('ArrowDown'), peak, peak, 'D-pad returning to the app');
      assert.equal(await page.locator(':focus').getAttribute('data-value'), 'amazon.global');
      if (capture) await page.screenshot({path:path.join(shots, 'browser-focus-lighting-' + lang + '-' + size + '.png')});
      await checkFade(() => page.locator('.home-clock .clock').click(), peak, 0, 'Pointer clicking non-focusable Home content');
      assert.equal(await shortcut('amazon.global').evaluate(el => el === document.activeElement), false);
      const browserTile = shortcut('com.webos.app.browser');
      await browserTile.focus(); await settled();
      assert.deepEqual(rgb(await light.evaluate(el => getComputedStyle(el).backgroundColor)),
        rgb(await browserTile.evaluate(el => getComputedStyle(el).backgroundColor)), 'a shortcut without artwork uses theme gold');
      await page.locator('.home-quick [data-action=settings]').focus();
      await settled();
      assert.equal(alpha(await color()), 0, 'non-app focus clears the wash');
      await settings(); await appearance(); await toggle(motion);
      assert.equal((await prefs()).reduceMotion, true);
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'appearance.reduce-motion');
      assert.equal(await light.count(), 0, 'Settings has no Home wash');
      await goHome(); await shortcut('netflix').focus();
      await page.keyboard.press(next);
      assert.equal(await light.evaluate(el => getComputedStyle(el).transitionDuration), '0s');
      assert.deepEqual(rgb(await color()), [0, 168, 225]);
      await page.keyboard.press('ArrowUp');
      assert.equal(alpha(await color()), 0, 'Reduce motion clears the wash immediately');
      assert.equal(await light.evaluate(el => el.getAnimations().length), 0);
      await page.keyboard.press('ArrowDown');
      assert.equal(alpha(await color()), peak, 'Reduce motion restores the wash immediately');
      assert.equal(await light.evaluate(el => el.getAnimations().length), 0);
      assert.ok(await shortcut('amazon.global').evaluate(el => el === document.activeElement && parseFloat(getComputedStyle(el).outlineWidth) > 0),
        'Reduce motion leaves the static focus ring');
      await page.locator('.home-links [data-action=apps]').click();
      assert.equal(await light.count(), 0, 'All apps has no Home wash');
      await page.keyboard.press('Escape');
      await settings(); await appearance(); await toggle(focus);
      await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
      await page.locator('[data-action=home]').click();
      assert.equal((await prefs()).reduceMotion, true);
      assert.equal((await prefs()).focusLighting, false);
      assert.equal(await light.count(), 0, 'turning off focus lighting survives reload');
    }
    async function checkAppearanceControls(lang) {
      const stored = () => page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs);
      const display = () => page.locator('.settings-nav [data-value=appearance]').click();
      const row = name => page.locator('[data-ui="appearance.' + name + '"]');
      const goHome = () => page.locator('[data-action=settings-back]').click();
      const settings = () => page.locator('.home-quick [data-action=settings]').click();
      const sheet = () => page.locator('#theme-style').getAttribute('href');
      const pattern = () => page.locator('#stage').getAttribute('data-pattern');
      const end = lang === 'ar' ? 'ArrowLeft' : 'ArrowRight';
      const start = lang === 'ar' ? 'ArrowRight' : 'ArrowLeft';
      const theme = await sheet(), background = await pattern(), initial = await stored();
      await page.evaluate(() => {
        const now = Date.now.bind(Date);
        window.appearanceTimeOffset = 0;
        Date.now = () => now() + window.appearanceTimeOffset;
      });
      await display();
      assert.equal(initial.lighting, -1);
      const preview = page.locator('.page-landscape');
      const previewLight = page.locator('[data-ui="appearance.presets"] .current svg > rect[width="1920"][height="1080"]');
      const image = locator => locator.evaluate(el => getComputedStyle(el).backgroundImage);
      const initialPaint = await image(preview);
      if (initial.background === 'theme') assert.equal(await previewLight.getAttribute('fill-opacity'), '0');
      await fits('[data-ui="appearance.lighting"], [data-ui="appearance.cycle"]');
      await row('lighting').focus(); await page.keyboard.press(end);
      assert.equal((await stored()).lighting, 36);
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'appearance.lighting');
      if (initial.background === 'theme') assert.ok(Number(await previewLight.getAttribute('fill-opacity')) > 0);
      else assert.notEqual(await image(preview), initialPaint, 'changing Ambient lighting repaints Halo on the page');
      const editedPaint = await image(preview);
      assert.deepEqual(JSON.parse(await row('cycle').getAttribute('data-ui-values')), ['0','15','30']);
      await row('cycle').focus(); await page.keyboard.press(end);
      assert.equal((await stored()).appearanceCycle, 15);
      await page.keyboard.press(end); await page.keyboard.press(end);
      assert.equal((await stored()).appearanceCycle, 30);
      await page.keyboard.press(start);
      assert.equal((await stored()).appearanceCycle, 15);
      await row('focus-lighting').focus(); await page.keyboard.press('Enter');
      if(capture) await page.screenshot({path:path.join(shots,'browser-appearance-lighting-' + lang + '-' + initial.uiScale + '.png')});
      await goHome();
      const ambient = page.locator('.home-ambient');
      if (initial.background === 'theme') assert.ok(await ambient.evaluate(el => Number(getComputedStyle(el).opacity) > 0));
      else {
        assert.equal(await image(page.locator('.home')), editedPaint);
        assert.equal(await ambient.count(), 0, 'Halo receives its light only from the artwork');
      }
      await settings(); await display();
      const shownTheme = () => page.locator('[data-ui="appearance.presets"] .current').getAttribute('data-card');
      const beforeDraft = await shownTheme();
      await page.locator('[data-ui="appearance.presets"]').focus(); await page.keyboard.press(end);
      assert.notEqual(await shownTheme(), beforeDraft);
      assert.notEqual(await page.locator('#custom-theme-style').textContent(), '', 'the tried theme recolours the whole page');
      const modes = [...appearance.proceduralBackgrounds.map(id => id === 'solid' ? 'plain' : id), ...appearance.patterns, ...appearance.scenes];
      async function nextRotation(draw) {
        await page.evaluate(draw => {
          Math.random = () => draw;
          window.appearanceTimeOffset += 16 * 60000;
        }, draw);
      }
      const first = initial.background === 'theme' ? 'miqat_quiet' : 'lattice';
      await nextRotation(initial.background === 'theme' ? 0.957 : 0);
      await page.clock.runFor(1100);
      assert.equal(await sheet(), theme, 'a draft and its stylesheet stay unchanged when the deadline passes in Settings');
      assert.equal((await stored()).theme, initial.theme);
      await goHome();
      await page.waitForFunction(previous => document.querySelector('#theme-style').getAttribute('href') !== previous, theme);
      assert.equal(await pattern(), first, 'the random draw excludes the artwork displayed by the saved background');
      const fallbackTile = page.locator('.home-apps [data-value="com.webos.app.browser"]');
      const temporaryTheme = (await sheet()).replace(/^theme-|\.css$/g, '');
      const [accent, savedAccent] = await page.evaluate(([temporary, saved]) =>
        [temporary, saved].map(id => window.MiqatData.palettes[id]['gold-400']), [temporaryTheme, initial.theme]);
      assert.notEqual(accent, savedAccent, 'the rotation fixture presents a different theme accent');
      await fallbackTile.focus();
      await page.waitForFunction(accent => {
        const light = document.querySelector('.home-focus-light');
        const rgb = [1, 3, 5].map(index => parseInt(accent.slice(index, index + 2), 16));
        return light && getComputedStyle(light).backgroundColor.startsWith('rgba(' + rgb.join(', ') + ',');
      }, accent);
      await page.locator('.home-quick [data-action=settings]').focus();
      for (const target of appearance.proceduralBackgrounds.map(id => id === 'solid' ? 'plain' : id)) {
        const previous = await pattern();
        if (target !== previous) {
          const candidates = modes.filter(id => id !== previous);
          await nextRotation((candidates.indexOf(target) + 0.5) / candidates.length);
          await page.waitForFunction(id => document.querySelector('#stage').getAttribute('data-pattern') === id, target);
        }
        const paint = await page.locator('.home').evaluate(el => getComputedStyle(el).backgroundImage);
        if (target === 'plain') assert.equal(paint, 'none');
        else assert.match(paint, /data:image\/svg\+xml,/);
        if (target === 'daylight') {
          const shownTheme = (await sheet()).replace(/^theme-|\.css$/g, '');
          assert.equal(await page.locator('.home').getAttribute('data-daylight-theme'), shownTheme === 'style' ? 'mihrab' : shownTheme);
        }
      }
      if (capture) await page.screenshot({path:path.join(shots,'browser-rotated-background-' + lang + '-' + initial.uiScale + '.png')});
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'settings');
      assert.equal((await stored()).theme, initial.theme);
      assert.equal((await stored()).background, initial.background);
      await settings(); await display();
      assert.equal(await shownTheme(), beforeDraft, 'leaving discarded the unapplied draft');
      await row('cycle').focus(); await page.keyboard.press(start);
      assert.equal((await stored()).appearanceCycle, 0);
      const ground = () => page.locator('.settings-rows').evaluate(el => getComputedStyle(el).backgroundColor);
      const dark = await ground();
      await row('mode').focus(); await page.keyboard.press(end);
      assert.equal((await stored()).mode, 'light', 'Light saves at once');
      assert.notEqual(await ground(), dark, 'Settings turns light at once');
      await page.locator('.settings-nav [data-value=display]').click(); await page.locator('[data-action=clock-view]').click();
      assert.equal(await page.locator('#stage').getAttribute('data-light'), 'false', 'the clock stays dark');
      await page.keyboard.press('Escape'); await inputRestored(); await page.keyboard.press('Enter');
      assert.equal(await page.locator('#stage').getAttribute('data-light'), 'true');
      await page.locator('[data-action=settings]').click(); await page.locator('.settings-nav [data-value=tests]').click(); await page.locator('[data-action=test-adhan]').click();
      await page.locator('.adhan-overlay').waitFor();
      assert.equal(await page.locator('#stage').getAttribute('data-light'), 'false', 'the Adhan screen stays dark');
      await page.keyboard.press('Escape'); await inputRestored();
      assert.equal(await page.locator('#stage').getAttribute('data-light'), 'true', 'the page returns to light after the Adhan');
      await display(); await row('mode').focus(); await page.keyboard.press(start);
      assert.equal((await stored()).mode, 'dark'); assert.equal(await ground(), dark);
      await goHome();
      assert.equal(await sheet(), theme);
      assert.equal(await pattern(), background);
    }
    const aboutUpdatesOnly = process.argv.includes('--about-updates');
    async function checkAboutUpdates(lang) {
      const opener = page.locator('[data-ui="about.check-updates"]');
      const status = page.locator('.about-update-status');
      const back = page.locator('[data-action=about-text-back]');
      const count = () => page.evaluate(() => window.updateCalls.length);
      const reply = result => page.evaluate(result => window.updateReplies.shift()(result), result);
      const text = key => strings[key][lang];
      assert.equal(await opener.textContent(), text('aboutCheckUpdates'));
      assert.equal(await count(), 0, 'entering About and its text pages made no update request');
      await page.keyboard.press(lang === 'ar' ? 'ArrowLeft' : 'ArrowRight');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'about.check-updates');
      assert.equal(await count(), 0, 'focus made no update request');
      await fits('[data-ui="about.check-updates"]');
      const settings = await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs);
      for (const [result, label, route] of [
        [{returnValue: true, available: false, version: appVersion}, 'aboutNoUpdate', false],
        [{returnValue: true, available: true, version: '1.20.3'}, 'aboutNewUpdate', true],
        [{returnValue: false}, 'aboutUpdateFailed', true],
      ]) {
        await page.keyboard.press('Enter');
        assert.equal(await status.textContent(), text('aboutCheckingUpdates'));
        assert.equal(await back.evaluate(el => el === document.activeElement), true);
        await reply(result);
        assert.equal(await status.locator('p').first().textContent(), text(label) + (result.available ? ' · ' + result.version : ''));
        assert.equal(await status.getAttribute('role'), 'status');
        if (result.available) assert.equal(await status.locator('strong').getAttribute('dir'), 'ltr');
        if (route) assert.match(await status.locator('p').nth(1).textContent(), lang === 'ar' ? /على هاتف ميقات/ : /On Miqat Phone/);
        else assert.equal(await status.locator('p').count(), 1);
        assert.ok(await status.evaluate(el => {
          const box = el.getBoundingClientRect();
          return box.top >= 0 && box.bottom <= 1080 && box.left >= 0 && box.right <= 1920 && el.scrollHeight <= el.clientHeight;
        }), 'localized update result fits at the chosen interface size');
        await page.keyboard.press('Escape');
        assert.equal(await opener.evaluate(el => el === document.activeElement), true);
      }
      await page.keyboard.press('Enter'); await page.keyboard.press('Escape');
      await page.keyboard.press('Enter');
      assert.equal(await count(), 4, 're-entering an outstanding check reused the same request');
      await page.keyboard.press('Escape');
      await reply({returnValue: true, available: true, version: '1.20.3'});
      assert.equal(await status.count(), 0, 'a late result kept About open');
      assert.equal(await opener.evaluate(el => el === document.activeElement), true);
      assert.deepEqual(await page.evaluate(() => window.updateCalls), [{},{},{},{}], 'metadata request sent no settings or address');
      assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs), settings);
    }
    async function chooseBackground(id, lang) {
      const choice = page.locator('[data-ui="appearance.background"]');
      const card = choice.locator('.carousel-card.current');
      const values = JSON.parse(await choice.getAttribute('data-ui-values'));
      const selected = await card.getAttribute('data-card');
      const delta = values.indexOf(id) - values.indexOf(selected === 'plain' ? 'solid' : selected);
      assert.ok(values.includes(id), 'background choice exists: ' + id);
      const key = (delta > 0) === (lang === 'ar') ? 'ArrowLeft' : 'ArrowRight';
      await choice.focus();
      for (let i = 0; i < Math.abs(delta); i++) await page.keyboard.press(key);
      assert.equal(await card.getAttribute('data-card'), id === 'solid' ? 'plain' : id);
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'appearance.background');
      return choice;
    }
    if (process.argv.includes('--backgrounds')) {
      const order = ['theme', ...appearance.proceduralBackgrounds, ...appearance.patterns, ...appearance.scenes];
      const labels = require('../../shared/data/strings.json').backgroundNames;
      const values = [appearance.defaultBackground, ...order.filter(id => id !== appearance.defaultBackground)];
      const saved = () => page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs);
      const preview = page.locator('.page-landscape');
      const home = page.locator('.home');
      const customize = async () => {
        await page.locator('.home-quick [data-action=settings]').click();
        await page.locator('.settings-nav [data-value=appearance]').click();
        await page.locator('[data-action=appearance-customize]').click();
      };
      const artwork = locator => locator.evaluate(async el => {
        const css = getComputedStyle(el).backgroundImage;
        const uri = /^url\("(data:image\/svg\+xml,.*)"\)$/.exec(css)[1];
        const image = new Image(); image.src = uri; await image.decode();
        const svg = decodeURIComponent(uri.slice('data:image/svg+xml,'.length));
        const doc = new DOMParser().parseFromString(svg, 'image/svg+xml');
        const canvas = document.createElement('canvas'); canvas.width = 480; canvas.height = 270;
        const context = canvas.getContext('2d'); context.drawImage(image, 0, 0, 480, 270);
        const pixels = context.getImageData(0, 0, 480, 270).data;
        const hasDetail = pixels.some((channel, index) => index % 4 !== 3 && channel !== pixels[index % 4]);
        return {svg, hasDetail, ridge: !!doc.querySelector('path[d^="M0 234"]'),
          polygons: doc.querySelectorAll('polygon').length, dunes: doc.querySelectorAll('path[d*="V270 H0Z"]').length,
          halo: !!doc.querySelector('ellipse[cx="380"]'), stars: doc.querySelectorAll('circle').length,
          tile: doc.querySelector('pattern path')?.getAttribute('d'), glow: Number(doc.querySelector('#glow stop')?.getAttribute('stop-opacity'))};
      });
      for (const lang of ['ar', 'en']) for (const uiScale of [80, 100, 150]) {
        await page.clock.setFixedTime(new Date(2026, 11, 4, 0));
        const lighting = uiScale === 80 ? 0 : uiScale === 100 ? 100 : -1;
        await page.evaluate(prefs => localStorage.setItem('fixture', JSON.stringify({prefs:window.Miqat.prefs(prefs),input:'HDMI_1'})), {lang,uiScale,lighting,theme:'ember',background:'plain'});
        await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
        await page.locator('[data-action=home]').click();
        assert.equal(await home.evaluate(el => getComputedStyle(el).backgroundImage), 'none', 'a saved plain background stays solid even when its preset now has dunes');
        await customize();
        const artByMode = {};
        for (const id of ['theme', ...appearance.proceduralBackgrounds.filter(id => id !== 'solid')]) {
          const before = await saved();
          const choice = await chooseBackground(id, lang);
          assert.deepEqual(JSON.parse(await choice.getAttribute('data-ui-values')), values);
          assert.equal(await choice.locator('.current > span').last().textContent(), '✓ ' + labels[lang][order.indexOf(id)]);
          if (id === 'theme' || id === 'night_sky') await fits('[data-ui="appearance.background"]');
          assert.equal(await preview.locator('pattern, image').count(), 0);
          assert.equal(await preview.evaluate(el => getComputedStyle(el).backgroundSize), '100% 100%');
          const art = await artwork(preview);
          assert.ok(art.hasDetail, id + ' decodes and paints visible detail');
          assert.equal((await artwork(choice.locator('.current .carousel-art'))).svg, art.svg);
          assert.deepEqual(await saved(), before, 'previewing leaves all saved preferences intact');
          artByMode[id] = art;
          if (capture && id === 'night_sky')
            await page.screenshot({path:path.join(shots, 'browser-background-' + lang + '-' + uiScale + '.png')});
          // The saved background needs no Apply.
          if (id === (before.background === 'plain' ? 'solid' : before.background)) continue;
          await page.keyboard.press('Enter');
          assert.equal(await page.locator(':focus').getAttribute('data-action'), 'appearance-apply', 'OK on a background moves to Apply');
          await page.keyboard.press('Enter');
          assert.equal((await saved()).background, id);
          await page.keyboard.press('Escape');
          if (!(await home.isVisible())) await page.keyboard.press('Escape');
          assert.equal((await artwork(home)).svg, art.svg, id + ' applies the same artwork on Home');
          if (id === 'theme') {
            assert.equal(await page.locator('#stage').getAttribute('data-pattern'), 'dunes');
            await customize();
            await page.locator('[data-ui="appearance.theme"]').focus();
            await page.keyboard.press(lang === 'ar' ? 'ArrowLeft' : 'ArrowRight');
            assert.equal(await page.locator('[data-ui="appearance.background"] .current').getAttribute('data-card'), 'dunes', 'editing the theme retains the resolved background in its draft');
            for (let i = 0; i < 3; i++) await page.keyboard.press('Escape');
            assert.equal((await saved()).theme, 'ember');
            assert.equal((await saved()).background, 'theme');
            assert.equal((await artwork(home)).svg, art.svg, 'Back discards the draft');
          }
          if (id === 'daylight') {
            await page.clock.setFixedTime(new Date(2026, 11, 4, 12));
            await page.waitForFunction(mark => document.querySelector('.home').getAttribute('data-daylight-minute') !== mark,
              String(Math.floor(+new Date(2026, 11, 4, 0) / 60000)));
            const noon = await artwork(home);
            if (lighting === -1) assert.ok(noon.glow > art.glow, 'Daylight becomes brighter at noon on the TV clock');
            else {
              assert.equal(art.glow, lighting / 100 * 0.15 * 0.45, 'the midnight scene uses the saved Ambient light');
              assert.equal(noon.glow, lighting / 100 * 0.45, 'the minute refresh keeps the saved Ambient light');
            }
            assert.equal((await saved()).background, 'daylight', 'clock updates do not write preferences');
          }
          if (id !== 'night_sky') await customize();
        }
        assert.equal(artByMode.lattice.tile, tileDesign.path);
        assert.ok(artByMode.panorama.ridge && artByMode.daylight.ridge);
        assert.equal(artByMode.mountains.polygons, 3);
        assert.equal(artByMode.dunes.dunes, 3);
        assert.equal(artByMode.theme.svg, artByMode.dunes.svg);
        assert.equal(artByMode.halo.halo, true);
        assert.equal(artByMode.night_sky.stars, 28);
        await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
        await page.locator('[data-action=home]').click();
        assert.equal((await artwork(home)).svg, artByMode.night_sky.svg, 'saved generated artwork survives reload');
      }
      assert.deepEqual(errors, []);
      console.log('PASS: all eight LG background choices, shared artwork, clock effects, remote preview/Apply/Back and persistence in Arabic and English at 80%, 100% and 150%.');
      return;
    }
    const dismissAlert = page.locator('#overlay [data-action=dismiss-alert]');
    const screen = page.locator('#screen');
    async function scheduledAlert(mode) {
      await page.evaluate(mode => {
        const state = JSON.parse(localStorage.getItem('fixture'));
        state.pendingAlert = {id: 'editor-alert:' + mode + ':' + Date.now(), mode, prayer: 0};
        localStorage.setItem('fixture', JSON.stringify(state));
        document.dispatchEvent(new CustomEvent('webOSRelaunch', {detail: {alertId: state.pendingAlert.id}}));
      }, mode);
      await page.locator('#overlay.' + mode + '-overlay').waitFor();
      await dismissAlert.waitFor();
      assert.equal(await dismissAlert.evaluate(el => el === document.activeElement), true);
      await page.evaluate(() => {
        const state = JSON.parse(localStorage.getItem('fixture'));
        delete state.pendingAlert;
        localStorage.setItem('fixture', JSON.stringify(state));
      });
    }
    async function finishAdhanAfterBanner(leave) {
      await page.evaluate(() => { window.mediaCalls.length = 0; });
      await scheduledAlert('adhan');
      await page.waitForFunction(() => window.mediaCalls.some(call => call.tag === 'AUDIO' && call.op === 'play'));
      const audio = await page.locator('audio').elementHandle();
      const volume = await page.evaluate(() => window.volumeCalls.findLast(call => call.action === 'prepare').id);
      await scheduledAlert('banner');
      await dismissAlert.waitFor({state:'detached'});
      assert.equal(await audio.evaluate(el => el.isConnected && el.hasAttribute('src')), true, 'Banner timing out keeps the same Adhan playing');
      const releases = id => page.evaluate(id => window.volumeCalls.filter(call => call.action === 'release' && call.id === id).length, id);
      assert.equal(await releases(volume), 0, 'Banner timing out leaves the Adhan volume owned');
      if (leave) await leave();
      else await audio.dispatchEvent('ended');
      await page.waitForFunction(id => window.volumeCalls.some(call => call.action === 'release' && call.id === id), volume);
      await page.clock.runFor(600);
      assert.equal(await page.locator('audio').count(), 0);
      assert.equal(await releases(volume), 1, 'Adhan cleanup releases its volume once');
      await audio.dispose();
    }
    async function dismissScheduledAdhan() {
      await scheduledAlert('adhan');
      await page.waitForFunction(() => window.mediaCalls.some(call => call.tag === 'AUDIO' && call.op === 'play'));
      const volume = await page.evaluate(() => window.volumeCalls.findLast(call => call.action === 'prepare').id);
      await page.keyboard.press('Escape');
      await page.waitForFunction(id => window.volumeCalls.some(call => call.action === 'release' && call.id === id), volume);
      await page.clock.runFor(600);
    }
    async function hideDuringAlert() {
      const hiddenReports = await page.evaluate(() => {
        window.hiddenReports.length = 0;
        Object.defineProperty(document, 'hidden', {configurable: true, value: true});
        document.dispatchEvent(new Event('visibilitychange'));
        delete document.hidden;
        document.dispatchEvent(new Event('visibilitychange'));
        return window.hiddenReports;
      });
      assert.deepEqual(hiddenReports, ['hidden'], 'the suspended editor does not report foreground while hidden');
      await dismissAlert.waitFor({state: 'detached'});
    }
    async function dismissDuringSave(dismissWith) {
      await page.evaluate(() => { window.deferSave = true; });
      await originalPress('Enter');
      await page.waitForFunction(() => typeof window.finishSave === 'function');
      await scheduledAlert('banner');
      assert.equal(await screen.getAttribute('aria-busy'), 'true');
      if (dismissWith === 'pointer') await originalClick.call(dismissAlert);
      else await originalPress(dismissWith);
      await dismissAlert.waitFor({state: 'detached', timeout: 2000});
      assert.equal(await screen.getAttribute('aria-busy'), 'true', 'alert dismissal leaves the save pending');
      const editor = page.locator('#screen .page');
      const focus = await editor.locator(':focus').getAttribute('data-action');
      await originalPress('Escape');
      assert.equal(await editor.locator(':focus').getAttribute('data-action'), focus, 'Back still waits for the editor save');
      await page.evaluate(() => {
        const finish = window.finishSave;
        delete window.finishSave;
        finish();
      });
      await page.waitForFunction(() => document.querySelector('#screen').getAttribute('aria-busy') === 'false');
    }
    const favouritesOnly = process.argv.includes('--favourites');
    async function holdFavourite(tile) {
      const holdMs = 600;
      const menu = page.locator('.favourites-page');
      await page.clock.pauseAt(new Date(await page.evaluate(() => Date.now()) + 1000));
      try {
        await tile.focus();
        await page.keyboard.down('Enter');
        await page.clock.runFor(holdMs - 1);
        assert.equal(await menu.count(), 0, 'The favourites menu stays closed before the OK hold threshold');
        await page.clock.runFor(1);
        await menu.waitFor({state:'visible', timeout:2000});
      } finally {
        await page.keyboard.up('Enter');
        await page.clock.resume();
      }
    }
    async function checkFavourites(lang, uiScale) {
      const stored = () => page.evaluate(() => JSON.parse(localStorage.getItem('fixture')));
      const current = async () => (await stored()).prefs.favourites;
      const focused = () => page.locator(':focus').getAttribute('data-action');
      const tile = id => page.locator('.app-grid button[data-value=' + JSON.stringify(id) + ']');
      const menu = action => page.locator('.favourites-options [data-ui="favourites.' + action + '"]');
      const end = lang === 'ar' ? 'ArrowLeft' : 'ArrowRight', start = lang === 'ar' ? 'ArrowRight' : 'ArrowLeft';
      const layout = page.locator('[data-ui="appearance.favourites"]');
      const homeTiles = page.locator('.home-apps .app-tile');
      const onHome = () => homeTiles.evaluateAll(items => items.map(item => item.dataset.value));
      const visibleRows = () => homeTiles.evaluateAll(items => new Set(items.map(item => item.offsetTop)).size);
      const initial = await current();
      await page.locator('.settings-nav [data-value=appearance]').click();
      assert.deepEqual(JSON.parse(await layout.getAttribute('data-ui-values')), ['two_rows', 'classic']);
      await layout.focus(); await page.keyboard.press(end);
      assert.equal((await stored()).prefs.favouriteRows, 'classic');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'appearance.favourites');
      await page.locator('[data-action=settings-back]').click();
      assert.deepEqual(await onHome(), initial.slice(0, 4));
      assert.equal(await visibleRows(), 1);
      await homeTiles.first().focus(); await page.keyboard.press(end);
      assert.equal(await page.locator(':focus').getAttribute('data-value'), initial[1], 'one logical end step in either language');
      await page.locator('.home-links [data-action=apps]').click();
      const candidate = await page.locator('.app-grid .app-tile:not(.favourite)').first().getAttribute('data-value');
      await holdFavourite(tile(initial[1]));
      assert.equal(await focused(), 'favourites.remove');
      assert.equal(await menu('remove').textContent(), lang === 'ar' ? 'إزالة من المفضلة' : 'Remove from favourites');
      assert.equal((await stored()).launchedApp, undefined, 'holding OK does not launch the app');
      await fits('.favourites-options button');
      if (capture && [80,100,150].includes(uiScale)) {
        await page.screenshot({path:path.join(shots,'browser-favourites-' + lang + '-' + uiScale + '.png')});
      }
      await menu('remove').focus(); await page.keyboard.press('ArrowUp');
      assert.equal(await focused(), 'favourites.remove', 'menu focus stops at the first action');
      await page.keyboard.press('ArrowDown'); await page.keyboard.press(end);
      assert.equal(await focused(), 'favourites.move-earlier', 'menu focus stays in its column');
      await page.keyboard.press('Enter');
      assert.deepEqual(await current(), [initial[1], initial[0], ...initial.slice(2)]);
      assert.equal(await page.locator(':focus').getAttribute('data-value'), initial[1]);
      await holdFavourite(tile(initial[1])); await menu('move-later').click();
      assert.deepEqual(await current(), initial);
      await holdFavourite(tile(candidate)); await menu('cancel').click();
      assert.deepEqual(await current(), initial);
      assert.equal(await page.locator(':focus').getAttribute('data-value'), candidate);
      await holdFavourite(tile(candidate)); await menu('add').click();
      assert.deepEqual(await current(), [...initial, candidate]);
      await holdFavourite(tile(candidate)); await menu('remove').click();
      assert.deepEqual(await current(), initial);
      await holdFavourite(tile(candidate)); await menu('replace').click();
      assert.equal(await focused(), 'favourites-slot');
      await page.keyboard.press('ArrowDown'); await page.keyboard.press('Escape');
      assert.equal(await focused(), 'favourites.replace');
      assert.deepEqual(await current(), initial, 'Back cancels the replacement without saving');
      await page.keyboard.press('Enter');
      await fits('.favourites-options [data-action=favourites-slot], .favourites-options [data-ui="favourites.cancel"]');
      await page.locator('[data-action=favourites-slot]').first().focus();
      await page.keyboard.press('ArrowDown');
      assert.equal(await page.locator(':focus').getAttribute('data-value'), '1');
      await scheduledAlert('card');
      await hideDuringAlert();
      assert.equal(await focused(), 'favourites-slot');
      assert.equal(await page.locator(':focus').getAttribute('data-value'), '1');
      assert.deepEqual(await current(), initial, 'backgrounding keeps the replacement unsaved');
      await dismissDuringSave(uiScale === 100 ? 'pointer' : lang === 'ar' ? 'Escape' : 'Enter');
      const changed = [initial[0], candidate, ...initial.slice(2)];
      assert.deepEqual(await current(), changed);
      assert.equal(await page.locator(':focus').getAttribute('data-value'), candidate);
      await page.keyboard.press('Escape');
      await page.locator('.home-quick [data-action=settings]').click();
      await page.locator('.settings-nav [data-value=appearance]').click();
      await layout.focus(); await page.keyboard.press(start);
      assert.equal((await stored()).prefs.favouriteRows, 'two_rows');
      await page.locator('[data-action=settings-back]').click();
      assert.deepEqual(await onHome(), changed);
      assert.equal(await visibleRows(), 2);
      await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
      await page.locator('[data-action=home]').click();
      assert.deepEqual(await onHome(), changed, 'saved order and both rows survive reload');
      await page.locator('.home-links [data-action=apps]').click();
      await tile(candidate).focus(); await page.keyboard.press('Enter');
      assert.equal((await stored()).launchedApp, candidate, 'short OK still launches the selected app');
      if (uiScale === 100) {
        await page.evaluate(({lang, uiScale}) => localStorage.setItem('fixture',
          JSON.stringify({prefs: window.Miqat.prefs({lang, uiScale}), input: null})), {lang, uiScale});
        await page.reload();
        await page.locator('.home-links [data-action=apps]').click();
        await holdFavourite(tile(candidate));
        await menu('replace').focus();
        await page.keyboard.press('Enter');
        await page.keyboard.press('ArrowDown');
        assert.equal(await page.locator(':focus').getAttribute('data-value'), '1');
        await dismissScheduledAdhan();
        assert.equal(await page.locator('#screen > .favourites-page').count(), 1, 'audio cleanup leaves the replacement editor open without a current input');
        assert.equal(await focused(), 'favourites-slot');
        assert.equal(await page.locator(':focus').getAttribute('data-value'), '1');
        assert.deepEqual(await current(), initial);
        assert.equal(await page.locator('#input-video source').count(), 0);
        await finishAdhanAfterBanner();
        assert.equal(await page.locator('#screen > .favourites-page').count(), 1, 'Adhan ending after the banner timeout keeps the replacement editor open');
        assert.equal(await focused(), 'favourites-slot');
        assert.equal(await page.locator(':focus').getAttribute('data-value'), '1');
        assert.deepEqual(await current(), initial);
        assert.equal(await page.locator('#input-video source').count(), 0);
        if (lang === 'en') {
          await finishAdhanAfterBanner(async () => {
            await page.keyboard.press('Escape');
            await page.keyboard.press('Escape');
            await page.locator('#screen [data-action=apps-back]').click();
            await page.keyboard.press('Escape');
          });
          assert.equal(await page.locator('#screen [data-action=refresh]').count(), 1,
            'Back from Home opens the input picker even after a banner restored the editor');
        }
      }
    }
    const bearingOnly = process.argv.includes('--room-bearing');
    const bearingScales = [80, 100, 110, 150];
    async function checkRoomBearing(lang, uiScale) {
      const stored = () => page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.facing);
      const number = degrees => (lang === 'ar' ? String(degrees).replace(/\d/g, digit => '٠١٢٣٤٥٦٧٨٩'[Number(digit)]) : degrees) + '°';
      const value = page.locator('.room-value');
      const assertAngle = async degrees => assert.ok((await value.textContent()).startsWith(number(degrees)), lang + ' bearing draft at ' + degrees);
      const rotation = () => page.locator('.day-details .qibla-arrow').evaluate(el => parseFloat(el.style.transform.slice(7)));
      await page.locator('.settings-nav [data-value=prayer]').click();
      const row = page.locator('.settings-rows [data-ui="prayer.facing"]');
      assert.equal(await row.getAttribute('data-ui-kind'), 'number');
      assert.match(await row.locator('.value').textContent(), lang === 'ar' ? /لم يُحدَّد/ : /Not set/);
      await row.click();
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'room-confirm');
      await fits('.room-bearing .bearing-compass, .room-value, .room-keys, [data-action=room-confirm]');
      await assertAngle(0);
      await page.keyboard.press('ArrowLeft'); await assertAngle(355);
      await page.keyboard.press('ArrowRight'); await assertAngle(0);
      await page.keyboard.press('ArrowRight'); await assertAngle(5);
      await scheduledAlert('banner');
      await hideDuringAlert();
      await assertAngle(5);
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'room-confirm');
      await page.keyboard.press('Escape');
      assert.equal(await stored(), -1, 'Back does not save the draft');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'prayer.facing');
      await page.locator('.settings-rows [data-ui="prayer.today"]').click();
      const trueNorth = page.locator('.qibla-true-north');
      const absoluteText = await trueNorth.textContent(), absoluteAngle = await rotation();
      const opener = page.locator('.day-details [data-ui="prayer.facing"]');
      await opener.click();
      await assertAngle(0);
      await page.keyboard.press('ArrowUp'); await assertAngle(45);
      await page.keyboard.press('ArrowDown'); await assertAngle(0);
      await page.keyboard.press('ArrowUp'); await page.keyboard.press('ArrowUp');
      await page.keyboard.press('ArrowRight'); await assertAngle(95);
      assert.equal(await stored(), -1, 'arrows leave the stored bearing unset');
      await dismissDuringSave(uiScale === 100 ? 'pointer' : lang === 'ar' ? 'Escape' : 'Enter');
      assert.equal(await stored(), 95);
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'prayer.facing');
      assert.equal(await trueNorth.textContent(), absoluteText);
      assert.ok(Math.abs(await rotation() - (absoluteAngle - 95 + 360) % 360) < 0.001, 'calibrated arrow uses the room frame');
      assert.equal(await page.locator('.day-details .room-relative').textContent(), lang === 'ar' ? 'القبلة أمامك إلى اليمين' : 'Qibla is ahead, to your right');
      await fits('.day-details .room-opener');
      await page.keyboard.press('Escape');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'prayer.today');
      await row.click();
      await assertAngle(95);
      await page.keyboard.press('ArrowRight'); await assertAngle(100);
      if (capture) await page.screenshot({path:path.join(shots,`browser-room-bearing-${lang}-${uiScale}.png`)});
      const backgroundDuringAlert = uiScale === 80 || uiScale === 150;
      const replaceAlert = uiScale === 110;
      await page.evaluate(mode => { window.interruptRoomSave = mode; }, backgroundDuringAlert || replaceAlert ? 'adhan' : 'banner');
      await page.locator('[data-action=room-confirm]').click();
      const dismiss = page.locator('#overlay [data-action=dismiss-alert]');
      await dismiss.waitFor();
      await page.waitForFunction(() => document.getElementById('screen').getAttribute('aria-busy') === 'false');
      assert.equal(await stored(), 100);
      assert.equal(await page.locator('#notice').innerText(), lang === 'ar' ? 'تم الحفظ' : 'Saved');
      assert.equal(await dismiss.evaluate(el => el === document.activeElement), true, 'The saved bearing leaves focus on the interrupted alert');
      if (replaceAlert) {
        await page.evaluate(() => {
          const state = JSON.parse(localStorage.getItem('fixture'));
          state.pendingAlert = {id: 'room-bearing:replacement:' + Date.now(), mode:'banner', prayer:2};
          localStorage.setItem('fixture', JSON.stringify(state));
          document.dispatchEvent(new CustomEvent('webOSRelaunch', {detail:{alertId:state.pendingAlert.id}}));
        });
        await page.locator('#overlay.banner-overlay').waitFor();
        assert.equal(await dismiss.evaluate(el => el === document.activeElement), true,
          'The replacement alert owns focus until dismissal');
      }
      if (backgroundDuringAlert) {
        await page.evaluate(() => {
          Object.defineProperty(document, 'hidden', {configurable:true, value:true});
          document.dispatchEvent(new Event('visibilitychange'));
          Object.defineProperty(document, 'hidden', {configurable:true, value:false});
          document.dispatchEvent(new Event('visibilitychange'));
        });
        assert.equal(await page.locator('audio').count(), 0, 'Backgrounding releases the alert audio');
      } else { await page.keyboard.press('Escape'); }
      await dismiss.waitFor({state:'detached'});
      assert.equal(await page.locator('#screen > .settings-page').count(), 1,
        'Leaving the alert returns to Prayer settings: ' + (await page.locator('#screen').innerText()).slice(0, 150));
      await row.waitFor();
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'prayer.facing');
      assert.equal(await row.evaluate(el => {
        const row = el.getBoundingClientRect(), list = el.closest('.settings-rows').getBoundingClientRect();
        return row.top >= list.top && row.bottom <= list.bottom;
      }), true, 'The focused Room direction row remains inside the Settings scroll area');
      if (uiScale === 100 || uiScale === 110) {
        await page.evaluate(() => {
          const state = JSON.parse(localStorage.getItem('fixture'));
          delete state.pendingAlert;
          localStorage.setItem('fixture', JSON.stringify(state));
        });
        await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
        await page.locator('[data-action=home]').click(); await page.locator('[data-action=settings]').click();
        assert.ok((await row.locator('.value').textContent()).includes(number(100)), 'reopening reads the saved bearing');
      }
      if (uiScale === 100 || uiScale === 110) {
        await page.evaluate(({lang, uiScale}) => localStorage.setItem('fixture',
          JSON.stringify({prefs: window.Miqat.prefs({lang, uiScale}), input: null})), {lang, uiScale});
        await page.reload();
        await page.locator('.home-quick [data-action=settings]').click();
        await row.focus();
        await page.keyboard.press('Enter');
        await page.keyboard.press('ArrowRight');
        await assertAngle(5);
        await dismissScheduledAdhan();
        assert.equal(await page.locator('#screen > .room-bearing').count(), 1, 'audio cleanup leaves the Room direction editor open without a current input');
        assert.equal(await page.locator(':focus').getAttribute('data-action'), 'room-confirm');
        await assertAngle(5);
        assert.equal(await stored(), -1);
        assert.equal(await page.locator('#input-video source').count(), 0);
        if (uiScale === 100) {
          await finishAdhanAfterBanner();
          assert.equal(await page.locator('#screen > .room-bearing').count(), 1, 'Adhan ending after the banner timeout keeps the Room direction editor open');
          assert.equal(await page.locator(':focus').getAttribute('data-action'), 'room-confirm');
          await assertAngle(5);
          assert.equal(await stored(), -1);
          assert.equal(await page.locator('#input-video source').count(), 0);
          if (lang === 'en') {
            await finishAdhanAfterBanner(async () => {
              await page.keyboard.press('Escape');
              await page.locator('#screen [data-action=settings-back]').click();
              await page.keyboard.press('Escape');
            });
            assert.equal(await page.locator('#screen [data-action=refresh]').count(), 1,
              'Back from Home opens the input picker even after a banner restored the editor');
          }
        }
      }
    }
    async function checkPairedRoomConflict(lang) {
      const reload = screen.locator('[data-action=reload-settings]');
      const save = screen.locator('[data-action=room-confirm]');
      const value = screen.locator('.room-value');
      const status = screen.locator('[role=status]');
      const number = degrees => lang === 'ar' ? String(degrees).replace(/\d/g, digit => String.fromCharCode(0x660 + Number(digit))) : String(degrees);
      for (const origin of ['settings', 'prayer-day']) {
        await page.evaluate(lang => localStorage.setItem('fixture',
          JSON.stringify({prefs: window.Miqat.prefs({lang}), input:null, startup:{enabled:false}})), lang);
        await page.reload();
        if (origin === 'settings') {
          await page.locator('.home-quick [data-action=settings]').click();
          await screen.locator('.settings-nav [data-value=prayer]').click();
        } else {
          await page.locator('.home-quick [data-action=prayer-day]').click();
        }
        await page.waitForFunction(() => window.companionEditing === false);
        await page.evaluate(() => {
          const state = JSON.parse(localStorage.getItem('fixture'));
          state.prefs.facing = 73;
          localStorage.setItem('fixture', JSON.stringify(state));
          window.deliverPairedEdit = () => window.publishCompanion({current:{prefs:state.prefs, startup:false}});
        });
        const opener = screen.locator('[data-ui="prayer.facing"]');
        await opener.click();
        await page.keyboard.press('ArrowRight');
        assert.ok((await value.textContent()).startsWith(number(5) + '\u00b0'));
        assert.equal(await save.evaluate(el => el === document.activeElement), true);
        await page.waitForFunction(() => window.companionEditing === true);
        if (origin === 'prayer-day') await scheduledAlert('banner');
        await page.evaluate(() => window.deliverPairedEdit());
        if (origin === 'prayer-day') {
          assert.equal(await dismissAlert.evaluate(el => el === document.activeElement), true, 'A delayed paired edit leaves alert focus intact');
          await page.keyboard.press('Escape');
        }
        await reload.waitFor({timeout:2000});
        assert.equal(await reload.evaluate(el => el === document.activeElement), true, 'A delayed paired edit focuses recovery');
        assert.equal(await status.isVisible(), true);
        assert.equal(await save.count(), 0, 'A stale draft offers reload in place of Save');
        assert.ok((await value.textContent()).startsWith(number(5) + '\u00b0'), 'The draft remains visible until deliberately discarded');
        if (origin === 'prayer-day') {
          await page.keyboard.press('Escape');
          assert.equal(await opener.evaluate(el => el === document.activeElement), true);
          await page.keyboard.press('Enter');
          assert.equal(await reload.evaluate(el => el === document.activeElement), true, 'Reopening Room direction still offers recovery');
        }
        assert.equal(await page.evaluate(() => window.preferenceSaves), 0, 'The stale draft was never sent to the service');
        await page.keyboard.press('Enter');
        await reload.waitFor({state:'detached'});
        assert.equal(await opener.evaluate(el => el === document.activeElement), true, 'Reload returns focus to the original Room direction opener');
        await opener.click();
        assert.ok((await value.textContent()).startsWith(number(73) + '\u00b0'), 'A new draft starts from the paired bearing');
        await page.keyboard.press('ArrowRight');
        await page.keyboard.press('Enter');
        assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.facing), 78);
        assert.equal(await opener.evaluate(el => el === document.activeElement), true);
      }
    }
    const scales = bearingOnly ? bearingScales : favouritesOnly || radioPlaybackOnly || formatsOnly || appearanceControlsOnly || aboutUpdatesOnly || focusMotionOnly ? [80, 100, 150] : smoke ? [110] : [110,80,90,100,120,130,140,150];
    for (const lang of ['ar', 'en']) for (const uiScale of scales) {
      const prefs = {lang, uiScale};
      if (appearanceControlsOnly || uiScale === 100) prefs.background = lang === 'ar' ? 'theme' : 'halo';
      await page.evaluate(prefs => localStorage.setItem('fixture', JSON.stringify({prefs:window.Miqat.prefs(prefs),input:'HDMI_1'})), prefs);
      await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
      await page.locator('[data-action=home]').click(); await page.locator('[data-action=settings]').click();
      if (favouritesOnly) { await checkFavourites(lang, uiScale); continue; }
      if (smoke || radioPlaybackOnly) await checkRadioPlayback(lang, uiScale);
      if (radioPlaybackOnly) continue;
      if (bearingOnly) {
        await checkRoomBearing(lang, uiScale);
        if (uiScale === 100) await checkPairedRoomConflict(lang);
        continue;
      }
      if (formatsOnly) { await checkSystemFormats(lang, uiScale); continue; }
      if (focusMotionOnly) { await checkFocusMotion(lang, uiScale); continue; }
      if (appearanceControlsOnly) { await checkAppearanceControls(lang); continue; }
      await page.locator('[data-action=section][data-value=prayer]').focus();
      await page.keyboard.press('ArrowDown');
      assert.equal(await page.locator('.settings-nav .selected').getAttribute('data-value'),'reminders','Down previews the focused sidebar section without OK');
      assert.equal(await page.locator(':focus').getAttribute('data-value'),'reminders','preview retains sidebar focus');
      assert.ok(await page.locator('.settings-rows [data-ui^="reminders."]').count()>0,'previewed section renders real reminder controls');
      await page.keyboard.press('Enter');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'reminders.enabled', 'OK enters the first Reminders control');
      await page.keyboard.press('Escape');
      await page.keyboard.press(lang==='ar'?'ArrowLeft':'ArrowRight');
      assert.equal(await page.locator(':focus').evaluate(el=>!!el.closest('.settings-rows')),true,'content-direction arrow enters the previewed section');
      await page.keyboard.press('Escape');
      await page.keyboard.press('ArrowUp');
      assert.equal(await page.locator('.settings-nav .selected').getAttribute('data-value'),'prayer','Up previews the previous section without OK');
      await page.locator('[data-action=section][data-value=radio]').focus();
      await page.keyboard.down('ArrowDown');
      try {
        await page.keyboard.down('ArrowDown');
        assert.equal(await page.locator('.settings-nav .selected').getAttribute('data-value'), 'appearance',
          'Holding Down keeps Home & appearance open');
        assert.equal(await page.locator(':focus').getAttribute('data-value'), 'appearance');
      } finally {
        await page.keyboard.up('ArrowDown');
      }
      await page.locator('[data-action=section][data-value=prayer]').focus();
      const spacing = await page.locator('.settings-page').evaluate(el => {
        const box=el.getBoundingClientRect(), scale=box.width/el.offsetWidth, rtl=document.documentElement.dir==='rtl';
        const width=el.querySelector('.settings-sidebar').offsetWidth*scale;
        const edge=rtl ? box.right-width : box.left+width;
        const row=el.querySelector('.settings-rows button').getBoundingClientRect();
        const nav=el.querySelector('.settings-nav').getBoundingClientRect();
        return {gap:rtl ? edge-row.right : row.left-edge, navGap:rtl ? nav.left-edge : edge-nav.right, width, navLeft:nav.left, navRight:nav.right};
      });
      assert.ok(spacing.gap>=48, `${lang} ${uiScale}% Settings keeps space beyond the sidebar: ${JSON.stringify(spacing)}`);
      assert.ok(spacing.navGap>=12, 'sidebar contains its navigation and focus ring');
      assert.ok(spacing.width<=561, 'sidebar stays slim when interface size increases');
      assert.ok(spacing.navLeft>=48 && spacing.navRight<=1872, 'navigation keeps padding from the TV edges');
      if(uiScale===110) if(capture)await page.screenshot({path:path.join(shots,'settings-spacing-'+lang+'-110.png')});
      await page.locator('[data-action=section][data-value=display]').focus();
      await page.keyboard.press('ArrowDown');
      assert.equal(await page.locator(':focus').getAttribute('data-value'), 'network');
      await page.keyboard.press(lang==='ar'?'ArrowLeft':'ArrowRight');
      const network = page.locator('[data-ui="network.settings"]');
      assert.equal(await network.evaluate(el => el === document.activeElement), true);
      assert.equal(await network.locator('.row-label').innerText(), lang === 'ar' ? 'إعدادات الشبكة في التلفاز' : 'TV network settings');
      assert.equal(await network.evaluate(el => {
        const box = el.getBoundingClientRect();
        return box.top >= 0 && box.bottom <= innerHeight && box.left >= 0 && box.right <= innerWidth;
      }), true, 'Network shortcut fits the viewport');
      if (capture && [80, 100, 150].includes(uiScale)) await page.screenshot({path:path.join(shots,`browser-network-settings-${lang}-${uiScale}.png`)});
      await page.keyboard.press('Enter');
      await page.waitForFunction(() => JSON.parse(localStorage.getItem('fixture')).launchedApp === 'com.palm.app.settings');
      await page.locator('[data-action=section][data-value=device]').click();
      const about = page.locator('[data-ui="device.about"]');
      await about.focus();
      const beforeAbout = await page.locator('.settings-rows').evaluate(el => el.scrollTop);
      await page.keyboard.press('Enter');
      assert.equal(await page.locator('.about-version').textContent(), appVersion, 'About shows the installed package version');
      assert.match(await page.locator('.about-details').innerText(), lang === 'ar' ? /عبد الرحمن حجاج/ : /Abdelrahman Hajjaj/);
      assert.equal(await page.locator('.about-details button').isDisabled(), true, 'Email is unavailable');
      assert.ok(await page.locator('.about-qr > svg').evaluate(el => {
        const qr = el.getBoundingClientRect(), page = el.closest('.about-page').getBoundingClientRect();
        return qr.width > 240 && qr.bottom <= page.bottom && qr.left >= page.left && qr.right <= page.right;
      }), 'the full feedback QR is visible');
      if (capture && uiScale === 150) await page.screenshot({path:path.join(shots,'about-'+lang+'.png')});
      for (const [action, heading] of [['about-changelog', lang === 'ar' ? 'سجل التغييرات' : 'Changelog'], ['about-credits', lang === 'ar' ? 'شكر وتقدير' : 'Credits']]) {
        const opener = page.locator(`[data-action=${action}]`);
        assert.equal(await opener.getAttribute('data-ui'), action.replace('-', '.'));
        assert.equal(await opener.getAttribute('data-ui-kind'), 'action');
        assert.ok(await opener.evaluate(el => { const box = el.getBoundingClientRect(), frame = el.closest('.about-page').getBoundingClientRect(); return box.bottom <= frame.bottom && box.top >= frame.top; }), `${lang} ${uiScale}% About shows ${action}`);
        const step = action === 'about-changelog' ? 'ArrowDown' : lang === 'ar' ? 'ArrowLeft' : 'ArrowRight';
        for (let i = 0; i < 6 && await page.locator(':focus').getAttribute('data-action') !== action; i++) await page.keyboard.press(step);
        assert.equal(await page.locator(':focus').getAttribute('data-action'), action, `${lang} ${uiScale}% the remote reaches ${action}`);
        await page.keyboard.press('Enter');
        assert.equal(await page.locator('.subtitle').textContent(), heading);
        assert.equal(await page.locator(':focus').getAttribute('data-action'), 'about-text-back');
        const text = page.locator('.about-text');
        if (action === 'about-changelog') {
          const releaseNotes = require('../../shared/data/changelog.json');
          const latest = releaseNotes.releases.find(release => release.changes.length);
          const headings = (await text.innerText()).replace(/[\u2066\u2069]/g, '').split('\n')
            .filter(line => /^(ميقات|Miqat) \d+\.\d+\.\d+$/.test(line));
          assert.deepEqual(headings, [releaseNotes.title[lang].replace('{version}', latest.version)]);
          const [bundled] = require('../../companion/android-shared/src/main/assets/changelog.json').releases;
          assert.deepEqual(await text.locator('li').allTextContents(), bundled.changes.map(change => change[lang]));
        } else {
          assert.match(await text.innerText(), /Batoul Apps/, 'credits name the prayer-time library');
          assert.ok(await text.locator('h2').count() >= 5, 'credits are grouped into sections');
          assert.ok(await text.locator('li').evaluateAll(items => items.length >= 5 && items.every(el => !/^•|\n/.test(el.textContent))), 'credits keep one line per item');
        }
        const overflow = await text.evaluate(el => el.scrollHeight > el.clientHeight);
        if (action === 'about-credits') assert.ok(overflow, 'credits exercise scrolling with the remote');
        for (let i = 0; i < 200 && await text.evaluate(el => el.scrollTop + el.clientHeight < el.scrollHeight - 1); i++) await page.keyboard.press('ArrowDown');
        assert.ok(await text.evaluate(el => el.scrollTop + el.clientHeight >= el.scrollHeight - 1), 'the last line is reachable');
        await page.keyboard.press('ArrowUp');
        assert.ok(await text.evaluate(el => el.scrollHeight <= el.clientHeight ? el.scrollTop === 0 :
          el.scrollTop + el.clientHeight < el.scrollHeight - 1), 'Up scrolls back or keeps a short page in place');
        if (capture && uiScale === 150) await page.screenshot({path:path.join(shots,action+'-'+lang+'.png')});
        await page.keyboard.press('Escape');
        assert.equal(await page.locator(':focus').getAttribute('data-action'), action, 'Back returns to the opener');
      }
      await checkAboutUpdates(lang);
      await page.keyboard.press('Escape');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'device.about');
      assert.equal(await page.locator('.settings-rows').evaluate(el => el.scrollTop), beforeAbout);
      if (smoke) {
        await page.locator('[data-ui="device.companion"]').click();
        await openPairingCode();
        await page.evaluate(() => window.companionRequest());
        await checkPairingApprovalFocus();
        await page.locator('[data-action=pairing-back]').click();
      }
      if (uiScale === 110) {
        await page.locator('.settings-nav [data-value=reminders]').click();
        assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'reminders.enabled', 'activating Reminders moves focus into content');
        await page.locator('.settings-rows [data-action=tests]').click();
        assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'tests.prayer', 'opening Adhan Tests focuses its first control');
        await page.keyboard.press('Escape');
        await page.keyboard.press('Enter');
        assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'tests.prayer', 'OK on the Tests sidebar enters its first control');
        if (smoke) {
          await page.locator('[data-action=test-adhan]').click();
          await muteHdmiDuringAdhan();
          await page.keyboard.press('Escape');
          await inputRestored();
        }
      }
      await page.locator('[data-action=section][data-value=appearance]').click();
      assert.ok(await page.locator('.appearance-head').evaluate(el => {
        const head=el.getBoundingClientRect(), rows=document.querySelector('.settings-rows').getBoundingClientRect();
        return head.left>=rows.left-1 && head.right<=rows.right+1 && head.bottom<=rows.top+1;
      }), 'the Appearance bar stays above its rows');
      if (uiScale === 100) {
        await checkAppearanceControls(lang);
        if (!aboutUpdatesOnly) {
          await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
          await page.locator('[data-action=home]').click(); await page.locator('[data-action=settings]').click();
        }
      }
      if (!aboutUpdatesOnly && bearingScales.includes(uiScale)) await checkRoomBearing(lang, uiScale);
    }
    for (const lang of radioPlaybackOnly ? ['ar', 'en'] : []) {
      await page.evaluate(lang => {
        sessionStorage.removeItem('exercise-input');
        localStorage.setItem('fixture', JSON.stringify({prefs:window.Miqat.prefs({lang,uiScale:100}),input:null}));
      }, lang);
      await page.reload();
      await page.locator('.home-quick [data-action=settings]').click();
      await checkRadioPlayback(lang, 100, false);
    }
    if (radioPlaybackOnly) await page.evaluate(() => sessionStorage.setItem('exercise-input', 'true'));
    await page.evaluate(original => original===null ? localStorage.removeItem('fixture') : localStorage.setItem('fixture', original), beforeSpacing);
    await page.reload(); await inputRestored();
    if (favouritesOnly) {
      assert.deepEqual(errors, []);
      console.log('PASS: Arabic and English favourites at 80%, 100% and 150%, including overlapping alerts and late Adhan end without a current input.');
      return;
    }
    if (radioPlaybackOnly) {
      assert.deepEqual(errors, []);
      console.log('PASS: Arabic and English LG Radio playback preserves Settings focus, updates Radio status on error and end, and restores input at 80%, 100% and 150%.');
      return;
    }
    if (bearingOnly) {
      assert.deepEqual(errors, []);
      console.log('PASS: Arabic and English room direction at 80%, 100%, 110% and 150%, including overlapping alerts and late Adhan end without a current input.');
      return;
    }
    if (formatsOnly) {
      assert.deepEqual(errors, []);
      console.log('PASS: LG system language and clock in both languages at 80%, 100% and 150%, explicit overrides, locale and legacy fallback, hidden replies and active alert focus.');
      return;
    }
    if (focusMotionOnly) {
      assert.deepEqual(errors, []);
      console.log('PASS: Arabic and English LG app focus lighting and Reduce motion at 80%, 100% and 150%.');
      return;
    }
    if (appearanceControlsOnly) {
      assert.deepEqual(errors, []);
      console.log('PASS: Arabic and English LG ambient light and Home-only appearance rotation at 80%, 100% and 150%.');
      return;
    }
    console.log('PASS: Settings spacing, About version/QR/return focus and appearance bounds in both languages.');
    if (aboutUpdatesOnly) console.log('PASS: explicit LG About update results and return focus in Arabic and English at 80%, 100% and 150%.');
    if(smoke || aboutUpdatesOnly) {
      if (smoke) {
        await page.keyboard.press('Enter');
        await page.locator('[data-action=home]').click();
        await page.locator('.home-quick [data-action=settings]').click();
        await settingsCoverage();
        for (const theme of ['ember', 'custom']) {
          const expected = await page.evaluate(theme => {
            const customPalette = {...window.MiqatData.palettes.mihrab, 'lapis-900':'#381E52'};
            const prefs = window.Miqat.prefs({theme, customPalette, background:'miqat_signature'});
            localStorage.setItem('fixture', JSON.stringify({prefs, input:'HDMI_1'}));
            const ground = (theme === 'custom' ? customPalette : window.MiqatData.palettes[theme])['lapis-900'];
            return 'rgb(' + ground.slice(1).match(/../g).map(hex => parseInt(hex, 16)).join(', ') + ')';
          }, theme);
          await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
          await page.locator('[data-action=home]').click();
          const signature = await page.locator('.home').evaluate(el =>
            [el.querySelector('.water-sky').style.backgroundImage.includes('data:image/svg+xml'), getComputedStyle(el).backgroundColor]);
          assert.equal(await page.locator('.home-shade').count(), theme === 'custom' ? 1 : 0, 'only custom colours shade the skyline');
          assert.deepEqual(signature, [true, expected], 'Signature on Home follows the saved ' + theme + ' ground');
        }
      }
      assert.deepEqual(errors, []);
      if (smoke) console.log('PASS: bilingual Paired phones and Adhan remote controls, including the pairing code, approval focus and HDMI mute.');
      return;
    }
    if(process.argv.includes('--settings-layout')) return;
    async function preservingSettings() {
      const original = await page.evaluate(() => localStorage.getItem('fixture'));
      for (const lang of ['ar', 'en']) {
        const next = lang === 'ar' ? 'ArrowLeft' : 'ArrowRight';
        await page.evaluate(lang => localStorage.setItem('fixture', JSON.stringify({prefs: window.Miqat.prefs({lang,clock:'24',volume:25}), input:'HDMI_1', startup:{enabled:false, launches:7}, audioVolume:{fixture:true}})), lang);
        await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
        await page.locator('[data-action=home]').click(); await page.locator('[data-action=settings]').click();
        await page.locator('[data-action=section][data-value=display]').click();
        await page.evaluate(() => { const state=JSON.parse(localStorage.getItem('fixture')); state.prefs.volume=30; localStorage.setItem('fixture',JSON.stringify(state)); });
        await page.locator('[data-action=uiScale]').focus(); await page.keyboard.press(next);
        assert.deepEqual(await page.evaluate(() => { const state=JSON.parse(localStorage.getItem('fixture')); return [state.prefs.uiScale,state.prefs.volume,state.startup.launches,state.input,state.audioVolume]; }), [110,30,7,'HDMI_1',{fixture:true}], 'immediate save preserves newer unrelated preferences and outer state');
        await page.locator('[data-action=section][data-value=reminders]').click();
        await page.evaluate(() => { const state=JSON.parse(localStorage.getItem('fixture')); state.prefs.volume=40; localStorage.setItem('fixture',JSON.stringify(state)); });
        await page.locator('[data-action=volume]').focus(); await page.keyboard.press(next);
        await page.locator('[data-action=reload-settings]').waitFor();
        assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.volume),40,'a conflicting immediate edit cannot overwrite the newer value');
        await page.locator('[data-action=reload-settings]').click();
        await page.waitForFunction(() => !document.querySelector('[data-action=reload-settings]'));
        assert.equal(await page.locator('[data-action=volume] strong').innerText(),lang === 'ar' ? '٤٠%' : '40%', 'reload reads the actual value');
        await page.locator('[data-action=section][data-value=appearance]').click();
        await page.evaluate(() => { const state=JSON.parse(localStorage.getItem('fixture')); state.prefs.homeLayout='compact'; localStorage.setItem('fixture',JSON.stringify(state)); });
        await page.locator('[data-action=carousel-step][data-value="preset:1"]').click();
        await page.locator('[data-action=appearance-apply]').click();
        await page.locator('[data-action=reload-settings]').waitFor();
        assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.theme),'mihrab','a conflicting theme edit preserves the current appearance group');
        await page.locator('[data-action=reload-settings]').click(); await page.locator('[data-action=reload-settings]').waitFor({state:'detached'});
        assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.homeLayout),'compact');
        await page.locator('[data-action=section][data-value=display]').click();await page.locator('[data-action=uiScale]').focus();
        await page.evaluate(()=>{const state=JSON.parse(localStorage.getItem('fixture'));state.prefs.uiScale=130;localStorage.setItem('fixture',JSON.stringify(state));window.publishCompanion({current:{prefs:state.prefs,startup:false}});});
        await page.waitForFunction(()=>document.querySelector('[data-action=uiScale] strong').textContent.match(/130|١٣٠/));
        assert.equal(await page.locator(':focus').getAttribute('data-action'),'uiScale','a phone save preserves TV browsing focus without an abandoned draft');
        await page.evaluate(()=>window.publishCompanion({currentUnavailable:true}));await page.locator('[data-action=reload-settings]').waitFor();
        assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs.uiScale),130,'notification failure cannot alter the saved value');
        await page.locator('[data-action=reload-settings]').click();await page.locator('[data-action=reload-settings]').waitFor({state:'detached'});
      }
      await page.evaluate(original => { if(original===null)localStorage.removeItem('fixture'); else localStorage.setItem('fixture',original); }, original);
      await page.reload(); await inputRestored();
    }
    await preservingSettings();
    if (process.argv.includes('--alignment-only')) {
      for (const lang of ['en','ar']) {
        await page.evaluate(lang=>localStorage.setItem('fixture',JSON.stringify({prefs:window.Miqat.prefs({lang}),input:'HDMI_1'})),lang);
        await page.reload();await inputRestored();await page.keyboard.press('Enter');await page.locator('[data-action=home]').click();
        assert.equal(await page.locator('.arch [data-hijri]:visible').count(),1,'Hijri date belongs to the full prayer card');
        assert.ok((await page.locator('.arch [data-hijri]').innerText()).length>5,'Hijri date is populated');
        assert.equal(await page.locator('.verse-ref').count(),0,'Home verse has no extra caption');
        assert.equal(await page.locator('.home-prayers .prayer.next').count(),1,'one next prayer is outlined');
        assert.equal(await page.locator('.card-metadata .city-name').count(),1,'city and date share card metadata');
        if(capture)await page.screenshot({path:path.join(shots,'aligned-home-'+lang+'.png')});
        await page.locator('[data-action=settings]').click();await page.locator('[data-action=section][data-value=appearance]').click();
        assert.equal(await page.locator('[data-ui="appearance.theme"]').count(),0,'Customize starts folded');
        assert.equal(await page.locator('[data-ui="appearance.presets"] .carousel-card').count(),3);
        await page.locator('[data-action=appearance-customize]').click();
        assert.equal(JSON.parse(await page.locator('[data-ui="appearance.theme"]').getAttribute('data-ui-values'))[0],'mihrab');
        assert.equal(JSON.parse(await page.locator('[data-ui="appearance.background"]').getAttribute('data-ui-values'))[0],'miqat_signature');
        assert.equal(await page.locator('[data-action=appearance-apply]').count(),1);
        const editorRows = await page.locator('[data-ui="appearance.presets"],[data-ui="appearance.advanced"],[data-ui="appearance.theme"],[data-ui="appearance.background"],[data-ui="appearance.palette"]')
          .evaluateAll(rows => rows.map(row => row.getAttribute('data-ui')));
        assert.deepEqual(editorRows, ['appearance.presets','appearance.advanced','appearance.theme','appearance.background','appearance.palette']);
        const preset = page.locator('[data-ui="appearance.presets"]');
        const theme = page.locator('[data-ui="appearance.theme"]');
        await preset.locator('[data-card=aurora]').click();
        await theme.locator('[data-card=ember]').click();
        assert.equal(await preset.locator('.current').getAttribute('data-card'),'aurora');
        assert.equal(await preset.locator('.selected').count(),0);
        assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs.theme),'mihrab');
        assert.equal(await page.locator('[data-action=homeLayout] .segment').count(),3,'short choices are segmented');
        assert.equal(await page.locator('[data-action=prayerMode] .segment').count(),5);
        await page.locator('[data-action=prayerMode]').focus();await page.keyboard.press(lang==='ar'?'ArrowLeft':'ArrowRight');
        assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs.prayerMode),'current','segment saves immediately');
        assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs.theme),'mihrab','layout save does not include the preview');
        await page.locator('[data-action=appearance-apply]').click();
        assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs.theme),'ember');
        assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs.background),'aurora_sky');
        await page.keyboard.press('Escape');
        assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs.prayerMode),'current','Back retains the value');
        if(capture)await page.screenshot({path:path.join(shots,'aligned-appearance-'+lang+'.png')});
      }
      assert.deepEqual(errors,[]);console.log('PASS: bilingual phone-aligned Home metadata, next-prayer border, Miqat-first filled carousels and immediate segmented settings. Browser/Luna mock.');return;
    }

    if (process.argv.includes('--preferences-only')) {
      assert.deepEqual(errors, []);
      console.log('PASS: bilingual LG settings merge, unrelated/outer-state preservation, inline and appearance conflicts, retained drafts and explicit reload. Luna and media are mocked.'); return;
    }
    async function openPairingCode() {
      await page.locator('[data-action=pairing-open]').click();
      await page.locator('.pairing-symbol > svg').waitFor();
    }

    async function checkPairingApprovalFocus() {
      const reject = page.locator('[data-action=pairing-reject]');
      const approve = page.locator('[data-action=pairing-approve]');
      const isFocused = locator => locator.evaluate(el => el === document.activeElement);
      await reject.waitFor();
      assert.ok(await isFocused(reject), 'new requests default to Reject');
      await page.keyboard.press('ArrowDown');
      assert.ok(await isFocused(approve), 'Down advances from Reject to Approve');
      await page.keyboard.press('ArrowUp');
      assert.ok(await isFocused(reject), 'Up returns to Reject without approving');
    }

    async function pairingControls(collect=async()=>{}) {
      await page.locator('[data-action=section][data-value=device]').click();
      await page.locator('[data-action=companion]').click(); await page.waitForSelector('[data-action=pairing-open]:enabled');
      assert.equal(await page.locator('[data-action=pairing-back]').evaluate(el=>el===document.activeElement),true,'pairing opens at Back');
      await page.keyboard.press('ArrowDown');
      assert.equal(await page.locator('[data-action=pairing-open]').evaluate(el=>el===document.activeElement),true,'Down from pairing Back enters the controls');
      await page.keyboard.press('ArrowUp');
      assert.equal(await page.locator('[data-action=pairing-back]').evaluate(el=>el===document.activeElement),true,'Up from the first pairing control returns to Back');
      await collect();
      await openPairingCode();
      assert.deepEqual(await page.locator('.pairing-symbol > svg').evaluate(el=>[el.getAttribute('width'),el.getAttribute('height'),!!el.getAttribute('viewBox')]),['400','400',true],'old WebKit gets explicit compact QR dimensions');
      assert.equal(await page.locator('.pairing-symbol > svg > g[transform]').count(),3,'three original styled finder eyes');
      assert.equal(await page.locator('.pairing-symbol .qr-mark').getAttribute('data-clearance'),'0.35','approved half-gap clearance');
      assert.match(await page.locator('.pairing-symbol .qr-mark image').getAttribute('xlink:href'),/^data:image\/png;base64,/,'local alpha mark ships in the real pairing DOM');
      assert.ok(await page.locator('.pairing-symbol > svg path').count()>300,'actual data modules use canonical mihrab paths');
      const assertQrVisible=async()=>assert.ok(await page.locator('.pairing-symbol').evaluate(el=>{const qr=el.getBoundingClientRect(),body=el.closest('.pairing-body').getBoundingClientRect();return qr.left>=body.left&&qr.right<=body.right&&qr.top>=body.top&&qr.bottom<=body.bottom;}),'complete QR and quiet zone stay visible at the chosen UI size');
      await assertQrVisible();
      assert.equal(await page.locator('.pairing-qr').getAttribute('role'),'img');await collect();
      await page.locator('[data-action=pairing-back]').focus();
      await page.keyboard.press('ArrowDown');
      const notice = page.locator('#notice[role=status]');
      const lang = await page.locator('html').getAttribute('lang');
      await page.evaluate(() => { window.pairingQrNode = document.querySelector('.pairing-qr'); });
      for (const protocolUpdate of ['pairPhoneProtocolUpdate', 'pairProtocolUpdate']) {
        await page.evaluate(key => window.publishCompanion({protocolUpdate: key}), protocolUpdate);
        await notice.waitFor();
        assert.equal(await notice.innerText(), require('../../companion/strings.json')[protocolUpdate][lang]);
        assert.equal(await page.locator(':focus').getAttribute('data-action'), 'pairing-cancel');
        assert.ok(await notice.evaluate(el => {
          const box = el.getBoundingClientRect();
          return box.left >= 0 && box.right <= innerWidth && box.top >= 0 && box.bottom <= innerHeight &&
            el.scrollWidth <= el.clientWidth && document.querySelector('.pairing-qr') === window.pairingQrNode &&
            [window.pairingQrNode, document.querySelector('.pairing-page .header'), document.activeElement].every(node => {
              const rect = node.getBoundingClientRect();
              return rect.right <= box.left || rect.left >= box.right || rect.bottom <= box.top || rect.top >= box.bottom;
            });
        }), 'update notice fits beside the current QR, heading and focused Cancel');
      }
      async function closeWithQueuedMismatch(action) {
        const visible = await page.evaluate(action => {
          const companion = structuredClone(window.companionState);
          if (action === 'back') {
            document.dispatchEvent(new KeyboardEvent('keydown', {keyCode:27, bubbles:true}));
            if (document.activeElement.dataset.action !== 'companion') throw Error('Back must return focus to Paired phones');
            document.activeElement.click();
          } else { document.querySelector('[data-action=pairing-' + action + ']').click(); }
          window.publishCompanion({companion, protocolUpdate:'pairProtocolUpdate'});
          return document.getElementById('notice').getClientRects().length > 0;
        }, action);
        assert.equal(visible, false, 'queued mismatch after ' + action);
      }
      await closeWithQueuedMismatch('cancel');await page.locator('.pairing-qr').waitFor({state:'detached'});
      assert.equal(await notice.isVisible(), false, 'closing the pairing window dismisses its update notice');
      await page.evaluate(()=>{window.qrMakes=0;window.originalQrFactory=window.originalQrFactory||window.qrcode;window.qrcode=(...args)=>{window.qrMakes++;return window.originalQrFactory(...args);};});
      await page.locator('[data-action=pairing-open]').click();await page.locator('.pairing-qr').waitFor();
      assert.equal(await page.evaluate(()=>window.qrMakes),1,'new window generates its QR once');
      await page.evaluate(()=>{window.pairingQrNode=document.querySelector('.pairing-qr');});
      await page.evaluate(()=>window.companionRequest('هاتف <b>المنزل</b> & "Phone"'));
      await checkPairingApprovalFocus();
      assert.ok(await page.locator('[data-action=pairing-reject]').evaluate(el=>{const box=el.getBoundingClientRect(),frame=el.closest('.pairing-body').getBoundingClientRect();const scale=window.Miqat.prefs(JSON.parse(localStorage.getItem('fixture')).prefs).uiScale/100;return box.left>=frame.left+10*scale&&box.right<=frame.right-10*scale;}),'focused pairing controls reserve the complete shared focus ring');
      assert.equal(await page.evaluate(()=>window.qrMakes),1,'phone request does not regenerate an unchanged QR while approval waits');
      assert.equal(await page.evaluate(()=>document.querySelector('.pairing-qr')===window.pairingQrNode),true,'pending phone preserves the actual QR DOM and decoded artwork');
      assert.equal(await page.locator('.pairing-code').innerText(),'123456');assert.equal(await page.locator('.pairing-controls h2 b').count(),0,'phone names are escaped');await collect();
      await assertQrVisible();
      if(process.argv.includes('--pairing-only')) {
        const label=await page.evaluate(()=>document.documentElement.lang+'-'+window.Miqat.prefs(JSON.parse(localStorage.getItem('fixture')).prefs).uiScale);
        if(capture)await page.screenshot({path:path.join(shots,'companion-browser-'+label+'.png')});
        if(label==='en-100') {
          if(capture)await page.locator('.pairing-qr').screenshot({path:path.join(shots,'companion-browser-qr.png')});
          if(capture)fs.writeFileSync(path.join(shots,'companion-browser-qr.json'),require('../../companion/qr').encode(qrFixture));
        }
      }
      await closeWithQueuedMismatch('reject');await page.locator('.pairing-code').waitFor({state:'detached'});
      await page.locator('[data-action=pairing-open]').click();await page.locator('.pairing-qr').waitFor();await page.evaluate(()=>window.companionRequest());
      await page.evaluate(()=>{window.pairingQrNode=document.querySelector('.pairing-qr');});
      await page.locator('[data-action=pairing-approve]').click();await page.locator('[data-action=pairing-approve]').waitFor({state:'detached'});
      assert.equal(await page.evaluate(()=>document.querySelector('.pairing-qr')===window.pairingQrNode),true,'approval preserves the actual QR DOM');
      assert.equal(await page.locator(':focus').getAttribute('data-action'),'pairing-cancel');assert.equal(await page.locator('[data-action=pairing-revoke]').count(),0,'approval waits for completion');
      await page.evaluate(()=>window.companionComplete());await page.locator('[data-action=pairing-revoke]').waitFor();await collect();
      await page.evaluate(()=>window.failCompanion=true);await page.locator('[data-action=pairing-revoke]').click();await page.waitForFunction(()=>document.querySelector('.pairing-controls [role=status]'));
      assert.equal(await page.locator('[data-action=pairing-revoke]').count(),1,'failed revocation keeps the phone');
      await page.evaluate(()=>window.failCompanion=false);await page.locator('[data-action=pairing-revoke]').click();await page.locator('[data-action=pairing-revoke]').waitFor({state:'detached'});
      await page.locator('[data-action=pairing-open]').click();await page.locator('.pairing-qr').waitFor();
      await closeWithQueuedMismatch('back');
      await page.waitForFunction(()=>!window.companionState.open,'leaving the pairing page cancels its window');
      await openPairingCode();
      await page.evaluate(()=>{Object.defineProperty(document,'hidden',{configurable:true,value:true});document.dispatchEvent(new Event('visibilitychange'));});
      await page.waitForFunction(()=>!window.companionBridge);assert.equal(await page.locator('.pairing-qr').count(),0,'backgrounding clears the QR immediately');
      assert.ok(await page.evaluate(()=>window.companionCalls.some(c=>c.method==='companionLeave')&&window.companionCalls.some(c=>c.action==='bridge-cancel')));
      await page.evaluate(()=>{Object.defineProperty(document,'hidden',{configurable:true,value:false});document.dispatchEvent(new Event('visibilitychange'));});
      await page.locator('[data-action=pairing-open]:enabled').waitFor();
      await page.evaluate(()=>{window.companionState.supported=false;window.publishCompanion();});await page.locator('[data-action=pairing-open]:disabled').waitFor();
      assert.equal(await page.locator('.pairing-qr').count(),0);assert.ok(await page.locator('.pairing-controls').innerText());
      await page.evaluate(()=>{window.companionState.supported=true;window.publishCompanion();});await page.locator('[data-action=pairing-open]:enabled').waitFor();
      await page.locator('[data-action=pairing-back]').click();
    }
    if(process.argv.includes('--remote-only')) {
      for(const lang of ['ar','en']) {
        await page.evaluate(lang=>localStorage.setItem('fixture',JSON.stringify({prefs:window.Miqat.prefs({lang}),input:'HDMI_1',startup:{enabled:false}})),lang);
        await page.reload();await inputRestored();
        let serial=0;
        const command=async(id,value='')=>{
          const request='R'.repeat(42)+(++serial).toString(36);
          await page.evaluate(command=>window.publishCompanion({command}),{request,id,value});
          await page.waitForFunction(request=>window.companionCalls.some(call=>call.method==='companionResult'&&call.request===request),request);
          return page.evaluate(request=>window.companionCalls.find(call=>call.method==='companionResult'&&call.request===request).status,request);
        };
        assert.equal(await command('device.home'),'accepted');await page.locator('.home').waitFor();
        assert.equal(await command('device.inputs'),'accepted');await page.locator('[data-action=select-input]').first().waitFor();
        assert.equal(await command('device.inputs','HDMI_2'),'accepted');await inputRestored();
        assert.equal(await command('device.inputs','arbitrary-input'),'unavailable');assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).input),'HDMI_2');
        assert.equal(await command('radio.play'),'accepted');await page.waitForFunction(()=>JSON.parse(localStorage.getItem('fixture')).media?.event==='playing');
        assert.equal(await command('device.home'),'busy','navigation does not discard current media/editor ownership');
        assert.equal(await command('radio.stop'),'accepted');await page.waitForFunction(()=>JSON.parse(localStorage.getItem('fixture')).media?.event==='stopped');
        assert.equal(await command('tests.adhan-short'),'accepted');await page.locator('.adhan-overlay').waitFor();
        assert.equal(await command('tests.cancel'),'accepted');await page.waitForFunction(()=>!document.querySelector('.adhan-overlay'));
        assert.equal(await command('device.home'),'accepted');await page.locator('.home').waitFor();
        const oldPrefs=await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs);
        await page.locator('[data-action=settings]').click();await page.locator('[data-action=section][data-value=appearance]').click();
        assert.equal(await command('device.home'),'accepted','browsing immediate settings holds no unsaved draft');assert.deepEqual(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs),oldPrefs);
        console.log('PASS: authenticated-command frontend dispatch '+lang+' Home/input validation/radio/adhan preview/Stop and local draft/media guards; native boundaries mocked');
      }
      assert.deepEqual(errors,[]);return;
    }
    if(process.argv.includes('--pairing-only')) {
      for(const lang of ['ar','en'])for(const uiScale of [80,100,150]) {
        await page.evaluate(({lang,uiScale})=>localStorage.setItem('fixture',JSON.stringify({prefs:window.Miqat.prefs({lang,uiScale}),input:'HDMI_1'})),{lang,uiScale});
        await page.reload();await inputRestored();await page.keyboard.press('Enter');await page.locator('[data-action=home]').click();await page.locator('[data-action=settings]').click();
        await pairingControls();
      }
      for(const theme of ['mihrab','mosaic','brass','rose']) {
        await page.evaluate(theme=>localStorage.setItem('fixture',JSON.stringify({prefs:window.Miqat.prefs({lang:'en',uiScale:100,theme}),input:'HDMI_1'})),theme);
        await page.reload();await inputRestored();await page.keyboard.press('Enter');
        await page.locator('[data-action=home]').click();await page.locator('[data-action=settings]').click();
        await page.locator('[data-action=section][data-value=device]').click();await page.locator('[data-action=companion]').click();
        await page.waitForSelector('[data-action=pairing-open]:enabled');await page.locator('[data-action=pairing-open]').click();await page.waitForSelector('.pairing-symbol > svg');
        const binding=await page.locator('.pairing-symbol > svg').evaluate((el,theme)=>{
          const d=window.MiqatData,expected=window.mihrabQr.palette(d.palettes[theme],d.qrStyle,d.palettes.mihrab['plaster-100']);
          return {paper:el.querySelector(':scope > rect').getAttribute('fill'),expected:expected.paper,rim:el.querySelector('#miqat-qr-rim stop').getAttribute('stop-color'),expectedRim:expected.rim[0],logo:el.querySelector('#miqat-qr-logo-tint feFlood').getAttribute('flood-color'),expectedLogo:d.palettes[theme]['gold-400']};
        },theme);
        assert.equal(binding.logo,binding.expectedLogo,'centre mark follows '+theme);assert.equal(binding.paper,binding.expected,'pairing paper follows '+theme);assert.equal(binding.rim,binding.expectedRim,'finder colour follows '+theme);
        if(capture)await page.screenshot({path:path.join(shots,'companion-approved-'+theme+'-en.png')});
      }
      assert.deepEqual(errors,[]);console.log('PASS: LG bilingual pairing QR, default Reject, approve/complete/revoke/failure, Back/background cleanup and unsupported state at 80/100/150%; actual theme binding in Mihrab/Mosaic/Brass/Rose. Luna/media are mocked.');return;
    }
    // Exercise the classic two-row shortcuts independently of the Signature dock.
    await page.evaluate(() => {
      const fixture = JSON.parse(localStorage.getItem('fixture') || '{}');
      fixture.prefs = window.Miqat.prefs({...fixture.prefs, background:'plain'});
      fixture.input = 'HDMI_1';
      localStorage.setItem('fixture', JSON.stringify(fixture));
    });
    await page.reload(); await inputRestored();
    await page.evaluate(() => { window.originalVideo = document.getElementById('input-video'); });
    // Magic Remote OK becomes a click while its pointer is visible.
    await page.mouse.click(960, 540);
    await page.waitForSelector('.bar', {timeout: 1500});
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('button').count(), 0);
    await page.keyboard.press('Enter');
    await page.waitForSelector('.bar');
    const barBounds = await page.locator('.bar').boundingBox();
    assert.equal(barBounds.y, 0, 'prayer bar stays at top like the Android dock');
    assert.ok(barBounds.height < 140, 'dock stays compact over HDMI');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'home');
    await page.keyboard.press('ArrowLeft');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'inputs');
    await page.keyboard.press('ArrowRight');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'home');
    await page.keyboard.press('Enter');
    await page.waitForSelector('.arch');
    assert.equal(await page.locator('html').getAttribute('dir'), 'rtl');
    assert.match(await page.locator('[data-countdown]').innerText(), /[٠-٩]/);
    assert.equal(await page.locator('.prayer-name').getAttribute('dir'), 'rtl');
    assert.match(await page.locator('.prayer-name').evaluate(el => getComputedStyle(el).fontFamily), /Alexandria/);
    assert.doesNotMatch(await page.locator('body').innerText(), /Miqat|ميقات/);
    async function homeControls(centered = false) {
      assert.equal(await page.locator('.verse').innerHTML(), sacred.prayerVerse.join(' <br>'), 'verse DOM keeps exact Arabic text and line breaks even when the layout hides it');
      assert.deepEqual(await page.locator('.home-quick button').evaluateAll(items => items.map(el => el.dataset.action)), ['prayer-day', 'inputs', 'radio', 'tv-settings', 'settings']);
      assert.equal(await page.locator('.home-apps [data-action=native-app]').count(), 6, 'Home offers six app shortcuts');
      const clock = await page.locator('.home-clock .clock').boundingBox();
      for (const control of await page.locator('.home-quick button').all()) {
        const b = await control.boundingBox();
        const docked = centered && ['prayer-day', 'radio', 'settings'].includes(await control.getAttribute('data-action'));
        assert.equal(await control.getAttribute('data-dock') !== null, docked);
        if (docked) {
          assert.ok(b.y >= 850 && b.y + b.height <= 1080, 'dock shortcuts fit below the prayer strip');
        } else {
          assert.ok(b.y < 150 && b.width <= (centered ? 88 : 72) && b.height <= (centered ? 76 : 72), 'quick controls are compact top icons');
          assert.ok(b.x >= clock.x + clock.width || b.x + b.width <= clock.x, 'top icons do not cover the clock');
        }
        assert.ok(await control.getAttribute('aria-label'), 'icon has an accessible name');
      }
      await homeNavigation(centered);
    }
    async function homeNavigation(centered = false) {
      const apps = page.locator('.home-apps button');
      assert.equal(await page.locator('#stage').getAttribute('data-centered'), String(centered));
      if (centered) {
        const ids = () => apps.evaluateAll(items => items.map(el => el.dataset.value));
        const favourites = await ids();
        assert.equal(await page.locator('.home-apps .favourite[data-dock]').count(), favourites.length);
        const end = await page.locator('html').getAttribute('dir') === 'rtl' ? 'ArrowLeft' : 'ArrowRight';
        await apps.last().focus();
        await page.keyboard.press('ArrowDown');
        assert.deepEqual(await ids(), favourites, 'Down keeps the same favourites');
        assert.ok(await apps.last().evaluate(el => el === document.activeElement), 'Down stays on the last favourite');
        await page.keyboard.press('ArrowUp');
        assert.equal(await page.locator(':focus').getAttribute('data-action'), 'tv-settings');
        await page.keyboard.press('ArrowDown');
        assert.ok(await apps.last().evaluate(el => el === document.activeElement), 'Down restores the same favourite');
        for (const action of ['radio', 'input', 'apps']) {
          await page.keyboard.press(end);
          assert.equal(await page.locator(':focus').getAttribute('data-action'), action);
        }
      } else {
        await gridNavigation(apps);
      }
      await page.keyboard.press('Enter');
      await page.waitForSelector('.app-grid');
      await appsNavigation();
      await page.keyboard.press('Escape');
      await page.waitForSelector('.home');
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'apps', 'Back from All apps restores its Home focus');
      await apps.first().focus();
    }
    async function gridNavigation(apps) {
      await page.evaluate(() => {
        const api = window['tv.miqat:core'].tv.miqat.core.HomeNavigation;
        const hook = window.homeContractHook = {api, original: api.move, calls: 0};
        api.move = function (...args) { hook.calls++; return hook.original.apply(api, args); };
      });
      for (let i = 0; i < 3; i++) {
        await apps.nth(i).focus();
        await page.keyboard.press('ArrowDown');
        assert.equal(await apps.nth(i + 3).evaluate(el => el === document.activeElement), true, 'Down reaches the second row');
        await page.keyboard.press('ArrowDown');
        assert.equal(await page.locator(':focus').getAttribute('data-action'), 'apps', 'Down from the last app row selects All apps');
        await page.keyboard.press('ArrowUp');
        assert.equal(await apps.nth(i + 3).evaluate(el => el === document.activeElement), true, 'Up restores the last Home app');
        await page.keyboard.press('ArrowUp');
        await page.keyboard.press('ArrowUp');
        assert.equal(await page.locator(':focus').getAttribute('data-action'), ['radio', 'tv-settings', 'settings'][i], 'Up enters the Android top-controls map');
      }
      const calls = await page.evaluate(() => {
        const hook = window.homeContractHook;
        hook.api.move = hook.original; delete window.homeContractHook;
        return hook.calls;
      });
      assert.equal(calls, 15, 'every Home arrow uses the shared contract exactly once');
      await apps.nth(3).focus();
      await page.keyboard.press('ArrowDown');
    }
    async function appsNavigation() {
      const tiles = page.locator('.app-grid .app-tile');
      const rtl = await page.locator('html').getAttribute('dir') === 'rtl';
      const end = rtl ? 'ArrowLeft' : 'ArrowRight', start = rtl ? 'ArrowRight' : 'ArrowLeft';
      await page.evaluate(() => {
        const api = window['tv.miqat:core'].tv.miqat.core.AllAppsNavigation;
        const hook = window.appsContractHook = {api, original: api.move, calls: 0};
        api.move = function (...args) { hook.calls++; return hook.original.apply(api, args); };
      });
      for (let i = 0; i < Math.min(5, await tiles.count()); i++) {
        await tiles.nth(i).focus();
        await page.keyboard.press('ArrowUp');
        assert.equal(await page.locator(':focus').getAttribute('data-action'), 'apps-back', 'Up from every first-row column selects Back');
      }
      for (const [key, actions] of [[end, ['prayer-day', 'settings', 'apps-back']], [start, ['settings', 'prayer-day', 'apps-back']]]) {
        for (const action of actions) {
          await page.keyboard.press(key);
          assert.equal(await page.locator(':focus').getAttribute('data-action'), action, 'horizontal movement stays in the circular Apps header');
        }
      }
      for (const [action, index] of [['apps-back', 0], ['prayer-day', 4], ['settings', 4]]) {
        await page.locator(`[data-action=${action}]`).focus();
        await page.keyboard.press('ArrowDown');
        assert.ok(await tiles.nth(index).evaluate(el => el === document.activeElement), 'header Down returns to the grid');
      }
      await tiles.nth(5).focus();
      await page.keyboard.press('ArrowUp');
      assert.ok(await tiles.first().evaluate(el => el === document.activeElement), 'Up from a lower row stays in app content');
      await tiles.nth(14).focus();
      await page.keyboard.press('ArrowDown');
      assert.ok(await tiles.nth(15).evaluate(el => el === document.activeElement), 'Down clamps to the partial final row');
      await page.keyboard.press('ArrowDown');
      assert.ok(await tiles.nth(15).evaluate(el => el === document.activeElement), 'Down stays at the final row');
      await page.keyboard.press(start);
      assert.ok(await tiles.nth(15).evaluate(el => el === document.activeElement), 'horizontal grid movement stays within its row');
      const calls = await page.evaluate(() => {
        const hook = window.appsContractHook;
        hook.api.move = hook.original; delete window.appsContractHook;
        return hook.calls;
      });
      assert.equal(calls, Math.min(5, await tiles.count()) + 13, 'every All apps arrow uses the shared contract exactly once');
    }
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'native-app', 'Home starts in app content');
    await homeControls();
    await page.locator('[data-action=prayer-day]').focus();
    await page.keyboard.press('ArrowLeft');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'inputs', 'RTL remote moves along the small top row');
    await page.keyboard.press('ArrowDown');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'native-app', 'Down reaches app tiles');
    if(capture)await page.screenshot({path: path.join(shots, 'home-ar.png')});
    assert.equal(await page.locator('.arch-shape path').first().getAttribute('d'), JSON.parse(fs.readFileSync(path.join(__dirname, '../../shared/design/mihrab.json'))).outer, 'Home uses the canonical Miqat crown and shoulders');
    const arCount = await page.locator('.prayer').count(); assert.equal(arCount, 6);
    await page.locator('[data-action=settings]').click();
    async function checkHomeCity() {
      const rtl = await page.locator('html').getAttribute('dir') === 'rtl';
      const start = rtl ? 'ArrowRight' : 'ArrowLeft', end = rtl ? 'ArrowLeft' : 'ArrowRight';
      const focused = () => page.locator(':focus').getAttribute('data-action');
      const centered = await page.locator('#stage').getAttribute('data-centered') === 'true';
      await page.locator('.home-quick [data-action=' + (centered ? 'inputs' : 'prayer-day') + ']').focus();
      await page.keyboard.press(start);
      assert.equal(await focused(), 'home-city', 'the city is one step past the first header control');
      await page.keyboard.press(start);
      assert.equal(await focused(), 'home-city');
      await page.keyboard.press(end);
      assert.equal(await focused(), centered ? 'inputs' : 'native-app');
      await page.locator('[data-action=home-city]').focus(); await page.keyboard.press('ArrowDown');
      assert.equal(await focused(), 'native-app', 'Down returns to the apps');
      await page.locator('[data-action=home-city]').focus(); await page.keyboard.press('Enter');
      await page.locator('.picker').waitFor();
      assert.ok(await page.locator('.picker [data-action=choose]').count(), 'the city opens the Location choices');
      await page.keyboard.press('Escape');
      assert.equal(await page.locator('.settings-nav .selected').getAttribute('data-value'), 'prayer');
      assert.ok(await page.locator('[data-ui="prayer.location"]').evaluate(el => {
        el.focus(); return getComputedStyle(el.querySelector('.value')).color === getComputedStyle(el).color;
      }), 'a focused row keeps its value readable');
      while (!(await page.locator('.home-quick').count())) await page.keyboard.press('Escape');
      if (centered) {
        const ring = await page.evaluate(() => {
          const now = new Date(), prefs = window.Miqat.prefs(JSON.parse(localStorage.getItem('fixture')).prefs);
          const day = window.Miqat.day(now, prefs), gone = window.Miqat.progress(day, window.Miqat.next(day, now), now);
          const arc = parseFloat(document.querySelector('[data-progress]').getAttribute('stroke-dasharray'));
          const turn = parseFloat(document.querySelector('[data-marker]').getAttribute('transform').slice(7));
          return {gone, arc, turn};
        });
        assert.ok(Math.abs(ring.arc - 1298 * (1 - ring.gone)) < 8, 'the ring drains as the prayer nears: ' + JSON.stringify(ring));
        assert.ok(Math.abs(ring.turn - 260 * ring.gone) < 2, 'the marker leads the remaining time');
      }
    }
    async function settingsCoverage() {
      const screens = [];
      async function capture(name, selector) {
        const bindings = await page.locator(selector).evaluateAll(items => items.map(el =>
          ({id: el.dataset.ui, kind: el.dataset.uiKind, value: el.dataset.value, text: el.textContent})));
        screens.push({name, bindings});
        return bindings;
      }
      async function collect(section) {
        // The contract lists the pinned Cancel and Apply after the choices they save.
        const {bound, ...state} = await page.locator('.settings-rows button:not([data-action=carousel-step]), .appearance-bar button').evaluateAll(items => ({
          bound: items.map(el => ({
            id: el.getAttribute('data-ui'), kind: el.getAttribute('data-ui-kind'), label: el.firstChild.textContent,
            editor: el.querySelector('.segments') ? 'segments' : el.querySelector('.carousel-cards') ? 'carousel' : 'list',
            role: el.getAttribute('role'), checked: el.getAttribute('aria-checked'),
            action: el.getAttribute('data-action'), values: JSON.parse(el.getAttribute('data-ui-values')),
            indexes: Array.from(el.querySelectorAll('.segment'), segment => Number(segment.dataset.choiceIndex))
          })),
          mode: document.getElementById('stage').getAttribute('data-layout'),
          customize: document.querySelector('[data-action=appearance-customize]')?.getAttribute('aria-expanded') === 'true',
          showInput: window.Miqat.prefs(JSON.parse(localStorage.getItem('fixture')).prefs).bootToInput,
          inputs: window.reportedInputs
        }));
        if (section === 'appearance') bound.splice(bound.findIndex(item => item.id === 'appearance.countdown') - 2, 0, ...bound.splice(0, 2));
        screens.push({name: 'settings/' + section, bindings: bound, ...state});
        assert.ok(bound.length);
        assert.equal(new Set(bound.map(item => item.id)).size, bound.length, 'no duplicate control in an actual section');
        for (const item of bound) {
          assert.ok(item.id, 'every actual settings row has a contract ID: ' + item.action);
          const expected = await page.evaluate(({id, kind}) => {
            const control = window['tv.miqat:core'].tv.miqat.core.UiContract.bind(id, kind);
            const [key, index] = control.labelKey.split(':');
            const label = window.MiqatData.strings[key][document.documentElement.lang];
            return index === undefined ? label : label[Number(index)];
          }, item);
          assert.equal(item.label, expected, 'actual row uses its canonical bilingual label');
          if (item.kind === 'choice') {
            if (item.id === 'display.digits') {
              const labels = await page.locator('[data-ui="display.digits"] .segment').allTextContents();
              assert.ok(labels.includes('0123') && labels.includes('٠١٢٣'), 'digit samples remain distinct in both languages');
            }
            assert.ok(Array.isArray(item.values), 'actual choice binding exposes values');
            if (item.editor === 'segments') assert.deepEqual(item.indexes, item.values.map((_, index) => index), item.id);
          }
          if (item.kind === 'toggle') {
            assert.equal(item.role, 'switch', 'actual toggle exposes a switch, not a text status');
            assert.ok(['true', 'false'].includes(item.checked), 'switch exposes its saved state');
          }
        }
      }
      for (const section of ['prayer', 'reminders', 'radio', 'appearance', 'display', 'network', 'device', 'tests']) {
        await page.locator('[data-action=section][data-value=' + section + ']').click();
        await collect(section);
        if (section === 'device') {
          await page.locator('[data-action=bootToInput]').click();
          await collect(section);
          await page.locator('[data-action=bootToInput]').click();
        }
      }
      await pairingControls(async()=>{
        const controls=await capture('pairing', '.pairing-controls button[data-ui]');
        for(const item of controls){
          const expected=await page.evaluate(({id,kind})=>{const c=window['tv.miqat:core'].tv.miqat.core.UiContract.bind(id,kind);return window.MiqatData.strings[c.labelKey][document.documentElement.lang];},item);
          assert.ok(item.text.includes(expected),'actual pairing control uses canonical bilingual label');
        }
      });
      await page.locator('[data-action=section][data-value=appearance]').click();
      await page.locator('[data-action=appearance-customize]').click();
      const countdown = page.locator('[data-action=homeLayout]');
      const rtl = await page.locator('html').getAttribute('dir') === 'rtl';
      await countdown.focus();
      await page.keyboard.press(rtl ? 'ArrowRight' : 'ArrowLeft');
      await page.keyboard.press(rtl ? 'ArrowRight' : 'ArrowLeft');
      for (let mode = 0; mode < 3; mode++) {
        await collect('appearance');
        if (mode < 2) await page.keyboard.press(rtl ? 'ArrowLeft' : 'ArrowRight');
      }
      await page.locator('[data-action=reset-layout]').click();
      await page.locator('[data-action=section][data-value=reminders]').click();
      await page.locator('[data-action=offsets]').click();
      await collect('offsets');
      await page.keyboard.press('Escape');
      await page.locator('[data-action=adhan-screen]').click();
      await collect('adhan-screen');
      await page.keyboard.press('Escape');
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'adhan-screen');
      await page.locator('[data-action=section][data-value=prayer]').click();
      await page.locator('[data-action=prayer-day]').click();
      const prayerBindings = await capture('prayer-day', '[data-action=bell]');
      assert.equal(prayerBindings.length, 5);
      assert.equal(new Set(prayerBindings.map(c => c.id)).size, 5);
      for (const control of prayerBindings) assert.equal(control.kind, 'toggle');
      const bellsBefore = await page.evaluate(() => window.Miqat.prefs(JSON.parse(localStorage.getItem('fixture')).prefs).bells);
      for (const index of [0, 2, 3, 4, 5]) {
        const bell = page.locator('[data-action=bell][data-value="' + index + '"]');
        for (const value of [!bellsBefore[index], bellsBefore[index]]) {
          const previous = await bell.elementHandle();
          await bell.click();
          // The mock persists before replying; wait for the real save callback to redraw.
          await page.waitForFunction(el => !el.isConnected, previous);
          await previous.dispose();
          assert.equal(await page.evaluate(index => JSON.parse(localStorage.getItem('fixture')).prefs.bells[index], index), value);
        }
      }
      assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.bells), bellsBefore);
      await page.keyboard.press('Escape');
      await page.waitForSelector('.settings-page');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'prayer.today', 'Back restores the originating setting');
      await page.locator('[data-action=section][data-value=device]').click();
      await page.locator('[data-ui="device.about"]').click();
      await capture('about', '.about-actions button');
      await page.keyboard.press('Escape');
      await page.locator('[data-action=section][data-value=tests]').click();
      await page.locator('[data-action=test-adhan]').click();
      const quietInput = page.locator('[data-action=quiet-input]');
      await quietInput.waitFor();
      assert.equal(await quietInput.getAttribute('data-ui-kind'), 'action');
      await capture('adhan', '#overlay [data-ui]');
      await page.keyboard.press('Escape');
      await inputRestored();
      await page.locator('[data-action=section][data-value=device]').click();
      await page.locator('[data-ui="device.apps"]').click();
      for (const tile of [page.locator('.app-grid .favourite').nth(1), page.locator('.app-grid .app-tile:not(.favourite)').first()]) {
        await holdFavourite(tile);
        await capture('favourites/menu', '.favourites-options button');
        await page.keyboard.press('Escape');
      }
      await page.keyboard.press('Escape');
      await page.locator('.home-quick [data-action=radio]').click();
      for (const [name, action] of [['home-radio', 'radio-play'], ['home-radio/playing', 'radio-stop']]) {
        await capture(name, '[data-radio-toggle] button');
        await page.locator('[data-action=' + action + ']').click();
      }
      await page.locator('[data-action=radio-play]').waitFor(); await inputRestored();
      await page.keyboard.press('Escape');
      await checkHomeCity();
      await page.locator('.home-quick [data-action=settings]').click();
      validateUi(contract, screens);
      await page.locator('[data-action=section][data-value=prayer]').click();
    }
    async function settingsValuesFit() {
      for (const [section, actions] of [['reminders', ['remind', 'voice']], ['tests', ['testPrayer', 'test-banner', 'test-card']]]) {
        await page.locator('[data-action=section][data-value=' + section + ']').click();
        for (const action of actions) {
          const bounds = await page.locator('[data-action=' + action + '] .value').evaluate(el => {
            // Scrolled sections intentionally hide offscreen rows until reached.
            el.closest('button').scrollIntoView({block:'center'});
            const range = document.createRange();
            range.selectNodeContents(el);
            const text = range.getBoundingClientRect();
            let fits = true;
            // Old WebKit paints Arabic outside normal font metrics; check every clipping ancestor.
            for (let parent = el; parent; parent = parent.parentElement) {
              const style = getComputedStyle(parent), box = parent.getBoundingClientRect();
              if (style.overflowX !== 'visible') fits &&= text.left >= box.left + 1 && text.right <= box.right - 1;
              if (style.overflowY !== 'visible') fits &&= text.top >= box.top + 1 && text.bottom <= box.bottom - 1;
            }
            return {label: el.textContent, fits};
          });
          assert.ok(bounds.fits, 'settings value glyphs have paint clearance inside their clipping box: ' + bounds.label);
        }
        const wraps = await page.locator('[data-action=' + actions[0] + '] .value').evaluate(el => {
          const original = el.innerHTML;
          el.textContent = (el.textContent + ' ').repeat(24);
          const value = el.getBoundingClientRect(), button = el.parentElement.getBoundingClientRect();
          const result = {wrapped: value.height > parseFloat(getComputedStyle(el).fontSize) * 2,
            contained: value.left >= button.left && value.right <= button.right && value.top >= button.top && value.bottom <= button.bottom};
          el.innerHTML = original;
          return result;
        });
        assert.ok(wraps.wrapped && wraps.contained, 'long settings values wrap inside their row');
      }
    }
    async function onlineChecks() {
      await page.locator('[data-action=section][data-value=prayer]').click();
      const before = await page.evaluate(() => ({prefs: JSON.parse(localStorage.getItem('fixture')).prefs,
        source: document.getElementById('input-video').innerHTML, media: window.mediaCalls.length}));
      await page.locator('[data-action=online-prayer]').click();
      await page.waitForSelector('.online-check tbody tr');
      assert.equal(await page.locator('.online-check tbody tr').count(), 6);
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'online-back');
      const back = await page.locator('[data-action=online-back]').boundingBox(), brand = await page.locator('.online-check .brand').boundingBox();
      assert.ok(back.x + back.width < brand.x || brand.x + brand.width < back.x, 'Back and the brand have separate header space');
      for (const cell of await page.locator('.online-check th, .online-check td, .online-note, [data-action=online-retry]').all()) {
        const box = await cell.boundingBox();
        assert.ok(box.x >= 0 && box.y >= 0 && box.x + box.width <= 1920 && box.y + box.height <= 1080, 'online comparison fits screen');
      }
      const lang = await page.locator('html').getAttribute('lang');
      if(capture)await page.screenshot({path: path.join(shots, 'online-' + lang + '.png')});
      assert.deepEqual(await page.evaluate(() => ({prefs: JSON.parse(localStorage.getItem('fixture')).prefs,
        source: document.getElementById('input-video').innerHTML, media: window.mediaCalls.length})), before, 'manual comparison preserves settings and HDMI');
      await page.keyboard.press('Escape');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'prayer.online');
      await page.evaluate(() => { window.failOnline = true; });
      await page.locator('[data-action=online-prayer]').click();
      await page.waitForSelector('[data-action=online-retry]');
      assert.equal(await page.locator('.online-check [role=status]').innerText(), await page.evaluate(() => window.MiqatData.strings.onlineUnavailable[document.documentElement.lang]));
      await page.evaluate(() => { window.failOnline = false; });
      await page.locator('[data-action=online-retry]').click(); await page.waitForSelector('.online-check tbody tr');
      await page.keyboard.press('Escape');
      await page.evaluate(() => { window.deferOnline = true; });
      await page.locator('[data-action=online-prayer]').click();
      await page.waitForFunction(() => window.onlineReplies?.length === 1);
      await page.keyboard.press('Escape');
      await page.evaluate(() => window.onlineReplies.shift()());
      assert.equal(await page.locator('.online-check').count(), 0, 'late result cannot reopen the comparison');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'prayer.online');
      assert.equal(await page.evaluate(() => window.onlineCalls.at(-1).action), 'cancel');
      await page.locator('[data-action=online-prayer]').click();
      await page.waitForFunction(() => window.onlineReplies?.length === 1);
      await page.evaluate(() => {
        const state = JSON.parse(localStorage.getItem('fixture'));
        state.pendingAlert = {id: 'online:banner:' + Date.now(), mode: 'banner', prayer: 0, test: true};
        localStorage.setItem('fixture', JSON.stringify(state));
        document.dispatchEvent(new CustomEvent('webOSRelaunch', {detail: {alertId: state.pendingAlert.id}}));
      });
      await page.waitForSelector('#overlay [data-action=dismiss-alert]');
      await page.evaluate(() => window.onlineReplies.shift()());
      assert.ok(await page.evaluate(() => document.getElementById('overlay').contains(document.activeElement)), 'late response preserves alert focus');
      await page.locator('#overlay [data-action=dismiss-alert]').click();
      await page.waitForSelector('.online-check [data-action=online-retry]');
      await page.keyboard.press('Escape');
      await page.evaluate(() => {
        const state = JSON.parse(localStorage.getItem('fixture')); delete state.pendingAlert;
        localStorage.setItem('fixture', JSON.stringify(state));
      });
      await page.locator('[data-action=online-prayer]').click();
      await page.waitForFunction(() => window.onlineReplies?.length === 1);
      await page.evaluate(() => {
        Object.defineProperty(document, 'hidden', {configurable: true, value: true}); document.dispatchEvent(new Event('visibilitychange'));
        Object.defineProperty(document, 'hidden', {configurable: true, value: false}); document.dispatchEvent(new Event('visibilitychange'));
        window.onlineReplies.shift()();
      });
      await page.waitForSelector('[data-action=online-retry]');
      assert.equal(await page.locator('.online-check tbody tr').count(), 0, 'suspend cancels and keeps a retryable view');
      await page.keyboard.press('Escape');
      await page.evaluate(() => { window.deferOnline = false; });
      assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs), before.prefs);
    }
    await settingsValuesFit();
    await settingsCoverage();
    await onlineChecks();
    await page.locator('[data-action=section][data-value=prayer]').click();
    if(capture)await page.screenshot({path: path.join(shots, 'settings-ar.png')});
    await page.keyboard.press('ArrowLeft');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'city', 'RTL direction enters settings rows');
    await page.keyboard.press('Escape');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'section', 'Back returns to sidebar');
    await page.locator('[data-action=section][data-value=reminders]').click();
    await page.locator('[data-action=automatic]').focus();
    const reminderRows = await page.locator('.settings-rows button:enabled').count();
    for (let i = 1; i < reminderRows; i++) await page.keyboard.press('ArrowDown');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'tests', 'remote reaches the last scrolling reminder setting');
    const bottomSetting = await page.locator(':focus').boundingBox();
    assert.ok(bottomSetting.y >= 172 && bottomSetting.y + bottomSetting.height <= 972, 'focused row scrolls fully into view');
    if(capture)await page.screenshot({path: path.join(shots, 'reminders-ar.png')});
    await page.locator('[data-action=section][data-value=display]').click();
    async function selectInlineChoice(action, value) {
      const row = page.locator('[data-action=' + action + ']');
      const index = JSON.parse(await row.getAttribute('data-ui-values')).indexOf(value);
      assert.ok(index >= 0, action + ' offers ' + value);
      await row.focus(); await page.keyboard.press('Enter');
      await row.locator('[data-choice-index="' + index + '"]').click();
      await page.keyboard.press('Enter');
      await page.locator('[data-action=' + action + ']:not(.editing)').waitFor();
    }
    await selectInlineChoice('language', 'en');
    await page.waitForFunction(() => document.documentElement.dir === 'ltr');
    assert.equal(await page.locator('html').getAttribute('dir'), 'ltr');
    await settingsValuesFit();
    await settingsCoverage();
    await page.evaluate(() => sessionStorage.removeItem('full-input-inventory'));
    await onlineChecks();
    await page.locator('[data-action=section][data-value=prayer]').click();
    await page.locator('[data-action=city]').click();
    await page.locator('[data-action=choose][data-value=Egypt]').click();
    await page.locator('[data-action=choose][data-value=giza]').click();
    await page.waitForSelector('[data-action=city]');
    assert.match(await page.locator('[data-action=city]').innerText(), /Giza/);
    await selectInlineChoice('hanafi', 'hanafi');
    assert.match(await page.locator('[data-action=hanafi] .segment.selected').innerText(), /Hanafi/);
    await page.locator('[data-action=section][data-value=device]').click();
    await page.locator('[data-action=startup]').click();
    await page.waitForFunction(() => document.querySelector('[data-action=startup]').getAttribute('aria-checked') === 'true');
    assert.equal(await page.locator('[data-action=startup]').getAttribute('role'), 'switch');
    if(capture)await page.screenshot({path: path.join(shots, 'settings-en.png')});
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await page.waitForSelector('.arch');
    await homeControls();
    await page.locator('[data-action=prayer-day]').focus();
    await page.keyboard.press('ArrowRight');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'inputs', 'LTR remote moves along the small top row');
    if(capture)await page.screenshot({path: path.join(shots, 'home-en.png')});
    await page.locator('[data-action=apps]').click();
    assert.equal(await page.locator('.app-grid button').count(), 16);
    if(capture)await page.screenshot({path: path.join(shots, 'apps-en.png')});
    assert.equal(await page.locator('[data-action=apps-back]').getAttribute('aria-label'), 'Back');
    await page.locator('[data-action=apps-back]').click();
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'apps', 'visible Back restores Home focus');
    await page.keyboard.press('Enter');
    await page.locator('.apps-tools [data-action=settings]').click();
    assert.equal(await page.locator('[data-action=settings-back]').getAttribute('aria-label'), 'Back');
    await page.locator('[data-action=settings-back]').click();
    assert.equal(await page.locator('.apps-page').count(), 1, 'Settings visible Back returns to All apps');
    await page.locator('.apps-tools [data-action=settings]').click();
    await page.keyboard.press('Escape');
    await page.waitForSelector('.apps-page');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'settings', 'Settings opened from apps returns to apps');
    await page.locator('.apps-tools [data-action=prayer-day]').click();
    await page.keyboard.press('Escape');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'prayer-day', 'prayer chip returns to apps');
    assert.equal(await page.locator('[data-value="com.webos.app.adapp"]').count(), 0);
    await page.locator('[data-value="netflix"]').focus();
    for (let i = 0; i < 3; i++) await page.keyboard.press('ArrowDown');
    assert.equal(await page.locator(':focus').getAttribute('data-value'), 'com.palmdts.devmode', 'remote reaches the last app row in the five-column grid');
    await page.locator('[data-value="com.webos.app.browser"]').click();
    assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).launchedApp), 'com.webos.app.browser');
    await page.evaluate(() => { window.failAppLaunch = true; });
    await page.locator('[data-value="com.webos.app.smartshare"]').click();
    await page.waitForSelector('#notice', {state: 'visible'});
    assert.match(await page.locator('#notice').innerText(), /Could not open/);
    assert.equal(await page.locator('.app-grid').count(), 1, 'failed launch leaves app list usable');
    await page.evaluate(() => { window.failAppLaunch = false; });
    if(capture)await page.screenshot({path: path.join(shots, 'apps-error-en.png')});
    await page.keyboard.press('Escape');
    await page.waitForSelector('.home');
    await page.locator('[data-action=inputs]').click();
    await page.locator('[data-value=HDMI_2]').click();
    await page.waitForSelector('#screen button', {state: 'detached'});
    assert.equal(await page.locator('button').count(), 0);
    assert.equal(await page.evaluate(() => window.originalVideo === document.getElementById('input-video')), true, 'internal navigation retains video element');
    await page.keyboard.press('Enter');
    assert.match(await page.locator('.bar').getAttribute('aria-label'), /HDMI 2/);
    if(capture)await page.screenshot({path: path.join(shots, 'bar-en.png')});
    const buttons = await page.locator('button').all();
    for (const button of buttons) {
      const bounds = await button.boundingBox();
      assert.ok(bounds.x >= 0 && bounds.y >= 0 && bounds.x + bounds.width <= 1920 && bounds.y + bounds.height <= 1080, 'button fits screen');
    }
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('button').count(), 0, 'Back dismisses bar without closing app');
    await page.reload(); await inputRestored();
    await page.keyboard.press('Enter');
    assert.match(await page.locator('.bar').getAttribute('aria-label'), /HDMI 2.*Giza/);
    await page.locator('[data-action=input]').click();
    assert.equal(await page.locator('button').count(), 0, 'clicking Hide does not reopen the dock');
    await page.locator('#screen').click({position: {x: 960, y: 540}});
    await page.waitForSelector('.bar');
    await page.locator('[data-action=settings]').click();
    await page.locator('[data-action=section][data-value=prayer]').click();
    assert.equal(await page.locator('[data-action=offsets]').count(), 0);
    await page.locator('[data-action=section][data-value=reminders]').click();
    await page.locator('[data-action=offsets]').click();
    await page.locator('[data-action=offset-0]').click();
    await page.keyboard.press('ArrowRight');
    await page.keyboard.press('ArrowRight');
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-action=offset-0]');
    assert.match(await page.locator('[data-action=offset-0]').innerText(), /2 min/);
    await page.locator('[data-action=offset-0]').click();
    await page.keyboard.press('ArrowRight');
    await page.keyboard.press('Escape');
    assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs.offsets[0]),3,'Back preserves the direct stepper adjustment');
    const numericBefore = await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs);
    const numberCases = [
      ['prayer', 'hijriOffset', -2, 2, 1, numericBefore.hijriOffset],
      ['reminders', 'volume', 0, 100, 5, numericBefore.volume],
      ...numericBefore.offsets.map((value, i) => ['offsets', 'offset-' + i, -30, 30, 1, value])
    ];
    async function numberArrows(code, times) {
      for (let i=0;i<times;i++) await page.keyboard.press(code===37?'ArrowLeft':'ArrowRight');
    }
    for (const [section, action, low, high, step, original] of numberCases) {
      await page.locator('[data-action=section][data-value=' + (section === 'offsets' ? 'reminders' : section) + ']').click();
      if (section === 'offsets') await page.locator('[data-action=offsets]').click();
      const row = page.locator('[data-action=' + action + ']');
      for (const [code, expected] of [[37, low], [39, high]]) {
        await row.click();
        await numberArrows(code, 100);
        assert.equal(await row.locator('.inline-step strong').innerText(), expected + (action === 'volume' ? '%' : action.startsWith('offset-') ? ' min' : ''), 'real editor clamps ' + action);
        await page.keyboard.press('Enter');
        await page.locator('[data-action=' + action + ']:not(.editing)').waitFor();
      }
      await row.click(); await numberArrows(37, 100); await page.keyboard.press('Escape');
      if(section==='offsets') await page.locator('[data-action=offsets]').click();
      await row.click();
      assert.equal(await row.locator('.inline-step strong').innerText(), low + (action === 'volume' ? '%' : action.startsWith('offset-') ? ' min' : ''), 'Back preserves the last immediate adjustment');
      assert.ok(Number.isInteger((high - original) / step));
      await numberArrows(39, (original - low) / step);
      await page.keyboard.press('Enter'); await page.locator('[data-action=' + action + ']:not(.editing)').waitFor();
    }
    assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs), numericBefore, 'all numeric save/cancel round trips restore original preferences');
    await page.locator('[data-action=section][data-value=reminders]').click();
    await page.locator('[data-action=offsets]').click();
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('.settings-nav .selected').getAttribute('data-value'), 'reminders');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'offsets');
    await page.locator('[data-action=section][data-value=prayer]').click();
    await page.locator('[data-action=prayer-day]').click();
    assert.equal(await page.locator('[data-action=bell]').count(), 5, 'no sunrise bell');
    await page.locator('[data-action=bell][data-value="0"]').click();
    await page.waitForFunction(() => document.querySelector('[data-action=bell][data-value="0"]').getAttribute('aria-checked') === 'false');
    if(capture)await page.screenshot({path: path.join(shots, 'prayer-day-en.png')});
    await page.locator('[data-action=tests]').click();
    await page.locator('[data-action=section][data-value=reminders]').click();
    await page.locator('[data-action=voice]').click();
    assert.equal(await page.locator('.voice-name').count(), voices.length, 'every available adhan voice is in one scrollable list');
    assert.equal(await page.locator('.voice-preview').count(), voices.length, 'each voice has a preview control');
    assert.equal(await page.locator('[data-value=alafasy]').count(), 0, 'retired recording is not selectable');
    await page.locator('[data-action=preview-voice][data-value=makkah]').click();
    await page.waitForFunction(() => document.querySelector('audio') && document.querySelector('audio').getAttribute('src'));
    assert.match(await page.locator('audio').getAttribute('src'), /makkah\.mp3$/);
    assert.equal(await page.locator('.voice-list').count(), 1, 'preview stays in the voice list');
    const voiceScroll = await page.locator('.voice-list').evaluate(el => el.scrollTop);
    assert.ok(voiceScroll > 0, 'last voice is reachable by scrolling');
    await page.evaluate(() => document.querySelector('audio').dispatchEvent(new Event('ended')));
    await inputRestored();
    assert.equal(await page.locator('.voice-list').evaluate(el => el.scrollTop), voiceScroll, 'preview completion preserves list position');
    if(capture)await page.screenshot({path: path.join(shots, 'voices-en.png')});
    await page.keyboard.press('Escape');
    await page.locator('[data-action=section][data-value=tests]').click();
    const loadsBefore = await page.evaluate(() => window.mediaCalls.filter(c => c.tag === 'VIDEO').length);
    await page.locator('[data-action=test-banner]').click();
    await page.waitForSelector('.banner-overlay .alert-box');
    assert.equal(await page.evaluate(() => window.mediaCalls.filter(c => c.tag === 'VIDEO').length), loadsBefore, 'silent banner never pauses, unloads or reloads HDMI');
    assert.equal(await page.locator('#input-video source').getAttribute('src'), 'ext://hdmi:2');
    if(capture)await page.screenshot({path: path.join(shots, 'banner-en.png')});
    await page.locator('[data-action=dismiss-alert]').click();
    assert.equal(await page.locator('.bar').count(), 0, 'pointer dismiss must not open the bar underneath');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'test-banner', 'banner returns to the test that opened it');
    async function tests() {
      if (!(await page.locator('.settings-page').count())) {
        if (!(await page.locator('[data-action=settings]').count())) { await page.keyboard.press('Enter'); }
        await page.locator('[data-action=settings]').click();
      }
      await page.locator('[data-action=section][data-value=tests]').click();
    }
    await tests();
    await page.locator('[data-action=test-card]').click();
    assert.equal(await page.evaluate(() => window.mediaCalls.filter(c => c.tag === 'VIDEO').length), loadsBefore, 'silent card preserves HDMI');
    await page.keyboard.press('Escape');
    await tests();
    await page.locator('[data-action=test-adhan]').click();
    await page.waitForFunction(() => document.querySelector('audio') && document.querySelector('audio').getAttribute('src'));
    assert.match(await page.locator('audio').getAttribute('src'), /chebae_fajr\.mp3$/);
    assert.equal(await page.locator('#input-video source').count(), 1, 'adhan retains HDMI while audio plays');
    assert.equal(await page.locator('#input-video source').getAttribute('src'), 'ext://hdmi:2', 'adhan retains the selected HDMI picture');
    assert.deepEqual(await page.locator('#input-video').evaluate(el => [el.volume, el.muted]), [0.15, false], 'adhan lowers HDMI before starting');
    assert.equal(await page.locator('[data-action=quiet-input]').innerText(), 'Mute HDMI');
    if(capture)await page.screenshot({path: path.join(shots, 'adhan-test-en.png')});
    assert.equal(await page.locator('.call-frame').count(), 1, 'adhan uses the Android mihrab layout');
    assert.match(await page.locator('#overlay').evaluate(el => getComputedStyle(el).backgroundColor), /^rgb\(/, 'Adhan covers HDMI with an opaque background');
    assert.equal(await page.locator('#screen').evaluate(el => getComputedStyle(el).visibility), 'hidden', 'adhan hides the originating page outside its mihrab');
    assert.equal(await page.locator('.call-verse').innerText(), 'حَيَّ عَلَى الصَّلَاةِ');
    assert.deepEqual(await page.locator('.call-column button').allTextContents(), ['Close'], 'Only playback controls appear during the Adhan');
    await page.locator('[data-action=dismiss-alert]').click();
    await inputRestored();
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'test-adhan', 'adhan returns to the original test row');
    assert.equal(await page.locator('#screen').evaluate(el => getComputedStyle(el).visibility), 'visible', 'dismissing adhan restores the originating page');
    assert.equal(await page.locator('audio').count(), 0, 'audio source removed before input returns');
    assert.equal(await page.locator('#input-video source').getAttribute('src'), 'ext://hdmi:2');
    await tests();
    await page.locator('[data-action=test-spoken]').click();
    await page.waitForFunction(() => document.querySelector('audio') && document.querySelector('audio').getAttribute('src'));
    assert.equal(await page.locator('#input-video source').count(), 0, 'spoken playback retains the existing decoder handoff');
    assert.match(await page.locator('audio').getAttribute('src'), /before_fajr\.mp3$/);
    await page.evaluate(() => document.querySelector('audio').dispatchEvent(new Event('ended')));
    await inputRestored();
    await tests();
    await page.locator('[data-action=test-adhan]').click();
    await muteHdmiDuringAdhan();
    assert.equal(await page.locator('[data-action=quiet-input]').innerText(), 'Hide HDMI');
    await page.keyboard.press('Enter');
    assert.equal(await page.locator('#input-video source').count(), 0, 'Hide HDMI releases the decoder');
    assert.match(await page.locator('#overlay').evaluate(el => getComputedStyle(el).backgroundColor), /^rgb\(/, 'the full call page is opaque');
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'dismiss-alert');
    await page.waitForFunction(() => document.querySelector('audio')?.getAttribute('src'), null);
    await page.keyboard.press('Escape');
    await inputRestored();
    await page.locator('#input-video').evaluate(video => Object.defineProperty(video, 'volume', {configurable: true, get: () => 1, set() {}}));
    await tests();
    await page.locator('[data-action=test-adhan]').click();
    await page.locator('[data-action=quiet-input]').waitFor();
    assert.equal(await page.locator('#input-video').evaluate(video => video.muted), true, 'rejected attenuation falls back to mute');
    assert.equal(await page.locator('[data-action=quiet-input]').innerText(), 'Hide HDMI');
    await page.locator('#input-video').evaluate(video => delete video.volume);
    await page.keyboard.press('Escape');
    await inputRestored();
    await page.locator('#input-video').evaluate(video => {
      Object.defineProperty(video, 'volume', {configurable: true, get: () => 1, set() {}});
      Object.defineProperty(video, 'muted', {configurable: true, get: () => false, set() {}});
    });
    await tests();
    await page.locator('[data-action=test-adhan]').click();
    await page.waitForFunction(() => document.querySelector('audio')?.getAttribute('src'));
    assert.equal(await page.locator('#input-video source').count(), 0, 'rejected volume and mute release HDMI before adhan');
    assert.match(await page.locator('#overlay').evaluate(el => getComputedStyle(el).backgroundColor), /^rgb\(/);
    await page.locator('#input-video').evaluate(video => { delete video.volume; delete video.muted; });
    await page.keyboard.press('Escape');
    await inputRestored();
    await tests();
    await page.locator('[data-action=test-adhan]').click();
    await page.waitForFunction(() => document.querySelector('audio') && document.querySelector('audio').getAttribute('src'));
    await page.evaluate(() => {
      const audio = document.querySelector('audio');
      Object.defineProperty(audio, 'error', {value: {code: 4}}); audio.dispatchEvent(new Event('error'));
    });
    await inputRestored();
    assert.equal(await page.locator('audio').count(), 0, 'media failure releases decoder and restores input');
    const hdmiFixture = await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')));
    for (const input of ['DTV', 'AV_1']) {
      await page.evaluate(input => {
        const state = JSON.parse(localStorage.getItem('fixture')); state.input = input;
        localStorage.setItem('fixture', JSON.stringify(state));
      }, input);
      await page.reload(); await inputRestored(); await tests();
      await page.locator('[data-action=test-adhan]').click();
      await page.waitForFunction(() => document.querySelector('audio')?.getAttribute('src'));
      assert.equal(await page.locator('#input-video source').count(), 0, input + ' keeps the existing audio decoder handoff');
      await page.evaluate(() => document.querySelector('audio').dispatchEvent(new Event('ended')));
      await inputRestored();
      assert.equal(await page.locator('#input-video source').getAttribute('type'), await page.evaluate(input => window.Miqat.input(input).type, input));
    }
    await page.evaluate(state => localStorage.setItem('fixture', JSON.stringify(state)), hdmiFixture);
    await page.reload(); await inputRestored(); await tests();
    await tests();
    await page.locator('[data-action=section][data-value=appearance]').click();
    await page.waitForSelector('#notice', {state: 'hidden'});
    assert.equal(await page.locator('[data-ui="appearance.presets"] .carousel-card svg').count(), 3, 'themes are one row of small Homes');
    assert.equal(await page.locator('.appearance-bar').isVisible(), false, 'nothing is pending');
    const carousel = key => page.locator(['theme','background','preset'].includes(key) ? '[data-action=carousel][data-value=' + key + ']' : '[data-action=' + key + ']');
    const currentCard = key => carousel(key).locator('.carousel-card.current');
    await page.locator('[data-action=appearance-customize]').click();
    await carousel('theme').focus();
    for (let i = 0; i < 19; i++) await page.keyboard.press('ArrowRight');
    assert.equal(await currentCard('theme').getAttribute('data-card'), 'mosaic', 'remote reaches all 20 themes inline');
    assert.equal(await currentCard('preset').getAttribute('data-card'), 'mihrab', 'Theme keeps Presets in place');
    assert.equal(await page.locator('.appearance-bar').isVisible(), true);
    await page.keyboard.press('ArrowRight');
    assert.equal(await currentCard('theme').getAttribute('data-card'), 'custom', 'the local editor follows the built-in themes');
    await page.keyboard.press('ArrowRight');
    assert.equal(await currentCard('theme').getAttribute('data-card'), 'custom', 'carousel clamps at the end');
    await page.keyboard.press('ArrowLeft');
    assert.equal(await page.locator('#theme-style').getAttribute('href'), 'style.css', 'the saved theme file stays loaded while trying');
    assert.equal(await page.locator('.settings-rows').evaluate(el => getComputedStyle(el).backgroundColor),
      await page.evaluate(() => 'rgb(' + window.MiqatData.palettes.mosaic['lapis-900'].slice(1).match(/../g).map(hex => parseInt(hex, 16)).join(', ') + ')'), 'the tried theme recolours Settings');
    await page.locator('[data-action=appearance-apply]').click();
    await page.waitForFunction(() => document.querySelector('#theme-style').getAttribute('href') === 'theme-mosaic.css');
    await carousel('theme').focus();
    if(capture)await page.screenshot({path: path.join(shots, 'themes-en.png')});
    await page.keyboard.press('ArrowDown');
    assert.equal(await page.locator(':focus').getAttribute('data-value'), 'background', 'Down moves between carousel rows');
    await page.keyboard.press('Escape');
    assert.equal(await currentCard('theme').getAttribute('data-card'), 'mosaic', 'Back retains the applied theme');
    await carousel('theme').focus(); for(let i=0;i<19;i++) await page.keyboard.press('ArrowLeft');
    await page.locator('[data-action=carousel-step][data-value="theme:1"]').click();
    assert.notEqual(await currentCard('theme').getAttribute('data-card'), 'mihrab', 'pointer arrow updates the preview inline');
    await page.locator('[data-action=reset-layout]').click();
    assert.equal(await currentCard('theme').getAttribute('data-card'), 'aurora');
    const backgroundBeforePreset = await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.background);
    const forestIndex = await page.evaluate(() => window.MiqatData.themes.indexOf('forest'));
    await carousel('preset').focus();
    for (let i = 0; i < forestIndex; i++) await page.keyboard.press('ArrowRight');
    assert.match(await page.locator('.page-landscape').evaluate(el => getComputedStyle(el).backgroundImage), /backgrounds\/tea_hills.jpg/, 'scenic theme chooses its paired landscape in the draft');
    assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.background), backgroundBeforePreset, 'preset browsing leaves the saved background alone');
    await chooseBackground('eight_point_stars', 'en');
    for (const layout of ['mihrab', 'compact', 'hidden']) {
      const svg = page.locator('[data-ui="appearance.presets"] .current svg'), landscape = page.locator('.page-landscape');
      assert.equal(await svg.locator('pattern, image').count(), 0, 'old WebKit preview must not clip controls through an SVG image paint server');
      assert.match(await landscape.evaluate(el => getComputedStyle(el).backgroundImage), /eight_point_stars/, 'preview retains the selected CSS pattern');
      assert.match(await landscape.evaluate(el => getComputedStyle(el).backgroundImage), /forest-eight_point_stars/, 'draft theme chooses the matching tinted mask');
      assert.match(await svg.evaluate(el => getComputedStyle(el).backgroundSize), /^100% 100%(, 100% 100%)*$/, 'every layer of the preview shows the complete composition');
      assert.deepEqual(await svg.locator('rect').evaluateAll(nodes => nodes.flatMap(el => {
        const box = el.getBBox();
        return box.x < 0 || box.y < 0 || box.x + box.width > 1920 || box.y + box.height > 1080 ? [el.outerHTML] : [];
      })), [], 'patterned ' + layout + ' preview keeps all controls in its viewport');
      if (layout !== 'hidden') { await carousel('homeLayout').focus(); await page.keyboard.press('ArrowRight'); }
    }
    await carousel('homeLayout').focus(); await page.keyboard.press('ArrowLeft'); await page.keyboard.press('ArrowLeft');
    assert.ok(await page.evaluate(() => new Promise(resolve => {
      const pattern = new Image(); pattern.onload = () => resolve(pattern.naturalWidth > 0); pattern.onerror = () => resolve(false);
      pattern.src = /url\(["']?([^"')]+)["']?\)/.exec(getComputedStyle(document.querySelector('.page-landscape')).backgroundImage)[1];
    })), 'preview pattern asset decodes');
    await carousel('homeLayout').focus(); await page.keyboard.press('ArrowRight');
    await carousel('homeBar').focus(); await page.keyboard.press('ArrowRight');
    await carousel('prayerMode').focus();
    for (let i = 0; i < 3; i++) await page.keyboard.press('ArrowRight');
    await carousel('theme').focus();
    if(capture)await page.screenshot({path: path.join(shots, 'appearance-en.png')});
    await page.locator('[data-action=appearance-apply]').click();
    await page.waitForFunction(() => document.getElementById('theme-style').getAttribute('href') === 'theme-forest.css');
    assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.prayerMode), 'both');
    await page.waitForSelector('[data-action=home]');
    await page.locator('[data-action=home]').click();
    assert.match(await page.locator('.home').evaluate(el => getComputedStyle(el).backgroundImage), /eight_point_stars/, 'saved pattern still appears on Home');
    await homeControls(true);
    if(capture)await page.screenshot({path: path.join(shots, 'home-compact-en.png')});
    const dateBox = await page.locator('[data-gregorian]').boundingBox(), compactArch = await page.locator('.arch').boundingBox();
    assert.ok(dateBox.y + dateBox.height < compactArch.y, 'both dates fit above the compact countdown');
    assert.equal(compactArch.y, 518, 'bottom countdown sits above the prayer strip');
    assert.ok(await page.locator('.home-prayers .prayer:visible').count() <= 2, 'current/next mode filters the prayer strip');
    if (await page.locator('.home-prayers .prayer.current').count()) {
      assert.match(await page.locator('.home-prayers .prayer').first().getAttribute('class'), /current/, 'current prayer precedes next, including after Isha');
    }
    for (const button of await page.locator('#screen button:visible').all()) {
      const b = await button.boundingBox(); assert.ok(b.x >= 0 && b.y >= 0 && b.x + b.width <= 1920 && b.y + b.height <= 1080, 'compact Home controls fit');
    }
    await page.locator('[data-action=radio]').click(); await page.locator('[data-action=radio-play]').click();
    assert.equal(await page.locator('#input-video source').count(), 0, 'radio retains the existing decoder handoff');
    await page.waitForFunction(() => document.querySelector('audio') && document.querySelector('audio').getAttribute('src'));
    assert.match(await page.locator('audio').getAttribute('src'), /^https:\/\//, 'radio uses the shared station URL');
    await page.locator('[data-action=input]').click(); await inputRestored();
    assert.equal(await page.locator('audio').count(), 0);
    await page.reload(); await inputRestored();
    const saved = await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs);
    assert.equal(saved.offsets[0], 3); assert.equal(saved.bells[0], false); assert.equal(saved.theme, 'forest');
    assert.equal(saved.automatic, false, 'test buttons do not enable real alarms');
    await tests();
    await page.locator('[data-action=section][data-value=display]').click();
    await selectInlineChoice('language', 'ar');
    await page.waitForFunction(() => document.documentElement.dir === 'rtl');
    await page.locator('[data-action=section][data-value=tests]').click();
    await page.locator('[data-action=test-adhan]').click();
    await page.waitForFunction(() => document.querySelector('audio') && document.querySelector('audio').getAttribute('src'));
    assert.match(await page.locator('#overlay').evaluate(el => getComputedStyle(el).backgroundColor), /^rgb\(/, 'Adhan covers HDMI with an opaque background');
    assert.equal(await page.locator('#screen').evaluate(el => getComputedStyle(el).visibility), 'hidden', 'Arabic adhan hides the originating page');
    assert.deepEqual(await page.locator('.call-column button').allTextContents(), ['إغلاق']);
    if(capture)await page.screenshot({path: path.join(shots, 'adhan-test-ar.png')});
    await page.keyboard.press('Escape');
    await inputRestored();
    assert.equal(await page.locator(':focus').getAttribute('data-action'), 'test-adhan');
    await page.locator('[data-action=section][data-value=appearance]').click();
    await page.locator('[data-action=appearance-customize]').click();
    await carousel('theme').focus();
    await page.keyboard.press('ArrowLeft');
    const rtlTheme = await currentCard('theme').getAttribute('data-card');
    await page.keyboard.press('ArrowRight');
    assert.notEqual(await currentCard('theme').getAttribute('data-card'), rtlTheme, 'Arabic carousel arrows follow RTL');
    if(capture)await page.screenshot({path: path.join(shots, 'themes-ar.png')});
    await page.keyboard.press('Escape');
    await page.locator('[data-action=section][data-value=display]').click();
    await page.locator('[data-action=quickLabels]').click();
    await page.waitForFunction(() => JSON.parse(localStorage.getItem('fixture')).prefs.quickLabels);
    await page.keyboard.press('Escape'); await page.keyboard.press('Escape');
    for (const lang of ['ar', 'en']) {
      for (const layout of ['mihrab', 'compact', 'hidden']) {
        for (const position of layout === 'compact' ? ['top', 'bottom'] : ['top']) {
          await page.evaluate(({lang, layout, position}) => {
            const fixture = JSON.parse(localStorage.getItem('fixture'));
            Object.assign(fixture.prefs, {lang, homeLayout: layout, homeBar: position});
            localStorage.setItem('fixture', JSON.stringify(fixture));
          }, {lang, layout, position});
          await page.reload(); await inputRestored();
          await page.keyboard.press('Enter'); await page.locator('[data-action=home]').click();
          const centered = layout !== 'mihrab';
          for (const label of await page.locator('.quick-caption').all()) {
            const labelled = !centered || ['prayer-day', 'radio', 'settings'].includes(await label.evaluate(el => el.parentNode.dataset.action));
            assert.equal(await label.isVisible(), labelled, 'only compact header icons omit labels');
            if (!labelled) continue;
            assert.ok(await label.evaluate(el => { const a = el.getBoundingClientRect(), b = el.parentNode.getBoundingClientRect(); return a.left >= b.left && a.right <= b.right && a.top >= b.top && a.bottom <= b.bottom; }), 'quick label fits its button');
          }
          for (const control of await page.locator('.home button:visible').all()) {
            const b = await control.boundingBox(); assert.ok(b.y >= 0 && b.y + b.height <= 1080, 'labeled Home fits the screen');
          }
          const prayer = await page.locator('.home-prayers').boundingBox(), quick = await page.locator('.home-quick button').first().boundingBox();
          assert.ok(centered ? quick.y >= prayer.y + prayer.height : quick.y + quick.height < prayer.y,
            'labeled buttons stay clear of prayer times: ' + [lang, layout, position, quick.y, prayer.y].join('/'));
          if (layout === 'compact') {
            const arch = await page.locator('.arch').boundingBox(), links = await page.locator('.home-links').boundingBox();
            assert.ok(arch.y > links.y + links.height || arch.y + arch.height < prayer.y,
              'countdown stays clear of prayer times and app controls: ' + JSON.stringify({lang, position, arch, links, prayer}));
          }
          await homeNavigation(centered);
          if(capture)await page.screenshot({path: path.join(shots, 'labels-' + lang + '-' + layout + '-' + position + '.png')});
        }
      }
    }
    async function scheduled(mode, external) {
      await page.evaluate(({mode, external}) => {
        const state = JSON.parse(localStorage.getItem('fixture'));
        state.pendingAlert = {id: 'scheduled:' + Date.now(), mode, prayer: 0, test: true, background: true, returnToPrevious: external};
        localStorage.setItem('fixture', JSON.stringify(state));
        window.mediaCalls = [];
        document.dispatchEvent(new CustomEvent('webOSRelaunch', {detail: {alertId: state.pendingAlert.id}}));
      }, {mode, external});
      await page.waitForSelector('#overlay button');
    }
    await tests();
    await scheduled('adhan', false);
    await page.waitForSelector('audio', {state: 'attached'});
    await page.evaluate(() => document.querySelector('audio').dispatchEvent(new Event('ended')));
    await page.waitForSelector('[data-action=test-adhan]');
    assert.equal(await page.evaluate(() => window.closeCount), 0, 'scheduled adhan in foreground preserves Settings');
    for (const mode of ['adhan', 'banner']) {
      await scheduled(mode, true);
      if (mode === 'adhan') {
        await page.locator('#input-video source').waitFor({state: 'attached'});
        assert.equal(await page.locator('#input-video').evaluate(el => el.volume), 0.15, 'background adhan also lowers HDMI');
      }
      await page.evaluate(() => { window.mediaCalls = []; });
      if (mode === 'adhan') {
        await page.waitForSelector('audio', {state: 'attached'});
        await page.evaluate(() => document.querySelector('audio').dispatchEvent(new Event('ended')));
      } else { await page.locator('[data-action=dismiss-alert]').click(); }
      await page.waitForFunction(expected => window.closeCount === expected, mode === 'adhan' ? 1 : 2);
      await page.clock.runFor(550);
      assert.equal(await page.evaluate(() => window.mediaCalls.filter(c => c.tag === 'VIDEO' && c.op === 'play').length), 0, 'external alert closes without starting HDMI again');
    }
    await page.evaluate(() => {
      const state = JSON.parse(localStorage.getItem('fixture'));
      state.pendingAlert = {id: 'cold:1', mode: 'adhan', prayer: 0, test: true, returnToPrevious: false};
      localStorage.setItem('fixture', JSON.stringify(state));
    });
    await page.reload();
    await page.waitForSelector('#overlay button');
    await page.evaluate(() => document.querySelector('audio').dispatchEvent(new Event('ended')));
    await page.waitForFunction(() => window.closeCount === 1);
    await page.evaluate(() => {
      const state = JSON.parse(localStorage.getItem('fixture')); state.expiredAlert = true;
      localStorage.setItem('fixture', JSON.stringify(state));
    });
    await page.reload(); await inputRestored();
    await tests();
    await page.locator('[data-action=test-adhan]').click();
    await page.waitForSelector('#overlay button');
    await page.locator('[data-action=dismiss-alert]').click();
    assert.equal(await page.evaluate(() => window.closeCount), 0, 'expired cold-start alerts do not make later in-app tests exit');
    assert.equal(await page.locator('.settings-page').count(), 1);
    await page.evaluate(() => {
      const state = JSON.parse(localStorage.getItem('fixture')); state.prefs.volume = 15;
      localStorage.setItem('fixture', JSON.stringify(state));
    });
    await page.reload(); await inputRestored();
    await page.evaluate(() => { window.legacyVolume = true; window.mockMasterVolume = 50; window.mediaCalls = []; });
    await tests(); await page.locator('[data-action=test-adhan]').click();
    await page.waitForFunction(() => window.mediaCalls.some(c => c.op === 'play' && c.tag === 'AUDIO'));
    const legacyPlayback = await page.evaluate(() => window.mediaCalls.find(c => c.op === 'play' && c.tag === 'AUDIO'));
    assert.equal(legacyPlayback.masterVolume, 15, 'old LG applies 15/100 independently of the captured TV level before adhan playback');
    assert.equal(legacyPlayback.elementVolume, 1, 'native volume fallback does not apply attenuation twice');
    assert.equal(legacyPlayback.inputSource, undefined, 'old LG releases HDMI before starting adhan because it ignores element mute');
    assert.match(await page.locator('#overlay').evaluate(el => getComputedStyle(el).backgroundColor), /^rgb\(/, 'legacy LG uses an opaque call page');
    assert.equal(await page.locator('[data-action=quiet-input]').isVisible(), false, 'released HDMI has no sound action');
    await page.locator('[data-action=dismiss-alert]').click();
    await page.waitForFunction(() => window.mockMasterVolume === 50);
    assert.equal(await page.locator('.call-frame').count(), 0, 'Close stops and dismisses the adhan');
    await inputRestored();
    await page.evaluate(() => { window.mediaCalls = []; window.deferVolume = true; });
    await tests(); await page.locator('[data-action=test-adhan]').click();
    await page.waitForFunction(() => window.volumeReplies && window.volumeReplies.length === 1);
    const owners = await page.evaluate(() => window.volumeCalls.filter(call => call.action === 'prepare').map(call => call.id));
    assert.equal(new Set(owners).size, owners.length, 'each alert has a distinct volume owner');
    await page.clock.runFor(700);
    assert.equal(await page.evaluate(() => window.mediaCalls.filter(c => c.op === 'play' && c.tag === 'AUDIO').length), 0, 'the decoder delay cannot bypass volume preparation');
    await page.evaluate(() => { window.deferVolume = false; window.volumeReplies.shift()(); });
    await page.waitForFunction(() => window.mockMasterVolume === 15 && document.querySelector('audio')?.getAttribute('src'));
    await page.keyboard.press('Escape');
    await page.waitForFunction(() => window.mockMasterVolume === 50);
    await inputRestored();
    await page.evaluate(() => { window.failVolume = true; window.mediaCalls = []; });
    await tests(); await page.locator('[data-action=test-adhan]').click();
    await inputRestored();
    assert.equal(await page.evaluate(() => window.mediaCalls.filter(c => c.op === 'play' && c.tag === 'AUDIO').length), 0, 'preparation failure never falls back to loud playback');
    assert.equal(await page.evaluate(() => window.mockMasterVolume), 50);
    await page.evaluate(() => { window.failVolume = false; window.deferVolume = true; window.mediaCalls = []; });
    await tests(); await page.locator('[data-action=test-adhan]').click();
    await page.waitForFunction(() => window.volumeReplies && window.volumeReplies.length === 1);
    await page.keyboard.press('Escape');
    await page.evaluate(() => { window.deferVolume = false; window.volumeReplies.shift()(); });
    await page.waitForFunction(() => window.mockMasterVolume === 50 && !document.querySelector('audio'));
    assert.equal(await page.evaluate(() => window.mediaCalls.filter(c => c.op === 'play' && c.tag === 'AUDIO').length), 0, 'cancelled preparation cannot start audio after its reply arrives');
    await inputRestored();
    await tests(); await page.locator('[data-action=test-adhan]').click();
    await page.waitForFunction(() => window.mockMasterVolume === 15 && document.querySelector('audio').getAttribute('src'));
    await page.evaluate(() => { window.mockMasterVolume = 22; });
    await page.keyboard.press('Escape');
    await inputRestored();
    assert.equal(await page.evaluate(() => window.mockMasterVolume), 22, 'manual remote level survives dismissal');
    await page.evaluate(() => { window.mockMasterVolume = 50; });
    await tests(); await page.locator('[data-action=test-adhan]').click();
    await page.waitForFunction(() => window.mockMasterVolume === 15 && document.querySelector('audio').getAttribute('src'));
    await page.evaluate(() => {
      Object.defineProperty(document, 'hidden', {configurable: true, value: true});
      document.dispatchEvent(new Event('visibilitychange'));
    });
    await page.waitForFunction(() => window.mockMasterVolume === 50 && !document.querySelector('audio'));
    await page.evaluate(() => {
      Object.defineProperty(document, 'hidden', {configurable: true, value: false});
      document.dispatchEvent(new Event('visibilitychange'));
    });
    await inputRestored();
    await page.evaluate(() => {
      const state = JSON.parse(localStorage.getItem('fixture')); state.prefs.callClose = 1;
      localStorage.setItem('fixture', JSON.stringify(state));
    });
    await page.reload(); await inputRestored();
    await page.evaluate(() => { window.legacyVolume = true; window.mockMasterVolume = 50; });
    await tests(); await page.locator('[data-action=test-full]').click();
    await page.waitForFunction(() => window.mockMasterVolume === 15 && document.querySelector('audio').getAttribute('src'));
    await page.evaluate(() => document.querySelector('audio').dispatchEvent(new Event('ended')));
    await page.waitForFunction(() => window.mockMasterVolume === 50);
    assert.equal(await page.locator('.call-frame').count(), 1, 'completed full adhan restores level while keeping its timed call screen');
    await page.locator('[data-action=dismiss-alert]').click();
    await inputRestored();
    await tests(); await page.locator('[data-action=test-adhan]').click();
    await page.waitForFunction(() => window.mockMasterVolume === 15 && document.querySelector('audio')?.getAttribute('src'));
    await page.evaluate(() => {
      const audio = document.querySelector('audio');
      Object.defineProperty(audio, 'error', {value: {code: 4}}); audio.dispatchEvent(new Event('error'));
    });
    await inputRestored();
    assert.equal(await page.evaluate(() => window.mockMasterVolume), 50, 'native volume also restores after decoder failure');
    assert.deepEqual(errors, []);
    async function fits(selector) {
      await page.locator(selector).first().waitFor({state:'visible'});
      assert.deepEqual(await page.evaluate(() => {
        const screen = document.getElementById('screen'), overlay = document.getElementById('overlay');
        return [document.documentElement.scrollWidth, document.documentElement.scrollHeight, screen.scrollLeft, screen.scrollTop, overlay.scrollLeft, overlay.scrollTop];
      }), [1920,1080,0,0,0,0], 'UI zoom must not enlarge or scroll the root viewport');
      const centre = await page.evaluate(() => {
        const panel = document.getElementById('screen').firstElementChild;
        if (!panel || !panel.getClientRects().length) return null;
        const box = panel.getBoundingClientRect(); return (box.left + box.right) / 2;
      });
      assert.ok(centre === null || Math.abs(centre - 960) < 0.5, 'scaled content stays horizontally centred in its physical viewport');
      const originalSection = await page.evaluate(()=>{const selected=document.querySelector('.settings-nav .selected');return selected?selected.getAttribute('data-value'):null;});
      const items = await page.locator(selector).all();
      assert.ok(items.length, 'expected visible controls: ' + selector);
      const contentItems=[], sidebarItems=[];
      for(const item of items)(await item.evaluate(el=>!!el.closest('.settings-nav'))?sidebarItems:contentItems).push(item);
      // Sidebar focus now replaces the content, so check its rows before browsing other sections.
      for (const item of [...contentItems,...sidebarItems]) {
        await item.evaluate(el => { if (el.closest('button')) { el.closest('button').focus(); document.getElementById('screen').scrollLeft = document.getElementById('screen').scrollTop = 0; document.getElementById('overlay').scrollLeft = document.getElementById('overlay').scrollTop = 0; } else if (document.getElementById('stage').getAttribute('data-large-ui') === 'true') el.scrollIntoView({block:'center', inline:'nearest'}); });
        await item.waitFor({state: 'visible'});
        const b = await item.boundingBox();
        assert.ok(b && b.x >= -0.1 && b.y >= -0.1 && b.x + b.width <= 1920.1 && b.y + b.height <= 1080.1, selector + ' stays on screen: ' + JSON.stringify(b));
        const ring = await item.evaluate(el => {
          if (document.activeElement !== el) return 0;
          const css = getComputedStyle(el), scale = JSON.parse(localStorage.getItem('fixture')).prefs.uiScale / 100;
          return (parseFloat(css.outlineWidth) + parseFloat(css.outlineOffset)) * scale;
        });
        assert.ok(b.x - ring >= -0.5 && b.y - ring >= -0.5 && b.x + b.width + ring <= 1920.5 && b.y + b.height + ring <= 1080.5, 'focused outline stays on screen: ' + selector + ' ' + JSON.stringify({box:b,ring}));
      }
      if(originalSection&&sidebarItems.length)await page.locator('[data-action=section][data-value='+originalSection+']').focus();
    }
    for (const lang of ['ar', 'en']) for (const size of [150, 80, 90, 100, 110, 120, 130, 140]) {
      await page.evaluate(lang => {
        localStorage.setItem('fixture', JSON.stringify({prefs: window.Miqat.prefs({lang, volume: 30, dockAutoHide: 0, background:'plain'}), input: 'HDMI_2', startup: {enabled: true}}));
      }, lang);
      await page.reload(); await inputRestored();
      await page.evaluate(() => document.fonts.ready);
      await page.keyboard.press('Enter'); await page.locator('[data-action=settings]').click();
      await page.locator('[data-action=section][data-value=display]').click();
      const beforeSize = await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')));
      await page.locator('[data-ui="display.size"]').click();
      assert.equal(await page.locator('.settings-page').count(), 1, 'size editing stays in the settings row');
      assert.equal(await page.locator('.picker,.stepper').count(), 0, 'no size editor page');
      await page.keyboard.press(lang === 'ar' ? 'ArrowLeft' : 'ArrowRight');
      assert.equal(await page.locator('[data-ui="display.size"] strong').innerText(), lang === 'ar' ? '١١٠%' : '110%');
      await page.keyboard.press('Escape');
      assert.equal(await page.locator(':focus').getAttribute('data-action'),'section','Back returns to the sidebar');
      assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.uiScale),110,'Back retains the immediate size');
      await page.locator('[data-action=settings-back]').click();
      assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.uiScale),110,'leaving keeps the size');
      await page.locator('[data-action=settings]').click();
      await page.locator('[data-action=section][data-value=display]').click();
      await page.locator('[data-ui="display.size"]').click();
      for (let i = 0; i < 6; i++) await page.locator('[data-number-step="-1"]').click();
      assert.equal(await page.locator('[data-ui="display.size"] strong').innerText(), lang === 'ar' ? '٨٠%' : '80%');
      for (let i = 0; i < 9; i++) await page.locator('[data-number-step="1"]').click();
      assert.equal(await page.locator('[data-ui="display.size"] strong').innerText(), lang === 'ar' ? '١٥٠%' : '150%');
      for (let i = 150; i > size; i -= 10) await page.locator('[data-number-step="-1"]').click();
      await page.keyboard.press('Enter');
      await page.waitForSelector('[data-ui="display.size"]:not(.editing)');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'display.size', 'saving size restores its row');
      const saved = await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')));
      assert.deepEqual(saved.prefs, {...beforeSize.prefs, uiScale: size}, 'only global UI size changes');
      assert.deepEqual(saved.startup, beforeSize.startup); assert.equal(saved.input, beforeSize.input);
      await page.locator('[data-action=section][data-value=reminders]').click();
      const volumeRow = page.locator('[data-ui="reminders.volume"]');
      assert.equal(await volumeRow.locator('.row-label').innerText(), lang === 'ar' ? 'مستوى صوت الأذان' : 'Adhan volume');
      await volumeRow.click();
      assert.equal(await page.locator('.settings-page').count(), 1, 'volume editing stays in its settings row');
      assert.equal(await page.locator('.picker,.stepper').count(), 0, 'no separate numeric editor page');
      await page.keyboard.press(lang === 'ar' ? 'ArrowLeft' : 'ArrowRight');
      assert.equal(await volumeRow.locator('strong').innerText(), lang === 'ar' ? '٣٥%' : '35%', 'shared 5% step follows RTL once');
      assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs), {...saved.prefs,volume:35}, 'numeric adjustment saves immediately');
      await page.keyboard.press('Escape');
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'section', 'Back returns to the sidebar');
      assert.equal(await volumeRow.locator('strong').innerText(), lang === 'ar' ? '٣٥%' : '35%');
      await volumeRow.locator('[data-number-step="1"]').click();
      await page.locator('[data-action=section][data-value=display]').click();
      assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs), {...saved.prefs,volume:40}, 'leaving retains both immediate steps');
      await page.locator('[data-action=section][data-value=reminders]').click();
      await volumeRow.click(); await page.keyboard.press(lang === 'ar' ? 'ArrowRight' : 'ArrowLeft');
      await page.keyboard.press('Enter');
      await page.locator('[data-ui="reminders.volume"]:not(.editing)').waitFor();
      assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs), {...saved.prefs, volume:35}, 'saving changes only the bound number');
      await volumeRow.locator('[data-number-step="-1"]').click(); await page.keyboard.press('Enter');
      await page.locator('[data-ui="reminders.volume"]:not(.editing)').waitFor();
      assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture'))), saved, 'pointer decrement restores original state without other writes');
      await fits('[data-ui="reminders.volume"],.settings-nav button');
      await page.locator('[data-action=section][data-value=display]').click();
      await fits('[data-ui="display.size"],.settings-page .round-back,.settings-nav button');
      const positionRow = page.locator('[data-ui="display.bar-position"]');
      await positionRow.focus(); await page.keyboard.press('Enter');
      await positionRow.locator('[data-choice-index="0"]').click();
      await page.keyboard.press(lang === 'ar' ? 'ArrowLeft' : 'ArrowRight');
      assert.equal(await positionRow.locator('.segment.selected').getAttribute('data-choice-index'), '1', 'inline choice translates RTL once');
      assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs), {...saved.prefs,dockPosition:'bottom'}, 'segment saves immediately');
      await page.keyboard.press('Escape');
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'section', 'Back leaves the saved segment');
      assert.equal(await page.locator('.picker').count(), 0, 'short choices stay in their settings card');
      await fits('[data-ui="display.language"] .segments,[data-ui="display.clock"] .segments,[data-ui="display.bar-position"] .segments');
      assert.ok(await page.locator('[data-ui="display.quick-labels"] .switch').evaluate(el => {
        const box = el.getBoundingClientRect(), knob = el.firstElementChild.getBoundingClientRect(), row = el.parentElement.getBoundingClientRect();
        return box.width > 0 && box.height > 0 && knob.left >= box.left && knob.right <= box.right && knob.top >= box.top && knob.bottom <= box.bottom
          && box.left >= row.left && box.right <= row.right && box.top >= row.top && box.bottom <= row.bottom;
      }), 'scaled switch track and knob stay inside their row');
      if (size === 80 || size === 110 || size === 150) if(capture)await page.screenshot({path:path.join(shots, 'size-' + lang + '-' + size + '-settings.png')});
      await page.locator('[data-action=settings-back]').click();
      await fits('.home-quick button,.home-apps button,.home-links button,.verse,.city-name');
      assert.deepEqual(await page.locator('.arch .verse,.arch .verse-ref,.arch .prayer-name,.arch .prayer-time,.arch .countdown,.arch .city-name').evaluateAll(nodes => {
        const bad = [];
        for (const el of nodes) {
          const box = el.getBoundingClientRect(), text = document.createRange(); text.selectNodeContents(el);
          for (const ink of text.getClientRects()) if (ink.left < box.left - 1 || ink.right > box.right + 1) bad.push(el.className);
        }
        return bad;
      }), [], 'narrowed mihrab keeps its text inside');
      const artwork = await page.locator('.home .arch').boundingBox();
      const safeEdge = size <= 110 ? 31.5 : 0;
      assert.ok(artwork.x >= 31.5 && artwork.x + artwork.width <= 1920 - 31.5, 'Home mihrab retains horizontal TV-safe clearance');
      if (size <= 110) assert.ok(artwork.y >= safeEdge && artwork.y + artwork.height <= 1080 - safeEdge, 'fixed Home mihrab retains vertical TV-safe clearance');
      const rememberedApp = page.locator('.home-apps .app-tile').nth(1);
      await rememberedApp.focus(); await page.keyboard.press('ArrowUp');
      assert.equal(await page.locator('.home-quick button:focus').count(), 1, 'Up reaches the visible top controls');
      await page.keyboard.press('ArrowDown');
      assert.equal(await rememberedApp.evaluate(el => el === document.activeElement), true, 'Down returns to the same app');
      await page.keyboard.press('ArrowDown');
      assert.equal(await page.locator('.home-apps .app-tile').nth(4).evaluate(el => el === document.activeElement), true, 'Down reaches the second app row');
      await page.keyboard.press('ArrowDown');
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'apps', 'Down reaches visible All apps');
      await fits('.home-links [data-action=apps]');
      assert.ok(Math.abs((await page.locator('.home-quick button').first().boundingBox()).width - 64 * size / 100) < 0.2, 'controls scale with the setting');
      if (size === 80 || size === 110 || size === 150) if(capture)await page.screenshot({path:path.join(shots, 'size-' + lang + '-' + size + '-home.png')});
      await page.locator('.home-links [data-action=apps]').click();
      await fits('.apps-heading,.apps-tools');
      await page.locator('.app-tile').nth(3).focus(); await page.keyboard.press('ArrowUp');
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'apps-back');
      await page.keyboard.press(lang === 'ar' ? 'ArrowLeft' : 'ArrowRight');
      assert.equal(await page.locator(':focus').getAttribute('data-action'), 'prayer-day');
      await page.keyboard.press('Enter'); await fits('.day-row,.day-row button,.day-details button');
      await page.keyboard.press('Escape'); await page.locator('[data-action=settings]').click();
      await page.locator('[data-action=section][data-value=prayer]').click();
      await page.locator('[data-action=method]').click(); await fits('.picker button'); await page.keyboard.press('Escape');
      await page.locator('[data-action=section][data-value=reminders]').click();
      await page.locator('[data-action=offsets]').click(); await page.locator('[data-action=offset-0]').click();
      await fits('[data-ui="offsets.fajr"]'); await page.keyboard.press('Escape');
      await page.locator('[data-action=section][data-value=prayer]').click();
      await page.locator('[data-action=online-prayer]').click(); await page.waitForSelector('.online-check table');
      await fits('.online-check .header,.online-check table,.online-note,[data-action=online-retry]');
      await page.locator('[data-action=online-back]').click();
      await page.locator('[data-action=section][data-value=appearance]').click();
      await fits('.appearance-head,.settings-rows,.carousel-main,.carousel-arrow');
      await page.locator('[data-action=section][data-value=reminders]').click();
      await page.locator('[data-action=voice]').click(); await fits('.voice-list,.voice-footer button');
      await page.keyboard.press('Escape');
      await page.locator('[data-action=section][data-value=display]').click();
      await page.locator('[data-action=clock-view]').click(); await fits('.clock-page button'); await page.keyboard.press('Escape');
      await tests(); const videoCalls = await page.evaluate(() => window.mediaCalls.filter(c => c.tag === 'VIDEO').length);
      await page.locator('[data-action=test-banner]').click(); await fits('.banner-box,.banner-box button');
      const banner = await page.locator('.banner-box').boundingBox();
      const edge = lang === 'ar' ? banner.x : 1920 - banner.x - banner.width;
      assert.ok(Math.abs(edge - 64) < 0.2 && Math.abs(banner.y - 36) < 0.2
        && Math.abs(banner.width - 780 * size / 100) < 0.2, 'small reminder scales against the trailing screen edge');
      assert.equal(await page.evaluate(() => window.mediaCalls.filter(c => c.tag === 'VIDEO').length), videoCalls, 'size does not disrupt HDMI behind a silent banner');
      await page.keyboard.press('Escape'); await tests();
      await page.locator('[data-action=test-card]').click(); await fits('.card-overlay .alert-box,.card-overlay button');
      await page.keyboard.press('Escape'); await tests();
      await page.locator('[data-action=test-adhan]').click(); await page.waitForFunction(() => document.querySelector('audio')?.getAttribute('src'));
      const quietInput = page.locator('[data-action=quiet-input]');
      assert.equal(await quietInput.innerText(), lang === 'ar' ? 'كتم صوت HDMI' : 'Mute HDMI');
      const quietBounds = await quietInput.boundingBox();
      assert.ok(quietBounds.x >= 0 && quietBounds.y >= 0 &&
        quietBounds.x + quietBounds.width <= 1920 && quietBounds.y + quietBounds.height <= 1080, 'HDMI sound action stays on screen');
      await fits('.call-column button,.call-verse,.call-name,.call-time,.call-status');
      assert.equal(await page.locator('.call-verse').innerText(), sacred.adhanCall);
      const insideArch = await page.locator('.call-frame .inner').evaluate(async arch => {
        await document.fonts.ready;
        const inverse = arch.getScreenCTM().inverse();
        const call = document.createRange();
        call.selectNodeContents(document.querySelector('.call-verse'));
        const {left, right, top, bottom} = call.getBoundingClientRect();
        return [left + 2, right - 2].every(x => [top + 1, bottom - 1].every(y =>
          arch.isPointInFill(new DOMPoint(x, y).matrixTransform(inverse))));
      });
      assert.ok(insideArch, 'the Arabic call and its diacritics fit inside the inner mihrab border');
      if (size === 80 || size === 110 || size === 150) if(capture)await page.screenshot({path:path.join(shots, 'size-' + lang + '-' + size + '-call.png')});
      await page.keyboard.press('Escape'); await inputRestored();
      await tests(); await page.locator('[data-action=settings-back]').click();
      if (await page.locator('[data-action=apps-back]').count()) { await page.locator('[data-action=apps-back]').click(); }
      await page.locator('.home-quick [data-action=inputs]').click();
      await page.locator('[data-action=refresh]:focus').waitFor(); await fits('.picker button'); await page.keyboard.press('Escape');
      await page.locator('.home-quick [data-action=radio]').click(); await fits('.page button'); await page.keyboard.press('Escape');
      await page.locator('[data-action=settings]').click();
      await checkRadioPlayback(lang, size);
      await page.locator('[data-action=settings-back]').click();
      for (const position of ['top','bottom']) {
        if (!(await page.locator('[data-action=settings]').count())) { await page.keyboard.press('Enter'); }
        await page.locator('[data-action=settings]').click(); await page.locator('[data-action=section][data-value=display]').click();
        await selectInlineChoice('dockPosition', position);
        await page.locator('[data-action=bar]').click(); await fits('.bar,.bar button,.bar .prayer');
        const bar = await page.locator('.bar').boundingBox();
        assert.ok(Math.abs(bar.x) < 0.2 && Math.abs(bar.width - 1920) < 0.2, 'prayer bar fits full width');
        assert.ok(Math.abs(position === 'top' ? bar.y : bar.y + bar.height - 1080) < 0.2, 'bar remains attached to selected edge');
        if (size === 80 || size === 110 || size === 150) if(capture)await page.screenshot({path:path.join(shots, 'size-' + lang + '-' + size + '-' + position + '-bar.png')});
        await page.keyboard.press('Escape');
      }
      const video = await page.locator('#input-video').boundingBox();
      assert.deepEqual(video,{x:0,y:0,width:1920,height:1080},'HDMI video never scales with UI');
      const beforeReload = await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs);
      await page.reload(); await inputRestored(); await page.keyboard.press('Enter');
      assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs), beforeReload, 'reopening preserves the saved size and other preferences');
      assert.ok(Math.abs((await page.locator('.bar .icon-button').first().boundingBox()).width - 72 * size / 100) < 0.2, 'saved scale is applied after reopening');
      await page.keyboard.press('Escape');
      console.log('PASS: global size',lang,size,'picker/save/cancel, Home/Apps/header/Today/online/settings/pickers/appearance/voices/clock/inputs/radio/alerts, top/bottom bar, unchanged HDMI');
    }
    for (const lang of ['ar', 'en']) for (const variant of [
      {homeLayout:'mihrab',archSide:'left'}, {homeLayout:'mihrab',archSide:'right'},
      {homeLayout:'compact',homeBar:'top'}, {homeLayout:'compact',homeBar:'bottom'}, {homeLayout:'hidden'}
    ]) {
      await page.evaluate(({lang,variant}) => {
        const fixture = JSON.parse(localStorage.getItem('fixture'));
        Object.assign(fixture.prefs, {lang,uiScale:150,quickLabels:true}, variant);
        localStorage.setItem('fixture',JSON.stringify(fixture));
      }, {lang,variant});
      await page.reload(); await inputRestored();
      await page.keyboard.press('Enter'); await page.locator('[data-action=home]').click();
      await fits('.home-quick button,.home-apps button,.home-links button');
      const quick = await page.locator('.home-quick').boundingBox(), prayer = await page.locator('.home-prayers').boundingBox();
      const apps = await page.locator('.home-actions').boundingBox();
      const clock = await page.locator('.home-clock').boundingBox();
      const intersects = (a,b) => Math.min(a.x+a.width,b.x+b.width)>Math.max(a.x,b.x)+1 && Math.min(a.y+a.height,b.y+b.height)>Math.max(a.y,b.y)+1;
      assert.ok(!intersects(clock,quick), 'large toolbar uses the space beside the clock');
      if (variant.homeLayout === 'mihrab') assert.ok(!intersects(await page.locator('.arch').boundingBox(),quick), 'large toolbar clears the mihrab');
      assert.deepEqual(await page.locator('.home-prayers .prayer').evaluateAll(nodes=>{
        const bad=[];
        for(const el of nodes){const box=el.getBoundingClientRect(),range=document.createRange();range.selectNodeContents(el);for(const ink of range.getClientRects())if(ink.left<box.left-1||ink.right>box.right+1||ink.top<box.top-1||ink.bottom>box.bottom+1){bad.push(el.textContent);break;}}
        return bad;
      }), [], 'larger Home prayer text fits inside its cells');
      assert.ok(quick.y + quick.height < prayer.y, 'large labelled controls clear prayer times');
      assert.ok(prayer.y + prayer.height < apps.y, 'large prayer times clear apps');
      if (variant.homeLayout === 'compact') {
        const arch = await page.locator('.arch').boundingBox();
        assert.ok(arch.y + arch.height < prayer.y || arch.y > apps.y + apps.height, 'large compact countdown clears prayer/app content');
      }
      if(capture)await page.screenshot({path:path.join(shots,'size-'+lang+'-150-home-'+variant.homeLayout+'-'+(variant.archSide||variant.homeBar||'none')+'.png')});
    }
    for (const lang of ['ar', 'en']) for (const theme of ['mihrab', 'glass', 'cinema', 'neon', 'signal', 'dusk', 'mosaic']) {
      await page.evaluate(({lang, theme}) => {
        const fixture = JSON.parse(localStorage.getItem('fixture'));
        fixture.prefs = window.Miqat.prefs({...fixture.prefs, lang, theme, uiScale:100, homeLayout:'mihrab', prayerMode:'next', background:'plain', quickLabels:false});
        localStorage.setItem('fixture', JSON.stringify(fixture));
      }, {lang, theme});
      await page.reload(); await page.waitForSelector('#input-video source', {state:'attached'});
      await page.keyboard.press('Enter'); await page.locator('[data-action=home]').click();
      await page.waitForSelector('.home-apps'); await page.evaluate(() => document.fonts.ready);
      const surface = await page.evaluate(theme => window.MiqatData.surfaces[theme], theme);
      const tile = await page.locator('.home-apps .app-tile').first().evaluate(el => ({radius:parseFloat(getComputedStyle(el).borderRadius), stroke:parseFloat(getComputedStyle(el).borderTopWidth)}));
      assert.equal(tile.radius, surface.radius === null ? 18 : surface.radius, 'render canonical theme corners: ' + theme);
      assert.equal(tile.stroke, surface.stroke, 'render canonical theme stroke: ' + theme);
      const nextStyle = await page.locator('.home-prayers .prayer.next').evaluate(el => ({stroke:parseFloat(getComputedStyle(el).borderTopWidth), radius:parseFloat(getComputedStyle(el).borderRadius)}));
      assert.equal(nextStyle.stroke, 3, 'next prayer keeps its semantic outline in every surface');
      assert.equal(nextStyle.radius, surface.radius === null ? 14 : Math.min(28, surface.radius), 'prayer corners retain the shared radius cap');
      await page.locator('[data-action=settings]').click();
      await page.locator('[data-action=section][data-value=display]').click();
      await fits('.settings-nav button,[data-ui="display.language"],[data-ui="display.clock"],[data-ui="display.quick-labels"]');
      const toggle = page.locator('[data-ui="display.quick-labels"]');
      assert.equal(await toggle.getAttribute('role'), 'switch');
      const geometry = await toggle.locator('.switch').evaluate(el => {
        const box = el.getBoundingClientRect(), knob = el.firstElementChild.getBoundingClientRect();
        return {width:box.width,height:box.height,knob:knob.width,inside:knob.left>=box.left && knob.right<=box.right && knob.top>=box.top && knob.bottom<=box.bottom};
      });
      assert.deepEqual(geometry, {width:88,height:48,knob:36,inside:true}, 'switch uses shared Android dimensions');
      if (theme === 'mihrab' || theme === 'neon') if(capture)await page.screenshot({path:path.join(shots,'unified-settings-'+lang+'-'+theme+'.png')});
      if (lang === 'en') {
        await page.evaluate(() => {
          const fixture = JSON.parse(localStorage.getItem('fixture')); fixture.prefs.homeLayout = 'compact';
          localStorage.setItem('fixture', JSON.stringify(fixture));
        });
        await page.reload(); await page.waitForSelector('#input-video source', {state:'attached'});
        await page.keyboard.press('Enter'); await page.locator('[data-action=home]').click();
        assert.equal(await page.locator('.countdown').evaluate(el => parseFloat(getComputedStyle(el).fontSize)), 48, 'theme typography preserves the compact countdown size');
        assert.deepEqual(await page.locator('.home-prayers .prayer.next').evaluate(el => {
          const style = getComputedStyle(el);
          return [style.backgroundColor, style.borderBottomWidth, style.opacity];
        }), ['rgba(0, 0, 0, 0)', '4px', '1'], 'compact Home highlights the next prayer with an underline');
      }
    }
    for (const lang of ['en', 'ar']) {
      await page.evaluate(lang => {
        const fixture = JSON.parse(localStorage.getItem('fixture'));
        fixture.prefs = window.Miqat.prefs({...fixture.prefs, lang, homeLayout:'mihrab', theme:lang === 'en' ? 'ember' : 'mihrab', background:'plain'});
        localStorage.setItem('fixture', JSON.stringify(fixture));
      }, lang);
      await page.reload(); await page.waitForSelector('#input-video source', {state:'attached'});
      await page.keyboard.press('Enter');
      await page.locator('[data-action=settings]').click();
      await page.locator('[data-action=section][data-value=appearance]').click();
      await page.locator('[data-action=appearance-customize]').click();
      const scenes = await page.evaluate(() => window.MiqatData.scenes);
      const choice = page.locator('[data-action=carousel][data-value=background]');
      const forward = lang === 'ar' ? 'ArrowLeft' : 'ArrowRight', back = lang === 'ar' ? 'ArrowRight' : 'ArrowLeft';
      const values = JSON.parse(await choice.getAttribute('data-ui-values'));
      assert.equal(values[0],'miqat_signature','Signature is the first background');
      for (const scene of scenes) {
        await choice.focus(); for(let i=0;i<values.length;i++) await page.keyboard.press(back);
        for(let i=0;i<values.indexOf(scene);i++) await page.keyboard.press(forward);
        const image = await page.locator('.page-landscape').evaluate(el => getComputedStyle(el).backgroundImage);
        const asset = 'backgrounds/' + scene + '.jpg';
        assert.ok(image.includes(scene === 'miqat_signature' ? 'data:image/svg+xml' : asset), 'scenic selection follows its ID: ' + lang + ' ' + scene);
        assert.ok(await page.evaluate(asset => new Promise(resolve => {
          const image = new Image(); image.onload = () => resolve(image.naturalWidth === 1920 && image.naturalHeight === 1080);
          image.onerror = () => resolve(false); image.src = asset;
        }), asset), 'full landscape decodes');
      }
      assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.background), 'plain');
      await page.locator('[data-action=appearance-apply]').click();
      assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('fixture')).prefs.background), scenes.at(-1));
      await page.locator('[data-action=home]').click();
      assert.ok((await page.locator('.home').evaluate(el => getComputedStyle(el).backgroundImage)).includes('backgrounds/' + scenes.at(-1) + '.jpg'));
      await page.reload(); await page.waitForSelector('#input-video source', {state:'attached'}); await page.keyboard.press('Enter');
      await page.locator('[data-action=home]').click();
      assert.ok((await page.locator('.home').evaluate(el => getComputedStyle(el).backgroundImage)).includes('backgrounds/' + scenes.at(-1) + '.jpg'), 'saved landscape survives re-entry');
      assert.equal(await page.locator('.home-prayers .prayer.next').evaluate(el => getComputedStyle(el).backgroundColor.split(',').at(-1).trim()), '0.75)', 'next-prayer fill stays translucent');
      assert.equal(await page.locator('.home-prayers .prayer.next').evaluate(el=>getComputedStyle(el).opacity), '1', 'label and outline retain full opacity');
    }
    for (const lang of ['en','ar']) {
      await page.evaluate(lang => { const f=JSON.parse(localStorage.getItem('fixture')); f.prefs=window.Miqat.prefs({...f.prefs,lang,theme:'mihrab',background:'plain',homeLayout:'mihrab',mihrabOpacity:85});localStorage.setItem('fixture',JSON.stringify(f)); },lang);
      await page.reload();await page.waitForSelector('#input-video source',{state:'attached'});await page.keyboard.press('Enter');
      await page.locator('[data-action=settings]').click();await page.locator('[data-action=section][data-value=appearance]').click();
      const opacity=page.locator('[data-ui="appearance.mihrab-opacity"]');
      const next=lang==='ar'?'ArrowLeft':'ArrowRight',previous=lang==='ar'?'ArrowRight':'ArrowLeft';
      const alpha=()=>page.locator('[data-ui="appearance.presets"] svg > path').first().getAttribute('fill-opacity');
      assert.equal(await alpha(),'0.85');
      await opacity.focus();await page.keyboard.press('Enter');for(let i=0;i<20;i++)await page.keyboard.press(previous);
      assert.equal(await alpha(),'0.5','draft reaches and clamps at 50%');
      assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs.mihrabOpacity),50,'numeric adjustment saves immediately');
      await page.keyboard.press('Escape');assert.equal(await alpha(),'0.5','Back preserves the saved number');
      await opacity.focus();await page.keyboard.press('Enter');for(let i=0;i<20;i++)await page.keyboard.press(next);await page.keyboard.press('Enter');
      assert.equal(await alpha(),'1','100% is fully solid');
      assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs.mihrabOpacity),100,'no Apply is needed');
      assert.equal(await page.locator('[data-action=appearance-apply]').count(),1,'theme Apply remains separate from saved opacity');
      await opacity.focus();await page.keyboard.press('Enter');for(let i=0;i<20;i++)await page.keyboard.press(previous);await page.keyboard.press('Enter');
      assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('fixture')).prefs.mihrabOpacity),50);
      await page.locator('[data-action=home]').click();assert.equal(await page.locator('.arch-shape .outer').evaluate(el=>getComputedStyle(el).fillOpacity),'0.5');
      assert.equal(await page.locator('.arch-shape .outer').evaluate(el=>getComputedStyle(el).strokeOpacity),'1');
      await page.reload();await page.waitForSelector('#input-video source',{state:'attached'});await page.keyboard.press('Enter');await page.locator('[data-action=home]').click();
      assert.equal(await page.locator('.arch-shape .outer').evaluate(el=>getComputedStyle(el).fillOpacity),'0.5','saved fill survives re-entry');
      await page.locator('[data-action=prayer-day]').click();
      const paths=await page.locator('.day-row .prayer-icon path').evaluateAll(nodes=>nodes.map(el=>el.getAttribute('d')));
      assert.deepEqual(paths,await page.evaluate(()=>window.MiqatData.prayerIcons.prayers.map(p=>p.path)),'all six actual prayer labels use canonical Miqat geometry');
      const dayRows = await page.evaluate(() => {
        const now = new Date(), prefs = window.Miqat.prefs(JSON.parse(localStorage.getItem('fixture')).prefs);
        const day = window.Miqat.day(now, prefs), selection = window.Miqat.select(day, now);
        return [...document.querySelectorAll('.day-row')].map((row, i) => {
          const expected = i === selection.next && day.times[i] === selection.nextTime
            ? 'next' : i === selection.current ? 'current' : day.times[i] < +now ? 'past' : 'up';
          const style = getComputedStyle(row);
          return {expected, actual:[...row.classList].filter(c => c !== 'day-row'),
            fill:style.backgroundColor, text:style.color, border:style.borderTopColor,
            outlined:parseFloat(style.borderTopWidth) > 0 && style.borderTopStyle !== 'none'};
        });
      });
      assert.equal(dayRows.length, 6, 'Today keeps all six civil-day times');
      for (const row of dayRows) {
        assert.deepEqual(row.actual, [row.expected], 'Today row follows the existing prayer selection/date');
        if (row.expected === 'next') assert.ok(row.outlined && row.border !== row.fill,
          'Today next prayer has a visible outline: ' + JSON.stringify(row));
      }
      const currentRow = dayRows.find(row => row.expected === 'current');
      const otherRow = dayRows.find(row => row.expected === 'up' || row.expected === 'past');
      if (currentRow && otherRow) assert.equal(currentRow.fill, otherRow.fill,
        'ordinary prayer rows share a surface; next keeps the highlight');

    }
    assert.deepEqual(errors, []);
    console.log('PASS: Arabic/English controls, grouped settings, offsets and cancel, prayer bells, overlays preserving HDMI, audio stop/end/error recovery, radio, theme/layout, persistence and global sizing. Decoder and Luna boundaries are mocked; actual LG tests remain separate.');
    if(capture)console.log('Preview screenshots: ' + shots);
  } catch(error) {
    if(page&&!page.isClosed()) {
      if(capture)await page.screenshot({path:path.join(shots,'browser-failure.png')});
      if(capture)fs.writeFileSync(path.join(shots,'browser-failure.json'),JSON.stringify(await page.evaluate(()=>({body:document.body.innerText,fixture:localStorage.getItem('fixture'),companion:window.companionState,calls:window.companionCalls?.slice(-8)})),null,2));
    }
    throw error;
  } finally { if (browser) await browser.close(); server.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
