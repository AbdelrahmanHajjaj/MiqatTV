const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const {chromium}=require('playwright');
const base=path.resolve(__dirname,'../dist'),shots=path.resolve(__dirname,'../../state/companion/preview');fs.mkdirSync(shots,{recursive:true});
const server=http.createServer((request,response)=>{
  let route=new URL(request.url,'http://localhost').pathname.replace(/^\/MiqatTV/,'');if(route.endsWith('/'))route+='index.html';
  const file=path.resolve(base,'.'+route);
  if(!file.startsWith(base+path.sep)||!fs.existsSync(file)){response.writeHead(404);response.end();return;}
  response.setHeader('Content-Type',({'.js':'text/javascript','.html':'text/html','.css':'text/css','.svg':'image/svg+xml','.png':'image/png','.webp':'image/webp','.jpg':'image/jpeg','.ttf':'font/ttf','.woff2':'font/woff2','.mp3':'audio/mpeg','.mp4':'video/mp4'})[path.extname(file)]||'application/octet-stream');response.end(fs.readFileSync(file));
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
      assert.ok(await page.locator('.hero-tv').evaluate(el=>el.getBoundingClientRect().width>=240),'hero screenshots retain visible width on phones');
      const tv=await page.locator('.hero-tv').boundingBox(),phone=await page.locator('.hero-phone').boundingBox();
      assert.ok(Math.max(tv.x,phone.x)<Math.min(tv.x+tv.width,phone.x+phone.width)
        && Math.max(tv.y,phone.y)<Math.min(tv.y+tv.height,phone.y+phone.height),'phone overlaps the TV in the landing composition');
      assert.ok(await page.locator('.product-rail').evaluate(el=>el.getBoundingClientRect().top>=document.querySelector('.hero-phone').getBoundingClientRect().bottom),'product navigation stays below the phone image');
      assert.equal(await page.locator('.dawn .prayer-pair').count(),0);
      assert.ok(await page.locator('.widget .prayer-pair img').first().evaluate(el=>el.getBoundingClientRect().width>=250));
      await page.keyboard.press('ArrowDown');await page.waitForFunction(()=>scrollY>0);
      assert.equal(await page.locator('.tv :focus').count(),0,'off-screen TV must not steal page arrow keys');
      for(const id of ['screens','phone','tv','companion','get-miqat'])assert.equal(await page.locator('#'+id).count(),1);
      for(const asset of ['miqat-phone.apk','miqat.apk',release.lgAsset]){
        const download='https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/'+release.tag+'/'+asset;
        assert.equal(await page.locator('#get-miqat a[href="'+download+'"]').count(),1);
      }
      const dir=language==='ar'?'rtl':'ltr';
      assert.equal(await page.locator('html').getAttribute('dir'),dir);
      assert.equal(await page.locator('#preview-host, .tv-frame, #phone-demo, audio, script[src]').count(),0);
      assert.equal(await page.locator('link[rel=icon]').getAttribute('href'),'/MiqatTV/branding/mark.png');
      assert.equal(await page.locator('.brand img').getAttribute('src'),'/MiqatTV/branding/transparent.png');
      assert.equal(await page.locator('.download-card').count(),3);
      assert.ok((await page.locator('.release').innerText()).includes(release.tag));
      assert.equal(await page.locator('.widget img').count(),4);
      assert.equal(await page.locator('#android-day').count(),0);
      assert.equal(await page.locator('#film source').getAttribute('src'),'/MiqatTV/film/miqat-'+language+'.mp4');
      const images=page.locator('main img');
      assert.equal(await images.count(),35);
      for(const image of await images.all()){
        await image.evaluate(async el=>{el.loading='eager';await el.decode()});
        assert.ok(await image.getAttribute('alt')||await image.evaluate(el=>!!el.closest('.skies[aria-hidden=true]')));
      }
      assert.equal(await page.locator('a.phone-image, a.device-image').count(),14);
      assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),'no horizontal page overflow');
      await page.locator('video').evaluate(async el=>{el.scrollIntoView({block:'center',behavior:'instant'});await el.play()});
      await page.emulateMedia({reducedMotion:'reduce'});
      // The page hears about the new setting on a later frame.
      await page.locator('.day-pause').waitFor({state:'hidden'});
      await page.waitForFunction(()=>document.querySelector('video').paused);
      assert.equal(await page.evaluate(()=>document.getAnimations().length),0);
      for(const prayer of ['fajr','dhuhr','asr','isha','maghrib']){
        await page.locator('label[for=at-'+prayer+']').click();
        for(const layer of ['.skies','.screen','.hero-phone'])
          assert.deepEqual(await page.locator(layer+' img').evaluateAll(all=>all.filter(el=>getComputedStyle(el).opacity==='1').map(el=>el.className)),['day-'+prayer]);
      }
      const compare=page.locator('.compare input');await compare.fill('20');
      assert.ok((await page.locator('.compare-light').evaluate(el=>getComputedStyle(el).clipPath)).includes('20%'));
      await compare.fill('50');
      await page.evaluate(()=>scrollTo(0,0));
      if(process.argv.includes('--capture')){
        const prefix=path.resolve(__dirname,'../../state/site5/site-'+language+'-'+width);
        fs.mkdirSync(path.dirname(prefix),{recursive:true});
        await page.screenshot({path:prefix+'.png'});
        await page.screenshot({path:prefix+'-full.png',fullPage:true});
        if(width===1440){
          const social=await browser.newPage({viewport:{width:1200,height:630},reducedMotion:'reduce'});
          await social.goto(home);
          await social.addStyleTag({content:'.top nav,.top,.actions,.intro,.day,.product-rail {display:none!important} .dawn {margin:0;padding:0;height:630px} .product-hero {padding-top:40px} .hero-devices {width:860px;margin-top:26px} .skies img,.skies::after {top:-70px}'});
          await social.evaluate(()=>document.fonts.ready);
          await social.screenshot({path:path.resolve(__dirname,'../public/branding/product-'+language+'.png')});
          await social.close();
        }
      }
      assert.equal(await page.locator('.phone-row li').count(),7);
      {
        const group=page.locator('#tv');
        for(const label of await group.locator('label').all()){
          const name=await label.getAttribute('for');
          await label.click();
          assert.ok(await group.locator('#'+name).isChecked());
          assert.equal(await group.locator('figure:visible').count(),1);
          assert.ok(await group.locator('.'+name).isVisible());
        }
      }
      await page.locator('#android-home').focus();
      await page.keyboard.press('ArrowDown');
      assert.ok(await page.locator('#android-adhan').isChecked());
      const popup=page.waitForEvent('popup');await page.locator('.phone-image').first().click();
      const full=await popup;await full.waitForLoadState('load');
      assert.ok(await full.locator('img').evaluate(el=>el.naturalWidth>=1080),'full-size native screenshot opens');await full.close();
      await page.locator('.actions a[href="#film"]').click();
      assert.equal(new URL(page.url()).hash,'#film');
      await page.locator('header .outline').click();
      assert.equal(new URL(page.url()).hash,'#get-miqat');
      await page.locator('a.language').click();
      assert.equal(await page.locator('html').getAttribute('dir'),language==='ar'?'ltr':'rtl');
      assert.equal(await page.locator('#phone').count(),1);
      if(width===900){
        await page.goto(home+'settings/');
        await page.waitForURL(home+'#tv');
        assert.equal(await page.locator('#tv .device-image').count(),5);
      }
      assert.deepEqual(errors,[]);await page.close();
      console.log('PASS: screenshots, downloads, anchors, language, reduced motion and layout '+language+' '+width+'px');
    }
  }catch(error){if(page&&!page.isClosed()){await page.screenshot({path:path.join(shots,'failure.png')});fs.writeFileSync(path.join(shots,'failure.txt'),await page.locator('body').innerText());}throw error;}
  finally{if(browser)await browser.close();server.close();}
})().catch(error=>{console.error(error);process.exitCode=1;});
