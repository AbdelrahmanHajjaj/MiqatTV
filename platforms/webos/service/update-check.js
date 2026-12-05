'use strict';
var https = require('https');
var tls = require('constants');
var updateCa = require('fs').readFileSync(__dirname + '/trust/isrg-root-x1.pem');
var versions = require('./Miqat-core').tv.miqat.core.WebOsRelease;
var installedVersion = require('./data.json').appVersion;

module.exports = function (callback) {
  // Node 0.10 uses secureOptions to require TLS 1.2 or newer.
  if (typeof tls.SSL_OP_NO_SSLv2 !== 'number' || !tls.SSL_OP_NO_SSLv3 || !tls.SSL_OP_NO_TLSv1 || !tls.SSL_OP_NO_TLSv1_1) {
    callback(new Error('TLS 1.2 protocol controls are unavailable')); return;
  }
  var finished = false, req;
  var timer = setTimeout(function () { finish(new Error('Update metadata request timed out')); }, 5000);
  function finish(error, result) {
    if (finished) { return; }
    finished = true; clearTimeout(timer);
    if (error && req) { req.abort(); }
    callback(error, result);
  }
  try {
    req = https.get({hostname: 'abdelrahmanhajjaj.github.io', port: 443, path: '/MiqatTV/updates.json',
      agent: false, rejectUnauthorized: true, ca: [updateCa],
      secureOptions: tls.SSL_OP_NO_SSLv2 | tls.SSL_OP_NO_SSLv3 | tls.SSL_OP_NO_TLSv1 | tls.SSL_OP_NO_TLSv1_1,
      headers: {Accept: 'application/json', 'Accept-Encoding': 'identity', 'Cache-Control': 'no-cache'}}, function (res) {
      res.on('error', function (error) { finish(error); });
      res.on('close', function () { finish(new Error('Incomplete update metadata response')); });
      if (finished) { res.resume(); return; }
      if (res.statusCode !== 200 || !/^application\/json(?:;|$)/i.test(res.headers['content-type'] || '') ||
          (res.headers['content-encoding'] || 'identity') !== 'identity') {
        finish(new Error('Unexpected update metadata response (' + res.statusCode + ')')); return;
      }
      var chunks = [], bytes = 0;
      res.on('data', function (chunk) {
        if (finished) { return; }
        bytes += chunk.length;
        if (bytes > 4096) { finish(new Error('Update metadata response exceeds 4096 bytes')); return; }
        chunks.push(chunk);
      });
      res.on('end', function () {
        if (finished) { return; }
        var body;
        try { body = JSON.parse(Buffer.concat(chunks).toString('utf8')); }
        catch (error) { console.error('Could not decode update metadata', error && error.message); finish(new Error('Invalid update metadata JSON')); return; }
        var version = body && typeof body.tag === 'string' && typeof body.lgAsset === 'string' &&
          versions.stableVersion(body.tag, body.lgAsset);
        var order = version ? versions.compareVersions(version, installedVersion) : null;
        if (order === null) { finish(new Error('Invalid LG release or installed package version')); return; }
        finish(null, {available: order > 0, version: version});
      });
    });
    req.on('error', function (error) { finish(error); });
  } catch (error) { console.error('Could not start update metadata request', error && error.message); finish(error); }
};
