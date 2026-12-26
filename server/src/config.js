'use strict';

const path = require('path');

module.exports = {
  PORT: Number(process.env.PORT) || 3000,
  HOST: '0.0.0.0',
  MIN_MESSAGE_LENGTH: 1,
  MAX_MESSAGE_LENGTH: 1000,
  MAX_DEVICE_ID_LENGTH: 64,
  MAX_CLIENT_MSG_ID_LENGTH: 128,
  DEDUP_CACHE_LIMIT: 500,
  PING_INTERVAL_MS: 10000,
  PING_TIMEOUT_MS: 5000,

  // Phase 2: Push-to-Talk Voice Clip Settings
  VOICE_UPLOAD_DIR: path.join(__dirname, '..', 'uploads', 'voice'),
  MAX_VOICE_FILE_BYTES: 5 * 1024 * 1024, // 5 MB max per clip
  MIN_VOICE_DURATION_MS: 300,
  MAX_VOICE_DURATION_MS: 120000, // 2 minutes max
  VOICE_RETENTION_MS: 24 * 60 * 60 * 1000, // 24-hour conservative retention
  VOICE_CLEANUP_INTERVAL_MS: 30 * 60 * 1000, // Run cleanup every 30 minutes

  // Phase 4: Persistent SOS SQLite Store
  SOS_DB_PATH: process.env.SOS_DB_PATH || path.join(__dirname, '..', 'data', 'walkie.db'),
  SOS_CATEGORIES: [
    'Accident',
    'Fire',
    'Medical Emergency',
    'Machine Failure',
    'Security Emergency',
    'Other',
  ],
  MAX_SOS_DESCRIPTION_LENGTH: 500,
  MAX_SOS_ZONE_LENGTH: 120,

  // Phase 4 Addendum: Offline Photo Sharing
  PHOTO_UPLOAD_DIR: path.join(__dirname, '..', 'uploads', 'photos'),
  MAX_PHOTO_FILE_BYTES: 10 * 1024 * 1024, // 10 MB max per image
  MAX_PHOTO_THUMB_BYTES: 1 * 1024 * 1024, // 1 MB max per thumbnail
  MAX_PHOTO_CAPTION_LENGTH: 300,
  MAX_SOS_ATTACHMENTS: 5,

  // Phase 5: Group Channels & Department Communication
  MIN_CHANNEL_NAME_LENGTH: 2,
  MAX_CHANNEL_NAME_LENGTH: 40,
  MAX_CHANNEL_DESC_LENGTH: 200,
  MAX_CHANNEL_HISTORY_LIMIT: 100,
  DEFAULT_CHANNEL_ID: 'general',
  PROTECTED_CHANNEL_IDS: ['general', 'emergency'],

  // Phase 6: Automatic Local Server Discovery (mDNS + UDP Broadcast Fallback)
  DISCOVERY_SERVICE_TYPE: '_walkielink._tcp',
  DISCOVERY_UDP_PORT: Number(process.env.DISCOVERY_UDP_PORT) || 41234,
  MDNS_GROUP: '224.0.0.251',
  MDNS_PORT: 5353,
  ENABLE_LOCAL_DISCOVERY: process.env.DISABLE_LOCAL_DISCOVERY !== '1',
};
