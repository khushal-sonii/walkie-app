'use strict';

const config = require('../config');

/**
 * Validates and normalizes an incoming `chat:send` Socket.IO payload.
 */
function validateChatSendPayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Payload must be a JSON object.' };
  }

  const rawText = payload.text;
  if (typeof rawText !== 'string') {
    return { ok: false, error: 'Message text must be a string.' };
  }

  const text = rawText.trim();
  if (text.length < config.MIN_MESSAGE_LENGTH) {
    return { ok: false, error: 'Message cannot be empty.' };
  }
  if (text.length > config.MAX_MESSAGE_LENGTH) {
    return {
      ok: false,
      error: `Message exceeds ${config.MAX_MESSAGE_LENGTH} characters.`,
    };
  }

  const rawClientMsgId = payload.clientMessageId;
  if (typeof rawClientMsgId !== 'string' || !rawClientMsgId.trim()) {
    return { ok: false, error: 'clientMessageId is required.' };
  }
  const clientMessageId = rawClientMsgId.trim();
  if (clientMessageId.length > config.MAX_CLIENT_MSG_ID_LENGTH) {
    return { ok: false, error: 'clientMessageId is too long.' };
  }

  const rawDeviceId = payload.deviceId;
  if (typeof rawDeviceId !== 'string' || !rawDeviceId.trim()) {
    return { ok: false, error: 'deviceId is required.' };
  }
  const deviceId = rawDeviceId.trim();
  if (deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'deviceId is too long.' };
  }

  const rawChannelId = payload.channelId;
  const channelId =
    typeof rawChannelId === 'string' && rawChannelId.trim()
      ? rawChannelId.trim().slice(0, 64)
      : 'general';

  return {
    ok: true,
    data: {
      clientMessageId,
      deviceId,
      channelId,
      text,
    },
  };
}

/**
 * Validates metadata fields sent with a multipart voice clip upload.
 */
function validateVoiceUploadMetadata(body) {
  if (!body || typeof body !== 'object' || Array.isArray(body)) {
    return { ok: false, error: 'Metadata fields are required.' };
  }

  const rawClientMsgId = body.clientMessageId;
  if (typeof rawClientMsgId !== 'string' || !rawClientMsgId.trim()) {
    return { ok: false, error: 'clientMessageId is required.' };
  }
  const clientMessageId = rawClientMsgId.trim();
  if (clientMessageId.length > config.MAX_CLIENT_MSG_ID_LENGTH) {
    return { ok: false, error: 'clientMessageId is too long.' };
  }

  const rawDeviceId = body.deviceId;
  if (typeof rawDeviceId !== 'string' || !rawDeviceId.trim()) {
    return { ok: false, error: 'deviceId is required.' };
  }
  const deviceId = rawDeviceId.trim();
  if (deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'deviceId is too long.' };
  }

  const durationMs = Number(body.durationMs);
  if (
    !Number.isFinite(durationMs) ||
    durationMs < config.MIN_VOICE_DURATION_MS ||
    durationMs > config.MAX_VOICE_DURATION_MS
  ) {
    return {
      ok: false,
      error: `Voice clip duration must be between ${config.MIN_VOICE_DURATION_MS}ms and ${config.MAX_VOICE_DURATION_MS}ms.`,
    };
  }

  const rawSenderId = typeof body.senderId === 'string' && body.senderId.trim()
    ? body.senderId.trim().slice(0, config.MAX_DEVICE_ID_LENGTH)
    : deviceId;

  const rawChannelId = typeof body.channelId === 'string' && body.channelId.trim()
    ? body.channelId.trim().slice(0, 64)
    : 'general';

  return {
    ok: true,
    data: {
      clientMessageId,
      deviceId,
      senderId: rawSenderId,
      channelId: rawChannelId,
      durationMs: Math.round(durationMs),
    },
  };
}

/**
 * Validates `device:register`, `ptt:request`, and `ptt:release` payloads.
 */
function validatePttControlPayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Payload must be a JSON object.' };
  }

  const rawDeviceId = payload.deviceId;
  if (typeof rawDeviceId !== 'string' || !rawDeviceId.trim()) {
    return { ok: false, error: 'deviceId is required.' };
  }
  const deviceId = rawDeviceId.trim();
  if (deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'deviceId is too long.' };
  }

  const channelId =
    typeof payload.channelId === 'string' && payload.channelId.trim()
      ? payload.channelId.trim().slice(0, 96)
      : 'general';

  const targetDeviceId =
    typeof payload.targetDeviceId === 'string' && payload.targetDeviceId.trim()
      ? payload.targetDeviceId.trim().slice(0, config.MAX_DEVICE_ID_LENGTH)
      : null;

  return {
    ok: true,
    data: {
      deviceId,
      channelId,
      targetDeviceId,
    },
  };
}

/**
 * Validates WebRTC SDP offer/answer payloads.
 */
function validateSdpSignalingPayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Signaling payload must be a JSON object.' };
  }

  if (typeof payload.targetSocketId !== 'string' || !payload.targetSocketId.trim()) {
    return { ok: false, error: 'targetSocketId is required.' };
  }

  if (typeof payload.sdp !== 'string' || payload.sdp.length < 10 || payload.sdp.length > 65536) {
    return { ok: false, error: 'Valid SDP string is required.' };
  }

  const channelId =
    typeof payload.channelId === 'string' && payload.channelId.trim()
      ? payload.channelId.trim().slice(0, 96)
      : 'general';

  return {
    ok: true,
    data: {
      targetSocketId: payload.targetSocketId.trim(),
      channelId,
      sdp: payload.sdp,
    },
  };
}

/**
 * Validates WebRTC ICE candidate payloads.
 */
function validateIceCandidatePayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'ICE payload must be a JSON object.' };
  }

  if (typeof payload.targetSocketId !== 'string' || !payload.targetSocketId.trim()) {
    return { ok: false, error: 'targetSocketId is required.' };
  }

  const cand = payload.candidate;
  if (!cand || typeof cand !== 'object' || Array.isArray(cand)) {
    return { ok: false, error: 'candidate object is required.' };
  }

  if (typeof cand.candidate !== 'string' || cand.candidate.length > 2048) {
    return { ok: false, error: 'candidate.candidate string is required.' };
  }

  const sdpMLineIndex = Number(cand.sdpMLineIndex);
  if (!Number.isInteger(sdpMLineIndex) || sdpMLineIndex < 0 || sdpMLineIndex > 64) {
    return { ok: false, error: 'candidate.sdpMLineIndex must be a non-negative integer.' };
  }

  const sdpMid = typeof cand.sdpMid === 'string' ? cand.sdpMid.slice(0, 64) : '0';
  const channelId =
    typeof payload.channelId === 'string' && payload.channelId.trim()
      ? payload.channelId.trim().slice(0, 96)
      : 'general';

  const targetScope = payload.targetScope === 'CHANNEL' ? 'CHANNEL' : 'ALL';
  const channelName =
    typeof payload.channelName === 'string' && payload.channelName.trim()
      ? payload.channelName.trim().slice(0, 64)
      : '';

  return {
    ok: true,
    data: {
      targetSocketId: payload.targetSocketId.trim(),
      channelId,
      candidate: {
        sdpMid,
        sdpMLineIndex,
        candidate: cand.candidate,
      },
    },
  };
}

function validateSosCreatePayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'SOS payload must be a JSON object.' };
  }

  const alertId = typeof payload.alertId === 'string' ? payload.alertId.trim() : '';
  if (!alertId || alertId.length > config.MAX_CLIENT_MSG_ID_LENGTH) {
    return { ok: false, error: 'Valid alertId is required.' };
  }

  const deviceId = typeof payload.deviceId === 'string' ? payload.deviceId.trim() : '';
  if (!deviceId || deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'Valid deviceId is required.' };
  }

  const category = typeof payload.category === 'string' ? payload.category.trim() : '';
  if (!config.SOS_CATEGORIES.includes(category)) {
    return {
      ok: false,
      error: `Invalid emergency category. Allowed: ${config.SOS_CATEGORIES.join(', ')}.`,
    };
  }

  const senderName =
    typeof payload.senderName === 'string' && payload.senderName.trim()
      ? payload.senderName.trim().slice(0, config.MAX_DEVICE_ID_LENGTH)
      : deviceId;

  const channelId =
    typeof payload.channelId === 'string' && payload.channelId.trim()
      ? payload.channelId.trim().slice(0, 64)
      : 'general';

  const targetScope = payload.targetScope === 'CHANNEL' ? 'CHANNEL' : 'ALL';
  const channelName =
    typeof payload.channelName === 'string' && payload.channelName.trim()
      ? payload.channelName.trim().slice(0, 64)
      : '';

  const rawDesc = typeof payload.description === 'string' ? payload.description.trim() : '';
  if (rawDesc.length > config.MAX_SOS_DESCRIPTION_LENGTH) {
    return {
      ok: false,
      error: `Description cannot exceed ${config.MAX_SOS_DESCRIPTION_LENGTH} characters.`,
    };
  }

  const rawZone = typeof payload.zone === 'string' ? payload.zone.trim() : '';
  if (rawZone.length > config.MAX_SOS_ZONE_LENGTH) {
    return {
      ok: false,
      error: `Location zone cannot exceed ${config.MAX_SOS_ZONE_LENGTH} characters.`,
    };
  }

  let location = {
    latitude: null,
    longitude: null,
    accuracyMeters: null,
    capturedAt: null,
    statusLabel: 'unavailable',
  };

  if (payload.location && typeof payload.location === 'object' && !Array.isArray(payload.location)) {
    const loc = payload.location;
    const hasLat = typeof loc.latitude === 'number' && Number.isFinite(loc.latitude);
    const hasLng = typeof loc.longitude === 'number' && Number.isFinite(loc.longitude);
    if (hasLat && hasLng) {
      if (loc.latitude < -90 || loc.latitude > 90 || loc.longitude < -180 || loc.longitude > 180) {
        return { ok: false, error: 'GPS coordinates out of range.' };
      }
      location = {
        latitude: loc.latitude,
        longitude: loc.longitude,
        accuracyMeters:
          typeof loc.accuracyMeters === 'number' &&
          Number.isFinite(loc.accuracyMeters) &&
          loc.accuracyMeters >= 0
            ? loc.accuracyMeters
            : null,
        capturedAt:
          typeof loc.capturedAt === 'number' && Number.isFinite(loc.capturedAt)
            ? Math.round(loc.capturedAt)
            : Date.now(),
        statusLabel:
          typeof loc.statusLabel === 'string' && loc.statusLabel.trim()
            ? loc.statusLabel.trim().slice(0, 80)
            : 'captured',
      };
    } else if (typeof loc.statusLabel === 'string' && loc.statusLabel.trim()) {
      location.statusLabel = loc.statusLabel.trim().slice(0, 80);
    }
  }

  const createdAt =
    typeof payload.timestamp === 'number' && Number.isFinite(payload.timestamp)
      ? Math.round(payload.timestamp)
      : Date.now();

  const attachments = [];
  if (Array.isArray(payload.attachments)) {
    for (const raw of payload.attachments.slice(0, config.MAX_SOS_ATTACHMENTS)) {
      if (!raw || typeof raw !== 'object' || Array.isArray(raw)) continue;
      const photoId = typeof raw.photoId === 'string' ? raw.photoId.trim().slice(0, 128) : '';
      const imageUrl = typeof raw.imageUrl === 'string' ? raw.imageUrl.trim().slice(0, 256) : '';
      const thumbnailUrl =
        typeof raw.thumbnailUrl === 'string' ? raw.thumbnailUrl.trim().slice(0, 256) : imageUrl;
      const mimeType =
        typeof raw.mimeType === 'string' ? raw.mimeType.trim().slice(0, 64) : 'image/jpeg';
      const sizeBytes =
        typeof raw.sizeBytes === 'number' && Number.isFinite(raw.sizeBytes) && raw.sizeBytes >= 0
          ? Math.round(raw.sizeBytes)
          : 0;
      const uploadFailed = Boolean(raw.uploadFailed);
      const statusNote =
        typeof raw.statusNote === 'string' ? raw.statusNote.trim().slice(0, 120) : '';

      if (photoId || imageUrl || uploadFailed) {
        attachments.push({
          photoId,
          imageUrl,
          thumbnailUrl,
          mimeType,
          sizeBytes,
          uploadFailed,
          statusNote,
        });
      }
    }
  }

  return {
    ok: true,
    data: {
      alertId,
      senderDeviceId: deviceId,
      senderName,
      channelId,
      channelName,
      targetScope,
      category,
      description: rawDesc,
      zone: rawZone,
      location,
      attachments,
      createdAt,
    },
  };
}

function validateSosAckPayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Ack payload must be a JSON object.' };
  }
  const alertId = typeof payload.alertId === 'string' ? payload.alertId.trim() : '';
  const deviceId = typeof payload.deviceId === 'string' ? payload.deviceId.trim() : '';
  if (!alertId || alertId.length > config.MAX_CLIENT_MSG_ID_LENGTH) {
    return { ok: false, error: 'Valid alertId is required.' };
  }
  if (!deviceId || deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'Valid deviceId is required.' };
  }
  const deviceName =
    typeof payload.deviceName === 'string' && payload.deviceName.trim()
      ? payload.deviceName.trim().slice(0, config.MAX_DEVICE_ID_LENGTH)
      : deviceId;
  return { ok: true, data: { alertId, deviceId, deviceName } };
}

function validateSosResolvePayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Resolve payload must be a JSON object.' };
  }
  const alertId = typeof payload.alertId === 'string' ? payload.alertId.trim() : '';
  const deviceId = typeof payload.deviceId === 'string' ? payload.deviceId.trim() : '';
  if (!alertId || alertId.length > config.MAX_CLIENT_MSG_ID_LENGTH) {
    return { ok: false, error: 'Valid alertId is required.' };
  }
  if (!deviceId || deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'Valid deviceId is required.' };
  }
  const resolverName =
    typeof payload.resolverName === 'string' && payload.resolverName.trim()
      ? payload.resolverName.trim().slice(0, config.MAX_DEVICE_ID_LENGTH)
      : deviceId;
  const resolutionNote =
    typeof payload.resolutionNote === 'string'
      ? payload.resolutionNote.trim().slice(0, 300)
      : '';
  return { ok: true, data: { alertId, deviceId, resolverName, resolutionNote } };
}

function validatePhotoUploadMetadata(body) {
  if (!body || typeof body !== 'object' || Array.isArray(body)) {
    return { ok: false, error: 'Photo metadata fields are required.' };
  }

  const clientMessageId =
    typeof body.clientMessageId === 'string' ? body.clientMessageId.trim() : '';
  if (!clientMessageId || clientMessageId.length > config.MAX_CLIENT_MSG_ID_LENGTH) {
    return { ok: false, error: 'Valid clientMessageId is required.' };
  }

  const deviceId = typeof body.deviceId === 'string' ? body.deviceId.trim() : '';
  if (!deviceId || deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'Valid deviceId is required.' };
  }

  const senderId =
    typeof body.senderId === 'string' && body.senderId.trim()
      ? body.senderId.trim().slice(0, config.MAX_DEVICE_ID_LENGTH)
      : deviceId;

  const channelId =
    typeof body.channelId === 'string' && body.channelId.trim()
      ? body.channelId.trim().slice(0, 64)
      : 'general';

  const caption =
    typeof body.caption === 'string' ? body.caption.trim() : '';
  if (caption.length > config.MAX_PHOTO_CAPTION_LENGTH) {
    return {
      ok: false,
      error: `Caption cannot exceed ${config.MAX_PHOTO_CAPTION_LENGTH} characters.`,
    };
  }

  const purpose = body.purpose === 'sos' ? 'sos' : 'chat';

  return {
    ok: true,
    data: {
      clientMessageId,
      deviceId,
      senderId,
      channelId,
      caption,
      purpose,
    },
  };
}

function validateChannelCreatePayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Channel create payload must be a JSON object.' };
  }
  const deviceId = typeof payload.deviceId === 'string' ? payload.deviceId.trim() : '';
  if (!deviceId || deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'Valid deviceId is required.' };
  }
  const channelName = typeof payload.channelName === 'string' ? payload.channelName.trim() : '';
  if (
    channelName.length < config.MIN_CHANNEL_NAME_LENGTH ||
    channelName.length > config.MAX_CHANNEL_NAME_LENGTH
  ) {
    return {
      ok: false,
      error: `Channel name must be between ${config.MIN_CHANNEL_NAME_LENGTH} and ${config.MAX_CHANNEL_NAME_LENGTH} characters.`,
    };
  }
  const description = typeof payload.description === 'string'
    ? payload.description.trim().slice(0, config.MAX_CHANNEL_DESC_LENGTH)
    : '';
  const rawType = typeof payload.channelType === 'string' ? payload.channelType.trim().toUpperCase() : 'DEPARTMENT';
  const channelType = ['DEPARTMENT', 'CUSTOM'].includes(rawType) ? rawType : 'CUSTOM';
  const initialMembers = Array.isArray(payload.memberDeviceIds)
    ? payload.memberDeviceIds
        .filter((d) => typeof d === 'string' && d.trim())
        .map((d) => d.trim().slice(0, config.MAX_DEVICE_ID_LENGTH))
    : [];

  return {
    ok: true,
    data: { deviceId, channelName, description, channelType, initialMembers },
  };
}

function validateChannelUpdatePayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Channel update payload must be a JSON object.' };
  }
  const deviceId = typeof payload.deviceId === 'string' ? payload.deviceId.trim() : '';
  const channelId = typeof payload.channelId === 'string' ? payload.channelId.trim() : '';
  if (!deviceId || deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'Valid deviceId is required.' };
  }
  if (!channelId || channelId.length > 64) {
    return { ok: false, error: 'Valid channelId is required.' };
  }

  let channelName;
  if (payload.channelName !== undefined) {
    if (typeof payload.channelName !== 'string') {
      return { ok: false, error: 'channelName must be a string.' };
    }
    channelName = payload.channelName.trim();
    if (
      channelName.length < config.MIN_CHANNEL_NAME_LENGTH ||
      channelName.length > config.MAX_CHANNEL_NAME_LENGTH
    ) {
      return {
        ok: false,
        error: `Channel name must be between ${config.MIN_CHANNEL_NAME_LENGTH} and ${config.MAX_CHANNEL_NAME_LENGTH} characters.`,
      };
    }
  }

  let description;
  if (payload.description !== undefined) {
    if (typeof payload.description !== 'string') {
      return { ok: false, error: 'description must be a string.' };
    }
    description = payload.description.trim().slice(0, config.MAX_CHANNEL_DESC_LENGTH);
  }

  let status;
  if (payload.status !== undefined) {
    const s = String(payload.status).trim().toUpperCase();
    if (s !== 'ACTIVE' && s !== 'ARCHIVED') {
      return { ok: false, error: 'status must be ACTIVE or ARCHIVED.' };
    }
    status = s;
  }

  return {
    ok: true,
    data: { deviceId, channelId, channelName, description, status },
  };
}

function validateChannelMembersPayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Channel member payload must be a JSON object.' };
  }
  const deviceId = typeof payload.deviceId === 'string' ? payload.deviceId.trim() : '';
  const channelId = typeof payload.channelId === 'string' ? payload.channelId.trim() : '';
  const action = typeof payload.action === 'string' ? payload.action.trim().toLowerCase() : '';
  const targetDeviceId = typeof payload.targetDeviceId === 'string' ? payload.targetDeviceId.trim() : '';
  if (!deviceId || deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'Valid deviceId is required.' };
  }
  if (!channelId || channelId.length > 64) {
    return { ok: false, error: 'Valid channelId is required.' };
  }
  if (!['add', 'remove', 'set_role', 'approve_request', 'reject_request', 'transfer_admin'].includes(action)) {
    return { ok: false, error: 'Invalid member management action.' };
  }
  if (!targetDeviceId || targetDeviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'Valid targetDeviceId is required.' };
  }
  const role = typeof payload.role === 'string' && payload.role.trim().toUpperCase() === 'MANAGER'
    ? 'MANAGER'
    : 'MEMBER';
  return {
    ok: true,
    data: { deviceId, channelId, action, targetDeviceId, role },
  };
}

function validateIdentityRegistrationPayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Registration payload must be a JSON object.' };
  }
  const deviceId = typeof payload.deviceId === 'string' ? payload.deviceId.trim() : '';
  const deviceSecret = typeof payload.deviceSecret === 'string' ? payload.deviceSecret.trim() : '';
  const fullName = typeof payload.fullName === 'string' ? payload.fullName.trim() : '';
  const employeeId = typeof payload.employeeId === 'string' ? payload.employeeId.trim() : '';
  const department = typeof payload.department === 'string' ? payload.department.trim() : '';
  const designation = typeof payload.designation === 'string' ? payload.designation.trim().slice(0, 48) : '';
  const password = typeof payload.password === 'string' ? payload.password : '';
  const requestedRole = typeof payload.role === 'string' ? payload.role.trim() : (typeof payload.globalRole === 'string' ? payload.globalRole.trim() : null);

  if (!deviceId || deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'Valid deviceId is required.' };
  }
  if (!deviceSecret || deviceSecret.length < 12 || deviceSecret.length > 128) {
    return { ok: false, error: 'Valid deviceSecret (12-128 chars) is required.' };
  }
  if (password && (password.length < 4 || password.length > 64)) {
    return { ok: false, error: 'Password must be 4-64 characters.' };
  }
  if (!fullName || fullName.length < 2 || fullName.length > 64) {
    return { ok: false, error: 'Full name must be between 2 and 64 characters.' };
  }
  if (!/^[A-Za-z0-9_-]{3,32}$/.test(employeeId)) {
    return { ok: false, error: 'Employee ID must be 3-32 characters (letters, numbers, -, _).' };
  }
  if (!department || department.length < 2 || department.length > 48) {
    return { ok: false, error: 'Department is required (2-48 characters).' };
  }

  return {
    ok: true,
    data: {
      deviceId,
      deviceSecret,
      password,
      fullName,
      employeeId,
      department,
      designation,
      requestedRole,
    },
  };
}

function validateLoginPayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Login payload must be a JSON object.' };
  }
  const employeeId = typeof payload.employeeId === 'string' ? payload.employeeId.trim() : '';
  const password = typeof payload.password === 'string' ? payload.password : '';
  const deviceId = typeof payload.deviceId === 'string' ? payload.deviceId.trim() : '';
  const deviceSecret = typeof payload.deviceSecret === 'string' ? payload.deviceSecret.trim() : '';
  if (!/^[A-Za-z0-9_-]{3,32}$/.test(employeeId)) {
    return { ok: false, error: 'Valid Employee ID is required.' };
  }
  if (!password || password.length < 1 || password.length > 64) {
    return { ok: false, error: 'Password is required.' };
  }
  if (!deviceId || deviceId.length > config.MAX_DEVICE_ID_LENGTH) {
    return { ok: false, error: 'Valid deviceId is required.' };
  }
  if (!deviceSecret || deviceSecret.length < 12 || deviceSecret.length > 128) {
    return { ok: false, error: 'Valid deviceSecret is required.' };
  }
  return { ok: true, data: { employeeId, password, deviceId, deviceSecret } };
}

function validateChangePasswordPayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Password payload must be a JSON object.' };
  }
  const currentPassword = typeof payload.currentPassword === 'string' ? payload.currentPassword : '';
  const newPassword = typeof payload.newPassword === 'string' ? payload.newPassword : '';
  if (newPassword.length < 4 || newPassword.length > 64) {
    return { ok: false, error: 'New password must be 4-64 characters.' };
  }
  return { ok: true, data: { currentPassword, newPassword } };
}

function validateSuperAdminSetupPayload(payload) {
  const base = validateIdentityRegistrationPayload(payload);
  if (!base.ok) return base;
  const setupSecret = typeof payload.setupSecret === 'string' ? payload.setupSecret.trim() : '';
  if (!setupSecret || setupSecret.length < 6 || setupSecret.length > 64) {
    return { ok: false, error: 'Valid one-time setup secret is required.' };
  }
  return {
    ok: true,
    data: {
      ...base.data,
      setupSecret,
    },
  };
}

function validateEmployeeEnrollPayload(payload) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
    return { ok: false, error: 'Employee enrollment payload must be a JSON object.' };
  }
  const employeeId = typeof payload.employeeId === 'string' ? payload.employeeId.trim() : '';
  const fullName = typeof payload.fullName === 'string' ? payload.fullName.trim() : '';
  const department = typeof payload.department === 'string' ? payload.department.trim() : '';
  const designation = typeof payload.designation === 'string' ? payload.designation.trim().slice(0, 48) : '';

  if (!/^[A-Za-z0-9_-]{3,32}$/.test(employeeId)) {
    return { ok: false, error: 'Employee ID must be 3-32 characters (letters, numbers, -, _).' };
  }
  if (!fullName || fullName.length < 2 || fullName.length > 64) {
    return { ok: false, error: 'Full name must be between 2 and 64 characters.' };
  }
  if (!department || department.length < 2 || department.length > 48) {
    return { ok: false, error: 'Department is required (2-48 characters).' };
  }

  return {
    ok: true,
    data: { employeeId, fullName, department, designation },
  };
}

module.exports = {
  validateChatSendPayload,
  validateVoiceUploadMetadata,
  validatePttControlPayload,
  validateSdpSignalingPayload,
  validateIceCandidatePayload,
  validateSosCreatePayload,
  validateSosAckPayload,
  validateSosResolvePayload,
  validatePhotoUploadMetadata,
  validateChannelCreatePayload,
  validateChannelUpdatePayload,
  validateChannelMembersPayload,
  validateIdentityRegistrationPayload,
  validateSuperAdminSetupPayload,
  validateEmployeeEnrollPayload,
  validateLoginPayload,
  validateChangePasswordPayload,
};
