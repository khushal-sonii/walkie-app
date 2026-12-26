'use strict';

const fs = require('fs');
const express = require('express');
const multer = require('multer');

const config = require('../config');
const { validatePhotoUploadMetadata } = require('../utils/validation');
const {
  ensurePhotoDir,
  generateSafePhotoFilename,
  getExtensionForPhotoMime,
  getPhotoMimeForFilename,
  resolveSafePhotoPath,
  validateActualImageFile,
  deletePhotoFileQuietly,
} = require('../utils/photoStorage');

/**
 * Express routes for offline multipart photo upload (`POST /api/photos/upload`)
 * and streaming photo/thumbnail download (`GET /api/photos/:filename`).
 *
 * @param {import('socket.io').Server} io
 * @param {import('../db/photoStore').PhotoStore} photoStore
 * @param {{ channelStore?: any, channelAccess?: any }} [deps]
 */
function createPhotoRouter(io, photoStore, deps = {}) {
  const { channelStore, channelAccess, identityStore, authMiddleware } = deps;
  const router = express.Router();
  const requireMedia = (req, res, next) =>
    authMiddleware
      ? (authMiddleware.requireMediaAuth || authMiddleware.requireAuth)(req, res, next)
      : next();
  let photoSequence = 0;

  ensurePhotoDir();

  const storage = multer.diskStorage({
    destination: (_req, _file, cb) => {
      ensurePhotoDir();
      cb(null, config.PHOTO_UPLOAD_DIR);
    },
    filename: (_req, file, cb) => {
      const prefix = file.fieldname === 'thumbnail' ? 'thumb' : 'photo';
      cb(null, generateSafePhotoFilename(prefix, file.mimetype));
    },
  });

  const upload = multer({
    storage,
    limits: {
      fileSize: config.MAX_PHOTO_FILE_BYTES,
      files: 2,
      fields: 10,
    },
    fileFilter: (_req, file, cb) => {
      const ext = getExtensionForPhotoMime(file.mimetype);
      if (!ext) {
        const err = new Error(
          `Unsupported image format (${file.mimetype || 'unknown'}). Allowed: JPEG, PNG, WebP.`
        );
        err.statusCode = 415;
        return cb(err, false);
      }
      cb(null, true);
    },
  });

  const uploadFields = upload.fields([
    { name: 'photo', maxCount: 1 },
    { name: 'thumbnail', maxCount: 1 },
  ]);

  router.post('/upload', requireMedia, (req, res) => {
    uploadFields(req, res, async (err) => {
      const photoFile = req.files?.photo?.[0] || null;
      const thumbFile = req.files?.thumbnail?.[0] || null;

      async function cleanupUploadedFiles() {
        await deletePhotoFileQuietly(photoFile?.path);
        await deletePhotoFileQuietly(thumbFile?.path);
      }

      if (err instanceof multer.MulterError) {
        await cleanupUploadedFiles();
        if (err.code === 'LIMIT_FILE_SIZE') {
          return res.status(413).json({
            ok: false,
            error: 'Image exceeds 10 MB maximum upload limit.',
          });
        }
        return res.status(400).json({ ok: false, error: err.message });
      }

      if (err) {
        await cleanupUploadedFiles();
        return res.status(err.statusCode || 400).json({
          ok: false,
          error: err.message || 'Photo upload failed.',
        });
      }

      if (!photoFile) {
        await cleanupUploadedFiles();
        return res.status(400).json({
          ok: false,
          error: 'Image file field "photo" is required.',
        });
      }

      const metaValidation = validatePhotoUploadMetadata(req.body);
      if (!metaValidation.ok) {
        await cleanupUploadedFiles();
        return res.status(400).json({
          ok: false,
          error: metaValidation.error,
        });
      }

      // Validate actual file header bytes (magic bytes), never trusting client MIME alone
      const photoSig = await validateActualImageFile(photoFile.path);
      if (!photoSig.valid) {
        await cleanupUploadedFiles();
        return res.status(415).json({
          ok: false,
          error: photoSig.reason || 'Corrupted or unsupported image file.',
        });
      }

      let validThumbPath = thumbFile?.path || null;
      if (thumbFile) {
        if (thumbFile.size > config.MAX_PHOTO_THUMB_BYTES) {
          await deletePhotoFileQuietly(thumbFile.path);
          validThumbPath = null;
        } else {
          const thumbSig = await validateActualImageFile(thumbFile.path);
          if (!thumbSig.valid) {
            await deletePhotoFileQuietly(thumbFile.path);
            validThumbPath = null;
          }
        }
      }

      const { clientMessageId, deviceId: bodyDeviceId, senderId, channelId, caption, purpose } =
        metaValidation.data;
      const bodyUser = !req.authUser && identityStore ? identityStore.getUserByDeviceId(bodyDeviceId) : null;
      if (bodyUser?.verificationStatus === 'REVOKED') {
        await cleanupUploadedFiles();
        return res.status(403).json({
          ok: false,
          error: 'Access has been revoked by an administrator.',
        });
      }
      const effectiveUser = req.authUser || (bodyUser && bodyUser.isLoggedIn ? bodyUser : null);
      const deviceId = effectiveUser ? effectiveUser.deviceId : bodyDeviceId;
      if (req.authUser && bodyDeviceId !== req.authUser.deviceId) {
        await cleanupUploadedFiles();
        return res.status(403).json({
          ok: false,
          error: 'Device identity mismatch.',
        });
      }

      if (purpose === 'chat' && channelStore) {
        const ch = channelStore.getChannelById(channelId);
        if (!ch || ch.status !== 'ACTIVE') {
          await cleanupUploadedFiles();
          return res.status(404).json({
            ok: false,
            error: `Channel "${channelId}" not found or archived.`,
          });
        }
        if (channelId !== 'general' && (!effectiveUser || effectiveUser.verificationStatus !== 'VERIFIED')) {
          await cleanupUploadedFiles();
          return res.status(403).json({
            ok: false,
            error: 'Please register/sign in to share photos in department channels.',
          });
        }
        if (channelId !== 'general' && !channelStore.isMember(channelId, deviceId)) {
          await cleanupUploadedFiles();
          return res.status(403).json({
            ok: false,
            error: `Membership required to share photos in "${ch.channelName}".`,
          });
        }
      }

      // Duplicate protection by (deviceId, clientMessageId)
      const existing = photoStore.findByClientKey(deviceId, clientMessageId);
      if (existing) {
        await cleanupUploadedFiles();
        console.log(
          `[PHOTO DEDUP] device=${deviceId} clientMessageId=${clientMessageId}`
        );
        return res.status(200).json({
          ok: true,
          duplicate: true,
          message: existing,
        });
      }

      const now = Date.now();
      photoSequence += 1;
      const messageId = `photo_${now}_${photoSequence}`;
      const imageUrl = `/api/photos/${photoFile.filename}`;
      const thumbnailUrl = validThumbPath && thumbFile
        ? `/api/photos/${thumbFile.filename}`
        : imageUrl;

      const photoMessage = {
        id: messageId,
        messageId,
        clientMessageId,
        senderId,
        deviceId,
        senderName: effectiveUser?.fullName || null,
        senderEmployeeId: effectiveUser?.employeeId || null,
        channelId,
        type: 'photo',
        imageUrl,
        thumbnailUrl,
        mimeType: photoSig.detectedMime,
        sizeBytes: photoFile.size,
        imageSize: photoFile.size,
        caption,
        purpose,
        timestamp: now,
      };

      const saved = photoStore.savePhotoMessage(photoMessage);
      if (saved.duplicate) {
        await cleanupUploadedFiles();
        return res.status(200).json({
          ok: true,
          duplicate: true,
          message: saved.message,
        });
      }

      console.log(
        `[PHOTO] id=${messageId} purpose=${purpose} channel=${channelId} device=${deviceId} mime=${photoSig.detectedMime} size=${photoFile.size}B file=${photoFile.filename} peers=${io.engine.clientsCount}`
      );

      if (purpose === 'chat') {
        if (channelAccess) {
          channelAccess.emitToChannelMembers(channelId, 'photo:message', saved.message);
        } else {
          io.emit('photo:message', saved.message);
        }
      }

      return res.status(201).json({
        ok: true,
        duplicate: false,
        message: saved.message,
      });
    });
  });

  router.get('/:filename', requireMedia, async (req, res) => {
    const safePath = resolveSafePhotoPath(req.params.filename);
    if (!safePath) {
      return res.status(400).json({
        ok: false,
        error: 'Invalid photo identifier.',
      });
    }

    if (channelAccess) {
      const accessInfo = photoStore.findAccessInfoByFilename(req.params.filename);
      if (accessInfo && accessInfo.purpose !== 'sos' && accessInfo.channelId !== 'general') {
        const requesterDeviceId = req.authUser
          ? req.authUser.deviceId
          : (req.get('X-Device-Id') ||
            (typeof req.query.deviceId === 'string' ? req.query.deviceId.trim() : ''));
        if (
          !channelAccess.canAccessChannelMedia(
            accessInfo.channelId,
            requesterDeviceId,
            accessInfo.purpose
          )
        ) {
          return res.status(403).json({
            ok: false,
            error: `Channel membership required to download photos from "${accessInfo.channelId}".`,
          });
        }
      }
    }

    try {
      const stats = await fs.promises.stat(safePath);
      if (!stats.isFile()) {
        return res.status(404).json({ ok: false, error: 'Photo not found.' });
      }

      res.setHeader('Content-Type', getPhotoMimeForFilename(req.params.filename));
      res.setHeader('Cache-Control', 'private, max-age=86400');
      res.setHeader('X-Content-Type-Options', 'nosniff');
      return res.sendFile(safePath);
    } catch (err) {
      if (err.code === 'ENOENT') {
        return res.status(404).json({
          ok: false,
          error: 'Photo not found.',
        });
      }
      console.error('[PHOTO GET ERROR]:', err.message);
      return res.status(500).json({
        ok: false,
        error: 'Failed to read photo.',
      });
    }
  });

  return router;
}

module.exports = {
  createPhotoRouter,
};
