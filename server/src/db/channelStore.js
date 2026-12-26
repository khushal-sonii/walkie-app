'use strict';

const crypto = require('crypto');

const INITIAL_CHANNELS = [
  {
    channelId: 'general',
    channelName: 'General',
    description: 'Plant-wide default announcements and all-hands channel',
    channelType: 'DEFAULT',
    protectedFlag: 1,
  },
  {
    channelId: 'production',
    channelName: 'Production',
    description: 'Assembly line, fabrication floor, and shift handovers',
    channelType: 'DEPARTMENT',
    protectedFlag: 0,
  },
  {
    channelId: 'maintenance',
    channelName: 'Maintenance',
    description: 'Machinery repair, electrical utilities, and inspections',
    channelType: 'DEPARTMENT',
    protectedFlag: 0,
  },
  {
    channelId: 'safety',
    channelName: 'Safety',
    description: 'HSE compliance, PPE checks, and hazard mitigation',
    channelType: 'DEPARTMENT',
    protectedFlag: 0,
  },
  {
    channelId: 'security',
    channelName: 'Security',
    description: 'Gate access, perimeter patrol, and incident response',
    channelType: 'DEPARTMENT',
    protectedFlag: 0,
  },
  {
    channelId: 'emergency',
    channelName: 'Emergency',
    description: 'Protected emergency coordination and escalation channel',
    channelType: 'EMERGENCY',
    protectedFlag: 1,
  },
];

/**
 * Persistent SQLite store for Phase 5 Group Channels, memberships, roles,
 * join requests, and known devices. Shares `DatabaseSync` with SosStore.
 */
class ChannelStore {
  constructor(db) {
    this.db = db;
    this.initSchema();
    this.seedInitialChannels();
  }

  initSchema() {
    this.db.exec(`
      CREATE TABLE IF NOT EXISTS channels (
        channel_id TEXT PRIMARY KEY,
        channel_name TEXT NOT NULL,
        description TEXT NOT NULL DEFAULT '',
        channel_type TEXT NOT NULL CHECK (channel_type IN ('DEFAULT', 'DEPARTMENT', 'EMERGENCY', 'CUSTOM')),
        created_at INTEGER NOT NULL,
        created_by TEXT NOT NULL DEFAULT 'system',
        status TEXT NOT NULL CHECK (status IN ('ACTIVE', 'ARCHIVED')) DEFAULT 'ACTIVE',
        protected INTEGER NOT NULL DEFAULT 0
      );

      CREATE UNIQUE INDEX IF NOT EXISTS idx_channels_active_name_nocase
        ON channels(LOWER(channel_name))
        WHERE status = 'ACTIVE';

      CREATE TABLE IF NOT EXISTS channel_members (
        channel_id TEXT NOT NULL,
        device_id TEXT NOT NULL,
        role TEXT NOT NULL CHECK (role IN ('MANAGER', 'MEMBER')) DEFAULT 'MEMBER',
        joined_at INTEGER NOT NULL,
        added_by TEXT NOT NULL DEFAULT 'system',
        PRIMARY KEY (channel_id, device_id),
        FOREIGN KEY (channel_id) REFERENCES channels(channel_id) ON DELETE CASCADE
      );

      CREATE TABLE IF NOT EXISTS channel_join_requests (
        channel_id TEXT NOT NULL,
        device_id TEXT NOT NULL,
        requested_at INTEGER NOT NULL,
        status TEXT NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')) DEFAULT 'PENDING',
        PRIMARY KEY (channel_id, device_id),
        FOREIGN KEY (channel_id) REFERENCES channels(channel_id) ON DELETE CASCADE
      );

      CREATE TABLE IF NOT EXISTS known_devices (
        device_id TEXT PRIMARY KEY,
        first_seen_at INTEGER NOT NULL,
        last_seen_at INTEGER NOT NULL
      );

      CREATE INDEX IF NOT EXISTS idx_channel_members_device
        ON channel_members(device_id);
    `);
  }

  seedInitialChannels() {
    const now = Date.now();
    const stmt = this.db.prepare(
      `INSERT OR IGNORE INTO channels (
        channel_id, channel_name, description, channel_type, created_at, created_by, status, protected
      ) VALUES (?, ?, ?, ?, ?, 'system', 'ACTIVE', ?)`
    );
    for (const ch of INITIAL_CHANNELS) {
      stmt.run(
        ch.channelId,
        ch.channelName,
        ch.description,
        ch.channelType,
        now,
        ch.protectedFlag
      );
    }
  }

  recordKnownDevice(deviceId) {
    if (!deviceId) return;
    const now = Date.now();
    this.db
      .prepare(
        `INSERT INTO known_devices (device_id, first_seen_at, last_seen_at)
         VALUES (?, ?, ?)
         ON CONFLICT(device_id) DO UPDATE SET last_seen_at = excluded.last_seen_at`
      )
      .run(deviceId, now, now);
  }

  listKnownDeviceIds() {
    const rows = this.db
      .prepare('SELECT device_id FROM known_devices ORDER BY last_seen_at DESC')
      .all();
    return rows.map((r) => r.device_id);
  }

  /**
   * Ensures every registered device belongs to the always-open General channel
   * and records the unit in `known_devices`.
   */
  ensureDefaultMemberships(deviceId) {
    if (!deviceId) return;
    this.recordKnownDevice(deviceId);
    const now = Date.now();
    this.db
      .prepare(
        `INSERT OR IGNORE INTO channel_members (channel_id, device_id, role, joined_at, added_by)
         VALUES ('general', ?, 'MEMBER', ?, 'system')`
      )
      .run(deviceId, now);
  }

  getChannelById(channelId) {
    const row = this.db
      .prepare('SELECT * FROM channels WHERE channel_id = ?')
      .get(channelId);
    return row ? this.hydrateChannel(row) : null;
  }

  listChannels({ includeArchived = false } = {}) {
    const rows = includeArchived
      ? this.db
          .prepare(
            `SELECT * FROM channels
             ORDER BY
               CASE channel_id WHEN 'general' THEN 0 WHEN 'emergency' THEN 1 ELSE 2 END,
               created_at ASC`
          )
          .all()
      : this.db
          .prepare(
            `SELECT * FROM channels
             WHERE status = 'ACTIVE'
             ORDER BY
               CASE channel_id WHEN 'general' THEN 0 WHEN 'emergency' THEN 1 ELSE 2 END,
               created_at ASC`
          )
          .all();
    return rows.map((r) => this.hydrateChannel(r));
  }

  isMember(channelId, deviceId) {
    if (!channelId || !deviceId) return false;
    if (channelId === 'general') return true;
    const row = this.db
      .prepare(
        'SELECT 1 FROM channel_members WHERE channel_id = ? AND device_id = ?'
      )
      .get(channelId, deviceId);
    return Boolean(row);
  }

  isManager(channelId, deviceId) {
    if (!channelId || !deviceId) return false;
    const row = this.db
      .prepare(
        "SELECT role FROM channel_members WHERE channel_id = ? AND device_id = ? AND role = 'MANAGER'"
      )
      .get(channelId, deviceId);
    return Boolean(row);
  }

  getChannelMemberCount(channelId) {
    const row = this.db
      .prepare('SELECT COUNT(*) AS cnt FROM channel_members WHERE channel_id = ?')
      .get(channelId);
    return Number(row?.cnt || 0);
  }

  getChannelManagerCount(channelId) {
    const row = this.db
      .prepare(
        "SELECT COUNT(*) AS cnt FROM channel_members WHERE channel_id = ? AND role = 'MANAGER'"
      )
      .get(channelId);
    return Number(row?.cnt || 0);
  }

  createChannel({ channelName, description, channelType = 'CUSTOM', createdBy, actorGlobalRole = 'WORKER', initialManagerDeviceId = null }) {
    if (actorGlobalRole !== 'SUPER_ADMIN') {
      return {
        ok: false,
        error: 'Only Super Admin can create departments or channels.',
      };
    }

    const duplicate = this.db
      .prepare(
        "SELECT channel_id FROM channels WHERE LOWER(channel_name) = LOWER(?) AND status = 'ACTIVE'"
      )
      .get(channelName);
    if (duplicate) {
      return {
        ok: false,
        error: `Channel "${channelName}" already exists.`,
      };
    }

    const slug = channelName
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '_')
      .replace(/^_+|_+$/g, '')
      .slice(0, 20) || 'channel';
    const shortRand = crypto.randomUUID().replace(/-/g, '').slice(0, 6);
    const channelId = `ch_${slug}_${shortRand}`;
    const now = Date.now();
    const managerId = initialManagerDeviceId || createdBy;

    this.recordKnownDevice(createdBy);
    if (managerId !== createdBy) {
      this.recordKnownDevice(managerId);
    }

    this.db.exec('BEGIN IMMEDIATE');
    try {
      this.db
        .prepare(
          `INSERT INTO channels (
            channel_id, channel_name, description, channel_type, created_at, created_by, status, protected
          ) VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', 0)`
        )
        .run(channelId, channelName, description || '', channelType, now, createdBy);

      this.db
        .prepare(
          `INSERT INTO channel_members (channel_id, device_id, role, joined_at, added_by)
           VALUES (?, ?, 'MANAGER', ?, ?)`
        )
        .run(channelId, managerId, now, createdBy);

      if (managerId !== createdBy) {
        this.db
          .prepare(
            `INSERT INTO channel_members (channel_id, device_id, role, joined_at, added_by)
             VALUES (?, ?, 'MEMBER', ?, ?)`
          )
          .run(channelId, createdBy, now, createdBy);
      }

      this.db.exec('COMMIT');
    } catch (err) {
      try {
        this.db.exec('ROLLBACK');
      } catch {}
      return { ok: false, error: err.message || 'Unable to create channel.' };
    }

    return { ok: true, channel: this.getChannelById(channelId) };
  }

  updateChannel({ channelId, actorDeviceId, actorGlobalRole = 'WORKER', channelName, description, status }) {
    const existing = this.getChannelById(channelId);
    if (!existing) {
      return { ok: false, error: 'Channel not found.' };
    }

    if (!this.canManageChannel(existing, actorDeviceId, actorGlobalRole)) {
      return {
        ok: false,
        error: `Only Super Admin or assigned Department Admin can update "${existing.channelName}".`,
      };
    }

    if (status === 'ARCHIVED') {
      if (actorGlobalRole !== 'SUPER_ADMIN') {
        return { ok: false, error: 'Only Super Admin can archive departments or channels.' };
      }
      if (existing.protected || existing.channelId === 'emergency' || existing.channelId === 'general') {
        return {
          ok: false,
          error: `Channel "${existing.channelName}" is protected and cannot be archived or deleted.`,
        };
      }
    }

    const nextName = channelName !== undefined ? channelName : existing.channelName;
    if (
      channelName !== undefined &&
      existing.protected &&
      nextName.toLowerCase() !== existing.channelName.toLowerCase()
    ) {
      return {
        ok: false,
        error: `Protected channel "${existing.channelName}" cannot be renamed.`,
      };
    }

    if (channelName !== undefined && nextName.toLowerCase() !== existing.channelName.toLowerCase()) {
      const conflict = this.db
        .prepare(
          "SELECT channel_id FROM channels WHERE LOWER(channel_name) = LOWER(?) AND channel_id != ? AND status = 'ACTIVE'"
        )
        .get(nextName, channelId);
      if (conflict) {
        return { ok: false, error: `Channel "${nextName}" already exists.` };
      }
    }

    const nextDesc = description !== undefined ? description : existing.description;
    const nextStatus = status !== undefined ? status : existing.status;

    this.db
      .prepare(
        `UPDATE channels
         SET channel_name = ?, description = ?, status = ?
         WHERE channel_id = ?`
      )
      .run(nextName, nextDesc, nextStatus, channelId);

    return { ok: true, channel: this.getChannelById(channelId) };
  }

  /**
   * Validates or requests channel access with server-side verification & RBAC.
   * - `general`: open to active devices.
   * - `SUPER_ADMIN`: can enter/manage any active department channel.
   * - Workers & Department Admins without existing membership on restricted
   *   channels must be VERIFIED and request approval (no auto-bootstrap).
   */
  joinChannel({
    channelId,
    deviceId,
    requestOnly = false,
    actorGlobalRole = 'WORKER',
    verificationStatus = 'UNVERIFIED',
  }) {
    const channel = this.getChannelById(channelId);
    if (!channel) {
      return { ok: false, code: 'NOT_FOUND', error: 'Channel not found.' };
    }
    if (channel.status !== 'ACTIVE') {
      return { ok: false, code: 'ARCHIVED', error: `Channel "${channel.channelName}" is archived.` };
    }
    if (verificationStatus === 'REVOKED') {
      return { ok: false, code: 'REVOKED', error: 'Account access has been revoked.' };
    }

    this.recordKnownDevice(deviceId);

    if (channelId === 'general') {
      this.ensureDefaultMemberships(deviceId);
      return { ok: true, channel: this.getChannelById(channelId), bootstrapManager: false };
    }

    if (this.isMember(channelId, deviceId)) {
      return { ok: true, channel: this.getChannelById(channelId), bootstrapManager: false };
    }

    if (actorGlobalRole === 'SUPER_ADMIN' && !requestOnly) {
      const now = Date.now();
      this.db
        .prepare(
          `INSERT INTO channel_members (channel_id, device_id, role, joined_at, added_by)
           VALUES (?, ?, 'MEMBER', ?, 'super_admin_access')
           ON CONFLICT(channel_id, device_id) DO NOTHING`
        )
        .run(channelId, deviceId, now);
      return {
        ok: true,
        channel: this.getChannelById(channelId),
        bootstrapManager: false,
      };
    }

    if (verificationStatus !== 'VERIFIED') {
      return {
        ok: false,
        code: 'VERIFICATION_REQUIRED',
        error: 'Complete Verified Employee registration and await administrator verification before requesting department access.',
        channel: this.getChannelById(channelId),
      };
    }

    const existingReq = this.db
      .prepare(
        "SELECT status FROM channel_join_requests WHERE channel_id = ? AND device_id = ? AND status = 'PENDING'"
      )
      .get(channelId, deviceId);

    if (existingReq) {
      return {
        ok: false,
        code: 'ALREADY_PENDING',
        error: `Join request for "${channel.channelName}" is already pending administrator approval.`,
        channel: this.getChannelById(channelId),
      };
    }

    const now = Date.now();
    this.db
      .prepare(
        `INSERT INTO channel_join_requests (channel_id, device_id, requested_at, status)
         VALUES (?, ?, ?, 'PENDING')
         ON CONFLICT(channel_id, device_id) DO UPDATE SET requested_at = excluded.requested_at, status = 'PENDING'`
      )
      .run(channelId, deviceId, now);

    return {
      ok: false,
      code: 'JOIN_REQUESTED',
      error: `Membership required for "${channel.channelName}". Join request sent to Department Admin.`,
      channel: this.getChannelById(channelId),
    };
  }

  leaveChannel({ channelId, deviceId }) {
    const channel = this.getChannelById(channelId);
    if (!channel) {
      return { ok: false, error: 'Channel not found.' };
    }
    if (channelId === 'general') {
      return { ok: false, error: 'Cannot leave the default General channel.' };
    }
    if (!this.isMember(channelId, deviceId)) {
      return { ok: true, channel };
    }

    this.db.exec('BEGIN IMMEDIATE');
    try {
      this.db
        .prepare('DELETE FROM channel_members WHERE channel_id = ? AND device_id = ?')
        .run(channelId, deviceId);
      this.db.exec('COMMIT');
    } catch (err) {
      try {
        this.db.exec('ROLLBACK');
      } catch {}
      return { ok: false, error: err.message || 'Unable to leave channel.' };
    }

    return { ok: true, channel: this.getChannelById(channelId) };
  }

  manageMember({
    channelId,
    actorDeviceId,
    actorGlobalRole = 'WORKER',
    action,
    targetDeviceId,
    role,
    targetVerificationStatus = 'UNVERIFIED',
    targetGlobalRole = 'WORKER',
  }) {
    const channel = this.getChannelById(channelId);
    if (!channel) {
      return { ok: false, error: 'Channel not found.' };
    }
    if (channel.status !== 'ACTIVE') {
      return { ok: false, error: `Channel "${channel.channelName}" is archived.` };
    }
    if (!this.canManageChannel(channel, actorDeviceId, actorGlobalRole)) {
      return {
        ok: false,
        error: `Access denied: only Super Admin or assigned Department Admin can manage "${channel.channelName}".`,
      };
    }

    const isSuperAdmin = actorGlobalRole === 'SUPER_ADMIN';

    if (
      (action === 'approve_request' || action === 'reject_request' || action === 'add') &&
      targetDeviceId === actorDeviceId &&
      !isSuperAdmin
    ) {
      return {
        ok: false,
        error: 'You cannot approve or manage your own membership request.',
      };
    }

    if ((action === 'set_role' || action === 'transfer_admin') && !isSuperAdmin) {
      return {
        ok: false,
        error: 'Only Super Admin can assign, transfer, or revoke Department Admin permissions.',
      };
    }

    const now = Date.now();
    this.recordKnownDevice(targetDeviceId);

    if (action === 'add' || action === 'approve_request') {
      if (targetVerificationStatus !== 'VERIFIED') {
        return {
          ok: false,
          error: 'Target user must have a verified Employee ID before joining a department.',
        };
      }
      const requestedChannelRole = role === 'MANAGER' && isSuperAdmin ? 'MANAGER' : 'MEMBER';
      this.db
        .prepare(
          `INSERT INTO channel_members (channel_id, device_id, role, joined_at, added_by)
           VALUES (?, ?, ?, ?, ?)
           ON CONFLICT(channel_id, device_id) DO UPDATE SET role = CASE
             WHEN excluded.role = 'MANAGER' THEN 'MANAGER'
             ELSE channel_members.role
           END`
        )
        .run(channelId, targetDeviceId, requestedChannelRole, now, actorDeviceId);
      this.db
        .prepare(
          "UPDATE channel_join_requests SET status = 'APPROVED' WHERE channel_id = ? AND device_id = ?"
        )
        .run(channelId, targetDeviceId);
    } else if (action === 'reject_request') {
      this.db
        .prepare(
          "UPDATE channel_join_requests SET status = 'REJECTED' WHERE channel_id = ? AND device_id = ?"
        )
        .run(channelId, targetDeviceId);
    } else if (action === 'remove') {
      if (channelId === 'general') {
        return { ok: false, error: 'Cannot remove members from the default General channel.' };
      }
      if (!isSuperAdmin && (this.isManager(channelId, targetDeviceId) || targetGlobalRole === 'SUPER_ADMIN')) {
        return {
          ok: false,
          error: 'Only Super Admin can remove an administrator from a department.',
        };
      }
      this.db
        .prepare('DELETE FROM channel_members WHERE channel_id = ? AND device_id = ?')
        .run(channelId, targetDeviceId);
    } else if (action === 'set_role') {
      if (targetVerificationStatus !== 'VERIFIED') {
        return { ok: false, error: 'Target user must be verified first.' };
      }
      const nextRole = role === 'MANAGER' ? 'MANAGER' : 'MEMBER';
      if (!this.isMember(channelId, targetDeviceId)) {
        if (nextRole !== 'MANAGER') {
          return { ok: false, error: `${targetDeviceId} is not a member of ${channel.channelName}.` };
        }
        this.db
          .prepare(
            `INSERT INTO channel_members (channel_id, device_id, role, joined_at, added_by)
             VALUES (?, ?, 'MANAGER', ?, ?)`
          )
          .run(channelId, targetDeviceId, now, actorDeviceId);
      } else {
        this.db
          .prepare(
            'UPDATE channel_members SET role = ? WHERE channel_id = ? AND device_id = ?'
          )
          .run(nextRole, channelId, targetDeviceId);
      }
      this.db
        .prepare(
          "UPDATE channel_join_requests SET status = 'APPROVED' WHERE channel_id = ? AND device_id = ?"
        )
        .run(channelId, targetDeviceId);
    } else if (action === 'transfer_admin') {
      if (targetVerificationStatus !== 'VERIFIED') {
        return { ok: false, error: 'Target user must be verified before receiving admin permissions.' };
      }
      this.db.exec('BEGIN IMMEDIATE');
      try {
        this.db
          .prepare(
            "UPDATE channel_members SET role = 'MEMBER' WHERE channel_id = ? AND role = 'MANAGER' AND device_id != ?"
          )
          .run(channelId, targetDeviceId);
        this.db
          .prepare(
            `INSERT INTO channel_members (channel_id, device_id, role, joined_at, added_by)
             VALUES (?, ?, 'MANAGER', ?, ?)
             ON CONFLICT(channel_id, device_id) DO UPDATE SET role = 'MANAGER'`
          )
          .run(channelId, targetDeviceId, now, actorDeviceId);
        this.db
          .prepare(
            "UPDATE channel_join_requests SET status = 'APPROVED' WHERE channel_id = ? AND device_id = ?"
          )
          .run(channelId, targetDeviceId);
        this.db.exec('COMMIT');
      } catch (err) {
        try {
          this.db.exec('ROLLBACK');
        } catch {}
        return { ok: false, error: err.message || 'Unable to transfer admin role.' };
      }
    } else {
      return { ok: false, error: `Unsupported member action "${action}".` };
    }

    return { ok: true, channel: this.getChannelById(channelId) };
  }

  hasAnyChannelAdminRole(deviceId) {
    if (!deviceId) return false;
    const row = this.db
      .prepare("SELECT 1 FROM channel_members WHERE device_id = ? AND role = 'MANAGER' LIMIT 1")
      .get(deviceId);
    return Boolean(row);
  }

  canManageChannel(channel, actorDeviceId, actorGlobalRole = 'WORKER') {
    if (!channel || !actorDeviceId) return false;
    if (actorGlobalRole === 'SUPER_ADMIN') return true;
    if (actorGlobalRole === 'DEPARTMENT_ADMIN' && this.isManager(channel.channelId, actorDeviceId)) {
      return true;
    }
    return false;
  }

  hydrateChannel(row) {
    const memberRows = this.db
      .prepare(
        `SELECT device_id, role, joined_at, added_by
         FROM channel_members
         WHERE channel_id = ?
         ORDER BY CASE role WHEN 'MANAGER' THEN 0 ELSE 1 END, joined_at ASC`
      )
      .all(row.channel_id);

    const requestRows = this.db
      .prepare(
        `SELECT device_id, requested_at
         FROM channel_join_requests
         WHERE channel_id = ? AND status = 'PENDING'
         ORDER BY requested_at ASC`
      )
      .all(row.channel_id);

    const memberDeviceIds = memberRows.map((m) => m.device_id);
    const managerDeviceIds = memberRows
      .filter((m) => m.role === 'MANAGER')
      .map((m) => m.device_id);

    return {
      channelId: row.channel_id,
      channelName: row.channel_name,
      description: row.description || '',
      channelType: row.channel_type,
      createdAt: row.created_at,
      createdBy: row.created_by,
      memberDeviceIds,
      managerDeviceIds,
      memberRolesByDevice: Object.fromEntries(memberRows.map((m) => [m.device_id, m.role])),
      pendingJoinDeviceIds: requestRows.map((r) => r.device_id),
      pendingJoinRequestsMeta: requestRows.map((r) => ({
        deviceId: r.device_id,
        requestedAt: r.requested_at,
      })),
      status: row.status,
      protected: Boolean(row.protected),
    };
  }
}

module.exports = {
  ChannelStore,
  INITIAL_CHANNELS,
};
