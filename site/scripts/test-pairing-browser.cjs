const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const {chromium}=require('playwright');
const base=path.resolve(__dirname,'../dist'),shots=path.resolve(__dirname,'../../state/companion/preview');fs.mkdirSync(shots,{recursive:true});
const server=http.createServer((request,response)=>{
  let route=new URL(request.url,'http://localhost').pathname.replace(/^\/MiqatTV/,'');if(route.endsWith('/'))route+='index.html';
  const file=path.resolve(base,'.'+route);
  if(!file.startsWith(base+path.sep)||!fs.existsSync(file)){response.writeHead(404);response.end();return;}
  response.setHeader('Content-Type',({'.js':'text/javascript','.html':'text/html','.css':'text/css','.svg':'image/svg+xml','.png':'image/png','.webp':'image/webp','.jpg':'image/jpeg','.ttf':'font/ttf','.woff2':'font/woff2','.mp3':'audio/mpeg'})[path.extname(file)]||'application/octet-stream');response.end(fs.readFileSync(file));
});
(async()=>{
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));let browser,page;
  try{
    const metadata = await fetch('http://127.0.0.1:'+server.address().port+'/MiqatTV/updates.json');
    assert.equal(metadata.status, 200, 'the static build exposes the manual update manifest');
    const release=require('../src/lib/stable-release.json');
    assert.deepEqual(await metadata.json(), release);
    browser=await chromium.launch({channel:process.env.PLAYWRIGHT_CHANNEL||'msedge',headless:true});
    for(const language of ['ar','en'])for(const width of [390,900,1440]){
      page=await browser.newPage({viewport:{width,height:1000}});const errors=[];
      page.on('pageerror',error=>errors.push(error.message));
      const home='http://127.0.0.1:'+server.address().port+'/MiqatTV/'+(language==='en'?'en/':'');
      await page.goto(home);await page.evaluate(()=>document.fonts.ready);
      assert.equal(await page.locator('h1').count(),1);
      assert.equal(await page.evaluate(()=>scrollY),0,'product entry must not jump to the TV');
      assert.ok(await page.locator('.hero-tv').evaluate(el=>el.getBoundingClientRect().width>=250),'hero screenshots retain visible width on phones');
      const tv=await page.locator('.hero-tv').boundingBox(),phone=await page.locator('.hero-phone').boundingBox();
      assert.ok(Math.max(tv.x,phone.x)<Math.min(tv.x+tv.width,phone.x+phone.width)
        && Math.max(tv.y,phone.y)<Math.min(tv.y+tv.height,phone.y+phone.height),'phone overlaps the TV in the landing composition');
      assert.ok(await page.locator('.product-rail').evaluate(el=>el.getBoundingClientRect().top>=document.querySelector('.hero-phone').getBoundingClientRect().bottom),'product navigation stays below the phone image');
      await page.keyboard.press('ArrowDown');await page.waitForFunction(()=>scrollY>0);
      assert.equal(await page.locator('.tv :focus').count(),0,'off-screen TV must not steal page arrow keys');
      for(const id of ['phone','companion','android-tv','lg-webos','get-miqat'])assert.equal(await page.locator('#'+id).count(),1);
      for(const asset of ['miqat-phone.apk','miqat.apk',release.lgAsset]){
        const download='https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/'+release.tag+'/'+asset;
        assert.equal(await page.locator('#get-miqat a[href="'+download+'"]').count(),1);
      }
      const cards = page.locator('#get-miqat .download-card');
      assert.equal(await cards.count(), 4);
      const ios = cards.filter({has: page.getByRole('heading', {name: 'iOS', exact: true})});
      assert.ok(await ios.getByRole('button', {name: language === 'en' ? 'Download for iOS' : 'تنزيل لـ iOS'}).isDisabled());
      assert.equal(await ios.locator('#ios-availability').innerText(), language === 'en' ? 'Coming soon' : 'قريبًا');
      assert.equal(await ios.getByRole('link').count(), 0);
      if (width > 800) {
        const tops = await cards.evaluateAll(elements => elements.map(element => element.getBoundingClientRect().top));
        assert.ok(tops.every(top => top === tops[0]), 'all desktop download cards share one row');
      }
      const phoneDemo=page.locator('#phone-demo');
      const phoneTimes=phoneDemo.locator('[data-phone-prayers] time');
      await phoneTimes.first().waitFor({state:'visible'});
      assert.ok((await phoneTimes.allTextContents()).every(Boolean),'the phone displays all six prayer times');
      if(width===390){
        const cairo=await phoneTimes.allTextContents();
        await phoneDemo.locator('[data-phone-city]').selectOption('london');
        assert.notDeepEqual(await phoneTimes.allTextContents(),cairo,'changing the phone city recalculates prayer times');
        await phoneDemo.locator('[data-phone-open="calendar"]').last().click();
        const date=phoneDemo.locator('[data-phone-calendar-date]');
        const today=await date.innerText();
        await phoneDemo.locator('[data-phone-date="1"]').click();
        assert.notEqual(await date.innerText(),today);
        await phoneDemo.locator('[data-phone-date="0"]').click();
        assert.equal(await date.innerText(),today);
        await phoneDemo.locator('[data-phone-open="qibla"]').first().click();
        assert.ok((await phoneDemo.locator('[data-phone-bearing]').innerText()).includes('°'));
        await phoneDemo.locator('[data-phone-open="prayer"]').click();
        await phoneDemo.locator('[data-phone-prayer="0"]').click();
        assert.equal(await phoneDemo.locator('[data-phone-prayer-select]').inputValue(),'0');
        await phoneDemo.locator('[data-phone-sound]').selectOption('silent');
        await phoneDemo.locator('[data-phone-prayer-select]').selectOption('2');
        assert.equal(await phoneDemo.locator('[data-phone-sound]').inputValue(),'adhan');
        await phoneDemo.locator('[data-phone-prayer-select]').selectOption('0');
        assert.equal(await phoneDemo.locator('[data-phone-sound]').inputValue(),'silent');
        const sample=await phoneDemo.locator('audio').getAttribute('src');
        assert.equal((await page.request.get(new URL(sample,home).href)).status(),200);
        await phoneDemo.locator('[data-phone-alert]').check();
        await phoneDemo.locator('[data-phone-open="prayer"]').click();
        assert.equal(await phoneDemo.locator('[data-phone-alert-status]').innerText(),await phoneDemo.getAttribute('data-alert-on'));
        await page.locator('[data-open-phone-tvs]').click();
        await phoneDemo.locator('[data-phone-pair]').click();
        await phoneDemo.locator('[data-phone-input]').nth(1).click();
        assert.equal(await phoneDemo.locator('[data-phone-input-label]').innerText(),'HDMI 1');
        await phoneDemo.locator('[data-phone-radio]').check();
        assert.equal(await phoneDemo.locator('[data-phone-radio-status]').innerText(),await phoneDemo.getAttribute('data-radio-on'));
        await phoneDemo.locator('[data-phone-unpair]').click();
        assert.equal(await phoneDemo.locator('[data-phone-remote]').isVisible(),false);
        await page.locator('.product-hero a[href="#tv"]').click();
        await page.locator('.tv :focus').waitFor({state:'visible'});
        await phoneDemo.locator('[data-phone-open="prayer"]').click();
      }
      if(process.argv.includes('--capture')&&width!==900){
        await phoneDemo.screenshot({path:path.resolve(__dirname,'../../state/phone-demo-'+language+'-'+width+'.png')});
      }
      for(const gallery of await page.locator('details[data-gallery]').all()){
        assert.equal(await gallery.getAttribute('open'),null,'screenshots start collapsed');
        await gallery.locator('summary').click();
      }
      for(const image of await page.locator('main img').all()){
        await image.scrollIntoViewIfNeeded();await image.evaluate(el=>el.decode());
      }
      assert.ok(await page.locator('main img').count()>=15,'all product families have actual screenshots');
      assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),'no horizontal page overflow');
      if(process.argv.includes('--capture')&&width!==900){
        await page.evaluate(()=>scrollTo(0,0));
        await page.screenshot({path:path.resolve(__dirname,'../../state/website-'+language+'-'+width+'.png'),fullPage:width!==390});
        if(width===1440){
          const hero=page.locator('.product-hero');
          await hero.evaluate(el=>{el.style.width='1200px';el.style.height='630px';el.style.padding='48px';el.style.background='#06282e';el.style.gap='36px';});
          const bounds=await hero.boundingBox();
          await page.screenshot({path:path.resolve(__dirname,'../public/branding/product-'+language+'.png'),clip:{x:Math.round(bounds.x),y:Math.round(bounds.y),width:1200,height:630}});
        }
        await page.locator('#get-miqat').screenshot({path:path.resolve(__dirname,'../../state/website-downloads-'+language+'-'+width+'.png')});
      }
      const popup=page.waitForEvent('popup');await page.locator('.phone-image').first().click();
      const full=await popup;await full.waitForLoadState('load');
      assert.ok(await full.locator('img').evaluate(el=>el.naturalWidth>=1080),'full-size native screenshot opens');await full.close();
      await page.locator('.top-links a[href$="#phone"]').click();assert.equal(new URL(page.url()).hash,'#phone');
      assert.equal(await page.locator('.tv').getAttribute('data-screen'),'home','product nav is separate from TV navigation');
      await page.locator('[data-preview-language]').click();
      assert.equal(await page.locator('html').getAttribute('dir'),language==='ar'?'ltr':'rtl');
      assert.equal(await page.locator('#phone').count(),1,'language switch keeps the product entry');
      assert.deepEqual(errors,[]);await page.close();console.log('PASS: product website '+language+' '+width+'px, images, full-size links, anchors, language and normal page keys');
    }
    if(process.argv.includes('--showcase-only'))return;
    for(const language of ['ar','en'])for(const size of [80,100,150]){
      page=await browser.newPage({viewport:{width:1600,height:1200}});const errors=[],requests=[];
      page.on('pageerror',error=>errors.push(error.message));page.on('request',request=>{if(['fetch','xhr'].includes(request.resourceType()))requests.push(request.url());});
      await page.addInitScript(size=>localStorage.setItem('miqat-prefs',JSON.stringify({uiScale:size,extra:'preserve'})),size);
      await page.goto('http://127.0.0.1:'+server.address().port+'/MiqatTV/'+(language==='en'?'en/':'')+'settings/');
      await page.locator('[data-nav="4"]').click();
      const saved = () => page.evaluate(()=>JSON.parse(localStorage.getItem('miqat-prefs')));
      const initialTheme = (await saved()).theme;
      assert.equal(await page.locator('[data-ui="appearance.theme"]').count(),0,'Customize starts collapsed');
      assert.equal(await page.locator('[data-ui="appearance.presets"] [data-seg]').count(),3);
      await page.locator('[data-ui="appearance.presets"] [data-seg="2"]').click();
      await page.locator('[data-ui="appearance.advanced"]').click();
      await page.locator('[data-ui="appearance.theme"] [data-seg="3"]').click();
      assert.equal(await page.locator('[data-ui="appearance.presets"] .current').getAttribute('data-seg'),'2');
      assert.equal((await saved()).theme,initialTheme,'browsing only previews the look');
      assert.equal(await page.locator('[data-id=homeCountdown]').getAttribute('data-kind'),'seg');
      await page.locator('[data-id=homeCountdown] [data-seg="1"]').click();
      assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('miqat-prefs')).homeCountdown),1,'short choice saves immediately');
      assert.equal((await saved()).theme,initialTheme,'layout save does not include the preview');
      await page.locator('[data-ui="appearance.apply"]').click();
      assert.equal((await saved()).theme,'forest');
      assert.equal((await saved()).background,'dunes');
      assert.equal((await saved()).appearancePreset,'ember');
      await page.keyboard.press('Escape');
      assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('miqat-prefs')).homeCountdown),1,'Back retains the choice');
      await page.locator('[data-nav="0"]').click();
      await page.locator('[data-id=hijri] [data-step="1"]').click();
      assert.equal(await page.evaluate(()=>JSON.parse(localStorage.getItem('miqat-prefs')).hijriOffset),1,'numeric pointer adjustment saves immediately');
      assert.equal(await page.locator('[data-id=offsets]').count(), 0);
      await page.locator('[data-nav="1"]').click();
      await page.locator('[data-ui="prayer.offsets"]').click();
      await page.locator('[data-id=offset0] [data-step="1"]').click();
      await page.locator('[data-id=offset2] [data-step="1"]').click();
      assert.deepEqual(await page.evaluate(()=>JSON.parse(localStorage.getItem('miqat-prefs')).prayerOffsets),[1,0,1,0,0,0],'independent prayer controls retain each change');
      await page.keyboard.press('Escape');
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'prayer.offsets');
      await page.reload();
      await page.locator('[data-nav="6"]').click();const entry=page.locator('[data-ui="device.companion"]');await entry.waitFor();
      const about = page.locator('[data-ui="device.about"]');
      await about.click();
      const aboutPage = page.locator('[data-about]');
      assert.equal(await aboutPage.isVisible(), true);
      for (const gap of require('../src/screens/about-update-gaps.json')) {
        assert.equal(await aboutPage.locator(`[data-ui="${gap.id}"]`).count(), 0, gap.reason);
      }
      assert.equal(await aboutPage.locator('.about-version').textContent(), require('../../platforms/webos/app/appinfo.json').version);
      assert.equal(await aboutPage.locator('button:disabled').count(), 1);
      assert.equal(await aboutPage.locator('.about-demo-qr svg').isVisible(), true);
      if (process.argv.includes('--capture') && size === 150) await page.locator('.tv-frame').screenshot({path:path.join(shots,'about-'+language+'.png')});
      await page.keyboard.press('Escape');
      assert.equal(await aboutPage.isHidden(), true);
      assert.equal(await page.locator(':focus').getAttribute('data-ui'), 'device.about');
      const before=await page.evaluate(()=>localStorage.getItem('miqat-prefs'));const seen=new Set(['device.companion']);
      const collect=async()=>{for(const id of await page.locator('[data-pairing]:not([hidden]) [data-ui]').evaluateAll(items=>items.map(el=>{if(el.dataset.uiKind!=='action')throw Error('Wrong pairing binding');return el.dataset.ui;})))seen.add(id);};
      await entry.click();await page.locator('[data-pairing]:not([hidden])').waitFor();await collect();
      assert.match(await page.locator('[data-pairing]').innerText(),language==='ar'?/عرض تجريبي/:/Browser demo/);
      await page.locator('[data-pair-action=open]').click();await page.locator('.pairing-demo-qr svg').waitFor();await collect();
      await page.locator('[data-pair-action=request]').click();assert.equal(await page.locator(':focus').getAttribute('data-pair-action'),'reject');await collect();
      assert.ok(await page.locator('[data-pairing]').evaluate(el=>{const panel=el.getBoundingClientRect(),stage=el.closest('.tv'),frame=stage.getBoundingClientRect();return Math.abs(panel.x-frame.x)<1&&Math.abs(panel.y-frame.y)<1&&Math.abs(panel.width-frame.width)<1&&Math.abs(panel.height-frame.height)<1&&stage.scrollTop===0&&stage.scrollLeft===0;}),'modal fills the fixed TV viewport without focus-induced stage scrolling');
      assert.ok(await page.locator(':focus').evaluate(el=>{const box=el.getBoundingClientRect(),panel=el.closest('[data-pairing]').getBoundingClientRect(),style=getComputedStyle(el);const stage=el.closest('.tv'),scale=stage.getBoundingClientRect().width/1920*Number(stage.dataset.uiSize)/100,ring=(parseFloat(style.outlineWidth)+parseFloat(style.outlineOffset))*scale;return box.left-ring>=panel.left&&box.right+ring<=panel.right&&box.top-ring>=panel.top&&box.bottom+ring<=panel.bottom;}),'complete focused control and ring remain visible');
      await page.locator('.tv-frame').screenshot({path:path.join(shots,'pairing-'+language+'-'+size+'.png')});
      await page.locator('[data-pair-action=reject]').click();assert.equal(await page.locator('.pairing-demo-code').count(),0);
      await page.locator('[data-pair-action=open]').click();await page.locator('[data-pair-action=request]').click();await page.keyboard.press('ArrowDown');
      assert.equal(await page.locator(':focus').getAttribute('data-pair-action'),'approve');await page.keyboard.press('Enter');
      assert.equal(await page.locator('[data-pair-action=revoke]').count(),0);await page.locator('[data-pair-action=complete]').click();await collect();
      await page.locator('[data-pair-action=revoke]').click();assert.equal(await page.locator('[data-pair-action=revoke]').count(),0);
      await page.locator('[data-pair-action=open]').click();await page.keyboard.press('Escape');await page.locator('[data-pairing][hidden]').waitFor({state:'attached'});
      assert.equal(await page.locator(':focus').getAttribute('data-ui'),'device.companion');
      await entry.click();await page.locator('[data-pair-action=open]').click();
      await page.evaluate(()=>{Object.defineProperty(document,'hidden',{configurable:true,value:true});document.dispatchEvent(new Event('visibilitychange'));});
      assert.equal(await page.locator('.pairing-demo-qr').count(),0);assert.equal(await page.evaluate(()=>localStorage.getItem('miqat-prefs')),before);
      assert.deepEqual([...seen].sort(),['device.companion','pairing.open','pairing.cancel','pairing.approve','pairing.reject','pairing.revoke'].sort());
      assert.deepEqual(errors,[]);assert.deepEqual(requests,[]);await page.close();console.log('PASS: actual preview pairing DOM '+language+' '+size+'%, pointer/keys, approval/revoke/cancel, focus, hidden cleanup, unchanged preferences and no network');
    }
    for(const language of ['ar','en'])for(const size of [80,100,150]){
      page=await browser.newPage({viewport:{width:1600,height:1200}});
      await page.addInitScript(size=>localStorage.setItem('miqat-prefs',JSON.stringify({uiScale:size})),size);
      for(const route of ['','apps/','prayer-day/','settings/','call/','friday/','ramadan/','reminder/','screensaver/']){
        const errors=[];const onError=error=>errors.push(error.message);page.on('pageerror',onError);
        await page.goto('http://127.0.0.1:'+server.address().port+'/MiqatTV/'+(language==='en'?'en/':'')+route);
        await page.locator('.tv').waitFor();
        const checked=await page.evaluate(()=>{
          const stage=document.querySelector('.tv');let count=0;
          for(const control of stage.querySelectorAll('button,a[href],input,select,[tabindex]')){
            if(!control.getClientRects().length||control.disabled)continue;
            control.focus();count++;
            if(stage.scrollTop!==0||stage.scrollLeft!==0)throw Error('Focus scrolled fixed viewport');
          }
          return count;
        });
        if(['','apps/','settings/','prayer-day/'].includes(route))assert.ok(checked>0,'interactive route has controls');
        assert.deepEqual(errors,[]);page.off('pageerror',onError);
      }
      await page.close();console.log('PASS: fixed viewport focus across nine preview screens '+language+' '+size+'%');
    }
  }catch(error){if(page&&!page.isClosed()){await page.screenshot({path:path.join(shots,'failure.png')});fs.writeFileSync(path.join(shots,'failure.txt'),await page.locator('body').innerText());}throw error;}
  finally{if(browser)await browser.close();server.close();}
})().catch(error=>{console.error(error);process.exitCode=1;});
