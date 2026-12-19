// Local SSH/HTTP fixture for one explicitly owned Android emulator. No real TV.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {createRequire}=require('node:module'),{generateKeyPairSync,createHash,timingSafeEqual}=require('node:crypto');
const {gunzipSync}=require('node:zlib');
const {execFile}=require('node:child_process'),{promisify}=require('node:util');
const lan=require('../platforms/webos/build/service/companion-server');
const {Pairing}=require('../platforms/webos/build/service/companion-pairing');
const identities=require('../platforms/webos/build/service/companion-identity');
const config=require('./protocol/lan.json'),qr=require('./qr');
const exec=promisify(execFile);
const [serial,avd,cliRoot,ipk,adb='adb']=process.argv.slice(2);
if(!/^emulator-\d+$/.test(serial||'')||!avd||!cliRoot||!ipk)throw Error('Usage: node companion/check-lg-install.cjs emulator-SERIAL AVD webos-cli-directory Miqat.ipk [adb]');
const {Server,utils}=createRequire(path.join(path.resolve(cliRoot),'package.json'))('ssh2');
const host=generateKeyPairSync('rsa',{modulusLength:2048}),identity=generateKeyPairSync('rsa',{modulusLength:2048});
const hostKey=host.privateKey.export({type:'pkcs1',format:'pem'});
const privateKey=Buffer.from(identity.privateKey.export({type:'pkcs1',format:'pem',cipher:'aes-128-cbc',passphrase:'miqat-fixture-only'}));
const allowed=utils.parseKey(privateKey,'miqat-fixture-only'),content=fs.readFileSync(ipk),files=new Map(),clients=new Set();
let packageVersion;
for(let offset=8;offset+60<=content.length;){
  const name=content.subarray(offset,offset+16).toString().trim().replace(/\/$/,''),size=Number(content.subarray(offset+48,offset+58).toString().trim());
  assert(Number.isSafeInteger(size)&&size>=0&&offset+60+size<=content.length);
  if(name==='control.tar.gz')packageVersion=gunzipSync(content.subarray(offset+60,offset+60+size)).toString().match(/Version: ([0-9.]+)\n/)?.[1];
  offset+=60+size+(size%2);
}
assert(packageVersion,'Choose an actual Miqat IPK');
let reservation=null,contended=0,expired=0;
let installs=0,launches=0,authenticated=0,keyDownloads=0,version='0.2.0';
let nextVersionFault=null,disconnectAction=null,launchesAtRevocation=null,silentReads=0,partialReads=0;
const now=()=>Number(process.hrtime.bigint()/1000000n);
let pairedListener,fixtureQr,issuedQr=0,grants=[],identityReads=0,stallIdentity=false,identityTimeouts=0;
const pairing=new Pairing({read:()=>grants,write(value){grants=value;}},config);
async function startPairing(){
  const identity=await new Promise((resolve,reject)=>identities.load({read:()=>null,write(){}},(error,value)=>error?reject(error):resolve(value)));
  const settings={info(done){
    identityReads++;
    if(stallIdentity){stallIdentity=false;identityTimeouts++;return;}
    done(null,{protocol:config.version,profile:'lg',name:'LG install fixture',version,systemLanguage:''});
  }};
  pairedListener=await new Promise((resolve,reject)=>lan.listen(identity,pairing,settings,()=>{
    const state=pairing.state(now());
    if(state.pending&&state.pending.name==='LG install fixture'&&!state.approved)pairing.approve(state.pending.nonce,now());
  },'127.0.0.1',{...config,timeoutMillis:config.timeoutMillis*3},(error,listener)=>error?reject(error):resolve(listener),true));
  fixtureQr=()=>qr.encode({type:'miqat-tv-pair',version:config.qrVersion,protocolVersion:config.version,
    url:'https://10.0.2.2:'+config.port,pin:identity.pin,token:pairing.open(now())});
}
const api=http.createServer((req,res)=>{
  if(req.url==='/webos_rsa'){keyDownloads++;res.writeHead(200);res.end(privateKey);}
  else if(req.url==='/fixture.ipk'){res.writeHead(200);res.end(content);}
  else if(req.url==='/fixture.qr'&&fixtureQr&&issuedQr<3){issuedQr++;res.writeHead(200);res.end(fixtureQr());}
  else if(req.method==='POST'&&req.url==='/pairing/stall'){
    assert.equal(stallIdentity,false);stallIdentity=true;res.writeHead(204);res.end();
  }
  else if(req.method==='POST'&&req.url==='/pairing/revoke-last'){
    const paired=pairing.list();
    assert.equal(paired.length,2);assert.equal(launchesAtRevocation,null);
    pairing.revoke(paired[1].id);launchesAtRevocation=launches;
    res.writeHead(204);res.end();
  }
  else if(req.method==='POST'&&['/installed/older','/installed/current'].includes(req.url)){
    version=req.url==='/installed/older'?'0.2.0':packageVersion;res.writeHead(204);res.end();
  }
  else if(req.method==='POST'&&['/version/refuse','/version/disconnect','/version/older','/version/newer','/version/silent','/version/partial','/version/malformed','/version/oversized','/version/truncated'].includes(req.url)){
    assert.equal(nextVersionFault,null);nextVersionFault=req.url.split('/').pop();res.writeHead(204);res.end();
  }
  else if(req.method==='POST'&&req.url==='/reservation/expire'){
    assert(reservation?.pending);assert.equal(contended,2);reservation=null;res.writeHead(204);res.end();
  }
  else if(req.method==='POST'&&['/install/disconnect','/install/starting','/install/expired','/install/refuse','/transfer/revoke','/launch/disconnect','/transfer/stall','/transfer/current','/channel/stall','/channel/refuse'].includes(req.url)){
    assert.equal(disconnectAction,null);disconnectAction=req.url.slice(1);res.writeHead(204);res.end();
  }
  else {res.writeHead(404);res.end();}
});
const ssh=new Server({hostKeys:[hostKey]},client=>{
  clients.add(client);client.on('error',()=>{});client.on('close',()=>clients.delete(client));
  client.on('authentication',ctx=>{
    if(ctx.username!=='prisoner'||ctx.method!=='publickey'||ctx.key.data.length!==allowed.getPublicSSH().length||
       !timingSafeEqual(ctx.key.data,allowed.getPublicSSH())||(ctx.signature&&allowed.verify(ctx.blob,ctx.signature,ctx.hashAlgo)!==true))return ctx.reject(['publickey']);
    ctx.accept();
  });
  client.on('ready',()=>{authenticated++;const pairedGeneration=issuedQr;let uploadIdentityReads;client.on('session',(accept,reject)=>{
    if(disconnectAction==='channel/stall'){disconnectAction=null;return;}
    if(disconnectAction==='channel/refuse'){disconnectAction=null;return reject();}
    accept().on('exec',(accept,reject,info)=>{
    assert(issuedQr<2||pairedGeneration===issuedQr,'Confirming an install with a replaced grant sent an SSH command');
    assert.equal(launchesAtRevocation,null,'The phone sent an SSH command after the TV revoked the grant');
    const stream=accept(),command=info.command;
    const done=value=>{if(value)stream.write(value);stream.exit(0);stream.end();};
    const json=value=>done(JSON.stringify(value)+'\n');
    if(command.startsWith('mkdir -p /media/developer/temp ')&&command.includes('mine=; for d in ')){
      if(reservation){contended++;return done('busy');}
      return done('ready');
    }
    let match=command.match(/^cat > (\/media\/developer\/temp\/miqat-[a-f0-9-]+\.ipk)$/);
    if(match){const chunks=[];let count=0;stream.on('data',b=>{count+=b.length;assert(count<=content.length);chunks.push(b);});stream.on('end',()=>{files.set(match[1],Buffer.concat(chunks));done();});return;}
    match=command.match(/^md5sum (\/media\/developer\/temp\/miqat-[a-f0-9-]+\.ipk)$/);
    if(match){
      assert.deepEqual(files.get(match[1]),content);
      uploadIdentityReads=identityReads;
      if(disconnectAction==='transfer/revoke')disconnectAction='version/revoke';
      if(disconnectAction==='transfer/stall'){disconnectAction=null;return;}
      return done(createHash('md5').update(content).digest('hex')+'  '+match[1]+'\n');
    }
    match=command.match(/; mine=(\/media\/developer\/temp\/miqat-[a-f0-9-]+\.ipk)\.claim-\$now;/);
    if(match){
      assert(files.has(match[1]));
      if(disconnectAction==='transfer/current'){disconnectAction=null;version=packageVersion;}
      if(reservation)return done('busy');
      reservation={path:match[1]};return done('ready');
    }
    match=command.match(/^for d in (\/media\/developer\/temp\/miqat-[a-f0-9-]+\.ipk)\.claim-\*;/);
    if(match){
      if(reservation?.path===match[1])reservation=null;
      if(command.endsWith('; rm -f '+match[1]))assert(files.delete(match[1]));
      return done();
    }
    match=command.match(/^rm -f (\/media\/developer\/temp\/miqat-[a-f0-9-]+\.ipk)$/);
    if(match){assert(files.delete(match[1]));return done();}
    if(command.includes('luna://com.webos.applicationManager/dev/listApps')){
      if(disconnectAction==='version/revoke'){disconnectAction=null;pairing.revoke(pairing.list()[0].id);}
      const fault=nextVersionFault;nextVersionFault=null;
      if(fault==='disconnect')return client.end();
      if(fault==='silent'){silentReads++;return;}
      if(fault==='partial'){partialReads++;stream.write('{"returnValue":true,"apps":[');return;}
      if(fault==='truncated')return done('{"returnValue":true,"apps":[]}\n{');
      if(fault==='malformed')return done('[]');
      if(fault==='oversized')return stream.write(Buffer.alloc(1024*1024+1,32),()=>{stream.exit(0);stream.end();});
      if(fault==='refuse')return json({returnValue:false});
      const installed=fault==='newer'?(Number(packageVersion.split('.')[0])+1)+'.0.0':version;
      return json({returnValue:true,apps:[{id:'tv.miqat.webos',version:fault==='older'?'0.2.0':installed}]});
    }
    if(command.includes('luna://com.webos.appInstallService/dev/install')){
      const payload=JSON.parse(command.slice(command.indexOf(" '{")+2,-1));assert.equal(payload.id,'tv.miqat.webos');assert.deepEqual(files.get(payload.ipkUrl),content);
      if(issuedQr)assert(identityReads>=uploadIdentityReads+2,'Paired Install must check the grant around the final version read');
      assert.equal(reservation.path,payload.ipkUrl);
      assert(command.includes('set -- '+reservation.path+'.claim-*;'));
      assert(!command.includes('dev/listApps'));
      if(disconnectAction==='install/expired'){
        assert(command.includes('|| exit 75; exec '));
        disconnectAction=null;expired++;stream.exit(75);stream.end();return;
      }
      installs++;
      if(disconnectAction!=='install/disconnect')stream.write(JSON.stringify({returnValue:true,details:{state:'STARTING'}})+'\n');
      if(disconnectAction==='install/starting'){
        disconnectAction=null;reservation.pending=true;
        return done('{"returnValue":true,"details":');
      }
      if(installs===1||disconnectAction==='install/refuse'){
        disconnectAction=null;return json({returnValue:true,details:{state:'FAILED',reason:'fixture refusal'}});
      }
      version=packageVersion;
      if(disconnectAction==='install/disconnect'){disconnectAction=null;reservation=null;return client.end();}
      stream.write(JSON.stringify({returnValue:true,details:{state:'INSTALLED'}})+'\n');return;
    }
    if(command.includes('luna://com.webos.applicationManager/launch')){
      launches++;if(disconnectAction==='launch/disconnect'){disconnectAction=null;return client.end();}
      return json({returnValue:true});
    }
    throw Error('Unexpected fixture command');
    });
  });});
});
const listen=(server,port)=>new Promise((resolve,reject)=>{server.once('error',reject);server.listen(port,'127.0.0.1',resolve);});
(async()=>{
  assert.equal((await exec(adb,['-s',serial,'shell','getprop','ro.kernel.qemu'])).stdout.trim(),'1');
  assert.equal((await exec(adb,['-s',serial,'emu','avd','name'])).stdout.split(/\r?\n/)[0].trim(),avd);
  await startPairing();await listen(api,9991);await listen(ssh,9922);
  const ownedCache=['-s',serial,'shell','run-as','tv.miqat.companion'];
  await exec(adb,[...ownedCache,'mkdir','-p','cache/lg-guide-packages']);
  await exec(adb,[...ownedCache,'touch','cache/lg-guide-packages/fixture-interrupted.ipk']);
  await exec(adb,[...ownedCache,'test','-f','cache/lg-guide-packages/fixture-interrupted.ipk']);
  const result=await exec(adb,['-s',serial,'shell','am','instrument','-r','-w','-e','suite','lg-install','tv.miqat.companion.test/tv.miqat.companion.CompanionCheck'],{timeout:360000,maxBuffer:1024*1024});
  process.stdout.write(result.stdout);assert.match(result.stdout,/INSTRUMENTATION_CODE: -1/);assert.match(result.stdout,/PASS: LG SSH identity/);
  assert.equal(nextVersionFault,null);assert.equal(disconnectAction,null);
  assert.equal(silentReads,2,'both update paths reached the final unanswered version read over SSH');
  assert.equal(partialReads,2,'both update paths received a partial final version reply over SSH');
  assert.equal(identityTimeouts,2,'both verified update paths lost the paired LAN service while SSH stayed connected');
  assert.equal(authenticated,46,'the remembered Updates path authenticates each check and install and reconnects only when requested');
  assert.equal(contended,2,'A competing update and a retry during STARTING must stop before upload');
  assert.equal(reservation,null);
  assert.equal(expired,1,'A slow final check must allow a new attempt with the same verified file');
  assert.equal(installs,9,'Only the explicit retry can repeat an unconfirmed install');
  assert.equal(launches,2,'the unconfirmed Launch is never replayed');
  assert.equal(files.size,6,'only refused or unconfirmed installations leave fixture package files');
  assert.equal(keyDownloads,16,'explicit Remember-off attempts request the temporary Developer Mode key');
  assert.equal(launchesAtRevocation,launches,'Launch must never reach SSH after revocation');
  assert.equal(issuedQr,3);assert.equal(grants.length,1);assert.ok(identityReads>=7,'pairing completion, Install and guide connections recheck the paired TV');
  console.log('PASS: local SSH fixture observed only explicit Miqat operations; no arbitrary commands or automatic retry');
})().catch(error=>{console.error(error);process.exitCode=1;}).finally(()=>{
  for(const client of clients)client.end();
  if(pairedListener)pairedListener.close();
  ssh.close();api.close();api.closeAllConnections();privateKey.fill?.(0);
});
