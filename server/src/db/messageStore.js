'use strict';

/**
 * Persistent SQLite store for channel-scoped text and voice clip messages.
 * Shares `DatabaseSync` with SosStore/ChannelStore/PhotoStore so all chat history
 * (text, voice, photo) survives server restarts and reconnects cleanly.
 */
class MessageStore {
  constructor(db) {
    this.db = db;
    this.initSchema();
  }

  initSchema() {
    this.db.exec(`
      CREATE TABLE IF NOT EXISTS chat_messages (
        message_id TEXT PRIMARY KEY,
        client_message_id TEXT NOT NULL,
        sender_id TEXT NOT NULL,
        device_id TEXT NOT NULL,
        channel_id TEXT NOT NULL DEFAULT 'general',
        type TEXT NOT NULL CHECK (type IN ('text', 'voice')),
        text TEXT NOT NULL DEFAULT '',
        audio_url TEXT,
        duration_ms INTEGER NOT NULL DEFAULT 0,
        mime_type TEXT,
        size_bytes INTEGER NOT NULL DEFAULT 0,
        created_at INTEGER NOT NULL
      );

      CREATE UNIQUE INDEX IF NOT EXISTS idx_chat_msg_client_key
        ON chat_messages(device_id, client_message_id);
      CREATE INDEX IF NOT EXISTS idx_chat_msg_channel_created
        ON chat_messages(channel_id, created_at ASC);
    `);
    try { this.db.exec('ALTER TABLE chat_messages ADD COLUMN sender_name TEXT'); } catch {}
    try { this.db.exec('ALTER TABLE chat_messages ADD COLUMN sender_employee_id TEXT'); } catch {}
  }

  findByClientKey(deviceId, clientMessageId) {
    const row = this.db
      .prepare(
        'SELECT * FROM chat_messages WHERE device_id = ? AND client_message_id = ?'
      )
      .get(deviceId, clientMessageId);
    return row ? this.hydrate(row) : null;
  }

  findVoiceChannelByFilename(filename) {
    if (!filename) return null;
    const expectedUrl = `/api/voice/${filename}`;
    const row = this.db
      .prepare('SELECT channel_id FROM chat_messages WHERE audio_url = ? LIMIT 1')
      .get(expectedUrl);
    return row?.channel_id || null;
  }

  saveTextMessage(msg) {
    const existing = this.findByClientKey(msg.deviceId, msg.clientMessageId);
    if (existing) {
      return { created: false, duplicate: true, message: existing };
    }

    this.db
      .prepare(
        `INSERT INTO chat_messages (
          message_id, client_message_id, sender_id, device_id, sender_name, sender_employee_id,
          channel_id, type, text, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, 'text', ?, ?)`
      )
      .run(
        msg.id,
        msg.clientMessageId,
        msg.senderId,
        msg.deviceId,
        msg.senderName || null,
        msg.senderEmployeeId || null,
        msg.channelId || 'general',
        msg.text,
        msg.timestamp
      );

    return {
      created: true,
      duplicate: false,
      message: this.findByClientKey(msg.deviceId, msg.clientMessageId),
    };
  }

  saveVoiceMessage(msg) {
    const existing = this.findByClientKey(msg.deviceId, msg.clientMessageId);
    if (existing) {
      return { created: false, duplicate: true, message: existing };
    }

    this.db
      .prepare(
        `INSERT INTO chat_messages (
          message_id, client_message_id, sender_id, device_id, sender_name, sender_employee_id,
          channel_id, type, text, audio_url, duration_ms, mime_type, size_bytes, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, 'voice', '', ?, ?, ?, ?, ?)`
      )
      .run(
        msg.messageId,
        msg.clientMessageId,
        msg.senderId,
        msg.deviceId,
        msg.senderName || null,
        msg.senderEmployeeId || null,
        msg.channelId || 'general',
        msg.audioUrl,
        msg.durationMs || 0,
        msg.mimeType || 'audio/mp4',
        msg.sizeBytes || 0,
        msg.timestamp
      );

    return {
      created: true,
      duplicate: false,
      message: this.findByClientKey(msg.deviceId, msg.clientMessageId),
    };
  }

  listMessagesForChannel(channelId, limit = 100) {
    const textVoiceRows = this.db
      .prepare(
        `SELECT * FROM chat_messages
         WHERE channel_id = ?
         ORDER BY created_at DESC
         LIMIT ?`
      )
      .all(channelId, limit);

    const photoRows = this.db
      .prepare(
        `SELECT * FROM photo_messages
         WHERE purpose = 'chat' AND channel_id = ?
         ORDER BY created_at DESC
         LIMIT ?`
      )
      .all(channelId, limit);

    const combined = [
      ...textVoiceRows.map((r) => this.hydrate(r)),
      ...photoRows.map((r) => ({
        id: r.message_id,
        messageId: r.message_id,
        clientMessageId: r.client_message_id,
        senderId: r.sender_id,
        deviceId: r.device_id,
        senderName: r.sender_name || null,
        senderEmployeeId: r.sender_employee_id || null,
        channelId: r.channel_id,
        type: 'photo',
        imageUrl: r.image_url,
        thumbnailUrl: r.thumbnail_url,
        mimeType: r.mime_type,
        sizeBytes: r.size_bytes,
        imageSize: r.size_bytes,
        caption: r.caption || '',
        purpose: r.purpose || 'chat',
        timestamp: r.created_at,
      })),
    ];

    combined.sort((a, b) => a.timestamp - b.timestamp);
    if (combined.length > limit) {
      return combined.slice(combined.length - limit);
    }
    return combined;
  }

  hydrate(row) {
    if (row.type === 'voice') {
      return {
        id: row.message_id,
        messageId: row.message_id,
        clientMessageId: row.client_message_id,
        senderId: row.sender_id,
        deviceId: row.device_id,
        senderName: row.sender_name || null,
        senderEmployeeId: row.sender_employee_id || null,
        channelId: row.channel_id,
        type: 'voice',
        audioUrl: row.audio_url,
        duration: row.duration_ms,
        durationMs: row.duration_ms,
        mimeType: row.mime_type || 'audio/mp4',
        sizeBytes: row.size_bytes || 0,
        timestamp: row.created_at,
      };
    }

    return {
      id: row.message_id,
      clientMessageId: row.client_message_id,
      senderId: row.sender_id,
      deviceId: row.device_id,
      senderName: row.sender_name || null,
      senderEmployeeId: row.sender_employee_id || null,
      channelId: row.channel_id,
      type: 'text',
      text: row.text || '',
      timestamp: row.timestamp || row.created_at,
    };
  }
}

module.exports = {
  MessageStore,
};
