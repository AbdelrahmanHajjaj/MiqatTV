const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const config = require('./protocol/lan.json');
const qr = require('./qr');
const vectors = fs.readFileSync(path.join(__dirname, 'android-shared/src/test/resources/qr-vectors.tsv'), 'utf8').trim().split(/\r?\n/);

for (const line of vectors) {
  const [url, pin, token, legacy, current] = line.split('\t');
  const value = {type: 'miqat-tv-pair', version: config.qrVersion, protocolVersion: config.version, url, pin, token};
  assert.equal(qr.encode(value), current);
  assert.deepEqual(qr.decode(current), value);
  assert.deepEqual(qr.decode(legacy), {...value, version: 3, protocolVersion: 1});
  assert.throws(() => qr.encode(qr.decode(legacy)));
}
for (let i = 0; i < 256; i++) {
  const value = {
    type: 'miqat-tv-pair', version: config.qrVersion, protocolVersion: 2 + (i % 254),
    url: 'https://192.168.50.' + i + ':45761', pin: crypto.randomBytes(32).toString('hex'), token: crypto.randomBytes(32).toString('base64url')
  };
  const text = qr.encode(value);
  assert.equal(text.length, 113);
  assert(text.startsWith('MIQ4:1R0'));
  assert.deepEqual(qr.decode(text), value);
}
const [, , , legacy, current] = vectors[0].split('\t');
const sample = qr.decode(current);
for (const text of [legacy, current]) {
  for (let i = 0; i < text.length; i++) assert.throws(() => qr.decode(text.slice(0, i)));
  for (const invalid of [text.slice(0, 11) + '000000' + text.slice(17), text + '0', text.toLowerCase(),
    'ITV3:' + text.slice(5), 'ITV2:' + text.slice(5), text.slice(0, 5) + 'GGW' + text.slice(8),
    text.slice(0, -1) + '_']) assert.throws(() => qr.decode(invalid));
}
assert.throws(() => qr.decode(legacy.slice(0, -2) + '::'));
assert.throws(() => qr.decode(current.slice(0, 5) + 'FL0' + current.slice(8)));
assert.throws(() => qr.decode(current.slice(0, -3) + ':::'));
const base45 = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:';
for (const protocolVersion of [0, 1]) {
  const tail = Buffer.from(sample.token, 'base64url').at(-1) * 256 + protocolVersion;
  const group = base45[tail % 45] + base45[Math.floor(tail / 45) % 45] + base45[Math.floor(tail / 2025)];
  assert.throws(() => qr.decode(current.slice(0, -3) + group));
}
for (const url of ['https://192.168.1.1:0', 'https://256.1.1.1:45761', 'https://01.1.1.1:45761', 'https://1.1.1.1:045761',
  'https://host:45761', 'http://1.1.1.1:45761', 'https://1.1.1.1:45761/path', 'https://1.1.1.1:65536'])
  assert.throws(() => qr.encode({...sample, url}));
for (const change of [{type: 'islamic-tv-pair'}, {version: 2}, {version: 3}, {certificate: 'x'},
  {pin: sample.pin.toUpperCase() + 'A'}, {token: '_'.repeat(43)}])
  assert.throws(() => qr.encode({...sample, ...change}));
for (const protocolVersion of [undefined, null, '2', NaN, 0, 1, 2.5, 256])
  assert.throws(() => qr.encode({...sample, protocolVersion}));
console.log('PASS: compact QR shared legacy and v2 vectors, full pin/token round trips, explicit protocol byte and strict rejection');
