'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const config = require('../config');

const MIME_TO_EXT = {
  'image/jpeg': '.jpg',
  'image/jpg': '.jpg',
  'image/png': '.png',
  'image/webp': '.webp',
};

const EXT_TO_MIME = {
  '.jpg': 'image/jpeg',
  '.png': 'image/png',
  '.webp': 'image/webp',
};

const SAFE_PHOTO_FILENAME_REGEX =
  /^(photo|thumb)_\d+_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.(jpg|png|webp)$/i;

function normalizePhotoMime(rawMime) {
  if (typeof rawMime !== 'string') return '';
  const clean = rawMime.split(';')[0].trim().toLowerCase();
  if (clean === 'image/jpg') return 'image/jpeg';
  return clean;
}

function getExtensionForPhotoMime(rawMime) {
  const normalized = normalizePhotoMime(rawMime);
  return MIME_TO_EXT[normalized] || null;
}

function getPhotoMimeForFilename(filename) {
  const ext = path.extname(filename).toLowerCase();
  return EXT_TO_MIME[ext] || 'application/octet-stream';
}

function ensurePhotoDir() {
  fs.mkdirSync(config.PHOTO_UPLOAD_DIR, { recursive: true });
}

function generateSafePhotoFilename(prefix, mimeType) {
  const safePrefix = prefix === 'thumb' ? 'thumb' : 'photo';
  const ext = getExtensionForPhotoMime(mimeType) || '.jpg';
  return `${safePrefix}_${Date.now()}_${crypto.randomUUID()}${ext}`;
}

function resolveSafePhotoPath(filename) {
  if (typeof filename !== 'string' || !SAFE_PHOTO_FILENAME_REGEX.test(filename)) {
    return null;
  }
  const baseDir = path.resolve(config.PHOTO_UPLOAD_DIR);
  const target = path.resolve(baseDir, filename);
  if (!target.startsWith(baseDir + path.sep)) {
    return null;
  }
  return target;
}

/**
 * Reads the first 16 bytes of a file to verify its actual image signature
 * (JPEG, PNG, or WebP) rather than trusting client-declared MIME headers.
 *
 * @param {string} filePath
 * @returns {Promise<{ valid: boolean, detectedMime?: string, reason?: string }>}
 */
async function validateActualImageFile(filePath) {
  let handle = null;
  try {
    const stats = await fs.promises.stat(filePath);
    if (!stats.isFile() || stats.size < 32) {
      return { valid: false, reason: 'Image file is empty or corrupted.' };
    }

    const header = Buffer.alloc(16);
    handle = await fs.promises.open(filePath, 'r');
    const { bytesRead } = await handle.read(header, 0, 16, 0);
    if (bytesRead < 12) {
      return { valid: false, reason: 'Image header is truncated.' };
    }

    // JPEG: FF D8 FF
    if (header[0] === 0xff && header[1] === 0xd8 && header[2] === 0xff) {
      return { valid: true, detectedMime: 'image/jpeg' };
    }

    // PNG: 89 50 4E 47 0D 0A 1A 0A
    if (
      header[0] === 0x89 &&
      header[1] === 0x50 &&
      header[2] === 0x4e &&
      header[3] === 0x47 &&
      header[4] === 0x0d &&
      header[5] === 0x0a &&
      header[6] === 0x1a &&
      header[7] === 0x0a
    ) {
      return { valid: true, detectedMime: 'image/png' };
    }

    // WebP: "RIFF" .... "WEBP"
    if (
      header.toString('ascii', 0, 4) === 'RIFF' &&
      header.toString('ascii', 8, 12) === 'WEBP'
    ) {
      return { valid: true, detectedMime: 'image/webp' };
    }

    return {
      valid: false,
      reason: 'File bytes do not match JPEG, PNG, or WebP image signature.',
    };
  } catch (err) {
    return { valid: false, reason: err.message || 'Unable to inspect image file.' };
  } finally {
    if (handle) {
      try {
        await handle.close();
      } catch {}
    }
  }
}

async function deletePhotoFileQuietly(filePath) {
  if (!filePath) return;
  try {
    await fs.promises.unlink(filePath);
  } catch (err) {
    if (err.code !== 'ENOENT') {
      console.warn(`[PHOTO CLEANUP] Failed to delete ${filePath}:`, err.message);
    }
  }
}

module.exports = {
  normalizePhotoMime,
  getExtensionForPhotoMime,
  getPhotoMimeForFilename,
  ensurePhotoDir,
  generateSafePhotoFilename,
  resolveSafePhotoPath,
  validateActualImageFile,
  deletePhotoFileQuietly,
};
