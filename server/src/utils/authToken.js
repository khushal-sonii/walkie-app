'use strict';

const crypto = require('crypto');

const TOKEN_TTL_MS = 30 * 24 * 60 * 60 * 1000; // 30 days for offline LAN operation

function base64UrlEncode(input) {
  const buf = Buffer.isBuffer(input) ? input : Buffer.from(String(input), 'utf8');
  return buf.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}

function base64UrlDecode(str) {
  const normalized = String(str).replace(/-/g, '+').replace(/_/g, '/');
  const pad = normalized.length % 4 === 0 ? '' : '='.repeat(4 - (normalized.length % 4));
  return Buffer.from(normalized + pad, 'base64');
}

function hashSecret(secret) {
  const salt = crypto.randomBytes(16).toString('hex');
  const derived = crypto.scryptSync(String(secret), salt, 32).toString('hex');
  return `${salt}:${derived}`;
}

function verifySecret(secret, storedHash) {
  if (!secret || !storedHash || typeof storedHash !== 'string') return false;
  const parts = storedHash.split(':');
  if (parts.length !== 2) return false;
  const [salt, expectedHex] = parts;
  if (!salt || !expectedHex) return false;
  try {
    const actualBuf = crypto.scryptSync(String(secret), salt, 32);
    const expectedBuf = Buffer.from(expectedHex, 'hex');
    if (actualBuf.length !== expectedBuf.length) return false;
    return crypto.timingSafeEqual(actualBuf, expectedBuf);
  } catch {
    return false;
  }
}

function signSessionToken({ userId, deviceId, tokenVersion }, hmacSecret) {
  const now = Date.now();
  const payload = {
    sub: userId,
    did: deviceId,
    ver: Number(tokenVersion) || 1,
    iat: now,
    exp: now + TOKEN_TTL_MS,
  };
  const headerB64 = base64UrlEncode(JSON.stringify({ alg: 'HS256', typ: 'WLT' }));
  const payloadB64 = base64UrlEncode(JSON.stringify(payload));
  const signingInput = `${headerB64}.${payloadB64}`;
  const sig = crypto.createHmac('sha256', String(hmacSecret)).update(signingInput).digest();
  return `${signingInput}.${base64UrlEncode(sig)}`;
}

function verifySessionToken(token, hmacSecret) {
  if (!token || typeof token !== 'string' || !hmacSecret) {
    return { valid: false, reason: 'missing_token' };
  }
  const parts = token.trim().split('.');
  if (parts.length !== 3) {
    return { valid: false, reason: 'malformed_token' };
  }
  const [headerB64, payloadB64, sigB64] = parts;
  const signingInput = `${headerB64}.${payloadB64}`;
  const expectedSig = crypto.createHmac('sha256', String(hmacSecret)).update(signingInput).digest();
  let actualSig;
  try {
    actualSig = base64UrlDecode(sigB64);
  } catch {
    return { valid: false, reason: 'invalid_signature_encoding' };
  }
  if (actualSig.length !== expectedSig.length || !crypto.timingSafeEqual(actualSig, expectedSig)) {
    return { valid: false, reason: 'invalid_signature' };
  }
  try {
    const payload = JSON.parse(base64UrlDecode(payloadB64).toString('utf8'));
    if (!payload || !payload.sub || !payload.did) {
      return { valid: false, reason: 'missing_claims' };
    }
    if (typeof payload.exp === 'number' && Date.now() > payload.exp) {
      return { valid: false, reason: 'token_expired' };
    }
    return {
      valid: true,
      payload: {
        userId: String(payload.sub),
        deviceId: String(payload.did),
        tokenVersion: Number(payload.ver) || 1,
        iat: Number(payload.iat) || 0,
        exp: Number(payload.exp) || 0,
      },
    };
  } catch {
    return { valid: false, reason: 'invalid_payload' };
  }
}

function generateSetupSecret() {
  const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  const bytes = crypto.randomBytes(8);
  let raw = '';
  for (let i = 0; i < 8; i += 1) {
    raw += alphabet[bytes[i] % alphabet.length];
  }
  return `${raw.slice(0, 4)}-${raw.slice(4, 8)}`;
}

module.exports = {
  hashSecret,
  verifySecret,
  signSessionToken,
  verifySessionToken,
  generateSetupSecret,
};
