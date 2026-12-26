'use strict';

const {
  validateChatSendPayload,
  validatePttControlPayload,
  validateSdpSignalingPayload,
  validateIceCandidatePayload,
  validateChannelCreatePayload,
  validateChannelUpdatePayload,
  validateChannelMembersPayload,
} = require('../utils/validation');
const { registerSosSocketHandlers } = require('./sosHandler');

const MAX_FLOOR_HOLD_MS = 120000;
const ALL_CALL_CHANNEL_ID = '__all_call__';
const PRIVATE_CHANNEL_PREFIX = 'priv:';

function isPrivateChannelId(channelId) {
  return typeof channelId === 'string' && channelId.startsWith(PRIVATE_CHANNEL_PREFIX);
}

function buildPrivateChannelId(devA, devB) {
  const sorted = [String(devA || '').trim(), String(devB || '').trim()].sort();
  return `${PRIVATE_CHANNEL_PREFIX}${sorted[0]}__${sorted[1]}`;
}

/**
 * Registers Socket.IO handlers for Phase 1-5 & All-Call & Private PTT:
 * - Phase 1/5 channel-scoped text chat + SQLite persistence
 * - Phase 3/5 channel-isolated group WebRTC PTT floor control + signaling
 * - Plant-wide prioritized All-Call live voice broadcast
 * - Private 1-to-1 person-to-person WebRTC PTT with strict peer isolation
 * - Phase 4/5 factory-wide & department-scoped SOS alerts
 * - Phase 5 group channels, memberships, roles, join/leave, and sync
 */
function registerChatHandlers(io, dedupCache, deps) {
  const {
    sosStore,
    photoStore,
    channelStore,
    messageStore,
    channelAccess,
    channelLocks,
    identityStore = null,
  } = deps;
  let messageSequence = 0;
  let allCallLock = null;
  const privateLocks = new Map();

  function findActiveSocketByDeviceId(targetDeviceId) {
    if (!targetDeviceId) return null;
    for (const sock of io.sockets.sockets.values()) {
      if (sock.data?.deviceId === targetDeviceId && sock.connected) {
        return sock;
      }
    }
    return null;
  }

  function findBusyPrivateLockForDevice(devId, excludePrivId = null) {
    for (const [key, lock] of privateLocks.entries()) {
      if (excludePrivId && key === excludePrivId) continue;
      if (lock.speakerDeviceId === devId || lock.targetDeviceId === devId) {
        return lock;
      }
    }
    return null;
  }

  function findActiveDeptLockSpeakingBy(devId) {
    for (const lock of channelLocks.values()) {
      if (lock.speakerDeviceId === devId) {
        return lock;
      }
    }
    return null;
  }

  function releasePrivateFloor(privId, reason = 'released') {
    const existing = privateLocks.get(privId);
    if (!existing) return false;

    if (existing.watchdogTimer) clearTimeout(existing.watchdogTimer);
    privateLocks.delete(privId);

    console.log(
      `[PRIVATE PTT RELEASE] room=${privId} speaker=${existing.speakerDeviceId} target=${existing.targetDeviceId} reason=${reason}`
    );
    recordAudit({
      actorUserId: existing.speakerUserId || null,
      actorDeviceId: existing.speakerDeviceId,
      actorRole: existing.speakerRole || null,
      eventType: 'PRIVATE_PTT_ENDED',
      targetDeviceId: existing.targetDeviceId,
      channelId: privId,
      ipAddress: existing.ipAddress || '',
      outcome: 'SUCCESS',
      details: { reason, durationMs: Date.now() - existing.acquiredAt },
    });

    const idlePayload = {
      channelId: privId,
      isAllCall: false,
      isPrivate: true,
      state: 'idle',
      speakerSocketId: null,
      speakerDeviceId: null,
      speakerName: null,
      reason,
      timestamp: Date.now(),
    };
    if (io.sockets.sockets.has(existing.speakerSocketId)) {
      io.to(existing.speakerSocketId).emit('ptt:state', idlePayload);
    }
    if (io.sockets.sockets.has(existing.targetSocketId)) {
      io.to(existing.targetSocketId).emit('ptt:state', idlePayload);
    }
    return true;
  }

  function resolveUserProfile(deviceId) {
    if (!identityStore || !deviceId) return null;
    return identityStore.getUserByDeviceId(deviceId);
  }

  function recordAudit(data) {
    if (!identityStore) return;
    try {
      identityStore.logAudit(data);
    } catch {}
  }

  function canUserTransmitAllCall(user) {
    if (!user || user.verificationStatus !== 'VERIFIED') return false;
    return user.globalRole === 'SUPER_ADMIN' || Boolean(user.canAllCall);
  }

  function isSocketEligibleForAllCall(sock) {
    const devId = sock.data?.deviceId;
    if (!devId) return false;
    if (!identityStore) return true;
    const u = resolveUserProfile(devId);
    return Boolean(u && u.verificationStatus === 'VERIFIED');
  }

  function getAllCallListenerSocketIds(excludeSocketId) {
    const listeners = [];
    for (const [id, sock] of io.sockets.sockets.entries()) {
      if (id === excludeSocketId) continue;
      if (isSocketEligibleForAllCall(sock)) {
        listeners.push(id);
      }
    }
    return listeners;
  }

  function buildAllCallStatePayload() {
    if (!allCallLock) {
      return {
        channelId: ALL_CALL_CHANNEL_ID,
        isAllCall: true,
        state: 'idle',
        speakerSocketId: null,
        speakerDeviceId: null,
        speakerName: null,
        timestamp: Date.now(),
      };
    }
    return {
      channelId: ALL_CALL_CHANNEL_ID,
      isAllCall: true,
      state: 'transmitting',
      speakerSocketId: allCallLock.speakerSocketId,
      speakerDeviceId: allCallLock.speakerDeviceId,
      speakerName: allCallLock.speakerName,
      timestamp: allCallLock.acquiredAt,
    };
  }

  function emitAllCallStateToAll() {
    const payload = buildAllCallStatePayload();
    for (const sock of io.sockets.sockets.values()) {
      if (sock.data?.deviceId) {
        const u = resolveUserProfile(sock.data.deviceId);
        if (!u || u.verificationStatus !== 'REVOKED') {
          sock.emit('ptt:state', payload);
        }
      }
    }
  }

  function releaseAllCallFloor(reason) {
    if (!allCallLock) return false;
    const prev = allCallLock;
    if (prev.watchdogTimer) clearTimeout(prev.watchdogTimer);
    allCallLock = null;

    console.log(
      `[ALL-CALL RELEASE] speaker=${prev.speakerDeviceId}(${prev.speakerName}) socket=${prev.speakerSocketId} reason=${reason}`
    );
    recordAudit({
      actorUserId: prev.speakerUserId || null,
      actorDeviceId: prev.speakerDeviceId,
      actorRole: prev.speakerRole || null,
      eventType: 'ALL_CALL_ENDED',
      channelId: ALL_CALL_CHANNEL_ID,
      ipAddress: prev.ipAddress || '',
      outcome: 'SUCCESS',
      details: { reason, durationMs: Date.now() - prev.acquiredAt },
    });

    emitAllCallStateToAll();
    // Restore each listener's active department floor visibility
    for (const sock of io.sockets.sockets.values()) {
      if (sock.data?.deviceId) {
        sock.emit('ptt:state', buildFloorStatePayload(sock.data.channelId || 'general'));
      }
    }
    return true;
  }

  function broadcastStatus() {
    io.emit('system:status', {
      connectedDevices: io.engine.clientsCount,
      serverTime: Date.now(),
    });
  }

  function buildFloorStatePayload(channelId) {
    const lock = channelLocks.get(channelId);
    if (!lock) {
      return {
        channelId,
        isAllCall: false,
        state: 'idle',
        speakerSocketId: null,
        speakerDeviceId: null,
        speakerName: null,
        timestamp: Date.now(),
      };
    }
    return {
      channelId,
      isAllCall: false,
      state: 'transmitting',
      speakerSocketId: lock.speakerSocketId,
      speakerDeviceId: lock.speakerDeviceId,
      speakerName: lock.speakerName || lock.speakerDeviceId,
      timestamp: lock.acquiredAt,
    };
  }

  function emitFloorStateToChannelListeners(channelId) {
    const payload = buildFloorStatePayload(channelId);
    for (const sock of io.sockets.sockets.values()) {
      const devId = sock.data?.deviceId;
      if (!devId) continue;
      const activeCh = sock.data.channelId || 'general';
      if (activeCh === channelId && channelStore.isMember(channelId, devId)) {
        sock.emit('ptt:state', payload);
      }
    }
  }

  function releaseFloor(channelId, reason) {
    const existing = channelLocks.get(channelId);
    if (!existing) return false;

    if (existing.watchdogTimer) {
      clearTimeout(existing.watchdogTimer);
    }
    channelLocks.delete(channelId);

    console.log(
      `[PTT RELEASE] channel=${channelId} device=${existing.speakerDeviceId} socket=${existing.speakerSocketId} reason=${reason}`
    );

    emitFloorStateToChannelListeners(channelId);
    channelAccess.broadcastChannelSync();
    return true;
  }

  /**
   * Returns only connected sockets that:
   * 1) Are registered & valid members of `channelId`, AND
   * 2) Currently have `channelId` tuned as their active channel.
   * Devices tuned to another channel will NOT receive live audio.
   */
  function getActiveListenerSocketIds(excludeSocketId, channelId) {
    const listeners = [];
    for (const [id, clientSocket] of io.sockets.sockets.entries()) {
      if (id === excludeSocketId) continue;
      const clientDeviceId = clientSocket.data?.deviceId;
      if (!clientDeviceId) continue;
      const clientChannel = clientSocket.data.channelId || 'general';
      if (clientChannel === channelId && channelStore.isMember(channelId, clientDeviceId)) {
        listeners.push(id);
      }
    }
    return listeners;
  }

  function switchSocketActiveChannel(targetSocket, nextChannelId) {
    const prevChannelId = targetSocket.data.channelId || 'general';
    if (prevChannelId !== nextChannelId) {
      // If socket was speaking in the old channel, release that channel floor first
      const prevLock = channelLocks.get(prevChannelId);
      if (prevLock && prevLock.speakerSocketId === targetSocket.id) {
        releaseFloor(prevChannelId, `switched_channel:${nextChannelId}`);
      } else if (prevLock) {
        // Tell old speaker this listener tuned away so its PeerConnection is closed
        io.to(prevLock.speakerSocketId).emit('ptt:listener_left', {
          channelId: prevChannelId,
          listenerSocketId: targetSocket.id,
          listenerDeviceId: targetSocket.data.deviceId,
        });
      }
    }

    targetSocket.data.channelId = nextChannelId;
    targetSocket.emit('ptt:state', buildFloorStatePayload(nextChannelId));

    // If someone is already speaking in the newly selected channel, hook this listener in
    const newLock = channelLocks.get(nextChannelId);
    if (newLock && newLock.speakerSocketId !== targetSocket.id) {
      io.to(newLock.speakerSocketId).emit('ptt:listener_joined', {
        channelId: nextChannelId,
        listenerSocketId: targetSocket.id,
        listenerDeviceId: targetSocket.data.deviceId,
      });
    }
  }

  io.on('connection', (socket) => {
    const remoteIp = socket.handshake.address || 'unknown';
    socket.data.deviceId = null;
    socket.data.channelId = 'general';
    socket.data.remoteIp = remoteIp;
    socket.data.globalRole = 'WORKER';
    socket.data.verificationStatus = 'UNREGISTERED';
    socket.data.authenticated = false;
    socket.data.isSupervisor = false;

    console.log(
      `[CONNECT] socket=${socket.id} ip=${remoteIp} active=${io.engine.clientsCount}`
    );

    const sosHelpers = sosStore
      ? registerSosSocketHandlers(io, socket, sosStore, channelStore)
      : null;

    broadcastStatus();

    // Register verified device identity & sync channels, floor state, SOS alerts, and history
    socket.on('device:register', (payload, ack) => {
      const sendAck = typeof ack === 'function' ? ack : () => {};
      const validation = validatePttControlPayload(payload);
      if (!validation.ok) {
        sendAck({ ok: false, error: validation.error });
        return;
      }

      const { deviceId, channelId: requestedChannel } = validation.data;
      const providedToken =
        (typeof payload?.token === 'string' && payload.token.trim()) ||
        (typeof socket.handshake.auth?.token === 'string' && socket.handshake.auth.token.trim()) ||
        '';
      const providedSecret =
        (typeof payload?.deviceSecret === 'string' && payload.deviceSecret.trim()) ||
        (typeof socket.handshake.auth?.deviceSecret === 'string' &&
          socket.handshake.auth.deviceSecret.trim()) ||
        '';

      let userProfile = null;
      if (identityStore) {
        const existingUser = identityStore.getUserByDeviceId(deviceId);
        if (providedToken) {
          const tokenCheck = identityStore.authenticateToken(providedToken, deviceId);
          if (!tokenCheck.ok) {
            recordAudit({
              actorUserId: tokenCheck.user?.userId || existingUser?.userId || null,
              actorDeviceId: deviceId,
              actorRole: tokenCheck.user?.globalRole || 'UNTRUSTED',
              eventType: 'SOCKET_AUTH_FAILED',
              targetDeviceId: deviceId,
              ipAddress: remoteIp,
              outcome: 'DENIED',
              details: { reason: tokenCheck.reason },
            });
            if (tokenCheck.reason === 'user_revoked') {
              socket.emit('access:revoked', {
                reason: 'Your account access was revoked by an administrator.',
              });
            }
            sendAck({
              ok: false,
              code: tokenCheck.reason === 'user_revoked' ? 'ACCOUNT_REVOKED' : 'INVALID_TOKEN',
              error:
                tokenCheck.reason === 'user_revoked'
                  ? 'Account access has been revoked by administrator.'
                  : 'Invalid session token. Re-verify your device profile.',
            });
            return;
          }
          userProfile = tokenCheck.user;
          socket.data.authenticated = true;
        } else if (existingUser) {
          if (providedSecret) {
            const secretCheck = identityStore.authenticateDeviceSecret(deviceId, providedSecret);
            if (!secretCheck.ok) {
              recordAudit({
                actorDeviceId: deviceId,
                eventType: 'DEVICE_SPOOF_BLOCKED',
                targetDeviceId: deviceId,
                ipAddress: remoteIp,
                outcome: 'DENIED',
                details: { reason: secretCheck.reason },
              });
              sendAck({
                ok: false,
                code: 'AUTH_FAILED',
                error: 'Device authentication failed for registered unit.',
              });
              return;
            }
            userProfile = secretCheck.user;
            socket.data.authenticated = true;
          } else {
            recordAudit({
              actorDeviceId: deviceId,
              eventType: 'DEVICE_SPOOF_BLOCKED',
              targetDeviceId: deviceId,
              ipAddress: remoteIp,
              outcome: 'DENIED',
              details: { reason: 'missing_token_for_registered_device' },
            });
            sendAck({
              ok: false,
              code: 'AUTH_REQUIRED',
              error: 'Signed session token required for this registered device.',
            });
            return;
          }
        } else {
          // Brand-new unregistered phone connecting for discovery/registration prompt
          socket.data.authenticated = false;
        }

        if (userProfile) {
          identityStore.updateLastIp(deviceId, remoteIp);
          userProfile.lastIp = remoteIp;
        }
      }

      socket.data.deviceId = deviceId;
      socket.data.userProfile = userProfile;
      socket.data.globalRole = userProfile?.globalRole || 'WORKER';
      socket.data.verificationStatus = userProfile?.verificationStatus || 'UNREGISTERED';
      socket.data.isSupervisor =
        userProfile?.verificationStatus === 'VERIFIED' &&
        (userProfile.globalRole === 'SUPER_ADMIN' || userProfile.globalRole === 'DEPARTMENT_ADMIN');

      channelStore.ensureDefaultMemberships(deviceId);

      const safeChannelId =
        channelStore.getChannelById(requestedChannel)?.status === 'ACTIVE' &&
        (requestedChannel === 'general' ||
          (socket.data.verificationStatus === 'VERIFIED' &&
            channelStore.isMember(requestedChannel, deviceId)))
          ? requestedChannel
          : 'general';

      socket.data.channelId = safeChannelId;

      console.log(
        `[REGISTER] socket=${socket.id} device=${deviceId} role=${socket.data.globalRole} verified=${socket.data.verificationStatus} channel=${safeChannelId}`
      );

      if (identityStore) {
        socket.emit('identity:sync', {
          profile: userProfile,
          setupRequired: identityStore.isSetupRequired(),
        });
      }

      // Broadcast updated online/known presence to everyone + personalized channel/history sync
      channelAccess.broadcastChannelSync();

      socket.emit('ptt:state', buildFloorStatePayload(safeChannelId));
      if (sosHelpers) {
        sosHelpers.emitSyncToSocket();
      }
      if (photoStore) {
        const recentGeneralPhotos = photoStore
          .listRecentChatPhotos(50)
          .filter((p) => channelStore.isMember(p.channelId || 'general', deviceId));
        socket.emit('photo:sync', {
          photos: recentGeneralPhotos,
          serverTime: Date.now(),
        });
      }

      const lock = channelLocks.get(safeChannelId);
      if (lock && lock.speakerSocketId !== socket.id) {
        io.to(lock.speakerSocketId).emit('ptt:listener_joined', {
          channelId: safeChannelId,
          listenerSocketId: socket.id,
          listenerDeviceId: deviceId,
        });
      }

      if (allCallLock) {
        socket.emit('ptt:state', buildAllCallStatePayload());
        if (allCallLock.speakerSocketId !== socket.id && isSocketEligibleForAllCall(socket)) {
          io.to(allCallLock.speakerSocketId).emit('ptt:listener_joined', {
            channelId: ALL_CALL_CHANNEL_ID,
            isAllCall: true,
            listenerSocketId: socket.id,
            listenerDeviceId: deviceId,
          });
        }
      }

      sendAck({
        ok: true,
        socketId: socket.id,
        deviceId,
        channelId: safeChannelId,
        profile: userProfile,
        setupRequired: identityStore ? identityStore.isSetupRequired() : false,
      });
    });

    // -----------------------------------------------------------------------
    // Phase 5 + 8: Channel Management Events (RBAC enforced server-side)
    // -----------------------------------------------------------------------

    socket.on('channel:sync', (_payload, ack) => {
      const sendAck = typeof ack === 'function' ? ack : () => {};
      if (!socket.data.deviceId) {
        sendAck({ ok: false, error: 'Device not registered.' });
        return;
      }
      channelAccess.emitChannelSyncToSocket(socket);
      sendAck({ ok: true });
    });

    socket.on('channel:create', (payload, ack) => {
      const sendAck = typeof ack === 'function' ? ack : () => {};
      const validation = validateChannelCreatePayload(payload);
      if (!validation.ok) {
        sendAck({ ok: false, error: validation.error });
        return;
      }

      const { deviceId, channelName, description, channelType, initialMembers } =
        validation.data;

      if (!socket.data.deviceId || socket.data.deviceId !== deviceId) {
        sendAck({ ok: false, error: 'Device not registered on this session.' });
        return;
      }

      const actorUser = resolveUserProfile(deviceId);
      if (!actorUser || actorUser.verificationStatus !== 'VERIFIED' || actorUser.globalRole !== 'SUPER_ADMIN') {
        recordAudit({
          actorUserId: actorUser?.userId || null,
          actorDeviceId: deviceId,
          actorRole: actorUser?.globalRole || 'UNREGISTERED',
          eventType: 'UNAUTHORIZED_CHANNEL_CREATE',
          ipAddress: remoteIp,
          outcome: 'DENIED',
          details: { channelName },
        });
        sendAck({
          ok: false,
          error: 'Only a verified Super Admin can create departments or channels.',
        });
        return;
      }

      const res = channelStore.createChannel({
        channelName,
        description,
        channelType,
        createdBy: deviceId,
        actorGlobalRole: actorUser.globalRole,
      });
      if (!res.ok) {
        sendAck({ ok: false, error: res.error });
        return;
      }

      for (const memberId of initialMembers) {
        if (memberId && memberId !== deviceId) {
          const memberUser = resolveUserProfile(memberId);
          channelStore.manageMember({
            channelId: res.channel.channelId,
            actorDeviceId: deviceId,
            actorGlobalRole: actorUser.globalRole,
            action: 'add',
            targetDeviceId: memberId,
            role: 'MEMBER',
            targetVerificationStatus: memberUser?.verificationStatus || 'UNREGISTERED',
            targetGlobalRole: memberUser?.globalRole || 'WORKER',
          });
        }
      }

      const finalChannel = channelStore.getChannelById(res.channel.channelId);
      recordAudit({
        actorUserId: actorUser.userId,
        actorDeviceId: deviceId,
        actorRole: actorUser.globalRole,
        eventType: 'CHANNEL_CREATED',
        channelId: finalChannel.channelId,
        ipAddress: remoteIp,
        outcome: 'SUCCESS',
        details: { channelName: finalChannel.channelName, channelType },
      });

      console.log(
        `[CHANNEL CREATE] id=${finalChannel.channelId} name="${finalChannel.channelName}" by=${deviceId} members=${finalChannel.memberDeviceIds.length}`
      );

      switchSocketActiveChannel(socket, finalChannel.channelId);
      channelAccess.broadcastChannelSync();
      sendAck({
        ok: true,
        channel: channelAccess.enrichChannelForDevice(finalChannel, deviceId),
      });
    });

    socket.on('channel:update', (payload, ack) => {
      const sendAck = typeof ack === 'function' ? ack : () => {};
      const validation = validateChannelUpdatePayload(payload);
      if (!validation.ok) {
        sendAck({ ok: false, error: validation.error });
        return;
      }

      const { deviceId, channelId, channelName, description, status } = validation.data;
      if (!socket.data.deviceId || socket.data.deviceId !== deviceId) {
        sendAck({ ok: false, error: 'Device not registered on this session.' });
        return;
      }

      const actorUser = resolveUserProfile(deviceId);
      if (!actorUser || actorUser.verificationStatus !== 'VERIFIED') {
        recordAudit({
          actorUserId: actorUser?.userId || null,
          actorDeviceId: deviceId,
          actorRole: actorUser?.globalRole || 'UNREGISTERED',
          eventType: 'UNAUTHORIZED_CHANNEL_UPDATE',
          channelId,
          ipAddress: remoteIp,
          outcome: 'DENIED',
          details: { reason: 'unverified_user' },
        });
        sendAck({ ok: false, error: 'Verified identity required.' });
        return;
      }

      const res = channelStore.updateChannel({
        channelId,
        actorDeviceId: deviceId,
        actorGlobalRole: actorUser.globalRole,
        channelName,
        description,
        status,
      });
      if (!res.ok) {
        recordAudit({
          actorUserId: actorUser.userId,
          actorDeviceId: deviceId,
          actorRole: actorUser.globalRole,
          eventType: 'UNAUTHORIZED_CHANNEL_UPDATE',
          channelId,
          ipAddress: remoteIp,
          outcome: 'DENIED',
          details: { error: res.error },
        });
        sendAck({ ok: false, error: res.error });
        return;
      }

      recordAudit({
        actorUserId: actorUser.userId,
        actorDeviceId: deviceId,
        actorRole: actorUser.globalRole,
        eventType: status === 'ARCHIVED' ? 'CHANNEL_ARCHIVED' : 'CHANNEL_UPDATED',
        channelId,
        ipAddress: remoteIp,
        outcome: 'SUCCESS',
        details: { channelName: res.channel.channelName, status: res.channel.status },
      });

      console.log(
        `[CHANNEL UPDATE] id=${channelId} name="${res.channel.channelName}" status=${res.channel.status} by=${deviceId}`
      );

      if (res.channel.status === 'ARCHIVED') {
        releaseFloor(channelId, 'channel_archived');
        for (const clientSock of io.sockets.sockets.values()) {
          if (clientSock.data?.channelId === channelId) {
            switchSocketActiveChannel(clientSock, 'general');
          }
        }
      }

      channelAccess.broadcastChannelSync();
      sendAck({
        ok: true,
        channel: channelAccess.enrichChannelForDevice(res.channel, deviceId),
      });
    });

    socket.on('channel:join', (payload, ack) => {
      const sendAck = typeof ack === 'function' ? ack : () => {};
      const validation = validatePttControlPayload(payload);
      if (!validation.ok) {
        sendAck({ ok: false, error: validation.error });
        return;
      }

      const { deviceId, channelId } = validation.data;
      const requestOnly = Boolean(payload?.requestOnly);

      if (!socket.data.deviceId || socket.data.deviceId !== deviceId) {
        sendAck({ ok: false, error: 'Device not registered on this session.' });
        return;
      }

      const actorUser = resolveUserProfile(deviceId);
      const res = channelStore.joinChannel({
        channelId,
        deviceId,
        requestOnly,
        actorGlobalRole: actorUser?.globalRole || 'WORKER',
        verificationStatus: actorUser?.verificationStatus || 'UNREGISTERED',
      });
      if (!res.ok) {
        if (res.code === 'JOIN_REQUESTED') {
          recordAudit({
            actorUserId: actorUser?.userId || null,
            actorDeviceId: deviceId,
            actorRole: actorUser?.globalRole || 'WORKER',
            eventType: 'CHANNEL_JOIN_REQUESTED',
            channelId,
            ipAddress: remoteIp,
            outcome: 'PENDING',
            details: { employeeId: actorUser?.employeeId || null },
          });
        }
        channelAccess.broadcastChannelSync();
        sendAck({
          ok: false,
          code: res.code || 'MEMBERSHIP_REQUIRED',
          error: res.error,
        });
        return;
      }

      switchSocketActiveChannel(socket, channelId);
      console.log(
        `[CHANNEL JOIN] device=${deviceId} channel=${channelId} role=${actorUser?.globalRole || 'WORKER'}`
      );
      channelAccess.broadcastChannelSync();
      sendAck({
        ok: true,
        activeChannelId: channelId,
        channel: channelAccess.enrichChannelForDevice(res.channel, deviceId),
      });
    });

    socket.on('channel:leave', (payload, ack) => {
      const sendAck = typeof ack === 'function' ? ack : () => {};
      const validation = validatePttControlPayload(payload);
      if (!validation.ok) {
        sendAck({ ok: false, error: validation.error });
        return;
      }

      const { deviceId, channelId } = validation.data;
      if (!socket.data.deviceId || socket.data.deviceId !== deviceId) {
        sendAck({ ok: false, error: 'Device not registered on this session.' });
        return;
      }

      const res = channelStore.leaveChannel({ channelId, deviceId });
      if (!res.ok) {
        sendAck({ ok: false, error: res.error });
        return;
      }

      if (socket.data.channelId === channelId) {
        switchSocketActiveChannel(socket, 'general');
      }
      console.log(`[CHANNEL LEAVE] device=${deviceId} channel=${channelId}`);
      channelAccess.broadcastChannelSync();
      sendAck({ ok: true, activeChannelId: socket.data.channelId || 'general' });
    });

    socket.on('channel:members', (payload, ack) => {
      const sendAck = typeof ack === 'function' ? ack : () => {};
      const validation = validateChannelMembersPayload(payload);
      if (!validation.ok) {
        sendAck({ ok: false, error: validation.error });
        return;
      }

      const { deviceId, channelId, action, targetDeviceId, role } = validation.data;
      if (!socket.data.deviceId || socket.data.deviceId !== deviceId) {
        sendAck({ ok: false, error: 'Device not registered on this session.' });
        return;
      }

      const actorUser = resolveUserProfile(deviceId);
      if (!actorUser || actorUser.verificationStatus !== 'VERIFIED') {
        recordAudit({
          actorUserId: actorUser?.userId || null,
          actorDeviceId: deviceId,
          actorRole: actorUser?.globalRole || 'UNREGISTERED',
          eventType: 'UNAUTHORIZED_MEMBER_ACTION',
          targetDeviceId,
          channelId,
          ipAddress: remoteIp,
          outcome: 'DENIED',
          details: { action, reason: 'unverified_actor' },
        });
        sendAck({ ok: false, error: 'Verified administrator identity required.' });
        return;
      }

      const targetUser = resolveUserProfile(targetDeviceId);
      const res = channelStore.manageMember({
        channelId,
        actorDeviceId: deviceId,
        actorGlobalRole: actorUser.globalRole,
        action,
        targetDeviceId,
        role,
        targetVerificationStatus: targetUser?.verificationStatus || 'UNREGISTERED',
        targetGlobalRole: targetUser?.globalRole || 'WORKER',
      });
      if (!res.ok) {
        recordAudit({
          actorUserId: actorUser.userId,
          actorDeviceId: deviceId,
          actorRole: actorUser.globalRole,
          eventType: 'MEMBER_ACTION_DENIED',
          targetDeviceId,
          channelId,
          ipAddress: remoteIp,
          outcome: 'DENIED',
          details: { action, error: res.error },
        });
        sendAck({ ok: false, error: res.error });
        return;
      }

      // Sync global_role whenever Super Admin assigns/transfers/revokes channel manager status
      if ((action === 'set_role' || action === 'transfer_admin') && identityStore && targetUser) {
        if (targetUser.globalRole !== 'SUPER_ADMIN') {
          const stillManages = channelStore.hasAnyChannelAdminRole(targetDeviceId);
          const nextGlobal = stillManages ? 'DEPARTMENT_ADMIN' : 'WORKER';
          if (nextGlobal !== targetUser.globalRole) {
            const roleRes = identityStore.assignGlobalRole({
              actorUser,
              targetDeviceId,
              globalRole: nextGlobal,
              ipAddress: remoteIp,
            });
            if (roleRes.ok) {
              channelAccess.emitToDevice(targetDeviceId, 'identity:sync', {
                profile: roleRes.user,
                setupRequired: identityStore.isSetupRequired(),
              });
            }
          }
        }
      }

      recordAudit({
        actorUserId: actorUser.userId,
        actorDeviceId: deviceId,
        actorRole: actorUser.globalRole,
        eventType: `MEMBER_${action.toUpperCase()}`,
        targetDeviceId,
        channelId,
        ipAddress: remoteIp,
        outcome: 'SUCCESS',
        details: { role, targetEmployeeId: targetUser?.employeeId || null },
      });

      console.log(
        `[CHANNEL MEMBERS] channel=${channelId} action=${action} target=${targetDeviceId} by=${deviceId}`
      );

      if (action === 'approve_request' || action === 'reject_request' || action === 'add') {
        channelAccess.emitToDevice(targetDeviceId, 'channel:join_decision', {
          channelId,
          channelName: res.channel.channelName,
          approved: action !== 'reject_request',
          decidedByName: actorUser.fullName,
          message:
            action === 'reject_request'
              ? `Your request to join #${res.channel.channelName} was declined by ${actorUser.fullName}.`
              : `Your request to join #${res.channel.channelName} was approved by ${actorUser.fullName}.`,
        });
      }

      if (action === 'remove') {
        for (const clientSock of io.sockets.sockets.values()) {
          if (
            clientSock.data?.deviceId === targetDeviceId &&
            clientSock.data?.channelId === channelId
          ) {
            switchSocketActiveChannel(clientSock, 'general');
            clientSock.emit('channel:kicked', {
              channelId,
              channelName: res.channel.channelName,
              byDeviceId: deviceId,
            });
          }
        }
      }

      channelAccess.broadcastChannelSync();
      sendAck({
        ok: true,
        channel: channelAccess.enrichChannelForDevice(res.channel, deviceId),
      });
    });

    // -----------------------------------------------------------------------
    // Phase 1 + 5 + 8: Channel-Scoped Text Messaging (Persisted in SQLite)
    // -----------------------------------------------------------------------
    socket.on('chat:send', (payload, ack) => {
      const sendAck = typeof ack === 'function' ? ack : () => {};
      const validation = validateChatSendPayload(payload);

      if (!validation.ok) {
        console.warn(`[INVALID] socket=${socket.id} reason="${validation.error}"`);
        sendAck({ ok: false, error: validation.error });
        return;
      }

      const { clientMessageId, deviceId, channelId, text } = validation.data;
      if (!socket.data.deviceId || socket.data.deviceId !== deviceId) {
        sendAck({ ok: false, error: 'Device session mismatch.' });
        return;
      }

      const actorUser = resolveUserProfile(deviceId);
      if (actorUser?.verificationStatus === 'REVOKED') {
        sendAck({ ok: false, error: 'Access revoked by administrator.' });
        return;
      }

      const ch = channelStore.getChannelById(channelId);
      if (!ch || ch.status !== 'ACTIVE') {
        sendAck({ ok: false, error: `Channel "${channelId}" not found or archived.` });
        return;
      }

      if (channelId !== 'general' && actorUser?.verificationStatus !== 'VERIFIED') {
        sendAck({
          ok: false,
          error: 'Employee ID must be verified before messaging in department channels.',
        });
        return;
      }

      if (!channelStore.isMember(channelId, deviceId)) {
        sendAck({
          ok: false,
          error: `Membership required to send messages in "${ch.channelName}".`,
        });
        return;
      }

      const dedupKey = `${deviceId}:${clientMessageId}`;
      const existing = dedupCache.get(dedupKey);
      if (existing) {
        console.log(
          `[DEDUP] socket=${socket.id} device=${deviceId} clientMessageId=${clientMessageId}`
        );
        sendAck({
          ok: true,
          id: existing.id,
          timestamp: existing.timestamp,
          duplicate: true,
        });
        return;
      }

      const now = Date.now();
      messageSequence += 1;
      let message = {
        id: `srv_${now}_${messageSequence}`,
        clientMessageId,
        senderId: socket.id,
        deviceId,
        senderName: actorUser?.fullName || null,
        senderEmployeeId: actorUser?.employeeId || null,
        channelId,
        type: 'text',
        text,
        timestamp: now,
      };

      if (messageStore) {
        const persisted = messageStore.saveTextMessage(message);
        if (persisted.duplicate) {
          sendAck({
            ok: true,
            id: persisted.message.id,
            timestamp: persisted.message.timestamp,
            duplicate: true,
          });
          return;
        }
        message = persisted.message;
      }

      dedupCache.set(dedupKey, {
        id: message.id,
        timestamp: message.timestamp,
        message,
      });

      console.log(
        `[MSG] id=${message.id} channel=${channelId} device=${deviceId} chars=${text.length}`
      );

      channelAccess.emitToChannelMembers(channelId, 'chat:message', message);
      sendAck({
        ok: true,
        id: message.id,
        timestamp: message.timestamp,
      });
    });

    // -----------------------------------------------------------------------
    // Phase 3 + 5 + All-Call: Prioritized WebRTC PTT Floor Control
    // -----------------------------------------------------------------------
    socket.on('ptt:request', (payload) => {
      const validation = validatePttControlPayload(payload);
      if (!validation.ok) {
        socket.emit('ptt:denied', {
          channelId: socket.data.channelId || 'general',
          reason: 'invalid_request',
          message: validation.error,
        });
        return;
      }

      const { deviceId, channelId, targetDeviceId } = validation.data;
      if (!socket.data.deviceId || socket.data.deviceId !== deviceId) {
        socket.emit('ptt:denied', {
          channelId,
          reason: 'unauthorized',
          message: 'Device not registered on this session.',
        });
        return;
      }

      const actorUser = resolveUserProfile(deviceId);
      if (actorUser?.verificationStatus === 'REVOKED') {
        socket.emit('ptt:denied', {
          channelId,
          reason: 'revoked',
          message: 'Account access has been revoked.',
        });
        return;
      }

      // ---- GLOBAL ALL-CALL BROADCAST FLOOR ----
      if (channelId === ALL_CALL_CHANNEL_ID) {
        console.log(
          `[ALL-CALL REQUEST] requester=${deviceId} socket=${socket.id} currentAllCall=${allCallLock?.speakerDeviceId || 'none'}`
        );

        if (!canUserTransmitAllCall(actorUser)) {
          recordAudit({
            actorUserId: actorUser?.userId || null,
            actorDeviceId: deviceId,
            actorRole: actorUser?.globalRole || 'UNREGISTERED',
            eventType: 'UNAUTHORIZED_ALL_CALL_ATTEMPT',
            channelId: ALL_CALL_CHANNEL_ID,
            ipAddress: remoteIp,
            outcome: 'DENIED',
            details: { verificationStatus: actorUser?.verificationStatus || 'UNREGISTERED' },
          });
          socket.emit('ptt:denied', {
            channelId: ALL_CALL_CHANNEL_ID,
            isAllCall: true,
            reason: 'forbidden',
            message: 'All-Call permission required (Super Admin or authorized Emergency Admin).',
          });
          return;
        }

        if (allCallLock && allCallLock.speakerSocketId !== socket.id) {
          socket.emit('ptt:denied', {
            channelId: ALL_CALL_CHANNEL_ID,
            isAllCall: true,
            reason: 'channel_busy',
            speakerSocketId: allCallLock.speakerSocketId,
            speakerDeviceId: allCallLock.speakerDeviceId,
            speakerName: allCallLock.speakerName,
            message: `${allCallLock.speakerName || allCallLock.speakerDeviceId} is already broadcasting All-Call.`,
          });
          return;
        }

        if (allCallLock && allCallLock.speakerSocketId === socket.id) {
          socket.emit('ptt:granted', {
            channelId: ALL_CALL_CHANNEL_ID,
            isAllCall: true,
            speakerSocketId: socket.id,
            speakerDeviceId: deviceId,
            speakerName: allCallLock.speakerName,
            listeners: getAllCallListenerSocketIds(socket.id),
            timestamp: allCallLock.acquiredAt,
          });
          return;
        }

        // Priority takeover: preempt any active department PTT transmissions safely
        for (const [deptChId, deptLock] of Array.from(channelLocks.entries())) {
          if (deptLock.watchdogTimer) clearTimeout(deptLock.watchdogTimer);
          channelLocks.delete(deptChId);
          console.log(
            `[PRIORITY TAKEOVER] All-Call by ${deviceId} preempted channel=${deptChId} speaker=${deptLock.speakerDeviceId}`
          );
          if (deptLock.speakerSocketId !== socket.id) {
            io.to(deptLock.speakerSocketId).emit('ptt:interrupted', {
              interruptedChannelId: deptChId,
              reason: 'all_call_priority',
              byDeviceId: deviceId,
              byName: actorUser.fullName,
              message: `Your transmission on #${deptChId} was paused for a Plant-Wide All-Call by ${actorUser.fullName}.`,
            });
          }
          emitFloorStateToChannelListeners(deptChId);
        }

        // Priority takeover: also preempt any active private PTT calls cleanly
        for (const [privId, privLock] of Array.from(privateLocks.entries())) {
          if (privLock.speakerSocketId !== socket.id) {
            io.to(privLock.speakerSocketId).emit('ptt:interrupted', {
              interruptedChannelId: privId,
              reason: 'all_call_priority',
              byDeviceId: deviceId,
              byName: actorUser.fullName,
              message: `Your private call with ${privLock.targetName || privLock.targetDeviceId} was paused for a Plant-Wide All-Call by ${actorUser.fullName}.`,
            });
          }
          releasePrivateFloor(privId, 'all_call_priority');
        }

        const now = Date.now();
        const watchdogTimer = setTimeout(() => {
          if (allCallLock && allCallLock.speakerSocketId === socket.id) {
            releaseAllCallFloor('max_duration_timeout');
          }
        }, MAX_FLOOR_HOLD_MS);
        if (watchdogTimer.unref) watchdogTimer.unref();

        allCallLock = {
          speakerSocketId: socket.id,
          speakerDeviceId: deviceId,
          speakerUserId: actorUser.userId,
          speakerRole: actorUser.globalRole,
          speakerName: actorUser.fullName,
          speakerEmployeeId: actorUser.employeeId,
          ipAddress: remoteIp,
          acquiredAt: now,
          watchdogTimer,
        };

        const listeners = getAllCallListenerSocketIds(socket.id);
        recordAudit({
          actorUserId: actorUser.userId,
          actorDeviceId: deviceId,
          actorRole: actorUser.globalRole,
          eventType: 'ALL_CALL_STARTED',
          channelId: ALL_CALL_CHANNEL_ID,
          ipAddress: remoteIp,
          outcome: 'SUCCESS',
          details: { listenerCount: listeners.length },
        });
        console.log(
          `[ALL-CALL GRANTED] speaker=${deviceId}(${actorUser.fullName}) socket=${socket.id} listeners=${listeners.length}`
        );

        socket.emit('ptt:granted', {
          channelId: ALL_CALL_CHANNEL_ID,
          isAllCall: true,
          speakerSocketId: socket.id,
          speakerDeviceId: deviceId,
          speakerName: actorUser.fullName,
          listeners,
          timestamp: now,
        });

        emitAllCallStateToAll();
        return;
      }

      // ---- NORMAL DEPARTMENT OR PRIVATE 1-TO-1 PTT FLOOR ----
      if (allCallLock) {
        socket.emit('ptt:denied', {
          channelId,
          isAllCall: true,
          reason: 'all_call_active',
          speakerSocketId: allCallLock.speakerSocketId,
          speakerDeviceId: allCallLock.speakerDeviceId,
          speakerName: allCallLock.speakerName,
          message: `Plant-Wide All-Call active by ${allCallLock.speakerName || allCallLock.speakerDeviceId}.`,
        });
        return;
      }

      // ---- PRIVATE PERSON-TO-PERSON PTT ----
      if (isPrivateChannelId(channelId) || targetDeviceId) {
        const peerDevId = targetDeviceId || channelId
          .slice(PRIVATE_CHANNEL_PREFIX.length)
          .split('__')
          .find((part) => part && part !== deviceId) || '';

        if (!peerDevId || peerDevId === deviceId) {
          socket.emit('ptt:denied', {
            channelId,
            isPrivate: true,
            reason: 'invalid_target',
            message: 'Select a valid online individual user to transmit privately.',
          });
          return;
        }

        const privId = buildPrivateChannelId(deviceId, peerDevId);
        if (!actorUser || actorUser.verificationStatus !== 'VERIFIED') {
          socket.emit('ptt:denied', {
            channelId: privId,
            isPrivate: true,
            reason: 'verification_required',
            message: 'Verified Employee ID is required for private calls.',
          });
          return;
        }

        const targetSock = findActiveSocketByDeviceId(peerDevId);
        const targetUser = resolveUserProfile(peerDevId);
        const targetDisplayName = targetUser?.fullName || peerDevId;

        if (!targetSock) {
          socket.emit('ptt:denied', {
            channelId: privId,
            isPrivate: true,
            reason: 'peer_offline',
            message: `${targetDisplayName} is offline.`,
          });
          return;
        }

        if (!targetUser || targetUser.verificationStatus !== 'VERIFIED') {
          socket.emit('ptt:denied', {
            channelId: privId,
            isPrivate: true,
            reason: 'unauthorized',
            message: 'Private calls require a verified recipient account.',
          });
          return;
        }

        const peerBusyPrivate = findBusyPrivateLockForDevice(peerDevId, privId);
        if (peerBusyPrivate) {
          socket.emit('ptt:denied', {
            channelId: privId,
            isPrivate: true,
            reason: 'channel_busy',
            speakerDeviceId: peerDevId,
            speakerName: targetDisplayName,
            message: `${targetDisplayName} is busy in another private call.`,
          });
          return;
        }

        const peerSpeakingDept = findActiveDeptLockSpeakingBy(peerDevId);
        if (peerSpeakingDept) {
          socket.emit('ptt:denied', {
            channelId: privId,
            isPrivate: true,
            reason: 'channel_busy',
            speakerDeviceId: peerDevId,
            speakerName: targetDisplayName,
            message: `${targetDisplayName} is currently transmitting on a department channel.`,
          });
          return;
        }

        const callerBusyPrivate = findBusyPrivateLockForDevice(deviceId, privId);
        if (callerBusyPrivate) {
          releasePrivateFloor(callerBusyPrivate.channelId, 'switched_peer');
        }

        const existingPriv = privateLocks.get(privId);
        if (existingPriv && existingPriv.speakerSocketId !== socket.id) {
          socket.emit('ptt:denied', {
            channelId: privId,
            isPrivate: true,
            reason: 'channel_busy',
            speakerSocketId: existingPriv.speakerSocketId,
            speakerDeviceId: existingPriv.speakerDeviceId,
            speakerName: existingPriv.speakerName,
            message: `${existingPriv.speakerName} is currently speaking to you privately.`,
          });
          return;
        }

        if (existingPriv && existingPriv.speakerSocketId === socket.id) {
          socket.emit('ptt:granted', {
            channelId: privId,
            isPrivate: true,
            targetDeviceId: peerDevId,
            targetName: targetDisplayName,
            speakerSocketId: socket.id,
            speakerDeviceId: deviceId,
            speakerName: actorUser.fullName,
            listeners: [targetSock.id],
            timestamp: existingPriv.acquiredAt,
          });
          return;
        }

        const now = Date.now();
        const watchdogTimer = setTimeout(() => {
          const current = privateLocks.get(privId);
          if (current && current.speakerSocketId === socket.id) {
            releasePrivateFloor(privId, 'max_duration_timeout');
          }
        }, MAX_FLOOR_HOLD_MS);
        if (watchdogTimer.unref) watchdogTimer.unref();

        privateLocks.set(privId, {
          channelId: privId,
          speakerSocketId: socket.id,
          speakerDeviceId: deviceId,
          speakerUserId: actorUser.userId,
          speakerRole: actorUser.globalRole,
          speakerName: actorUser.fullName,
          speakerEmployeeId: actorUser.employeeId,
          speakerDepartment: actorUser.department,
          targetSocketId: targetSock.id,
          targetDeviceId: peerDevId,
          targetName: targetDisplayName,
          ipAddress: remoteIp,
          acquiredAt: now,
          watchdogTimer,
        });

        recordAudit({
          actorUserId: actorUser.userId,
          actorDeviceId: deviceId,
          actorRole: actorUser.globalRole,
          eventType: 'PRIVATE_PTT_STARTED',
          targetDeviceId: peerDevId,
          channelId: privId,
          ipAddress: remoteIp,
          outcome: 'SUCCESS',
          details: { targetEmployeeId: targetUser.employeeId },
        });
        console.log(
          `[PRIVATE PTT GRANTED] room=${privId} from=${deviceId}(${actorUser.fullName}) -> to=${peerDevId}(${targetDisplayName})`
        );

        socket.emit('ptt:granted', {
          channelId: privId,
          isPrivate: true,
          targetDeviceId: peerDevId,
          targetName: targetDisplayName,
          speakerSocketId: socket.id,
          speakerDeviceId: deviceId,
          speakerName: actorUser.fullName,
          listeners: [targetSock.id],
          timestamp: now,
        });

        targetSock.emit('ptt:state', {
          channelId: privId,
          isAllCall: false,
          isPrivate: true,
          state: 'transmitting',
          speakerSocketId: socket.id,
          speakerDeviceId: deviceId,
          speakerName: actorUser.fullName,
          speakerEmployeeId: actorUser.employeeId,
          speakerDepartment: actorUser.department,
          targetDeviceId: peerDevId,
          timestamp: now,
        });
        return;
      }

      // ---- NORMAL DEPARTMENT / CHANNEL PTT FLOOR ----
      const activePrivateCaller = findBusyPrivateLockForDevice(deviceId);
      if (activePrivateCaller && activePrivateCaller.speakerDeviceId !== deviceId) {
        socket.emit('ptt:denied', {
          channelId,
          reason: 'channel_busy',
          speakerDeviceId: activePrivateCaller.speakerDeviceId,
          speakerName: activePrivateCaller.speakerName,
          message: `You are currently receiving a private call from ${activePrivateCaller.speakerName}.`,
        });
        return;
      }

      const currentLock = channelLocks.get(channelId);
      console.log(
        `[PTT REQUEST] channel=${channelId} requester=${deviceId} socket=${socket.id} activeSpeaker=${currentLock?.speakerDeviceId || 'none'}`
      );

      const ch = channelStore.getChannelById(channelId);
      if (!ch || ch.status !== 'ACTIVE') {
        socket.emit('ptt:denied', {
          channelId,
          reason: 'channel_unavailable',
          message: 'Channel is unavailable or archived.',
        });
        return;
      }

      if (channelId !== 'general' && actorUser?.verificationStatus !== 'VERIFIED') {
        socket.emit('ptt:denied', {
          channelId,
          reason: 'verification_required',
          message: 'Verified Employee ID is required to transmit in department channels.',
        });
        return;
      }

      if (!channelStore.isMember(channelId, deviceId)) {
        socket.emit('ptt:denied', {
          channelId,
          reason: 'not_a_member',
          message: `Join "${ch.channelName}" before transmitting PTT.`,
        });
        return;
      }

      const existing = channelLocks.get(channelId);
      if (existing && existing.speakerSocketId !== socket.id) {
        console.log(
          `[PTT DENIED] requester=${deviceId} channel=${channelId} heldBy=${existing.speakerDeviceId}`
        );
        socket.emit('ptt:denied', {
          channelId,
          reason: 'channel_busy',
          speakerSocketId: existing.speakerSocketId,
          speakerDeviceId: existing.speakerDeviceId,
          speakerName: existing.speakerName || existing.speakerDeviceId,
          message: `${existing.speakerName || existing.speakerDeviceId} is speaking on ${ch.channelName}.`,
        });
        return;
      }

      if (existing && existing.speakerSocketId === socket.id) {
        socket.emit('ptt:granted', {
          channelId,
          isAllCall: false,
          speakerSocketId: socket.id,
          speakerDeviceId: deviceId,
          speakerName: existing.speakerName || deviceId,
          listeners: getActiveListenerSocketIds(socket.id, channelId),
          timestamp: existing.acquiredAt,
        });
        return;
      }

      const now = Date.now();
      const watchdogTimer = setTimeout(() => {
        const current = channelLocks.get(channelId);
        if (current && current.speakerSocketId === socket.id) {
          releaseFloor(channelId, 'max_duration_timeout');
        }
      }, MAX_FLOOR_HOLD_MS);
      if (watchdogTimer.unref) watchdogTimer.unref();

      const speakerName = actorUser?.fullName || deviceId;
      channelLocks.set(channelId, {
        speakerSocketId: socket.id,
        speakerDeviceId: deviceId,
        speakerName,
        acquiredAt: now,
        watchdogTimer,
      });

      const listeners = getActiveListenerSocketIds(socket.id, channelId);
      console.log(
        `[PTT GRANTED] channel=${channelId} speaker=${deviceId} socket=${socket.id} listeners=${listeners.length}`
      );

      socket.emit('ptt:granted', {
        channelId,
        isAllCall: false,
        speakerSocketId: socket.id,
        speakerDeviceId: deviceId,
        speakerName,
        listeners,
        timestamp: now,
      });

      emitFloorStateToChannelListeners(channelId);
    });

    socket.on('ptt:release', (payload) => {
      const validation = validatePttControlPayload(payload);
      if (!validation.ok) return;

      const { deviceId, channelId } = validation.data;
      if (channelId === ALL_CALL_CHANNEL_ID) {
        if (!allCallLock) return;
        if (allCallLock.speakerSocketId !== socket.id || allCallLock.speakerDeviceId !== deviceId) {
          return;
        }
        releaseAllCallFloor('speaker_released');
        return;
      }

      if (isPrivateChannelId(channelId)) {
        const privLock = privateLocks.get(channelId);
        if (!privLock) return;
        if (privLock.speakerSocketId !== socket.id || privLock.speakerDeviceId !== deviceId) {
          return;
        }
        releasePrivateFloor(channelId, 'speaker_released');
        return;
      }

      const existing = channelLocks.get(channelId);
      if (!existing) return;

      if (
        existing.speakerSocketId !== socket.id ||
        existing.speakerDeviceId !== deviceId
      ) {
        console.warn(
          `[PTT UNAUTHORIZED RELEASE] socket=${socket.id} device=${deviceId} attempted release of ${existing.speakerDeviceId}`
        );
        return;
      }

      releaseFloor(channelId, 'speaker_released');
    });

    // Phase 3 + 5 + All-Call: WebRTC SDP Offer (Speaker -> Target Listener Socket)
    socket.on('webrtc:offer', (payload) => {
      const validation = validateSdpSignalingPayload(payload);
      if (!validation.ok) {
        console.warn(`[WEBRTC OFFER INVALID] socket=${socket.id} reason="${validation.error}"`);
        return;
      }

      const { targetSocketId, channelId, sdp } = validation.data;
      const targetSock = io.sockets.sockets.get(targetSocketId);
      if (!targetSock || !targetSock.data?.deviceId) {
        console.warn(`[WEBRTC OFFER DROPPED] target=${targetSocketId} not connected`);
        return;
      }

      if (channelId === ALL_CALL_CHANNEL_ID) {
        if (!allCallLock || allCallLock.speakerSocketId !== socket.id) {
          console.warn(`[WEBRTC ALL-CALL OFFER REJECTED] socket=${socket.id} does not hold global floor`);
          return;
        }
        if (!isSocketEligibleForAllCall(targetSock)) {
          console.warn(`[WEBRTC ALL-CALL OFFER BLOCKED] target=${targetSock.data.deviceId} not verified`);
          return;
        }
        console.log(
          `[WEBRTC ALL-CALL OFFER] from=${socket.data.deviceId}(${socket.id}) -> target=${targetSock.data.deviceId}(${targetSocketId})`
        );
        io.to(targetSocketId).emit('webrtc:offer', {
          fromSocketId: socket.id,
          fromDeviceId: socket.data.deviceId,
          fromName: allCallLock.speakerName || socket.data.deviceId,
          isAllCall: true,
          channelId: ALL_CALL_CHANNEL_ID,
          sdp,
        });
        return;
      }

      if (isPrivateChannelId(channelId)) {
        const privLock = privateLocks.get(channelId);
        if (
          !privLock ||
          privLock.speakerSocketId !== socket.id ||
          privLock.targetSocketId !== targetSocketId
        ) {
          console.warn(
            `[WEBRTC PRIVATE OFFER BLOCKED] room=${channelId} from=${socket.id} -> target=${targetSocketId}`
          );
          return;
        }
        console.log(
          `[WEBRTC PRIVATE OFFER] room=${channelId} from=${socket.data.deviceId} -> target=${privLock.targetDeviceId}(${targetSocketId})`
        );
        io.to(targetSocketId).emit('webrtc:offer', {
          fromSocketId: socket.id,
          fromDeviceId: socket.data.deviceId,
          fromName: privLock.speakerName || socket.data.deviceId,
          fromEmployeeId: privLock.speakerEmployeeId || '',
          fromDepartment: privLock.speakerDepartment || '',
          isAllCall: false,
          isPrivate: true,
          channelId,
          sdp,
        });
        return;
      }

      const lock = channelLocks.get(channelId);
      if (!lock || lock.speakerSocketId !== socket.id) {
        console.warn(`[WEBRTC OFFER REJECTED] socket=${socket.id} does not hold floor`);
        return;
      }

      if (
        (targetSock.data.channelId || 'general') !== channelId ||
        !channelStore.isMember(channelId, targetSock.data.deviceId)
      ) {
        console.warn(
          `[WEBRTC OFFER BLOCKED] target=${targetSock.data.deviceId} not tuned to channel=${channelId}`
        );
        return;
      }

      console.log(
        `[WEBRTC OFFER] channel=${channelId} from=${socket.data.deviceId}(${socket.id}) -> target=${targetSocketId} sdpBytes=${sdp.length}`
      );
      io.to(targetSocketId).emit('webrtc:offer', {
        fromSocketId: socket.id,
        fromDeviceId: socket.data.deviceId,
        fromName: lock.speakerName || socket.data.deviceId,
        isAllCall: false,
        channelId,
        sdp,
      });
    });

    socket.on('webrtc:answer', (payload) => {
      const validation = validateSdpSignalingPayload(payload);
      if (!validation.ok) return;

      const { targetSocketId, channelId, sdp } = validation.data;
      if (!socket.data.deviceId) return;

      if (channelId === ALL_CALL_CHANNEL_ID) {
        if (!allCallLock || allCallLock.speakerSocketId !== targetSocketId) return;
      } else if (isPrivateChannelId(channelId)) {
        const privLock = privateLocks.get(channelId);
        if (
          !privLock ||
          privLock.speakerSocketId !== targetSocketId ||
          privLock.targetSocketId !== socket.id
        ) {
          return;
        }
      } else {
        const lock = channelLocks.get(channelId);
        if (!lock || lock.speakerSocketId !== targetSocketId) return;
      }
      if (!io.sockets.sockets.has(targetSocketId)) return;

      console.log(
        `[WEBRTC ANSWER] channel=${channelId} from=${socket.data.deviceId}(${socket.id}) -> target=${targetSocketId} sdpBytes=${sdp.length}`
      );
      io.to(targetSocketId).emit('webrtc:answer', {
        fromSocketId: socket.id,
        fromDeviceId: socket.data.deviceId,
        channelId,
        sdp,
      });
    });

    socket.on('webrtc:ice', (payload) => {
      const validation = validateIceCandidatePayload(payload);
      if (!validation.ok) return;

      const { targetSocketId, channelId, candidate } = validation.data;
      if (!socket.data.deviceId) return;
      if (!io.sockets.sockets.has(targetSocketId)) return;

      if (isPrivateChannelId(channelId)) {
        const privLock = privateLocks.get(channelId);
        const validPair = privLock && (
          (privLock.speakerSocketId === socket.id && privLock.targetSocketId === targetSocketId) ||
          (privLock.targetSocketId === socket.id && privLock.speakerSocketId === targetSocketId)
        );
        if (!validPair) return;
      }

      io.to(targetSocketId).emit('webrtc:ice', {
        fromSocketId: socket.id,
        fromDeviceId: socket.data.deviceId,
        channelId,
        candidate,
      });
    });

    socket.on('disconnect', (reason) => {
      console.log(
        `[DISCONNECT] socket=${socket.id} device=${socket.data.deviceId || 'unregistered'} reason=${reason} active=${io.engine.clientsCount}`
      );

      if (allCallLock) {
        if (allCallLock.speakerSocketId === socket.id) {
          releaseAllCallFloor(`disconnect:${reason}`);
        } else {
          io.to(allCallLock.speakerSocketId).emit('ptt:listener_left', {
            channelId: ALL_CALL_CHANNEL_ID,
            isAllCall: true,
            listenerSocketId: socket.id,
            listenerDeviceId: socket.data.deviceId,
          });
        }
      }

      for (const [privId, privLock] of Array.from(privateLocks.entries())) {
        if (privLock.speakerSocketId === socket.id || privLock.targetSocketId === socket.id) {
          const survivingSocket = privLock.speakerSocketId === socket.id
            ? privLock.targetSocketId
            : privLock.speakerSocketId;
          const droppedName = privLock.speakerSocketId === socket.id
            ? privLock.speakerName
            : privLock.targetName;
          releasePrivateFloor(privId, `disconnect:${reason}`);
          if (io.sockets.sockets.has(survivingSocket)) {
            io.to(survivingSocket).emit('ptt:interrupted', {
              interruptedChannelId: privId,
              reason: 'peer_disconnected',
              byDeviceId: socket.data.deviceId,
              byName: droppedName || socket.data.deviceId,
              message: `${droppedName || 'Peer'} disconnected during private call.`,
            });
          }
        }
      }

      for (const [channelId, lock] of channelLocks.entries()) {
        if (lock.speakerSocketId === socket.id) {
          releaseFloor(channelId, `disconnect:${reason}`);
        } else {
          // Inform active channel speaker if a listener disconnected
          io.to(lock.speakerSocketId).emit('ptt:listener_left', {
            channelId,
            listenerSocketId: socket.id,
            listenerDeviceId: socket.data.deviceId,
          });
        }
      }

      broadcastStatus();
      channelAccess.broadcastChannelSync();
    });

    socket.on('error', (err) => {
      console.error(`[SOCKET ERROR] socket=${socket.id}:`, err.message);
    });
  });
}

module.exports = {
  registerChatHandlers,
};
