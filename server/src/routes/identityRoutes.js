'use strict';

const express = require('express');
const {
  validateIdentityRegistrationPayload,
  validateSuperAdminSetupPayload,
  validateEmployeeEnrollPayload,
  validateLoginPayload,
  validateChangePasswordPayload,
} = require('../utils/validation');
const { extractBearerToken, getClientIp } = require('../utils/authMiddleware');

/**
 * Identity, trusted first-run Super Admin setup, employee enrollment,
 * RBAC assignment, and security audit log HTTP routes.
 */
function createIdentityRoutes({ io, identityStore, channelStore, channelAccess, authMiddleware }) {
  const router = express.Router();

  function syncTargetUserSockets(targetDeviceId, userProfile, kickedReason = null) {
    if (!io || !targetDeviceId) return;
    for (const sock of io.sockets.sockets.values()) {
      if (sock.data?.deviceId === targetDeviceId) {
        sock.data.userProfile = userProfile;
        sock.data.globalRole = userProfile?.globalRole || 'WORKER';
        sock.data.verificationStatus = userProfile?.verificationStatus || 'PENDING_VERIFICATION';
        sock.data.isSupervisor =
          userProfile?.verificationStatus === 'VERIFIED' &&
          (userProfile?.globalRole === 'SUPER_ADMIN' || userProfile?.globalRole === 'DEPARTMENT_ADMIN');

        if (kickedReason || userProfile?.verificationStatus === 'REVOKED') {
          sock.emit('access:revoked', {
            reason: kickedReason || 'Your Walkie Link access was revoked by administration.',
          });
          sock.disconnect(true);
        } else {
          sock.emit('identity:sync', { profile: userProfile });
        }
      }
    }
    if (channelAccess) {
      channelAccess.broadcastChannelSync();
    }
  }

  // Public bootstrap check (NEVER leaks setup secret)
  router.get('/identity/status', (req, res) => {
    const token = extractBearerToken(req);
    let currentProfile = null;
    if (token) {
      const auth = identityStore.authenticateToken(token);
      if (auth.ok) currentProfile = auth.user;
    }
    return res.json({
      ok: true,
      setupRequired: identityStore.isSetupRequired(),
      hasSuperAdmin: identityStore.hasSuperAdmin(),
      profile: currentProfile,
      serverTime: Date.now(),
    });
  });

  // Trusted first-run Super Admin provisioning (one-time setup secret from server console)
  router.post('/identity/setup-super-admin', (req, res) => {
    const validation = validateSuperAdminSetupPayload(req.body);
    if (!validation.ok) {
      return res.status(400).json({ ok: false, error: validation.error });
    }

    const result = identityStore.redeemSuperAdminSetup({
      ...validation.data,
      ipAddress: getClientIp(req),
    });
    if (!result.ok) {
      return res.status(result.status || 403).json({ ok: false, error: result.error });
    }

    if (channelStore) {
      channelStore.recordKnownDevice(result.profile.deviceId);
      channelStore.ensureDefaultMemberships(result.profile.deviceId);
    }
    syncTargetUserSockets(result.profile.deviceId, result.profile);

    return res.status(201).json({
      ok: true,
      profile: result.profile,
      token: result.token,
      setupRequired: identityStore.isSetupRequired(),
    });
  });

  // Worker / device identity registration (never allows client-asserted Admin role)
  router.post('/identity/register', (req, res) => {
    const validation = validateIdentityRegistrationPayload(req.body);
    if (!validation.ok) {
      return res.status(400).json({ ok: false, error: validation.error });
    }

    const result = identityStore.registerOrAuthenticateUser({
      ...validation.data,
      ipAddress: getClientIp(req),
    });
    if (!result.ok) {
      return res.status(result.status || 400).json({ ok: false, error: result.error });
    }

    if (channelStore) {
      channelStore.recordKnownDevice(result.profile.deviceId);
      channelStore.ensureDefaultMemberships(result.profile.deviceId);
    }
    syncTargetUserSockets(result.profile.deviceId, result.profile);

    return res.status(200).json({
      ok: true,
      profile: result.profile,
      token: result.token,
      setupRequired: identityStore.isSetupRequired(),
    });
  });

  router.get('/identity/me', authMiddleware.requireAuth, (req, res) => {
    return res.json({
      ok: true,
      profile: req.authUser,
      setupRequired: identityStore.isSetupRequired(),
    });
  });

  // Login an existing registered account onto current device without losing memberships/permissions
  router.post('/identity/login', (req, res) => {
    const validation = validateLoginPayload(req.body);
    if (!validation.ok) {
      return res.status(400).json({ ok: false, error: validation.error });
    }

    const result = identityStore.loginUser({
      ...validation.data,
      ipAddress: getClientIp(req),
    });
    if (!result.ok) {
      return res.status(result.status || 401).json({ ok: false, error: result.error });
    }

    if (channelStore) {
      channelStore.recordKnownDevice(result.profile.deviceId);
      channelStore.ensureDefaultMemberships(result.profile.deviceId);
    }

    if (result.previousDeviceId && result.previousDeviceId !== result.profile.deviceId) {
      syncTargetUserSockets(
        result.previousDeviceId,
        null,
        'Signed in on another device or switched accounts.'
      );
    }
    syncTargetUserSockets(result.profile.deviceId, result.profile);

    return res.json({
      ok: true,
      profile: result.profile,
      token: result.token,
      setupRequired: identityStore.isSetupRequired(),
    });
  });

  // Logout authenticated session cleanly (keeps account + server history + memberships intact)
  router.post('/identity/logout', authMiddleware.requireAuth, (req, res) => {
    const oldDeviceId = req.authUser.deviceId;
    const result = identityStore.logoutUser({
      actorUser: req.authUser,
      ipAddress: getClientIp(req),
    });
    if (!result.ok) {
      return res.status(result.status || 400).json({ ok: false, error: result.error });
    }

    if (io && oldDeviceId) {
      for (const sock of io.sockets.sockets.values()) {
        if (sock.data?.deviceId === oldDeviceId) {
          sock.data.authenticated = false;
          sock.data.userProfile = null;
          sock.data.globalRole = 'WORKER';
          sock.data.verificationStatus = 'UNREGISTERED';
          sock.data.isSupervisor = false;
          sock.disconnect(true);
        }
      }
    }
    if (channelAccess) {
      channelAccess.broadcastChannelSync();
    }

    return res.json({ ok: true });
  });

  // Change password for authenticated account
  router.post('/identity/change-password', authMiddleware.requireAuth, (req, res) => {
    const validation = validateChangePasswordPayload(req.body);
    if (!validation.ok) {
      return res.status(400).json({ ok: false, error: validation.error });
    }

    const result = identityStore.changePassword({
      actorUser: req.authUser,
      ...validation.data,
      ipAddress: getClientIp(req),
    });
    if (!result.ok) {
      return res.status(result.status || 400).json({ ok: false, error: result.error });
    }

    syncTargetUserSockets(result.profile.deviceId, result.profile);

    return res.json({
      ok: true,
      profile: result.profile,
      token: result.token,
    });
  });

  // -------------------------------------------------------------------------
  // Super Admin & Department Admin Directory / Enrollment / RBAC Endpoints
  // -------------------------------------------------------------------------

  router.get(
    '/admin/directory',
    authMiddleware.requireRoles(['SUPER_ADMIN', 'DEPARTMENT_ADMIN']),
    (req, res) => {
      const users = identityStore.listUsers();
      const employees = identityStore.listEnrolledEmployees();
      const auditLogs =
        req.authUser.globalRole === 'SUPER_ADMIN' ? identityStore.listAuditLogs(80) : [];

      return res.json({
        ok: true,
        users,
        employees,
        auditLogs,
        serverTime: Date.now(),
      });
    }
  );

  router.post(
    '/admin/employees',
    authMiddleware.requireRoles(['SUPER_ADMIN']),
    (req, res) => {
      const validation = validateEmployeeEnrollPayload(req.body);
      if (!validation.ok) {
        return res.status(400).json({ ok: false, error: validation.error });
      }

      const result = identityStore.enrollEmployee({
        actorUser: req.authUser,
        ...validation.data,
        ipAddress: getClientIp(req),
      });
      if (!result.ok) {
        return res.status(result.status || 400).json({ ok: false, error: result.error });
      }

      if (result.verifiedUser) {
        syncTargetUserSockets(result.verifiedUser.deviceId, result.verifiedUser);
      }

      return res.status(201).json({
        ok: true,
        employee: result.employee,
        verifiedUser: result.verifiedUser,
      });
    }
  );

  router.post(
    '/admin/verify-user',
    authMiddleware.requireRoles(['SUPER_ADMIN']),
    (req, res) => {
      const targetDeviceId =
        typeof req.body?.targetDeviceId === 'string' ? req.body.targetDeviceId.trim() : '';
      const approve = Boolean(req.body?.approve);
      if (!targetDeviceId) {
        return res.status(400).json({ ok: false, error: 'targetDeviceId is required.' });
      }

      const result = identityStore.verifyUser({
        actorUser: req.authUser,
        targetDeviceId,
        approve,
        ipAddress: getClientIp(req),
      });
      if (!result.ok) {
        return res.status(result.status || 400).json({ ok: false, error: result.error });
      }

      syncTargetUserSockets(
        targetDeviceId,
        result.user,
        approve ? null : 'Your employee verification request was rejected by administration.'
      );

      return res.json({ ok: true, user: result.user });
    }
  );

  router.post(
    '/admin/assign-dept-admin',
    authMiddleware.requireRoles(['SUPER_ADMIN']),
    (req, res) => {
      const channelId = typeof req.body?.channelId === 'string' ? req.body.channelId.trim() : '';
      const targetDeviceId =
        typeof req.body?.targetDeviceId === 'string' ? req.body.targetDeviceId.trim() : '';
      const assign = req.body?.assign !== false;
      const transfer = Boolean(req.body?.transfer);

      if (!channelId || !targetDeviceId) {
        return res.status(400).json({
          ok: false,
          error: 'channelId and targetDeviceId are required.',
        });
      }

      const targetUser = identityStore.getUserByDeviceId(targetDeviceId);
      if (!targetUser) {
        return res.status(404).json({ ok: false, error: 'Target user not found.' });
      }
      if (targetUser.verificationStatus !== 'VERIFIED') {
        return res.status(400).json({
          ok: false,
          error: 'User must be verified before being assigned as Department Admin.',
        });
      }

      const action = transfer ? 'transfer_admin' : 'set_role';
      const channelRole = assign || transfer ? 'MANAGER' : 'MEMBER';

      const chRes = channelStore.manageMember({
        channelId,
        actorDeviceId: req.authUser.deviceId,
        actorGlobalRole: req.authUser.globalRole,
        action,
        targetDeviceId,
        role: channelRole,
        targetVerificationStatus: targetUser.verificationStatus,
        targetGlobalRole: targetUser.globalRole,
      });
      if (!chRes.ok) {
        return res.status(400).json({ ok: false, error: chRes.error });
      }

      // Sync global_role ('DEPARTMENT_ADMIN' vs 'WORKER') cleanly while keeping SUPER_ADMIN intact
      let updatedUser = targetUser;
      if (targetUser.globalRole !== 'SUPER_ADMIN') {
        const stillManagesAnyChannel = channelStore.hasAnyChannelAdminRole(targetDeviceId);
        const nextGlobalRole = stillManagesAnyChannel ? 'DEPARTMENT_ADMIN' : 'WORKER';
        if (nextGlobalRole !== targetUser.globalRole) {
          const roleRes = identityStore.assignGlobalRole({
            actorUser: req.authUser,
            targetDeviceId,
            globalRole: nextGlobalRole,
            ipAddress: getClientIp(req),
          });
          if (roleRes.ok) {
            updatedUser = roleRes.user;
          }
        }
      }

      identityStore.logAudit({
        actorUserId: req.authUser.userId,
        actorDeviceId: req.authUser.deviceId,
        actorRole: req.authUser.globalRole,
        eventType: transfer
          ? 'DEPT_ADMIN_TRANSFERRED'
          : assign
            ? 'DEPT_ADMIN_ASSIGNED'
            : 'DEPT_ADMIN_REVOKED',
        targetDeviceId,
        channelId,
        ipAddress: getClientIp(req),
        outcome: 'SUCCESS',
        details: { targetEmployeeId: targetUser.employeeId, channelName: chRes.channel.channelName },
      });

      syncTargetUserSockets(targetDeviceId, updatedUser);
      if (channelAccess) {
        channelAccess.emitToDevice(targetDeviceId, 'channel:join_decision', {
          channelId,
          channelName: chRes.channel.channelName,
          approved: true,
          message: transfer
            ? `Department Admin permissions transferred to you for #${chRes.channel.channelName}.`
            : assign
              ? `You were assigned Department Admin for #${chRes.channel.channelName}.`
              : `Your Department Admin permissions for #${chRes.channel.channelName} were revoked.`,
        });
      }

      return res.json({
        ok: true,
        user: updatedUser,
        channel: channelAccess
          ? channelAccess.enrichChannelForDevice(chRes.channel, req.authUser.deviceId)
          : chRes.channel,
      });
    }
  );

  router.post(
    '/admin/revoke-user',
    authMiddleware.requireRoles(['SUPER_ADMIN']),
    (req, res) => {
      const targetDeviceId =
        typeof req.body?.targetDeviceId === 'string' ? req.body.targetDeviceId.trim() : '';
      const revoke = req.body?.revoke !== false;
      if (!targetDeviceId) {
        return res.status(400).json({ ok: false, error: 'targetDeviceId is required.' });
      }

      const result = identityStore.revokeUser({
        actorUser: req.authUser,
        targetDeviceId,
        revoke,
        ipAddress: getClientIp(req),
      });
      if (!result.ok) {
        return res.status(result.status || 400).json({ ok: false, error: result.error });
      }

      syncTargetUserSockets(
        targetDeviceId,
        result.user,
        revoke ? 'Your Walkie Link access was revoked by the Super Admin.' : null
      );

      return res.json({ ok: true, user: result.user });
    }
  );

  router.post(
    '/admin/all-call-permission',
    authMiddleware.requireRoles(['SUPER_ADMIN']),
    (req, res) => {
      const targetDeviceId =
        typeof req.body?.targetDeviceId === 'string' ? req.body.targetDeviceId.trim() : '';
      const enabled = Boolean(req.body?.enabled);
      if (!targetDeviceId) {
        return res.status(400).json({ ok: false, error: 'targetDeviceId is required.' });
      }

      const result = identityStore.setAllCallPermission({
        actorUser: req.authUser,
        targetDeviceId,
        enabled,
        ipAddress: getClientIp(req),
      });
      if (!result.ok) {
        return res.status(result.status || 400).json({ ok: false, error: result.error });
      }

      syncTargetUserSockets(targetDeviceId, result.user);
      if (channelAccess) {
        channelAccess.emitToDevice(targetDeviceId, 'channel:join_decision', {
          channelId: '__all_call__',
          channelName: 'All-Call Broadcast',
          approved: enabled,
          decidedByName: req.authUser.fullName,
          message: enabled
            ? `You were authorized as Emergency Admin for Plant-Wide All-Call by ${req.authUser.fullName}.`
            : `Your Plant-Wide All-Call permission was revoked by ${req.authUser.fullName}.`,
        });
      }

      return res.json({ ok: true, user: result.user });
    }
  );

  router.get(
    '/admin/audit-logs',
    authMiddleware.requireRoles(['SUPER_ADMIN']),
    (req, res) => {
      const limit = Number(req.query.limit) || 100;
      return res.json({
        ok: true,
        auditLogs: identityStore.listAuditLogs(limit),
      });
    }
  );

  return router;
}

module.exports = {
  createIdentityRoutes,
};
