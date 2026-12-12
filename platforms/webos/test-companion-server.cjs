const assert=require('node:assert/strict');
const tls=require('node:tls'), crypto=require('node:crypto');
const server=require('./build/service/companion-server'), {Pairing,token}=require('./build/service/companion-pairing');
const identities=require('./build/service/companion-identity'), adapter=require('./build/service/companion-settings');
const core=require('./build/service/core'), config={...require('../../companion/protocol/lan.json'),port:0,timeoutMillis:800};
const protocol=require('./build/service/Miqat-core').tv.miqat.core.CompanionProtocol;
const current='/v'+config.version;
const now=()=>{const t=process.hrtime();return t[0]*1000+t[1]/1e6;};
const identity=()=>new Promise((resolve,reject)=>identities.load({read:()=>null,write(){}},(e,v)=>e?reject(e):resolve(v)));
(async()=>{
  assert.equal(server.supported(),true);
  for(const address of ['10.1.2.3','172.16.0.1','172.31.255.254','192.168.1.5'])assert.equal(server.privateAddress(address),true);
  for(const address of ['127.0.0.1','172.15.0.1','172.32.0.1','192.168.01.1','192.168.1.999','8.8.8.8','localhost','::1'])assert.equal(server.privateAddress(address),false);
  let saved=[], notifications=0, reads=0, writes=0, commands=0, statuses=0;
  const updates=[];
  const pairing=new Pairing({read:()=>saved,write(value){saved=value;}},config), id=await identity();
  const poll=pairing.poll;pairing.poll=(...args)=>{statuses++;return poll(...args);};
  const customPalette = {...require('./build/service/data.json').palettes.mihrab, 'lapis-900':'#112237'};
  const state={prefs:core.prefs({volume:25, theme:'custom', customPalette, clock:'system'})};
  const formats={language:'ar',clock:'12'};
  assert.equal(adapter.snapshot(state).systemClock,undefined);
  assert.equal(adapter.snapshot(state,{language:'ar',clock:12}).systemClock,undefined);
  const settings={
    info(done){done(null,{protocol:config.version,profile:'lg',name:'LG fixture',version:'test',systemLanguage:'ar'});},
    protocolMismatch(message){updates.push(message);},
    read(done){reads++;done(null,adapter.snapshot(state,formats));},
    remote(done){done(null,{commands:config.commands,inputs:[]});},
    command(id,value,done){assert.ok(config.commands.includes(id));assert.equal(value,'');commands++;done(null,{status:'accepted'});},
    apply(expected,changes,done){const edit=adapter.patch(state,expected,changes,formats);if(!edit.conflicts.length){state.prefs=edit.prefs;writes++;}done(null,{...adapter.snapshot(state,formats),status:edit.conflicts.length?'conflict':'saved',conflicts:edit.conflicts});}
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
      socket.on('end',()=>{clearTimeout(timer);const split=reply.indexOf('\r\n\r\n'), headers=reply.slice(0,split).split('\r\n');
        const version=headers.find(line=>line.startsWith(protocol.HEADER+': '));
        try{resolve({status:Number(reply.split(' ')[1]),body:JSON.parse(reply.slice(split+4)),tlsProtocol:socket.getProtocol(),version:version?.split(': ')[1]});}catch(e){reject(e);}});
    });
  }
  function call(method,path,body,credential,extra,declared=config.version) {
    const text=body===undefined?'':JSON.stringify(body);
    return raw(method+' '+path+' HTTP/1.1\r\nHost: 127.0.0.1\r\n'+(credential?'Authorization: Bearer '+credential+'\r\n':'')+
      (declared===null?'':protocol.HEADER+': '+declared+'\r\n')+
      (method==='POST'?'Content-Type: application/json\r\nContent-Length: '+Buffer.byteLength(text)+'\r\n':'')+'\r\n'+text,extra);
  }
  async function rejected(request,status,error) {
    const notices=updates.length, reply=await request();
    assert.equal(reply.status,status);assert.deepEqual(reply.body,{error});assert.equal(reply.version,undefined);
    assert.equal(updates.length,notices,'invalid and unknown requests never show a notice');
  }
  async function mismatch(request,target='pairPhoneProtocolUpdate') {
    const notices=updates.length, reply=await request();
    assert.equal(reply.status,protocol.MISMATCH_STATUS);assert.deepEqual(reply.body,{error:protocol.MISMATCH_ERROR});
    assert.equal(reply.version,String(config.version));assert.equal(updates.length,notices+1);
    assert.equal(updates.at(-1),target);
  }
  try {
    await rejected(()=>call('GET','/v1/settings',undefined,undefined,undefined,null),403,'denied');assert.equal(reads,0);
    await rejected(()=>call('POST','/v1/command',{id:'device.home',value:''},undefined,undefined,null),403,'denied');assert.equal(commands,0);
    const window=pairing.open(now()), nonce=token();
    const pairPayload={token:window,nonce,name:'Home phone'}, statusPayload={token:window,nonce};
    await rejected(()=>call('POST','/v1/pair',{...pairPayload,token:token()},null,undefined,null),403,'denied');
    await rejected(()=>call('POST','/v1/pair',{...pairPayload,nonce:'invalid'},null,undefined,null),403,'denied');
    await rejected(()=>call('POST',current+'/pair',pairPayload,null,undefined,null),400,'invalid');
    await mismatch(()=>call('POST','/v1/pair',pairPayload,null,undefined,null));
    assert.equal(pairing.state(now()).pending,null);assert.equal(notifications,0);
    const paired=await call('POST',current+'/pair',pairPayload);
    assert.equal(paired.body.state,'pending');assert.equal(paired.version,String(config.version));
    await rejected(()=>call('POST','/v1/pair',{...pairPayload,nonce:token()},null,undefined,null),403,'denied');
    await rejected(()=>call('POST','/v1/pair-status',{token:window,nonce:token()},null,undefined,null),403,'denied');
    await mismatch(()=>call('POST','/v1/pair-status',statusPayload,null,undefined,null));
    assert.equal(statuses,0,'an old protocol may not poll pending state');
    assert.equal((await call('POST',current+'/pair-status',statusPayload)).body.state,'pending');
    assert.equal(saved.length,0);pairing.approve(nonce,now());
    await mismatch(()=>call('POST','/v1/pair-status',statusPayload,null,undefined,null));
    assert.equal(statuses,1,'an old protocol may not poll credentials');
    const grant=(await call('POST',current+'/pair-status',statusPayload)).body, credential=grant.id+'.'+grant.secret;
    await rejected(()=>call('GET','/v1/settings',undefined,credential,undefined,null),403,'denied');
    await rejected(()=>call('POST','/v1/pair-complete',{},grant.id+'.'+token(),undefined,null),403,'denied');
    await mismatch(()=>call('POST','/v1/pair-complete',{},credential,undefined,null));
    assert.equal(saved.length,0);assert.equal(pairing.state(now()).approved,true);
    assert.equal((await call('POST',current+'/pair-complete',{},credential)).body.state,'paired');
    assert.equal(saved.length,1);assert.ok(notifications>=2);
    const info=await call('GET','/v1/info',undefined,credential,{minVersion:'TLSv1.2',maxVersion:'TLSv1.2'});
    assert.equal(info.tlsProtocol,'TLSv1.2');assert.equal(info.body.profile,'lg');assert.equal(info.body.protocol,config.version);
    assert.equal(info.version,String(config.version));assert.equal(reads,0);assert.equal(writes,0,'connect never reads/writes a settings snapshot');
    await rejected(()=>call('GET','/v1/info',undefined,credential,undefined,'02'),400,'invalid');
    for(const name of ['info','settings','remote']) {
      await mismatch(()=>call('GET','/v1/'+name,undefined,credential,undefined,null));
      await mismatch(()=>call('GET','/v1/'+name,undefined,credential,undefined,config.version+1),'pairProtocolUpdate');
    }
    assert.equal(reads,0);
    assert.deepEqual((await call('GET','/v1/remote',undefined,credential)).body.commands,config.commands);
    await rejected(()=>call('POST','/v1/command',{id:'device.home',value:'hdmi1'},credential,undefined,null),400,'invalid');
    await mismatch(()=>call('POST','/v1/command',{id:'device.home',value:''},credential,undefined,null));
    assert.equal(commands,0);
    assert.equal((await call('POST',current+'/command',{id:'device.home',value:''},credential)).body.status,'accepted');
    await rejected(()=>call('POST','/v1/command',{id:'pairing.approve',value:''},credential,undefined,null),400,'invalid');
    assert.equal(commands,1);assert.equal(reads,0);assert.equal(writes,0);
    const before=(await call('GET','/v1/settings',undefined,credential)).body;
    assert.equal(before.values['reminders.volume'],'25');
    assert.equal(before.values['display.clock'],'system');
    assert.equal(before.systemClock,'12');
    assert.equal(before.values.systemClock,undefined);
    assert.equal(before.values['appearance.theme'],'custom');
    assert.ok(before.controls.find(c => c.id === 'appearance.theme').options.some(o => o.value === 'custom'));
    assert.deepEqual(before.customPalette, customPalette);
    assert.equal(before.values.customPalette, undefined);
    assert.equal(before.values['appearance.custom-theme'], undefined);
    assert.ok(!before.controls.some(c => c.id === 'appearance.custom-theme'));
    const edit={expected:before.values,changes:{'reminders.volume':'30'}};
    for (const body of [{}, {expected:[],changes:edit.changes}, {expected:edit.expected,changes:null}]) {
      await rejected(()=>call('POST','/v1/settings',body,credential,undefined,null),400,'invalid');
      await rejected(()=>call('POST',current+'/settings',body,credential),400,'invalid');
    }
    await mismatch(()=>call('POST','/v1/settings',edit,credential,undefined,null));
    await rejected(()=>call('POST','/v1/settings',edit,credential),400,'invalid');
    await mismatch(()=>call('POST',current+'/settings',edit,credential,undefined,1));
    assert.equal(writes,0);assert.equal(state.prefs.volume,25);
    formats.clock='24';
    const changed=await call('POST',current+'/settings',edit,credential);
    assert.equal(changed.body.status,'saved');
    assert.equal(changed.body.values['display.clock'],'system');
    assert.equal(changed.body.systemClock,'24');
    assert.deepEqual(changed.body.customPalette, customPalette);
    assert.equal(state.prefs.clock,'system');
    assert.equal(state.prefs.volume,30);
    assert.equal((await call('POST',current+'/settings',{expected:changed.body.values,changes:{systemClock:'12'}},credential)).status,400);
    assert.equal((await call('POST',current+'/settings',{expected:changed.body.values,changes:{customPalette:JSON.stringify(customPalette)}},credential)).status,400);
    assert.equal(adapter.snapshot({prefs:{clock:'12'}},formats).values['display.clock'],'12');
    assert.equal(state.prefs.theme,'custom'); assert.deepEqual(state.prefs.customPalette,customPalette);
    assert.equal((await call('POST',current+'/settings',{expected:before.values,changes:{'reminders.volume':'35'}},credential)).body.status,'conflict');
    assert.equal(writes,1);
    assert.equal((await call('POST',current+'/settings',{expected:before.values,changes:{'display.size':'85'}},credential)).status,400);
    for(const path of ['/v1/approve','/v1/revoke','/v3/unknown'])await rejected(()=>call('POST',path,{},credential,undefined,1),404,'unknown');
    const duplicate='{"token":"x","token":"y"}';
    assert.equal((await raw('POST /v1/pair HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\nContent-Length: '+duplicate.length+'\r\n\r\n'+duplicate)).status,400);
    assert.equal((await raw('GET /v1/info HTTP/1.1\r\nHost: x\r\nOrigin: null\r\n\r\n')).status,400);
    await assert.rejects(call('GET','/v1/info',undefined,credential,{ca:(await identity()).cert}));
    await assert.rejects(call('GET','/v1/info',undefined,credential,{checkServerIdentity:()=>Error('Wrong pin')}),/Wrong pin/);
    pairing.revoke(grant.id);await rejected(()=>call('GET','/v1/settings',undefined,credential,undefined,null),403,'denied');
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
    console.log('PASS: LG actual pinned native TLS/1.2, approval/completion/auth/revocation, real settings patches, no connect uploads, bounded framing/deadline and listener shutdown. Local fixture, not a TV.');
  } finally { await new Promise(resolve=>listener.close(resolve)); }
})().catch(error=>{console.error(error);process.exitCode=1;});
