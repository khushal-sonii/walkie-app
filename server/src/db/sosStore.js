'use strict';

const fs = require('fs');
const path = require('path');
const { DatabaseSync } = require('node:sqlite');

/**
 * Persistent SQLite store for industrial SOS emergency alerts and acknowledgements.
 * Survives server restarts and device disconnects.
 */
class SosStore {
  constructor(dbPath) {
    this.dbPath = dbPath;
    if (dbPath !== ':memory:') {
      fs.mkdirSync(path.dirname(dbPath), { recursive: true });
    }
    this.db = new DatabaseSync(dbPath);
    this.initSchema();
  }

  initSchema() {
    this.db.exec(`
      PRAGMA journal_mode = WAL;
      PRAGMA foreign_keys = ON;

      CREATE TABLE IF NOT EXISTS sos_alerts (
        alert_id TEXT PRIMARY KEY,
        sender_device_id TEXT NOT NULL,
        sender_name TEXT NOT NULL,
        channel_id TEXT NOT NULL DEFAULT 'general',
        category TEXT NOT NULL,
        description TEXT NOT NULL DEFAULT '',
        zone TEXT NOT NULL DEFAULT '',
        latitude REAL,
        longitude REAL,
        accuracy_meters REAL,
        location_timestamp INTEGER,
        location_status TEXT NOT NULL DEFAULT 'unavailable',
        status TEXT NOT NULL CHECK (status IN ('ACTIVE', 'ACKNOWLEDGED', 'RESOLVED')),
        created_at INTEGER NOT NULL,
        resolved_by_device_id TEXT,
        resolved_by_name TEXT,
        resolved_at INTEGER,
        resolution_note TEXT NOT NULL DEFAULT '',
        attachments_json TEXT NOT NULL DEFAULT '[]'
      );

      CREATE TABLE IF NOT EXISTS sos_acknowledgements (
        alert_id TEXT NOT NULL,
        device_id TEXT NOT NULL,
        device_name TEXT NOT NULL,
        acknowledged_at INTEGER NOT NULL,
        PRIMARY KEY (alert_id, device_id),
        FOREIGN KEY (alert_id) REFERENCES sos_alerts(alert_id) ON DELETE CASCADE
      );

      CREATE TABLE IF NOT EXISTS sos_ack_reads (
        alert_id TEXT NOT NULL,
        device_id TEXT NOT NULL,
        read_at INTEGER NOT NULL,
        PRIMARY KEY (alert_id, device_id),
        FOREIGN KEY (alert_id) REFERENCES sos_alerts(alert_id) ON DELETE CASCADE
      );

      CREATE INDEX IF NOT EXISTS idx_sos_alerts_created_at ON sos_alerts(created_at DESC);
      CREATE INDEX IF NOT EXISTS idx_sos_alerts_status ON sos_alerts(status);
    `);

    const cols = this.db.prepare('PRAGMA table_info(sos_alerts)').all();
    if (!cols.some((c) => c.name === 'attachments_json')) {
      this.db.exec(
        "ALTER TABLE sos_alerts ADD COLUMN attachments_json TEXT NOT NULL DEFAULT '[]'"
      );
    }
    if (!cols.some((c) => c.name === 'target_scope')) {
      this.db.exec(
        "ALTER TABLE sos_alerts ADD COLUMN target_scope TEXT NOT NULL DEFAULT 'ALL'"
      );
    }
    if (!cols.some((c) => c.name === 'channel_name')) {
      this.db.exec(
        "ALTER TABLE sos_alerts ADD COLUMN channel_name TEXT NOT NULL DEFAULT ''"
      );
    }
  }

  createAlert(input) {
    const existing = this.getAlertById(input.alertId);
    if (existing) {
      return { created: false, duplicate: true, alert: existing };
    }

    const now = Number.isFinite(input.createdAt) ? input.createdAt : Date.now();
    const loc = input.location || {};
    const attachmentsJson = JSON.stringify(Array.isArray(input.attachments) ? input.attachments : []);

    this.db
      .prepare(
        `INSERT INTO sos_alerts (
          alert_id, sender_device_id, sender_name, channel_id, channel_name, target_scope, category,
          description, zone, latitude, longitude, accuracy_meters,
          location_timestamp, location_status, status, created_at, attachments_json
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?)`
      )
      .run(
        input.alertId,
        input.senderDeviceId,
        input.senderName,
        input.channelId,
        input.channelName || '',
        input.targetScope === 'CHANNEL' ? 'CHANNEL' : 'ALL',
        input.category,
        input.description,
        input.zone,
        loc.latitude ?? null,
        loc.longitude ?? null,
        loc.accuracyMeters ?? null,
        loc.capturedAt ?? null,
        loc.statusLabel || 'unavailable',
        now,
        attachmentsJson
      );

    return {
      created: true,
      duplicate: false,
      alert: this.getAlertById(input.alertId),
    };
  }

  acknowledgeAlert(alertId, deviceId, deviceName) {
    this.db.exec('BEGIN IMMEDIATE');
    try {
      const alertRow = this.db
        .prepare('SELECT * FROM sos_alerts WHERE alert_id = ?')
        .get(alertId);

      if (!alertRow) {
        this.db.exec('ROLLBACK');
        return { ok: false, reason: 'not_found', error: 'SOS alert not found.' };
      }

      if (alertRow.status === 'RESOLVED') {
        this.db.exec('COMMIT');
        return {
          ok: false,
          reason: 'already_resolved',
          error: 'This SOS alert is already resolved.',
          alert: this.hydrateAlert(alertRow),
        };
      }

      const existingAck = this.db
        .prepare(
          'SELECT * FROM sos_acknowledgements WHERE alert_id = ? AND device_id = ?'
        )
        .get(alertId, deviceId);

      const now = Date.now();
      let duplicateAck = false;

      if (existingAck) {
        duplicateAck = true;
      } else {
        this.db
          .prepare(
            'INSERT INTO sos_acknowledgements (alert_id, device_id, device_name, acknowledged_at) VALUES (?, ?, ?, ?)'
          )
          .run(alertId, deviceId, deviceName, now);
      }

      if (alertRow.status === 'ACTIVE') {
        this.db
          .prepare("UPDATE sos_alerts SET status = 'ACKNOWLEDGED' WHERE alert_id = ?")
          .run(alertId);
      }

      this.db.exec('COMMIT');

      const updated = this.getAlertById(alertId);
      const ackRecord =
        updated.acknowledgements.find((a) => a.deviceId === deviceId) || null;

      return {
        ok: true,
        duplicateAck,
        acknowledgement: ackRecord,
        alert: updated,
      };
    } catch (err) {
      try {
        this.db.exec('ROLLBACK');
      } catch {}
      throw err;
    }
  }

  markAckRead(alertId, deviceId, readAt = Date.now()) {
    const existing = this.getAlertById(alertId);
    if (!existing) {
      return { ok: false, error: 'SOS alert not found.' };
    }
    const cleanReadAt = Number.isFinite(Number(readAt)) ? Number(readAt) : Date.now();
    this.db
      .prepare(
        `INSERT INTO sos_ack_reads (alert_id, device_id, read_at)
         VALUES (?, ?, ?)
         ON CONFLICT(alert_id, device_id) DO UPDATE SET read_at = MAX(sos_ack_reads.read_at, excluded.read_at)`
      )
      .run(alertId, deviceId, cleanReadAt);

    return {
      ok: true,
      alert: this.getAlertById(alertId),
    };
  }

  resolveAlert(alertId, resolverDeviceId, resolverName, resolutionNote) {
    this.db.exec('BEGIN IMMEDIATE');
    try {
      const alertRow = this.db
        .prepare('SELECT * FROM sos_alerts WHERE alert_id = ?')
        .get(alertId);

      if (!alertRow) {
        this.db.exec('ROLLBACK');
        return { ok: false, reason: 'not_found', error: 'SOS alert not found.' };
      }

      if (alertRow.status === 'RESOLVED') {
        this.db.exec('COMMIT');
        return {
          ok: true,
          alreadyResolved: true,
          alert: this.hydrateAlert(alertRow),
        };
      }

      const now = Date.now();
      this.db
        .prepare(
          `UPDATE sos_alerts
           SET status = 'RESOLVED',
               resolved_by_device_id = ?,
               resolved_by_name = ?,
               resolved_at = ?,
               resolution_note = ?
           WHERE alert_id = ?`
        )
        .run(resolverDeviceId, resolverName, now, resolutionNote || '', alertId);

      this.db.exec('COMMIT');
      return {
        ok: true,
        alreadyResolved: false,
        alert: this.getAlertById(alertId),
      };
    } catch (err) {
      try {
        this.db.exec('ROLLBACK');
      } catch {}
      throw err;
    }
  }

  getAlertById(alertId) {
    const row = this.db
      .prepare('SELECT * FROM sos_alerts WHERE alert_id = ?')
      .get(alertId);
    if (!row) return null;
    return this.hydrateAlert(row);
  }

  listAlerts(limit = 100) {
    const rows = this.db
      .prepare(
        `SELECT * FROM sos_alerts
         ORDER BY
           CASE status WHEN 'ACTIVE' THEN 0 WHEN 'ACKNOWLEDGED' THEN 1 ELSE 2 END,
           created_at DESC
         LIMIT ?`
      )
      .all(limit);
    return rows.map((row) => this.hydrateAlert(row));
  }

  hydrateAlert(row) {
    const ackRows = this.db
      .prepare(
        `SELECT device_id, device_name, acknowledged_at
         FROM sos_acknowledgements
         WHERE alert_id = ?
         ORDER BY acknowledged_at ASC`
      )
      .all(row.alert_id);

    const readRows = this.db
      .prepare(
        `SELECT device_id, read_at
         FROM sos_ack_reads
         WHERE alert_id = ?`
      )
      .all(row.alert_id);

    const ackReadByDevice = {};
    for (const rr of readRows) {
      ackReadByDevice[rr.device_id] = rr.read_at;
    }

    const hasCoordinates =
      typeof row.latitude === 'number' && typeof row.longitude === 'number';

    return {
      alertId: row.alert_id,
      senderDeviceId: row.sender_device_id,
      senderName: row.sender_name,
      channelId: row.channel_id,
      channelName: row.channel_name || '',
      targetScope: row.target_scope === 'CHANNEL' ? 'CHANNEL' : 'ALL',
      category: row.category,
      description: row.description || '',
      zone: row.zone || '',
      location: {
        latitude: hasCoordinates ? row.latitude : null,
        longitude: hasCoordinates ? row.longitude : null,
        accuracyMeters:
          typeof row.accuracy_meters === 'number' ? row.accuracy_meters : null,
        capturedAt:
          typeof row.location_timestamp === 'number' ? row.location_timestamp : null,
        statusLabel: row.location_status || 'unavailable',
      },
      status: row.status,
      timestamp: row.created_at,
      createdAt: row.created_at,
      acknowledgements: ackRows.map((a) => ({
        deviceId: a.device_id,
        deviceName: a.device_name,
        acknowledgedAt: a.acknowledged_at,
      })),
      ackReadByDevice,
      resolvedByDeviceId: row.resolved_by_device_id || null,
      resolvedByName: row.resolved_by_name || null,
      resolvedAt: typeof row.resolved_at === 'number' ? row.resolved_at : null,
      resolutionNote: row.resolution_note || '',
      attachments: (() => {
        try {
          const parsed = JSON.parse(row.attachments_json || '[]');
          return Array.isArray(parsed) ? parsed : [];
        } catch {
          return [];
        }
      })(),
    };
  }

  close() {
    this.db.close();
  }
}

module.exports = {
  SosStore,
};
