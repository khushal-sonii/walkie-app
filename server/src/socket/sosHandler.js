'use strict';

const {
  validateSosCreatePayload,
  validateSosAckPayload,
  validateSosResolvePayload,
} = require('../utils/validation');

/**
 * Checks whether a socket is permitted to resolve a given SOS alert.
 *
 * NOTE ON LIMITATION: Phase 4 does not yet have user accounts or signed supervisor tokens.
 * Unauthenticated device IDs do NOT provide cryptographic authorization.
 * Currently, only the originating device (creator) is permitted to resolve, while the
 * `isSupervisor` check provides a clean extension point for Phase 5 role-based auth.
 */
function canResolveAlert(socket, alert, requestedDeviceId) {
  if (!socket.data?.deviceId || socket.data.deviceId !== requestedDeviceId) {
    return { ok: false, error: 'Device is not registered on this session.' };
  }
  const isCreator = alert.senderDeviceId === requestedDeviceId;
  const isSupervisor = Boolean(socket.data?.isSupervisor);
  if (!isCreator && !isSupervisor) {
    return {
      ok: false,
      error: `Only creator unit (${alert.senderDeviceId}) can resolve until supervisor authentication is added.`,
    };
  }
  return { ok: true };
}

/**
 * Checks whether a socket/device is eligible to receive a given SOS alert.
 * Factory-wide (`ALL`) and `emergency`/`general` alerts reach EVERY connected device
 * regardless of selected chat channel. Department-scoped (`CHANNEL`) alerts reach
 * members of that department channel (and creator) regardless of active chat view.
 */
function isDeviceEligibleForSos(alert, deviceId, channelStore) {
  if (!deviceId) return false;
  if (!alert || alert.targetScope !== 'CHANNEL') return true;
  if (alert.channelId === 'general' || alert.channelId === 'emergency') return true;
  if (alert.senderDeviceId === deviceId) return true;
  if (!channelStore) return true;
  return channelStore.isMember(alert.channelId, deviceId);
}

/**
 * Registers Socket.IO handlers for Phase 4 industrial SOS emergency alerts.
 *
 * @param {import('socket.io').Server} io
 * @param {import('socket.io').Socket} socket
 * @param {import('../db/sosStore').SosStore} sosStore
 * @param {import('../db/channelStore').ChannelStore} [channelStore]
 */
function registerSosSocketHandlers(io, socket, sosStore, channelStore = null) {
  function emitToEligibleSosDevices(alert, eventName, payload) {
    for (const clientSocket of io.sockets.sockets.values()) {
      const devId = clientSocket.data?.deviceId;
      if (!devId) {
        if (alert.targetScope !== 'CHANNEL') {
          clientSocket.emit(eventName, payload);
        }
        continue;
      }
      if (isDeviceEligibleForSos(alert, devId, channelStore)) {
        clientSocket.emit(eventName, payload);
      }
    }
  }

  function listAlertsForCurrentDevice() {
    const devId = socket.data?.deviceId;
    const allAlerts = sosStore.listAlerts(100);
    if (!devId || !channelStore) return allAlerts;
    return allAlerts.filter((a) => isDeviceEligibleForSos(a, devId, channelStore));
  }

  function emitSyncToSocket() {
    const alerts = listAlertsForCurrentDevice();
    socket.emit('sos:sync', {
      alerts,
      serverTime: Date.now(),
    });
  }

  socket.on('sos:sync', (_payload, ack) => {
    const sendAck = typeof ack === 'function' ? ack : () => {};
    const alerts = listAlertsForCurrentDevice();
    const response = { ok: true, alerts, serverTime: Date.now() };
    socket.emit('sos:sync', response);
    sendAck(response);
  });

  socket.on('sos:create', (payload, ack) => {
    const sendAck = typeof ack === 'function' ? ack : () => {};
    const validation = validateSosCreatePayload(payload);
    if (!validation.ok) {
      console.warn(`[SOS INVALID] socket=${socket.id} reason="${validation.error}"`);
      sendAck({ ok: false, error: validation.error });
      return;
    }

    const data = validation.data;
    if (!socket.data?.deviceId || socket.data.deviceId !== data.senderDeviceId) {
      const err = 'Device must be registered before sending an SOS alert.';
      console.warn(`[SOS UNAUTHORIZED] socket=${socket.id} device=${data.senderDeviceId}`);
      sendAck({ ok: false, error: err });
      return;
    }

    const result = sosStore.createAlert(data);
    if (result.duplicate) {
      console.log(
        `[SOS DEDUP] alertId=${data.alertId} device=${data.senderDeviceId}`
      );
      sendAck({ ok: true, duplicate: true, alert: result.alert });
      return;
    }

    console.log(
      `[SOS CREATED] alertId=${result.alert.alertId} scope=${result.alert.targetScope} ch=${result.alert.channelId} category="${result.alert.category}" sender=${result.alert.senderDeviceId} zone="${result.alert.zone || '-'}" peers=${io.engine.clientsCount}`
    );

    socket.emit('sos:created', { alert: result.alert });
    emitToEligibleSosDevices(result.alert, 'sos:alert', { alert: result.alert });
    sendAck({ ok: true, duplicate: false, alert: result.alert });
  });

  socket.on('sos:acknowledge', (payload, ack) => {
    const sendAck = typeof ack === 'function' ? ack : () => {};
    const validation = validateSosAckPayload(payload);
    if (!validation.ok) {
      sendAck({ ok: false, error: validation.error });
      return;
    }

    const { alertId, deviceId, deviceName } = validation.data;
    if (!socket.data?.deviceId || socket.data.deviceId !== deviceId) {
      sendAck({ ok: false, error: 'Device must be registered before acknowledging SOS.' });
      return;
    }

    const result = sosStore.acknowledgeAlert(alertId, deviceId, deviceName);
    if (!result.ok) {
      sendAck({ ok: false, error: result.error, alert: result.alert || null });
      return;
    }

    if (!result.duplicateAck) {
      console.log(
        `[SOS ACK] alertId=${alertId} by=${deviceId} status=${result.alert.status} acks=${result.alert.acknowledgements.length}`
      );
      emitToEligibleSosDevices(result.alert, 'sos:acknowledged', {
        alertId,
        acknowledgement: result.acknowledgement,
        alert: result.alert,
      });
    }

    sendAck({ ok: true, duplicate: result.duplicateAck, alert: result.alert });
  });

  socket.on('sos:ack_read', (payload, ack) => {
    const sendAck = typeof ack === 'function' ? ack : () => {};
    const alertId = typeof payload?.alertId === 'string' ? payload.alertId.trim() : '';
    const deviceId = typeof payload?.deviceId === 'string' ? payload.deviceId.trim() : '';
    const readAt = payload?.readAt;

    if (!alertId || !deviceId) {
      sendAck({ ok: false, error: 'alertId and deviceId are required.' });
      return;
    }
    if (!socket.data?.deviceId || socket.data.deviceId !== deviceId) {
      sendAck({ ok: false, error: 'Device must be registered before marking read.' });
      return;
    }

    const result = sosStore.markAckRead(alertId, deviceId, readAt);
    if (!result.ok) {
      sendAck({ ok: false, error: result.error });
      return;
    }

    for (const clientSock of io.sockets.sockets.values()) {
      if (clientSock.data?.deviceId === deviceId) {
        clientSock.emit('sos:ack_read', {
          alertId,
          deviceId,
          ackReadByDevice: result.alert.ackReadByDevice,
          alert: result.alert,
        });
      }
    }

    sendAck({ ok: true, alert: result.alert });
  });

  socket.on('sos:resolve', (payload, ack) => {
    const sendAck = typeof ack === 'function' ? ack : () => {};
    const validation = validateSosResolvePayload(payload);
    if (!validation.ok) {
      sendAck({ ok: false, error: validation.error });
      return;
    }

    const { alertId, deviceId, resolverName, resolutionNote } = validation.data;
    const existing = sosStore.getAlertById(alertId);
    if (!existing) {
      sendAck({ ok: false, error: 'SOS alert not found.' });
      return;
    }

    const auth = canResolveAlert(socket, existing, deviceId);
    if (!auth.ok) {
      console.warn(
        `[SOS RESOLVE DENIED] alertId=${alertId} by=${deviceId} reason="${auth.error}"`
      );
      sendAck({ ok: false, error: auth.error });
      return;
    }

    const result = sosStore.resolveAlert(alertId, deviceId, resolverName, resolutionNote);
    if (!result.ok) {
      sendAck({ ok: false, error: result.error });
      return;
    }

    if (!result.alreadyResolved) {
      console.log(
        `[SOS RESOLVED] alertId=${alertId} by=${deviceId} note="${resolutionNote || '-'}"`
      );
      emitToEligibleSosDevices(result.alert, 'sos:resolved', {
        alertId,
        alert: result.alert,
      });
    }

    sendAck({ ok: true, alreadyResolved: result.alreadyResolved, alert: result.alert });
  });

  return { emitSyncToSocket };
}

module.exports = {
  registerSosSocketHandlers,
};
