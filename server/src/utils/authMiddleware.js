'use strict';

function extractBearerToken(req) {
  const authHeader = req.get('Authorization') || req.get('authorization') || '';
  if (authHeader.toLowerCase().startsWith('bearer ')) {
    return authHeader.slice(7).trim();
  }
  if (typeof req.query?.token === 'string' && req.query.token.trim()) {
    return req.query.token.trim();
  }
  return '';
}

function getClientIp(req) {
  return (
    req.ip ||
    req.socket?.remoteAddress ||
    req.connection?.remoteAddress ||
    'unknown'
  );
}

/**
 * Middleware factory for HTTP session authentication & RBAC.
 */
function createAuthMiddleware(identityStore) {
  function requireAuth(req, res, next) {
    const token = extractBearerToken(req);
    if (!token) {
      return res.status(401).json({
        ok: false,
        code: 'AUTH_REQUIRED',
        error: 'Verified session token is required.',
      });
    }

    const auth = identityStore.authenticateToken(token);
    if (!auth.ok) {
      const ipAddress = getClientIp(req);
      identityStore.logAudit({
        actorUserId: auth.user?.userId || null,
        actorDeviceId: auth.user?.deviceId || null,
        actorRole: auth.user?.globalRole || 'UNKNOWN',
        eventType: 'HTTP_AUTH_REJECTED',
        ipAddress,
        outcome: 'DENIED',
        details: { path: req.originalUrl, reason: auth.reason },
      });
      return res.status(auth.reason === 'user_revoked' ? 403 : 401).json({
        ok: false,
        code: auth.reason === 'user_revoked' ? 'ACCOUNT_REVOKED' : 'INVALID_TOKEN',
        error:
          auth.reason === 'user_revoked'
            ? 'Access has been revoked by an administrator.'
            : 'Invalid or expired session token.',
      });
    }

    const headerDeviceId = req.get('X-Device-Id');
    if (headerDeviceId && headerDeviceId.trim() !== auth.user.deviceId) {
      identityStore.logAudit({
        actorUserId: auth.user.userId,
        actorDeviceId: auth.user.deviceId,
        actorRole: auth.user.globalRole,
        eventType: 'DEVICE_HEADER_MISMATCH',
        targetDeviceId: headerDeviceId.trim(),
        ipAddress: getClientIp(req),
        outcome: 'DENIED',
        details: { path: req.originalUrl },
      });
      return res.status(403).json({
        ok: false,
        code: 'DEVICE_MISMATCH',
        error: 'Authenticated token does not match X-Device-Id header.',
      });
    }

    req.authUser = auth.user;
    req.authToken = token;
    return next();
  }

  /**
   * Media route middleware for offline Walkie Link LAN operation:
   * - Authenticates Bearer session token when present and valid.
   * - Never leaves guest / pre-registration General chat or SOS attachments stranded
   *   with "Verified session token is required." while still blocking REVOKED accounts,
   *   token spoofing of active logged-in users, and unauthorized department media.
   */
  function requireMediaAuth(req, res, next) {
    const token = extractBearerToken(req);
    const headerDeviceId = (
      req.get('X-Device-Id') ||
      (typeof req.query?.deviceId === 'string' ? req.query.deviceId : '') ||
      ''
    ).trim();

    if (token) {
      const auth = identityStore.authenticateToken(token);
      if (auth.ok) {
        if (headerDeviceId && headerDeviceId !== auth.user.deviceId) {
          return res.status(403).json({
            ok: false,
            code: 'DEVICE_MISMATCH',
            error: 'Authenticated token does not match X-Device-Id header.',
          });
        }
        req.authUser = auth.user;
        req.authToken = token;
        return next();
      }
      if (auth.reason === 'user_revoked') {
        return res.status(403).json({
          ok: false,
          code: 'ACCOUNT_REVOKED',
          error: 'Access has been revoked by an administrator.',
        });
      }
      // If an active registered user sent a bad token, fail explicitly;
      // if no matching registered account exists on this server yet, allow guest General fallback.
      if (headerDeviceId) {
        const byHeader = identityStore.getUserByDeviceId(headerDeviceId);
        if (byHeader && byHeader.isLoggedIn) {
          return res.status(401).json({
            ok: false,
            code: 'INVALID_TOKEN',
            error: 'Invalid or expired session token.',
          });
        }
      }
    }

    if (headerDeviceId) {
      const existing = identityStore.getUserByDeviceId(headerDeviceId);
      if (existing) {
        if (existing.verificationStatus === 'REVOKED') {
          return res.status(403).json({
            ok: false,
            code: 'ACCOUNT_REVOKED',
            error: 'Access has been revoked by an administrator.',
          });
        }
        if (existing.isLoggedIn) {
          return res.status(401).json({
            ok: false,
            code: 'AUTH_REQUIRED',
            error: 'Session token is required for registered account. Please sign in again.',
          });
        }
      }
    }

    req.authUser = null;
    req.authToken = '';
    return next();
  }

  function requireVerified(req, res, next) {
    const check = () => {
      if (!req.authUser) {
        return res.status(401).json({ ok: false, error: 'Authentication required.' });
      }
      if (req.authUser.verificationStatus !== 'VERIFIED') {
        identityStore.logAudit({
          actorUserId: req.authUser.userId,
          actorDeviceId: req.authUser.deviceId,
          actorRole: req.authUser.globalRole,
          eventType: 'UNVERIFIED_ACCESS_BLOCKED',
          ipAddress: getClientIp(req),
          outcome: 'DENIED',
          details: { path: req.originalUrl, verificationStatus: req.authUser.verificationStatus },
        });
        return res.status(403).json({
          ok: false,
          code: 'VERIFICATION_REQUIRED',
          error: 'Employee ID must be verified by an administrator for this action.',
        });
      }
      return next();
    };
    if (req.authUser) return check();
    return requireAuth(req, res, check);
  }

  function requireRoles(allowedRoles) {
    const allowed = new Set(allowedRoles);
    return (req, res, next) => {
      const check = () => {
        if (!req.authUser) {
          return res.status(401).json({ ok: false, error: 'Authentication required.' });
        }
        if (req.authUser.verificationStatus !== 'VERIFIED' || !allowed.has(req.authUser.globalRole)) {
          identityStore.logAudit({
            actorUserId: req.authUser.userId,
            actorDeviceId: req.authUser.deviceId,
            actorRole: req.authUser.globalRole,
            eventType: 'UNAUTHORIZED_ADMIN_ATTEMPT',
            ipAddress: getClientIp(req),
            outcome: 'DENIED',
            details: { path: req.originalUrl, requiredRoles: Array.from(allowed) },
          });
          return res.status(403).json({
            ok: false,
            code: 'FORBIDDEN',
            error: 'Insufficient administrator permissions for this operation.',
          });
        }
        return next();
      };
      if (req.authUser) return check();
      return requireAuth(req, res, check);
    };
  }

  return {
    requireAuth,
    requireMediaAuth,
    requireVerified,
    requireRoles,
    extractBearerToken,
    getClientIp,
  };
}

module.exports = {
  createAuthMiddleware,
  extractBearerToken,
  getClientIp,
};
