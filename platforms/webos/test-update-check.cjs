const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const {EventEmitter} = require('node:events');
const {X509Certificate} = require('node:crypto');
const tls = require('node:constants');
const portable = require('./build/service/Miqat-core');
const service = path.join(__dirname, 'build/service');
const source = fs.readFileSync(path.join(service, 'update-check.js'), 'utf8');
const ca = fs.readFileSync(path.join(service, 'trust/isrg-root-x1.pem'));
const root = new X509Certificate(ca);
assert.equal(root.fingerprint256.replace(/:/g, ''), '96BCEC06264976F37460779ACF28C5A7CFE8A3C0AAE11A8FFCEE05C0BDDF08C6');
assert.ok(root.ca && root.subject === root.issuer && root.verify(root.publicKey), 'bundle the verified public root');
const metadata = {tag: 'v0.7.9', lgAsset: 'tv.miqat.webos_0.7.9_all.ipk'};

function start(installed = '0.7.8', protocols = tls) {
  const req = new EventEmitter();
  const requests = [], results = [];
  let deliver, timeout, aborted = false;
  req.abort = () => { aborted = true; req.emit('error', new Error('aborted')); };
  const mod = {exports: {}};
  vm.runInNewContext(source, {module: mod, Buffer, __dirname: service, console: {error() {}},
    setTimeout: (fn, ms) => { assert.equal(ms, 5000); timeout = fn; return 1; }, clearTimeout: () => { timeout = null; },
    require: name => {
      if (name === 'fs') return fs;
      if (name === './data.json') return {appVersion: installed};
      if (name === './Miqat-core') return portable;
      if (name === 'constants') return protocols;
      if (name === 'https') return {get(options, callback) { requests.push(options); deliver = callback; return req; }};
      assert.fail(name);
    }});
  mod.exports((error, result) => results.push({error, result}));
  function response({body = JSON.stringify(metadata), status = 200, headers = {}, complete = true} = {}) {
    const res = new EventEmitter();
    res.statusCode = status;
    res.headers = {'content-type': 'application/json; charset=utf-8', ...headers};
    res.resume = () => {};
    deliver(res);
    for (const part of Array.isArray(body) ? body : [body]) res.emit('data', Buffer.from(part));
    if (complete) res.emit('end');
    res.emit('close');
  }
  return {req, requests, response, results, timeout: () => timeout(), get aborted() { return aborted; }, pending: () => timeout !== null};
}

for (const [installed, available] of [['0.7.8', true], ['0.7.9', false], ['0.7.10', false], ['0.7.9.0', false]]) {
  const test = start(installed);
  const [options] = test.requests;
  assert.equal(options.hostname, 'abdelrahmanhajjaj.github.io');
  assert.equal(options.path, '/MiqatTV/updates.json');
  assert.equal(options.port, 443);
  assert.equal(options.secureOptions, tls.SSL_OP_NO_SSLv2 | tls.SSL_OP_NO_SSLv3 | tls.SSL_OP_NO_TLSv1 | tls.SSL_OP_NO_TLSv1_1);
  assert.equal(options.rejectUnauthorized, true);
  assert.equal(options.ca.length, 1);
  assert.deepEqual(options.ca[0], ca);
  const body = JSON.stringify(metadata).padEnd(4096, ' ');
  test.response({body: [body.slice(0, 2048), body.slice(2048)]});
  assert.equal(test.results.length, 1);
  assert.equal(test.results[0].error, null);
  assert.equal(test.results[0].result.available, available);
  assert.equal(test.results[0].result.version, '0.7.9');
  assert.equal(test.aborted, false);
  assert.equal(test.pending(), false);
}
for (const response of [
  {status: 302, headers: {location: 'https://other.invalid/updates.json'}},
  {status: 307, headers: {location: '/MiqatTV/redirect'}}, {status: 503},
  {headers: {'content-type': 'text/html'}}, {headers: {'content-encoding': 'gzip'}}, {complete: false},
  {body: [JSON.stringify(metadata).padEnd(4096, ' '), ' ']}, {body: 'invalid JSON'}, {body: 'null'},
  {body: JSON.stringify({...metadata, lgAsset: 'tv.miqat.webos_0.7.10_all.ipk'})},
  {body: JSON.stringify({...metadata, lgAsset: 'https://outside.invalid/' + metadata.lgAsset})},
  {body: JSON.stringify({...metadata, tag: 'v0.7.9-staging.1'})},
]) {
  const test = start();
  test.response(response);
  assert.equal(test.results.length, 1);
  assert.ok(test.results[0].error);
  assert.equal(test.requests.length, 1);
  assert.equal(test.aborted, true);
  assert.equal(test.pending(), false);
}
for (const fail of [test => test.timeout(), test => test.req.emit('error', new Error('CERT_HAS_EXPIRED'))]) {
  const test = start();
  fail(test);
  test.response();
  assert.equal(test.results.length, 1);
  assert.ok(test.results[0].error);
  assert.equal(test.requests.length, 1);
  assert.equal(test.aborted, true);
}
const invalidLocal = start('invalid');
invalidLocal.response();
assert.ok(invalidLocal.results[0].error);
const unsafeRuntime = start('0.7.8', {...tls, SSL_OP_NO_TLSv1_1: undefined});
assert.ok(unsafeRuntime.results[0].error);
assert.equal(unsafeRuntime.requests.length, 0);
console.log('PASS: explicit LG update metadata uses one authenticated TLS request, bounded input, matched stable LG assets and numeric versions.');
