'use strict';

/**
 * Persistent SQLite store for Phase 4 photo messages so reconnecting devices
 * synchronize missed chat photos cleanly. Shares the existing DatabaseSync instance.
 */
class PhotoStore {
  constructor(db) {
    this.db = db;
    this.initSchema();
  }

  initSchema() {
    this.db.exec(`
      CREATE TABLE IF NOT EXISTS photo_messages (
        message_id TEXT PRIMARY KEY,
        client_message_id TEXT NOT NULL,
        sender_id TEXT NOT NULL,
        device_id TEXT NOT NULL,
        channel_id TEXT NOT NULL DEFAULT 'general',
        image_url TEXT NOT NULL,
        thumbnail_url TEXT NOT NULL,
        mime_type TEXT NOT NULL,
        size_bytes INTEGER NOT NULL,
        caption TEXT NOT NULL DEFAULT '',
        purpose TEXT NOT NULL DEFAULT 'chat',
        created_at INTEGER NOT NULL
      );

      CREATE UNIQUE INDEX IF NOT EXISTS idx_photo_client_key
        ON photo_messages(device_id, client_message_id);
      CREATE INDEX IF NOT EXISTS idx_photo_created_at
        ON photo_messages(created_at DESC);
    `);
    try { this.db.exec('ALTER TABLE photo_messages ADD COLUMN sender_name TEXT'); } catch {}
    try { this.db.exec('ALTER TABLE photo_messages ADD COLUMN sender_employee_id TEXT'); } catch {}
  }

  findByClientKey(deviceId, clientMessageId) {
    const row = this.db
      .prepare(
        'SELECT * FROM photo_messages WHERE device_id = ? AND client_message_id = ?'
      )
      .get(deviceId, clientMessageId);
    return row ? this.hydrate(row) : null;
  }

  findAccessInfoByFilename(filename) {
    if (!filename) return null;
    const expectedUrl = `/api/photos/${filename}`;
    const row = this.db
      .prepare(
        'SELECT channel_id, purpose FROM photo_messages WHERE image_url = ? OR thumbnail_url = ? LIMIT 1'
      )
      .get(expectedUrl, expectedUrl);
    return row
      ? { channelId: row.channel_id || 'general', purpose: row.purpose || 'chat' }
      : null;
  }

  savePhotoMessage(msg) {
    const existing = this.findByClientKey(msg.deviceId, msg.clientMessageId);
    if (existing) {
      return { created: false, duplicate: true, message: existing };
    }

    this.db
      .prepare(
        `INSERT INTO photo_messages (
          message_id, client_message_id, sender_id, device_id, sender_name, sender_employee_id,
          channel_id, image_url, thumbnail_url, mime_type, size_bytes, caption, purpose, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
      )
      .run(
        msg.messageId,
        msg.clientMessageId,
        msg.senderId,
        msg.deviceId,
        msg.senderName || null,
        msg.senderEmployeeId || null,
        msg.channelId,
        msg.imageUrl,
        msg.thumbnailUrl,
        msg.mimeType,
        msg.sizeBytes,
        msg.caption || '',
        msg.purpose || 'chat',
        msg.timestamp
      );

    return {
      created: true,
      duplicate: false,
      message: this.findByClientKey(msg.deviceId, msg.clientMessageId),
    };
  }

  listRecentChatPhotos(limit = 50) {
    const rows = this.db
      .prepare(
        `SELECT * FROM photo_messages
         WHERE purpose = 'chat'
         ORDER BY created_at ASC
         LIMIT ?`
      )
      .all(limit);
    return rows.map((r) => this.hydrate(r));
  }

  hydrate(row) {
    return {
      id: row.message_id,
      messageId: row.message_id,
      clientMessageId: row.client_message_id,
      senderId: row.sender_id,
      deviceId: row.device_id,
      senderName: row.sender_name || null,
      senderEmployeeId: row.sender_employee_id || null,
      channelId: row.channel_id,
      type: 'photo',
      imageUrl: row.image_url,
      thumbnailUrl: row.thumbnail_url,
      mimeType: row.mime_type,
      sizeBytes: row.size_bytes,
      imageSize: row.size_bytes,
      caption: row.caption || '',
      purpose: row.purpose || 'chat',
      timestamp: row.created_at,
    };
  }
}

module.exports = {
  PhotoStore,
};
