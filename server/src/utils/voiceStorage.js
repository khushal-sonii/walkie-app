'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const config = require('../config');

const MIME_TO_EXT = {
  'audio/mp4': '.m4a',
  'audio/m4a': '.m4a',
  'audio/x-m4a': '.m4a',
  'audio/aac': '.aac',
  'audio/3gpp': '.3gp',
  'audio/ogg': '.ogg',
  'audio/webm': '.webm',
  'audio/mpeg': '.mp3',
};

const EXT_TO_MIME = {
  '.m4a': 'audio/mp4',
  '.aac': 'audio/aac',
  '.3gp': 'audio/3gpp',
  '.ogg': 'audio/ogg',
  '.webm': 'audio/webm',
  '.mp3': 'audio/mpeg',
};

const SAFE_VOICE_FILENAME_REGEX =
  /^voice_\d+_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.(m4a|aac|3gp|ogg|webm|mp3)$/i;

function normalizeMimeType(rawMime) {
  if (typeof rawMime !== 'string') return '';
  return rawMime.split(';')[0].trim().toLowerCase();
}

function getExtensionForMime(rawMime) {
  const normalized = normalizeMimeType(rawMime);
  return MIME_TO_EXT[normalized] || null;
}

function getMimeForFilename(filename) {
  const ext = path.extname(filename).toLowerCase();
  return EXT_TO_MIME[ext] || 'application/octet-stream';
}

function ensureVoiceDir() {
  fs.mkdirSync(config.VOICE_UPLOAD_DIR, { recursive: true });
}

function generateSafeVoiceFilename(mimeType) {
  const ext = getExtensionForMime(mimeType) || '.m4a';
  return `voice_${Date.now()}_${crypto.randomUUID()}${ext}`;
}

function resolveSafeVoicePath(filename) {
  if (typeof filename !== 'string' || !SAFE_VOICE_FILENAME_REGEX.test(filename)) {
    return null;
  }
  const baseDir = path.resolve(config.VOICE_UPLOAD_DIR);
  const target = path.resolve(baseDir, filename);
  if (!target.startsWith(baseDir + path.sep)) {
    return null;
  }
  return target;
}

async function deleteFileQuietly(filePath) {
  if (!filePath) return;
  try {
    await fs.promises.unlink(filePath);
  } catch (err) {
    if (err.code !== 'ENOENT') {
      console.warn(`[VOICE CLEANUP] Failed to delete ${filePath}:`, err.message);
    }
  }
}

async function cleanupExpiredVoiceFiles() {
  ensureVoiceDir();
  const cutoffMs = Date.now() - config.VOICE_RETENTION_MS;
  let removedCount = 0;

  try {
    const entries = await fs.promises.readdir(config.VOICE_UPLOAD_DIR, {
      withFileTypes: true,
    });

    for (const entry of entries) {
      if (!entry.isFile()) continue;
      const safePath = resolveSafeVoicePath(entry.name);
      if (!safePath) continue;

      try {
        const stats = await fs.promises.stat(safePath);
        if (stats.mtimeMs < cutoffMs) {
          await fs.promises.unlink(safePath);
          removedCount += 1;
        }
      } catch (err) {
        if (err.code !== 'ENOENT') {
          console.warn(`[VOICE CLEANUP] Could not inspect ${entry.name}:`, err.message);
        }
      }
    }

    if (removedCount > 0) {
      console.log(`[VOICE CLEANUP] Removed ${removedCount} expired voice clip(s).`);
    }
  } catch (err) {
    console.warn('[VOICE CLEANUP] Failed to scan voice directory:', err.message);
  }

  return removedCount;
}

function startVoiceCleanupScheduler() {
  cleanupExpiredVoiceFiles();
  const timer = setInterval(() => {
    cleanupExpiredVoiceFiles();
  }, config.VOICE_CLEANUP_INTERVAL_MS);
  timer.unref();
  return timer;
}

module.exports = {
  normalizeMimeType,
  getExtensionForMime,
  getMimeForFilename,
  ensureVoiceDir,
  generateSafeVoiceFilename,
  resolveSafeVoicePath,
  deleteFileQuietly,
  cleanupExpiredVoiceFiles,
  startVoiceCleanupScheduler,
};
