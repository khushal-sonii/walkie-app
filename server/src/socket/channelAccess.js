'use strict';

const config = require('../config');

/**
 * Shared runtime coordinator for Phase 5–8 channel membership filtering,
 * verified identity profile enrichment, RBAC visibility, online/offline presence,
 * personalized history sync, and HTTP download checks.
 */
function createChannelAccessCoordinator(io, channelStore, messageStore, channelLocks, identityStore = null) {
  function getOnlineDevicesInfo() {
    const online = new Map();
    for (const sock of io.sockets.sockets.values()) {
      if (sock.data?.deviceId) {
        online.set(sock.data.deviceId, {
          ipAddress: sock.data.remoteIp || '',
        });
      }
    }
    return online;
  }

  function getOnlineDeviceIds() {
    return new Set(getOnlineDevicesInfo().keys());
  }

  function buildKnownDevicesList() {
    const onlineInfo = getOnlineDevicesInfo();
    const onlineSet = new Set(onlineInfo.keys());
    const knownIds = new Set(
      channelStore
        .listKnownDeviceIds()
        .filter((id) => id && !String(id).startsWith('acct:'))
    );
    for (const id of onlineSet) {
      if (id && !String(id).startsWith('acct:')) knownIds.add(id);
    }

    const userMap = identityStore ? identityStore.getUsersMapByDeviceIds(Array.from(knownIds)) : new Map();

    const list = Array.from(knownIds)
      .filter((deviceId) => {
        const profile = userMap.get(deviceId);
        // Never surface revoked or unattached internal keys
        return !profile || profile.verificationStatus !== 'REVOKED';
      })
      .map((deviceId) => {
        const profile = userMap.get(deviceId) || null;
        const runtimeIp = onlineInfo.get(deviceId)?.ipAddress || profile?.lastIp || '';
        return {
          deviceId,
          online: onlineSet.has(deviceId),
          userId: profile?.userId || null,
          fullName: profile?.fullName || null,
          employeeId: profile?.employeeId || null,
          department: profile?.department || null,
          designation: profile?.designation || null,
          globalRole: profile?.globalRole || 'WORKER',
          verificationStatus: profile?.verificationStatus || 'UNREGISTERED',
          ipAddress: runtimeIp,
        };
      });

    list.sort((a, b) => {
      if (a.online !== b.online) return a.online ? -1 : 1;
      return (a.fullName || a.deviceId).localeCompare(b.fullName || b.deviceId);
    });
    return list;
  }

  function enrichChannelForDevice(channel, viewerDeviceId) {
    const onlineInfo = getOnlineDevicesInfo();
    const onlineSet = new Set(onlineInfo.keys());
    const viewerUser = identityStore ? identityStore.getUserByDeviceId(viewerDeviceId) : null;
    const viewerGlobalRole = viewerUser?.globalRole || 'WORKER';

    const memberIds =
      channel.channelId === 'general'
        ? Array.from(new Set([...channel.memberDeviceIds, ...onlineSet]))
        : channel.memberDeviceIds;
    const onlineMemberIds = memberIds.filter((id) => onlineSet.has(id));
    const isMember =
      channelStore.isMember(channel.channelId, viewerDeviceId) ||
      (viewerGlobalRole === 'SUPER_ADMIN' && channel.channelId === 'general');
    const isManager = channelStore.canManageChannel(channel, viewerDeviceId, viewerGlobalRole);
    const lock = channelLocks?.get(channel.channelId);

    const allDeviceIdsToHydrate = new Set([
      ...memberIds,
      ...(Array.isArray(channel.pendingJoinDeviceIds) ? channel.pendingJoinDeviceIds : []),
    ]);
    const userMap = identityStore
      ? identityStore.getUsersMapByDeviceIds(Array.from(allDeviceIdsToHydrate))
      : new Map();

    const memberProfiles = memberIds.map((devId) => {
      const profile = userMap.get(devId) || null;
      const chRole = channel.memberRolesByDevice?.[devId] || 'MEMBER';
      return {
        deviceId: devId,
        userId: profile?.userId || null,
        fullName: profile?.fullName || devId,
        employeeId: profile?.employeeId || '',
        department: profile?.department || '',
        designation: profile?.designation || '',
        globalRole: profile?.globalRole || 'WORKER',
        channelRole: chRole,
        verificationStatus: profile?.verificationStatus || 'UNREGISTERED',
        online: onlineSet.has(devId),
        ipAddress: onlineInfo.get(devId)?.ipAddress || profile?.lastIp || '',
      };
    });

    const pendingMeta = Array.isArray(channel.pendingJoinRequestsMeta)
      ? channel.pendingJoinRequestsMeta
      : [];
    const visiblePending = isManager
      ? pendingMeta.map((reqMeta) => {
          const profile = userMap.get(reqMeta.deviceId) || null;
          return {
            deviceId: reqMeta.deviceId,
            userId: profile?.userId || null,
            fullName: profile?.fullName || reqMeta.deviceId,
            employeeId: profile?.employeeId || 'UNVERIFIED',
            department: profile?.department || channel.channelName,
            designation: profile?.designation || '',
            globalRole: profile?.globalRole || 'WORKER',
            verificationStatus: profile?.verificationStatus || 'UNREGISTERED',
            ipAddress: onlineInfo.get(reqMeta.deviceId)?.ipAddress || profile?.lastIp || '',
            requestedAt: reqMeta.requestedAt,
            status: 'Pending Approval',
          };
        })
      : [];

    const hasPendingRequest = Array.isArray(channel.pendingJoinDeviceIds)
      ? channel.pendingJoinDeviceIds.includes(viewerDeviceId)
      : false;

    return {
      channelId: channel.channelId,
      channelName: channel.channelName,
      description: channel.description,
      channelType: channel.channelType,
      createdAt: channel.createdAt,
      createdBy: channel.createdBy,
      memberDeviceIds: memberIds,
      managerDeviceIds: channel.managerDeviceIds,
      pendingJoinDeviceIds: isManager
        ? channel.pendingJoinDeviceIds
        : hasPendingRequest
          ? [viewerDeviceId]
          : [],
      status: channel.status,
      protected: channel.protected,
      onlineDeviceIds: onlineMemberIds,
      memberProfiles,
      pendingRequests: visiblePending,
      isMember,
      isManager,
      hasPendingRequest,
      activeSpeakerDeviceId: lock?.speakerDeviceId || null,
    };
  }

  function emitToChannelMembers(channelId, eventName, payload) {
    for (const clientSocket of io.sockets.sockets.values()) {
      const devId = clientSocket.data?.deviceId;
      const user = identityStore && devId ? identityStore.getUserByDeviceId(devId) : null;
      if (user?.verificationStatus === 'REVOKED') continue;

      if (channelId === 'general') {
        clientSocket.emit(eventName, payload);
        continue;
      }
      if (!devId) continue;
      if (channelStore.isMember(channelId, devId)) {
        clientSocket.emit(eventName, payload);
      }
    }
  }

  function emitToDevice(deviceId, eventName, payload) {
    if (!deviceId) return;
    for (const clientSocket of io.sockets.sockets.values()) {
      if (clientSocket.data?.deviceId === deviceId) {
        clientSocket.emit(eventName, payload);
      }
    }
  }

  function emitChannelSyncToSocket(targetSocket) {
    const viewerDeviceId = targetSocket.data?.deviceId;
    if (!viewerDeviceId) return;
    const viewerUser = identityStore ? identityStore.getUserByDeviceId(viewerDeviceId) : null;
    if (viewerUser?.verificationStatus === 'REVOKED') return;

    const channels = channelStore
      .listChannels({ includeArchived: false })
      .map((ch) => enrichChannelForDevice(ch, viewerDeviceId));

    const messagesByChannel = {};
    const msgDeviceIds = new Set();
    const rawByChannel = {};
    for (const ch of channels) {
      if (ch.isMember && messageStore) {
        const rows = messageStore.listMessagesForChannel(
          ch.channelId,
          config.MAX_CHANNEL_HISTORY_LIMIT
        );
        rawByChannel[ch.channelId] = rows;
        for (const m of rows) {
          if (m.deviceId) msgDeviceIds.add(m.deviceId);
        }
      }
    }
    const msgUserMap =
      identityStore && msgDeviceIds.size > 0
        ? identityStore.getUsersMapByDeviceIds(Array.from(msgDeviceIds))
        : new Map();
    for (const [chId, rows] of Object.entries(rawByChannel)) {
      messagesByChannel[chId] = rows.map((m) => {
        const prof = m.deviceId ? msgUserMap.get(m.deviceId) : null;
        return {
          ...m,
          senderName: prof?.fullName || m.senderName || null,
          senderEmployeeId: prof?.employeeId || m.senderEmployeeId || null,
        };
      });
    }

    targetSocket.emit('channel:sync', {
      channels,
      knownDevices: buildKnownDevicesList(),
      messagesByChannel,
      activeChannelId: targetSocket.data.channelId || 'general',
      serverTime: Date.now(),
    });
  }

  function broadcastChannelSync() {
    for (const clientSocket of io.sockets.sockets.values()) {
      if (clientSocket.data?.deviceId) {
        emitChannelSyncToSocket(clientSocket);
      }
    }
  }

  function canAccessChannelMedia(channelId, deviceId, purpose = 'chat') {
    if (!deviceId) return false;
    const user = identityStore ? identityStore.getUserByDeviceId(deviceId) : null;
    if (user?.verificationStatus === 'REVOKED') return false;
    if (purpose === 'sos') return true;
    if (!channelId || channelId === 'general') return true;
    return channelStore.isMember(channelId, deviceId);
  }

  return {
    getOnlineDeviceIds,
    buildKnownDevicesList,
    enrichChannelForDevice,
    emitToChannelMembers,
    emitToDevice,
    emitChannelSyncToSocket,
    broadcastChannelSync,
    canAccessChannelMedia,
  };
}

module.exports = {
  createChannelAccessCoordinator,
};
