const assert=require('node:assert/strict');
const tls=require('node:tls'), crypto=require('node:crypto');
const server=require('./build/service/companion-server'), {Pairing,token}=require('./build/service/companion-pairing');
const identities=require('./build/service/companion-identity'), adapter=require('./build/service/companion-settings');
const core=require('./build/service/core'), lan=require('../../companion/protocol/lan.json');
const now=()=>{const t=process.hrtime();return t[0]*1000+t[1]/1e6;};
const identity=()=>new Promise((resolve,reject)=>identities.load({read:()=>null,write(){}},(e,v)=>e?reject(e):resolve(v)));
async function check(version) {
  const config={...lan,version,port:0,timeoutMillis:800}, current='/v'+version;
  const peer=version===1?2:1, other='/v'+peer, peerHeader=peer===1?null:peer, notices=[];
  assert.equal(server.supported(),true);
  for(const address of ['10.1.2.3','172.16.0.1','172.31.255.254','192.168.1.5'])assert.equal(server.privateAddress(address),true);
  for(const address of ['127.0.0.1','172.15.0.1','172.32.0.1','192.168.01.1','192.168.1.999','8.8.8.8','localhost','::1'])assert.equal(server.privateAddress(address),false);
  let saved=[], notifications=0, reads=0, writes=0, commands=0;
  const pairing=new Pairing({read:()=>saved,write(value){saved=value;}},config), id=await identity();
  const customPalette = require('./build/service/data.json').palettes.mihrab;
  const state={prefs:core.prefs({volume:25, theme:'custom', customPalette, background:'halo', clock:'system', lang:'system'})};
  const formats={language:'en',clock:'24'};
  const snapshot=()=>adapter.snapshot(state,formats,version);
  const settings={
    info(done){done(null,{protocol:version,profile:'lg',name:'LG fixture',version:'test',systemLanguage:'ar'});},
    protocolMismatch(key){notices.push(key);},
    read(done){reads++;done(null,snapshot());},
    remote(done){done(null,{commands:config.commands,inputs:[]});},
    command(id,value,done){assert.ok(config.commands.includes(id));assert.equal(value,'');commands++;done(null,{status:'accepted'});},
    apply(expected,changes,done){const edit=adapter.patch(state,expected,changes,formats,version);if(!edit.conflicts.length){state.prefs=edit.prefs;writes++;}done(null,{...snapshot(),status:edit.conflicts.length?'conflict':'saved',conflicts:edit.conflicts});}
  };
  let listener;
  await new Promise((resolve,reject)=>{listener=server.listen(id,pairing,settings,()=>notifications++,'127.0.0.1',config,e=>e?reject(e):resolve(),true);});
  const options={host:'127.0.0.1',port:listener.port(),ca:id.cert,rejectUnauthorized:true,
    checkServerIdentity(host,cert){return crypto.createHash('sha256').update(cert.raw).digest('hex')===id.pin?undefined:Error('Wrong pin');}};
  function raw(text,extra={}) {
    return new Promise((resolve,reject)=>{
      const socket=tls.connect({...options,...extra},()=>socket.write(text));let reply='';
      const timer=setTimeout(()=>{socket.destroy();reject(Error('Fixture request timed out'));},3000);
      socket.on('data',chunk=>reply+=chunk.toString('utf8'));
      socket.on('error',error=>{clearTimeout(timer);reject(error);});
      socket.on('end',()=>{clearTimeout(timer);const split=reply.indexOf('\r\n\r\n');const version=/^Miqat-Protocol: (.+)$/im.exec(reply.slice(0,split))?.[1];
        try{resolve({status:Number(reply.split(' ')[1]),body:JSON.parse(reply.slice(split+4)),protocol:socket.getProtocol(),version});}catch(e){reject(e);}});
    });
  }
  function call(method,path,body,credential,extra,declared=version===1?null:version) {
    const text=body===undefined?'':JSON.stringify(body);
    return raw(method+' '+path+' HTTP/1.1\r\nHost: 127.0.0.1\r\n'+(credential?'Authorization: Bearer '+credential+'\r\n':'')+
      (declared===null?'':'Miqat-Protocol: '+declared+'\r\n')+
      (method==='POST'?'Content-Type: application/json\r\nContent-Length: '+Buffer.byteLength(text)+'\r\n':'')+'\r\n'+text,extra);
  }
  async function refusal(status,method,path,body,credential,declared=peerHeader) {
    const count=notices.length, reply=await call(method,path,body,credential,undefined,declared);
    assert.equal(reply.status,status,path);
    const errors={400:'invalid',403:'denied',404:'unknown',409:'protocol-mismatch'};
    assert.deepEqual(reply.body,{error:errors[status]});
    assert.equal(reply.version,status===409||status===403?String(version):undefined);
    assert.deepEqual(notices.slice(count),status===409?[peer>version?'pairProtocolUpdate':'pairPhoneProtocolUpdate']:[]);
  }
  try {
    assert.equal((await call('GET','/v1/settings')).status,403);assert.equal(reads,0);
    assert.equal((await call('POST',current+'/command',{id:'device.home',value:''})).status,403);assert.equal(commands,0);
    const window=pairing.open(now()), nonce=token();
    const request={token:window,nonce,name:'Home phone'}, poll={token:window,nonce};
    await refusal(403,'POST',other+'/pair',{...request,token:token()});
    await refusal(400,'POST',other+'/pair',{...request,name:42});
    await refusal(409,'POST',other+'/pair',request);
    assert.equal(pairing.state(now()).pending,null);assert.equal(notifications,0);
    assert.equal((await call('POST',current+'/pair',request)).body.state,'pending');
    await refusal(403,'POST',other+'/pair-status',{...poll,nonce:token()});
    assert.equal((await call('POST',current+'/pair-status',{token:window,nonce})).body.state,'pending');
    assert.equal(saved.length,0);pairing.approve(nonce,now());
    await refusal(409,'POST',other+'/pair-status',poll);
    const grant=(await call('POST',current+'/pair-status',{token:window,nonce})).body, credential=grant.id+'.'+grant.secret;
    const pending=await call('GET','/v1/info',undefined,credential);
    assert.equal(pending.status,403);assert.equal(pending.version,String(version));
    assert.equal((await call('GET','/v1/settings',undefined,credential)).status,403,'approval alone cannot read settings');
    await refusal(403,'POST',other+'/pair-complete',{},grant.id+'.'+token());
    await refusal(409,'POST',other+'/pair-complete',{},credential);
    assert.equal(saved.length,0);
    assert.equal((await call('POST',current+'/pair-complete',{},credential)).body.state,'paired');
    assert.equal(saved.length,1);assert.ok(notifications>=2);
    const info=await call('GET','/v1/info',undefined,credential,{minVersion:'TLSv1.2',maxVersion:'TLSv1.2'});
    assert.equal(info.protocol,'TLSv1.2');assert.equal(info.body.profile,'lg');assert.equal(reads,0);assert.equal(writes,0,'connect never reads/writes a settings snapshot');
    if (version===1) {
      const noticeCount=notices.length, discovery=await call('GET','/v1/info',undefined,credential,undefined,peerHeader);
      assert.equal(discovery.status,200);assert.equal(discovery.body.protocol,version);assert.equal(discovery.version,String(version));
      assert.deepEqual(notices.slice(noticeCount),['pairProtocolUpdate']);
    } else { await refusal(409,'GET','/v1/info',undefined,credential); }
    await refusal(400,'GET','/v1/info',undefined,credential,'02');
    await refusal(400,'GET','/v1/info',undefined,credential,'2\r\nmiqat-protocol: 2');
    for(const path of ['/v1/settings','/v1/remote'])await refusal(409,'GET',path,undefined,credential);
    const command={id:'device.home',value:''}, edit={expected:{'reminders.volume':'25'},changes:{'reminders.volume':'30'}};
    await refusal(400,'POST',other+'/command',{...command,id:'unknown'},credential);
    await refusal(400,'POST',other+'/settings',{...edit,changes:[]},credential);
    await refusal(400,'POST',other+'/settings',{...edit,expected:{}},credential);
    if (peer===1) {
      await refusal(400,'POST',other+'/settings',{expected:{unknown:'a'},changes:{unknown:'b'}},credential);
      await refusal(400,'POST',other+'/settings',{...edit,changes:{'reminders.volume':'101'}},credential);
      await refusal(400,'POST',other+'/settings',{expected:{'appearance.theme':'mihrab'},changes:{'appearance.theme':'mihrab'}},credential);
    }
    await refusal(400,'POST',other+'/command',command,credential,version);
    await refusal(409,'POST',other+'/command',command,credential);
    await refusal(409,'POST',other+'/settings',edit,credential);
    assert.deepEqual([reads,writes,commands],[0,0,0]);assert.equal(state.prefs.volume,25);
    assert.deepEqual((await call('GET','/v1/remote',undefined,credential)).body.commands,config.commands);
    assert.equal((await call('POST',current+'/command',{id:'device.home',value:''},credential)).body.status,'accepted');
    assert.equal((await call('POST',current+'/command',{id:'pairing.approve',value:''},credential)).status,400);assert.equal(commands,1);assert.equal(reads,0);assert.equal(writes,0);
    const before=(await call('GET','/v1/settings',undefined,credential)).body;
    assert.equal(before.values['reminders.volume'],'25');
    for (const [key,actual,legacy] of [['appearance.theme','custom','mihrab'],['appearance.background','halo','miqat_signature'],
        ['display.clock','system','24'],['display.language','system','en']]) {
      assert.equal(before.values[key],version===2?actual:legacy);
      assert.equal(before.controls.find(c=>c.id===key).options.some(o=>o.value===actual),version===2);
    }
    assert.deepEqual(before.customPalette,version===2?customPalette:undefined);
    assert.equal(before.systemClock,version===2?'24':undefined);
    assert.equal((await call('POST',current+'/settings',{expected:before.values,changes:{'reminders.volume':'30'}},credential)).body.status,'saved');
    assert.equal(state.prefs.volume,30);
    assert.equal(state.prefs.theme,'custom'); assert.deepEqual(state.prefs.customPalette,customPalette);
    assert.equal((await call('POST',current+'/settings',{expected:before.values,changes:{'reminders.volume':'35'}},credential)).body.status,'conflict');
    assert.equal(writes,1);
    assert.equal((await call('POST',current+'/settings',{expected:before.values,changes:{'display.size':'85'}},credential)).status,400);
    for(const path of [other+'/approve',other+'/revoke'])await refusal(404,'POST',path,{},credential);
    const duplicate='{"token":"x","token":"y"}';
    assert.equal((await raw('POST /v1/pair HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\nContent-Length: '+duplicate.length+'\r\n\r\n'+duplicate)).status,400);
    assert.equal((await raw('GET /v1/info HTTP/1.1\r\nHost: x\r\nOrigin: null\r\n\r\n')).status,400);
    await assert.rejects(call('GET','/v1/info',undefined,credential,{ca:(await identity()).cert}));
    await assert.rejects(call('GET','/v1/info',undefined,credential,{checkServerIdentity:()=>Error('Wrong pin')}),/Wrong pin/);
    pairing.revoke(grant.id);await refusal(403,'GET','/v1/settings',undefined,credential);
    const start=Date.now();
    await new Promise((resolve,reject)=>{
      const socket=tls.connect(options,()=>socket.write('GET /v1/info HTTP/1.1\r\nHost: '));
      const drip=setInterval(()=>socket.write('x'),60), timer=setTimeout(()=>{socket.destroy();reject(Error('Absolute deadline failed'));},2500);
      socket.on('error',()=>{});socket.on('close',()=>{clearInterval(drip);clearTimeout(timer);resolve();});
    });
    assert.ok(Date.now()-start<1800,'drip traffic cannot extend the absolute deadline');
    await new Promise((resolve,reject)=>{
      const socket=tls.connect(options,()=>listener.close(resolve));socket.on('error',reject);
    });
    await assert.rejects(call('GET','/v1/info'));
    console.log('PASS: LG pinned TLS responder v'+version+', grant and settings negotiation, remote commands, bounded framing/deadline and listener shutdown.');
  } finally { await new Promise(resolve=>listener.close(resolve)); }
}
check(lan.version).then(()=>check(lan.version===1?2:1)).catch(error=>{console.error(error);process.exitCode=1;});
