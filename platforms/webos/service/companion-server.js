'use strict';
var tls = require('tls'), crypto = require('crypto');
var wire = require('./companion-wire');
var protocol = require('./Miqat-core').tv.miqat.core.CompanionProtocol;
function options() {
  if (typeof tls.createSecureContext === 'function') {
    if (!tls.TLSSocket || typeof tls.TLSSocket.prototype.disableRenegotiation !== 'function') { throw new Error('Unsupported TLS'); }
    return {minVersion: 'TLSv1.2', ciphers: 'ECDHE-RSA-AES128-GCM-SHA256:ECDHE-RSA-AES256-GCM-SHA384',
      secureOptions: crypto.constants.SSL_OP_NO_RENEGOTIATION || 0};
  }
  var constants = require('constants');
  if (!constants.SSL_OP_NO_SSLv2 || !constants.SSL_OP_NO_SSLv3 || !constants.SSL_OP_NO_TLSv1 || !constants.SSL_OP_NO_TLSv1_1 ||
      tls.getCiphers().indexOf('aes128-gcm-sha256') < 0) { throw new Error('Unsupported legacy TLS'); }
  return {secureProtocol: 'SSLv23_method', ciphers: 'AES128-GCM-SHA256',
    secureOptions: constants.SSL_OP_NO_SSLv2 | constants.SSL_OP_NO_SSLv3 | constants.SSL_OP_NO_TLSv1 | constants.SSL_OP_NO_TLSv1_1};
}
function supported() {
  try {
    var selected = options();
    if (typeof tls.createSecureContext === 'function') { tls.createSecureContext(selected); }
    else { crypto.createCredentials(selected); }
    if (crypto.randomBytes(32).length !== 32) { return false; }
    return true;
  } catch (error) { console.error('Companion TLS unavailable', error && error.message); return false; }
}
function privateAddress(address, loopback) {
  if (typeof address !== 'string' || !/^(0|[1-9][0-9]{0,2})(\.(0|[1-9][0-9]{0,2})){3}$/.test(address)) { return false; }
  var parts = address.split('.').map(Number);
  return !parts.some(function (n) { return n > 255; }) && (parts[0] === 10 || parts[0] === 172 && parts[1] >= 16 && parts[1] <= 31 ||
    parts[0] === 192 && parts[1] === 168 || loopback === true && parts[0] === 127);
}
function listen(identity, pairing, settings, changed, host, config, ready, loopback) {
  if (!supported() || !privateAddress(host, loopback)) { throw new Error('Unsupported secure LAN'); }
  var sockets = [], closed = false, reported = false;
  function report(error) { if (!reported) { reported = true; ready(error, api); } }
  var selected = options(); selected.key = identity.key; selected.cert = identity.cert;
  selected.honorCipherOrder = true; selected.handshakeTimeout = config.timeoutMillis;
  if (typeof tls.createSecureContext !== 'function') { tls.CLIENT_RENEG_LIMIT = 0; }
  var server = tls.createServer(selected, function (socket) {
    if (closed || !privateAddress(socket.remoteAddress, loopback)) { socket.destroy(); return; }
    if (typeof socket.disableRenegotiation === 'function') { socket.disableRenegotiation(); }
    var input = wire.buffer(''), done = false;
    function respond(status, body) {
      if (done || socket.destroyed) { return; } done = true;
      var text;
      try { text = JSON.stringify(body); } catch (error) { console.error('Companion response encoding failed', error && error.message); status = 500; text = '{"error":"unavailable"}'; }
      if (typeof text !== 'string' || Buffer.byteLength(text) > config.maxResponseBytes) { status = 500; text = '{"error":"unavailable"}'; }
      socket.end('HTTP/1.1 ' + status + ' Response\r\nContent-Type: application/json\r\nContent-Length: ' + Buffer.byteLength(text) +
        '\r\nConnection: close\r\nCache-Control: no-store\r\n' +
        (status === 409 || status === 403 || status === 200 ? protocol.HEADER + ': ' + config.version + '\r\n' : '') + '\r\n' + text);
    }
    function result(error, value) { respond(error ? 500 : 200, error ? {error: 'unavailable'} : value); }
    function authorized(verify) {
      try { verify(); return true; }
      catch (error) { console.error('Companion request denied', error && error.message); respond(403, {error: 'denied'}); return false; }
    }
    function versionAccepted(request) {
      var declared = request.headers[protocol.HEADER.toLowerCase()];
      var peer = protocol.requestVersion(request.version, declared === undefined ? null : declared, request.method === 'GET');
      if (!peer) { respond(400, {error: 'invalid'}); return false; }
      if (peer === config.version) { return true; }
      settings.protocolMismatch(protocol.updateMessage(config.version, peer, false));
      if (request.method === 'GET' && request.version === protocol.LEGACY_VERSION && request.operation === 'info' &&
          protocol.supportsPairedRemote(peer, config.version)) { return true; }
      respond(409, {error: 'protocol-mismatch'});
      return false;
    }
    function route(request) {
      var post = request.method === 'POST', operation = request.operation;
      var body = post ? wire.json(request.body, config.maxBodyBytes) : Object.create(null);
      var time = process.hrtime(), now = time[0] * 1000 + time[1] / 1000000;
      if (post && operation === 'pair') {
        wire.keys(body, ['token', 'name', 'nonce']);
        var token = wire.string(body, 'token'), nonce = wire.string(body, 'nonce'), name = wire.string(body, 'name');
        if (!authorized(function () { pairing.verifyRequest(token, name, nonce, now); }) || !versionAccepted(request)) { return; }
        var pending = pairing.request(token, name, nonce, now); changed();
        respond(200, {state: 'pending', code: pending.code}); return;
      }
      if (post && operation === 'pair-status') {
        wire.keys(body, ['token', 'nonce']);
        var candidate = wire.string(body, 'token'), waiting = wire.string(body, 'nonce');
        if (!authorized(function () { pairing.verifyPoll(candidate, waiting, now); }) || !versionAccepted(request)) { return; }
        var grant = pairing.poll(candidate, waiting, now);
        respond(200, grant ? {state: 'approved', id: grant.id, secret: grant.secret} : {state: 'pending'}); return;
      }
      var authorization = request.headers.authorization || '';
      if (!/^Bearer [A-Za-z0-9_-]{43}\.[A-Za-z0-9_-]{43}$/.test(authorization)) { respond(403, {error: 'denied'}); return; }
      var id = authorization.slice(7, 50), secret = authorization.slice(51);
      if (post && operation === 'pair-complete') {
        wire.keys(body, []);
        if (!authorized(function () { pairing.verifyGrant(id, secret, now); }) || !versionAccepted(request)) { return; }
        pairing.finish(id, secret, now); changed(); respond(200, {state: 'paired'}); return;
      }
      if (!pairing.authenticate(id, secret)) { respond(403, {error: 'denied'}); return; }
      if (post && operation === 'command' && typeof settings.command === 'function') {
        wire.keys(body, ['id', 'value']);
        var command = wire.string(body, 'id'), value = wire.string(body, 'value');
        if (config.commands.indexOf(command) < 0 || value.length > 2048 || command !== 'device.inputs' && value !== '') { throw new Error('Unsupported command'); }
      } else if (post && operation === 'settings') {
        wire.keys(body, ['expected', 'changes']);
        require('./companion-settings').validatePatch(body.expected, body.changes, request.version === protocol.LEGACY_VERSION || request.version === config.version);
      } else if (post || operation !== 'info' && operation !== 'settings' && !(operation === 'remote' && typeof settings.remote === 'function')) {
        respond(404, {error: 'unknown'}); return;
      }
      if (!versionAccepted(request)) { return; }
      if (operation === 'info') { settings.info(result); }
      else if (operation === 'remote') { settings.remote(result); }
      else if (operation === 'command') { settings.command(command, value, result); }
      else if (post) { settings.apply(body.expected, body.changes, result); }
      else { settings.read(result); }
    }
    socket.on('data', function (chunk) {
      if (done) { return; }
      if (input.length + chunk.length > 8192 + config.maxBodyBytes) { respond(400, {error: 'invalid'}); return; }
      input = Buffer.concat([input, chunk]);
      try { var request = wire.request(input, config.maxBodyBytes); if (request) { socket.pause(); route(request); } }
      catch (error) { console.error('Companion request invalid', error && error.message); respond(400, {error: 'invalid'}); }
    });
    socket.on('error', function () {});
  });
  server.maxConnections = 8;
  server.on('connection', function (socket) {
    if (closed || sockets.length >= 8 || !privateAddress(socket.remoteAddress, loopback)) { socket.destroy(); return; }
    sockets.push(socket);
    // Absolute connection deadline covers handshake, slow readers/writers and asynchronous handlers.
    var timer = setTimeout(function () { socket.destroy(); }, config.timeoutMillis);
    socket.on('close', function () { clearTimeout(timer); var index = sockets.indexOf(socket); if (index >= 0) { sockets.splice(index, 1); } });
    socket.on('error', function () {});
  });
  server.on('tlsClientError', function () {});
  server.on('clientError', function () {});
  server.on('error', function (error) { report(error); });
  var api = {port: function () { return server.address() && server.address().port; }, close: function (callback) {
    if (closed) { if (callback) { callback(); } return; } closed = true; pairing.close();
    sockets.slice().forEach(function (socket) { socket.destroy(); });
    server.close(callback);
  }};
  server.listen(config.port, host, function () { report(null); });
  return api;
}
module.exports = {supported: supported, privateAddress: privateAddress, listen: listen};
