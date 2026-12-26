'use strict';

const fs = require('fs');
const express = require('express');
const multer = require('multer');

const config = require('../config');
const { validateVoiceUploadMetadata } = require('../utils/validation');
const {
  ensureVoiceDir,
  generateSafeVoiceFilename,
  getExtensionForMime,
  getMimeForFilename,
  normalizeMimeType,
  resolveSafeVoicePath,
  deleteFileQuietly,
} = require('../utils/voiceStorage');

/**
 * Creates Express routes for multipart voice clip upload and streaming download.
 *
 * @param {import('socket.io').Server} io
 * @param {import('../utils/dedupCache').BoundedDedupCache} dedupCache
 * @param {{ channelStore?: any, messageStore?: any, channelAccess?: any }} [deps]
 */
function createVoiceRouter(io, dedupCache, deps = {}) {
  const { channelStore, messageStore, channelAccess, identityStore, authMiddleware } = deps;
  const router = express.Router();
  const requireMedia = (req, res, next) =>
    authMiddleware
      ? (authMiddleware.requireMediaAuth || authMiddleware.requireAuth)(req, res, next)
      : next();
  let voiceSequence = 0;

  ensureVoiceDir();

  const storage = multer.diskStorage({
    destination: (_req, _file, cb) => {
      ensureVoiceDir();
      cb(null, config.VOICE_UPLOAD_DIR);
    },
    filename: (_req, file, cb) => {
      cb(null, generateSafeVoiceFilename(file.mimetype));
    },
  });

  const upload = multer({
    storage,
    limits: {
      fileSize: config.MAX_VOICE_FILE_BYTES,
      files: 1,
      fields: 8,
    },
    fileFilter: (_req, file, cb) => {
      const ext = getExtensionForMime(file.mimetype);
      if (!ext) {
        const err = new Error(
          `Unsupported audio format (${file.mimetype || 'unknown'}). Allowed: m4a, mp4, aac, 3gp, ogg, webm, mp3.`
        );
        err.statusCode = 415;
        return cb(err, false);
      }
      cb(null, true);
    },
  });

  router.post('/upload', requireMedia, (req, res) => {
    upload.single('audio')(req, res, async (err) => {
      if (err instanceof multer.MulterError) {
        await deleteFileQuietly(req.file?.path);
        if (err.code === 'LIMIT_FILE_SIZE') {
          return res.status(413).json({
            ok: false,
            error: `Voice clip exceeds ${Math.round(config.MAX_VOICE_FILE_BYTES / (1024 * 1024))} MB limit.`,
          });
        }
        return res.status(400).json({ ok: false, error: err.message });
      }

      if (err) {
        await deleteFileQuietly(req.file?.path);
        return res.status(err.statusCode || 400).json({
          ok: false,
          error: err.message || 'Audio upload failed.',
        });
      }

      if (!req.file) {
        return res.status(400).json({
          ok: false,
          error: 'Audio file field "audio" is required.',
        });
      }

      if (req.file.size <= 0) {
        await deleteFileQuietly(req.file.path);
        return res.status(400).json({
          ok: false,
          error: 'Uploaded audio file is empty.',
        });
      }

      const validation = validateVoiceUploadMetadata(req.body);
      if (!validation.ok) {
        await deleteFileQuietly(req.file.path);
        return res.status(400).json({
          ok: false,
          error: validation.error,
        });
      }

      const { clientMessageId, deviceId: bodyDeviceId, senderId, channelId, durationMs } =
        validation.data;
      const bodyUser = !req.authUser && identityStore ? identityStore.getUserByDeviceId(bodyDeviceId) : null;
      if (bodyUser?.verificationStatus === 'REVOKED') {
        await deleteFileQuietly(req.file.path);
        return res.status(403).json({
          ok: false,
          error: 'Access has been revoked by an administrator.',
        });
      }
      const effectiveUser = req.authUser || (bodyUser && bodyUser.isLoggedIn ? bodyUser : null);
      const deviceId = effectiveUser ? effectiveUser.deviceId : bodyDeviceId;
      if (req.authUser && bodyDeviceId !== req.authUser.deviceId) {
        await deleteFileQuietly(req.file.path);
        return res.status(403).json({
          ok: false,
          error: 'Device identity mismatch.',
        });
      }

      if (channelStore) {
        const ch = channelStore.getChannelById(channelId);
        if (!ch || ch.status !== 'ACTIVE') {
          await deleteFileQuietly(req.file.path);
          return res.status(404).json({
            ok: false,
            error: `Channel "${channelId}" not found or archived.`,
          });
        }
        if (channelId !== 'general' && (!effectiveUser || effectiveUser.verificationStatus !== 'VERIFIED')) {
          await deleteFileQuietly(req.file.path);
          return res.status(403).json({
            ok: false,
            error: 'Please register/sign in to upload voice clips to department channels.',
          });
        }
        if (channelId !== 'general' && !channelStore.isMember(channelId, deviceId)) {
          await deleteFileQuietly(req.file.path);
          return res.status(403).json({
            ok: false,
            error: `Membership required to send voice clips to "${ch.channelName}".`,
          });
        }
      }

      const dedupKey = `${deviceId}:${clientMessageId}`;
      const existing = dedupCache.get(dedupKey);

      if (existing && existing.message) {
        await deleteFileQuietly(req.file.path);
        console.log(
          `[VOICE DEDUP] device=${deviceId} clientMessageId=${clientMessageId}`
        );
        return res.status(200).json({
          ok: true,
          duplicate: true,
          message: existing.message,
        });
      }

      const now = Date.now();
      voiceSequence += 1;
      const messageId = `voice_${now}_${voiceSequence}`;
      let voiceMessage = {
        id: messageId,
        messageId,
        clientMessageId,
        senderId,
        deviceId,
        senderName: effectiveUser?.fullName || null,
        senderEmployeeId: effectiveUser?.employeeId || null,
        channelId,
        type: 'voice',
        audioUrl: `/api/voice/${req.file.filename}`,
        duration: durationMs,
        durationMs,
        mimeType: normalizeMimeType(req.file.mimetype) || 'audio/mp4',
        sizeBytes: req.file.size,
        timestamp: now,
      };

      if (messageStore) {
        const persisted = messageStore.saveVoiceMessage(voiceMessage);
        if (persisted.duplicate) {
          await deleteFileQuietly(req.file.path);
          return res.status(200).json({
            ok: true,
            duplicate: true,
            message: persisted.message,
          });
        }
        voiceMessage = persisted.message;
      }

      dedupCache.set(dedupKey, {
        id: voiceMessage.id,
        timestamp: voiceMessage.timestamp,
        message: voiceMessage,
      });

      console.log(
        `[VOICE] id=${voiceMessage.id} channel=${channelId} device=${deviceId} duration=${durationMs}ms size=${req.file.size}B file=${req.file.filename} peers=${io.engine.clientsCount}`
      );

      if (channelAccess) {
        channelAccess.emitToChannelMembers(channelId, 'voice:message', voiceMessage);
      } else {
        io.emit('voice:message', voiceMessage);
      }

      return res.status(201).json({
        ok: true,
        message: voiceMessage,
      });
    });
  });

  router.get('/:filename', requireMedia, async (req, res) => {
    const safePath = resolveSafeVoicePath(req.params.filename);
    if (!safePath) {
      return res.status(400).json({
        ok: false,
        error: 'Invalid voice clip identifier.',
      });
    }

    if (messageStore && channelAccess) {
      const ownerChannelId = messageStore.findVoiceChannelByFilename(req.params.filename);
      if (ownerChannelId && ownerChannelId !== 'general') {
        const requesterDeviceId = req.authUser
          ? req.authUser.deviceId
          : (req.get('X-Device-Id') ||
            (typeof req.query.deviceId === 'string' ? req.query.deviceId.trim() : ''));
        if (!channelAccess.canAccessChannelMedia(ownerChannelId, requesterDeviceId, 'chat')) {
          return res.status(403).json({
            ok: false,
            error: `Channel membership required to download voice clips from "${ownerChannelId}".`,
          });
        }
      }
    }

    try {
      const stats = await fs.promises.stat(safePath);
      if (!stats.isFile()) {
        return res.status(404).json({ ok: false, error: 'Voice clip not found.' });
      }

      res.setHeader('Content-Type', getMimeForFilename(req.params.filename));
      res.setHeader('Cache-Control', 'private, max-age=3600');
      res.setHeader('X-Content-Type-Options', 'nosniff');
      return res.sendFile(safePath);
    } catch (err) {
      if (err.code === 'ENOENT') {
        return res.status(404).json({
          ok: false,
          error: 'Voice clip not found or expired.',
        });
      }
      console.error('[VOICE GET ERROR]:', err.message);
      return res.status(500).json({
        ok: false,
        error: 'Failed to read voice clip.',
      });
    }
  });

  return router;
}

module.exports = {
  createVoiceRouter,
};
