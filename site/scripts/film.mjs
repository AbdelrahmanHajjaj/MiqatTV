// Renders the silent website demo (public/film/miqat-{en,ar}.mp4 and its poster) from the
// published screenshots. Needs ffmpeg and Microsoft Edge: node site/scripts/film.mjs [en|ar] [seconds…]
// With times, it writes only those frames to state/film for review.
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { chromium } from 'playwright';
import sharp from 'sharp';
import { stillwaterSvg } from '../../shared/design/background-art.mjs';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const FPS = 30, LENGTH = 27, PAGES = 4;
const url = file => pathToFileURL(path.join(root, file)).href;
const color = JSON.parse(fs.readFileSync(path.join(root, 'shared/design/mihrab/tokens.json'), 'utf8')).color;
const palette = Object.fromEntries(['lapis-950', 'lapis-900', 'gold-400'].map(name => [name, color[name].$value]));
const names = { en: ['Fajr', 'Dhuhr', 'Asr', 'Maghrib', 'Isha'], ar: ['الفجر', 'الظهر', 'العصر', 'المغرب', 'العشاء'] };
const words = {
  en: { title: 'Your day, <em>prayer by prayer.</em>', adhan: 'The Adhan, right on time', phone: 'Calendar, Qibla, alerts and Quran radio', look: 'Light or dark', widgets: 'Widgets in any size', name: 'Miqat', end: 'Free. No ads. No account.' },
  ar: { title: 'يومك مع ميقات <em>صلاةً بعد صلاة</em>', adhan: 'الأذان في وقته', phone: 'التقويم والقبلة والتنبيهات وإذاعة القرآن', look: 'فاتح أو داكن', widgets: 'أدوات بأي حجم', name: 'ميقات', end: 'مجاني، بلا إعلانات ولا حساب.' },
};

function html(lang) {
  const ar = lang === 'ar', w = words[lang], ids = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'];
  const day = (kind, id) => url(`site/src/assets/day/${kind}-${id}-${lang}.webp`);
  const shot = name => url(`docs/screenshots/${name}-${lang}.png`);
  const widget = name => url(`companion/android/src/main/res/drawable${ar ? '-ar' : ''}-nodpi/widget_preview_${name}.png`);
  const sky = index => 'data:image/svg+xml,' + encodeURIComponent(stillwaterSvg(palette, index));
  const font = (family, file, weight) => `@font-face{font-family:${family};font-weight:${weight};src:url('${url('site/src/assets/fonts/' + file)}')}`;
  return `<!doctype html><html lang="${lang}"><meta charset="utf-8"><style>
${font('Marcellus', 'marcellus_regular.ttf', 400)}${font('Amiri', 'amiri_bold.ttf', 700)}${font('Alexandria', 'alexandria_regular.ttf', 400)}
*{box-sizing:border-box;margin:0}body{width:1600px;height:900px;overflow:hidden;background:#061f25;color:#faf5e9;font-family:Alexandria}
body>*{position:absolute}img{display:block}
.sky{inset:0;width:1600px;height:900px}
.shade{inset:0;background:#061f25}
.cream{inset:0;background:#f4f1e8;color:#0a2d33}.cream>*{position:absolute}
.line{left:0;right:0;text-align:center;font:${ar ? '700' : '400'} ${ar ? 66 : 62}px/1.35 ${ar ? 'Amiri' : 'Marcellus'}}
.line em{font-style:normal;color:#ffcf80}
#title{top:${ar ? 120 : 150}px;font-size:${ar ? 104 : 98}px}
#days{left:350px;width:900px;top:44px;height:92px;display:grid;grid-template-columns:repeat(5,1fr);text-align:center;font:${ar ? '700' : '400'} 34px/1.3 ${ar ? 'Amiri' : 'Marcellus'}}
#days:after{content:"";position:absolute;left:0;right:0;top:74px;height:1px;background:#f7f0df66}
#sun{position:absolute;top:66px;width:17px;height:17px;margin-left:-8px;border-radius:50%;background:#ffcf80;box-shadow:0 0 0 9px #ffcf8033,0 0 40px 10px #ffcf8088}
.device{overflow:hidden;background:#0b1315;box-shadow:0 0 0 1px #c7c9be80,0 34px 80px #00090dcc}
.device img{position:absolute;inset:0;width:100%;height:100%}
#tv{width:1080px;height:614px;left:300px;top:196px;border:10px solid #0c1416;border-radius:20px}#tv img{border-radius:10px}
.ph{width:270px;height:596px;border:7px solid #0b1315;border-radius:42px}.ph img{border-radius:35px}
#light{clip-path:inset(0 0 0 100%)}
.w{filter:drop-shadow(0 26px 40px #000d12b0)}
#logo{width:190px;left:705px;top:235px}#name{top:425px;font-size:${ar ? 116 : 108}px}#end{top:${ar ? 610 : 580}px;font:400 34px/1.5 Alexandria;color:#dbe8e2}
</style>
${[0, 2, 3, 4, 5].map(i => `<img class="sky" src="${sky(i)}">`).join('')}
<div class="shade"></div><div class="cream"><div dir="auto" class="line" id="look-dark">${w.look}</div></div>
<div id="days" dir="${ar ? 'rtl' : 'ltr'}">${names[lang].map(name => `<span>${name}</span>`).join('')}<i id="sun"></i></div>
<div class="device" id="tv">${ids.map(id => `<img src="${day('tv', id)}">`).join('')}<img src="${url(`site/src/assets/android-adhan-${lang}.png`)}"></div>
<div class="device ph" id="phone">${ids.map(id => `<img src="${day('phone', id)}">`).join('')}</div>
${['phone-calendar', 'phone-qibla', 'phone-prayer', 'phone-fasting', 'phone-radio'].map(name => `<div class="device ph row"><img src="${shot(name)}"></div>`).join('')}
<div class="device ph" id="look"><img src="${day('phone', 'maghrib')}"><img id="light" src="${shot('phone-light')}"></div>
<img class="w" src="${widget('circle')}"><img class="w" src="${url(`site/src/assets/prayer-pair-${lang}.png`)}"><img class="w" src="${widget('strip')}"><img class="w" src="${widget('day')}">
<div dir="auto" class="line" id="title">${w.title}</div>
${['adhan', 'phone', 'look', 'widgets'].map(key => `<div dir="auto" class="line cap" id="c-${key}">${w[key]}</div>`).join('')}
<img id="logo" src="${url('site/public/branding/transparent.png')}"><div dir="auto" class="line" id="name">${w.name}</div><div dir="auto" class="line" id="end">${w.end}</div>
<script>
const $=s=>document.querySelector(s),$$=s=>[...document.querySelectorAll(s)],rtl=${ar},side=rtl?-1:1;
const clamp=x=>Math.min(1,Math.max(0,x)),ease=x=>{x=clamp(x);return x*x*x*(x*(6*x-15)+10)},out=x=>1-Math.pow(1-clamp(x),4);
const ramp=(t,a,b)=>ease((t-a)/(b-a)),span=(t,a,b,f=.5)=>ramp(t,a,a+f)*(1-ramp(t,b-f,b)),mix=(a,b,k)=>a+(b-a)*k;
const set=(el,o,x=0,y=0,s=1,r=0)=>{el.style.opacity=o;el.style.visibility=o<.002?'hidden':'';el.style.transform='translate('+x+'px,'+y+'px) scale('+s+') rotate('+r+'deg)'};
const skies=$$('.sky'),tv=$$('#tv img'),ph=$$('#phone img'),rows=$$('.row'),w=$$('.w'),steps=[0,4.3,5.6,6.9];
rows.forEach((el,i)=>{el.style.left=rtl?1250-i*300+'px':80+i*300+'px';el.style.top='216px'});
$('#look').style.cssText='left:665px;top:216px';
[[180,320,340],[570,250,540],[570,490,540],[1160,290,340]].forEach(([x,y,width],i)=>Object.assign(w[i].style,{left:(rtl?1600-x-width:x)+'px',top:y+'px',width:width+'px'}));
// Day index 0–3 while the sun travels; 4 (Isha) returns for the widgets.
window.render=t=>{
  let at=0;for(let i=1;i<4;i++)at+=ramp(t,steps[i]-.4,steps[i]+.4);
  const late=ramp(t,19.9,20.7),wrap=ramp(t,26.2,27);
  const level=i=>i===4?late:Math.max(0,1-Math.abs(at-i));
  skies.forEach((el,i)=>{let o=i===0?1:i<=3?clamp(at-i+1):late;if(i===0)el.style.zIndex=0;if(i===4)o=late;set(el,o,0,0,1.02+t*.0022)});
  set($('.shade'),Math.max(.42*span(t,8.2,12.4),.35*span(t,12.1,17.3),.25*late,ramp(t,26.3,27)*1,1-ramp(t,0,.7)));
  const wipe=ramp(t,17.9,19.2)*(1-ramp(t,19.7,20.2));
  const cream=$('.cream');set(cream,wipe>0?1:0);cream.style.clipPath='inset(0 0 0 '+(1-wipe)*100+'%)';
  set($('#title'),span(t,.4,2.7,.6),0,mix(26,-10,out((t-.4)/2.2)));
  const enter=out((t-2.3)/1.3),zoom=ramp(t,8,9.3),leave=ramp(t,11.9,12.6);
  set($('#days'),ramp(t,2.8,3.4)*(1-ramp(t,8,8.6)));
  const x=90+at*180;$('#sun').style.left=(rtl?900-x:x)+'px';
  $$('#days span').forEach((el,i)=>el.style.color=Math.abs(at-i)<.5?'#ffcf80':'#dbe8e2');
  set($('#tv'),clamp((t-2.3)/.4)*(1-leave),mix(0,-40,zoom)+0,mix(620,0,enter)+mix(0,34,zoom)-leave*60,mix(.96,1.13,zoom));
  tv.forEach((el,i)=>el.style.opacity=i===5?ramp(t,9.4,9.9):i===0?1:i<4?clamp(at-i+1):0);
  const phone=$('#phone');phone.style.left=(rtl?1130:200)+'px';phone.style.top='262px';
  set(phone,clamp((t-2.6)/.4)*(1-ramp(t,8,8.6)),-side*260*zoom,mix(700,0,out((t-2.6)/1.4)));
  ph.forEach((el,i)=>el.style.opacity=i===0?1:i<4?clamp(at-i+1):0);
  rows.forEach((el,i)=>{const a=out((t-12.3-i*.13)/1);set(el,clamp((t-12.3-i*.13)/.3)*(1-ramp(t,16.6+Math.abs(i-2)*.05,17.2)),-side*(t-14.5)*9,mix(720,i%2?26:0,a))});
  set($('#look'),span(t,16.8,20.3),0,mix(80,0,out((t-16.8)/1)),1.02);
  $('#light').style.clipPath='inset(0 0 0 '+clamp((1-wipe)*1600/285-(665/285))*100+'%)';
  w.forEach((el,i)=>{const a=out((t-20.4-i*.16)/1.1);set(el,clamp((t-20.4-i*.16)/.4)*(1-ramp(t,23.2,23.8)),0,mix(160,0,a)+Math.sin(t*1.3+i*1.7)*7,mix(.86,1,a))});
  const caption=(id,a,b)=>set($('#c-'+id),span(t,a,b),0,54+mix(18,0,out((t-a)/.8)));
  caption('adhan',9.3,12.3);caption('phone',12.6,17.1);caption('look',17,20.2);caption('widgets',20.6,23.6);
  $('#look-dark').style.cssText=$('#c-look').style.cssText;$('#c-look').style.clipPath='inset(-20px '+wipe*1600+'px -40px 0)';
  set($('#logo'),span(t,23.8,26.9,.6),0,0,mix(.9,1,out((t-23.8)/1.2)));set($('#name'),span(t,24.1,26.9,.6),0,mix(20,0,out((t-24.1)/1)));set($('#end'),span(t,24.5,26.9,.6));
};
</script></html>`;
}

async function open(browser, lang) {
  const page = await browser.newPage({ viewport: { width: 1600, height: 900 } });
  page.on('pageerror', error => { throw error; });
  await page.goto(url(`state/film/${lang}.html`));
  await page.evaluate(async () => { await document.fonts.ready; await Promise.all([...document.images].map(image => image.decode())); });
  return page;
}
const frame = async (page, time, options) => { await page.evaluate(t => render(t), time); return page.screenshot(options); };

const [only, ...times] = process.argv.slice(2);
const work = path.join(root, 'state/film'), film = path.join(root, 'site/public/film');
fs.mkdirSync(work, { recursive: true }); fs.mkdirSync(film, { recursive: true });
const browser = await chromium.launch({ channel: process.env.PLAYWRIGHT_CHANNEL || 'msedge' });
try {
  for (const lang of only ? [only] : ['en', 'ar']) {
    fs.writeFileSync(path.join(work, lang + '.html'), html(lang));
    if (times.length) {
      const page = await open(browser, lang);
      for (const time of times) await frame(page, Number(time), { path: path.join(work, `${lang}-${time}.png`) });
      continue;
    }
    const pages = await Promise.all(Array.from({ length: PAGES }, () => open(browser, lang)));
    const encoder = spawn('ffmpeg', ['-y', '-loglevel', 'error', '-f', 'image2pipe', '-framerate', String(FPS), '-c:v', 'mjpeg', '-i', '-',
      '-c:v', 'libx264', '-preset', 'slow', '-crf', '23', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', path.join(film, `miqat-${lang}.mp4`)], { stdio: ['pipe', 'inherit', 'inherit'] });
    for (let start = 0; start < LENGTH * FPS; start += PAGES) {
      const frames = await Promise.all(pages.map((page, i) => start + i < LENGTH * FPS
        ? frame(page, (start + i) / FPS, { type: 'jpeg', quality: 95 }) : null));
      for (const data of frames) if (data && !encoder.stdin.write(data)) await once(encoder.stdin, 'drain');
    }
    encoder.stdin.end();
    const [code] = await once(encoder, 'close');
    if (code) throw new Error('ffmpeg failed');
    await sharp(await frame(pages[0], 7.6)).webp({ quality: 88 }).toFile(path.join(root, `site/src/assets/film-poster-${lang}.webp`));
    await Promise.all(pages.map(page => page.close()));
    console.log(lang, fs.statSync(path.join(film, `miqat-${lang}.mp4`)).size);
  }
} finally { await browser.close(); }
