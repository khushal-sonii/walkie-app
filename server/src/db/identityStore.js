'use strict';

const crypto = require('crypto');
const {
  hashSecret,
  verifySecret,
  signSessionToken,
  verifySessionToken,
  generateSetupSecret,
} = require('../utils/authToken');

const GLOBAL_ROLES = new Set(['SUPER_ADMIN', 'DEPARTMENT_ADMIN', 'WORKER']);
const VERIFICATION_STATUSES = new Set(['VERIFIED', 'PENDING_VERIFICATION', 'REVOKED']);

function normalizeEmployeeId(value) {
  return String(value || '')
    .trim()
    .toUpperCase()
    .replace(/\s+/g, '-');
}

function sanitizeText(value, maxLen = 80) {
  return String(value || '').trim().slice(0, maxLen);
}

/**
 * Persistent SQLite store for verified industrial identities, RBAC roles,
 * trusted first-run Super Admin provisioning, employee enrollment roster,
 * and immutable security audit logs.
 */
class IdentityStore {
  constructor(db, options = {}) {
    this.db = db;
    this.explicitSetupSecret = options.setupSecret || process.env.WALKIE_SETUP_SECRET || '';
    this.plaintextSetupSecret = null;
    this.initSchema();
    this.ensureSecretsAndSetup();
  }

  initSchema() {
    this.db.exec(`
      CREATE TABLE IF NOT EXISTS server_settings (
        setting_key TEXT PRIMARY KEY,
        setting_value TEXT NOT NULL,
        updated_at INTEGER NOT NULL
      );

      CREATE TABLE IF NOT EXISTS enrolled_employees (
        employee_id TEXT PRIMARY KEY,
        full_name TEXT NOT NULL,
        department TEXT NOT NULL,
        designation TEXT NOT NULL DEFAULT '',
        status TEXT NOT NULL CHECK (status IN ('AVAILABLE', 'CLAIMED', 'REVOKED')),
        claimed_by_user_id TEXT,
        enrolled_by TEXT NOT NULL DEFAULT 'SYSTEM',
        created_at INTEGER NOT NULL,
        updated_at INTEGER NOT NULL
      );

      CREATE TABLE IF NOT EXISTS users (
        user_id TEXT PRIMARY KEY,
        device_id TEXT UNIQUE NOT NULL,
        device_secret_hash TEXT NOT NULL,
        full_name TEXT NOT NULL,
        employee_id TEXT NOT NULL,
        department TEXT NOT NULL,
        designation TEXT NOT NULL DEFAULT '',
        global_role TEXT NOT NULL CHECK (global_role IN ('SUPER_ADMIN', 'DEPARTMENT_ADMIN', 'WORKER')),
        verification_status TEXT NOT NULL CHECK (verification_status IN ('VERIFIED', 'PENDING_VERIFICATION', 'REVOKED')),
        last_ip TEXT NOT NULL DEFAULT '',
        token_version INTEGER NOT NULL DEFAULT 1,
        can_all_call INTEGER NOT NULL DEFAULT 0,
        verified_by TEXT,
        verified_at INTEGER,
        created_at INTEGER NOT NULL,
        updated_at INTEGER NOT NULL
      );

      CREATE UNIQUE INDEX IF NOT EXISTS idx_users_active_employee
      ON users(employee_id)
      WHERE verification_status != 'REVOKED';

      CREATE TABLE IF NOT EXISTS security_audit_logs (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        timestamp INTEGER NOT NULL,
        actor_user_id TEXT,
        actor_device_id TEXT,
        actor_role TEXT,
        event_type TEXT NOT NULL,
        target_device_id TEXT,
        channel_id TEXT,
        ip_address TEXT NOT NULL DEFAULT '',
        outcome TEXT NOT NULL,
        details_json TEXT NOT NULL DEFAULT '{}'
      );

      CREATE INDEX IF NOT EXISTS idx_audit_timestamp
      ON security_audit_logs(timestamp DESC);
    `);

    // Safe forward migrations for existing DB files
    try {
      this.db.exec('ALTER TABLE users ADD COLUMN can_all_call INTEGER NOT NULL DEFAULT 0');
    } catch {}
    try {
      this.db.exec("ALTER TABLE users ADD COLUMN password_hash TEXT NOT NULL DEFAULT ''");
    } catch {}
    try {
      this.db.exec('ALTER TABLE users ADD COLUMN is_logged_in INTEGER NOT NULL DEFAULT 1');
    } catch {}
  }

  hasTable(name) {
    const row = this.db
      .prepare("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?")
      .get(name);
    return Boolean(row);
  }

  reassignMemberChannelKeyLocked(fromDeviceId, toDeviceId) {
    if (!fromDeviceId || !toDeviceId || fromDeviceId === toDeviceId) return;
    if (this.hasTable('channel_members')) {
      const members = this.db
        .prepare('SELECT channel_id, role, joined_at, added_by FROM channel_members WHERE device_id = ?')
        .all(fromDeviceId);
      for (const m of members) {
        this.db
          .prepare(`
            INSERT INTO channel_members (channel_id, device_id, role, joined_at, added_by)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(channel_id, device_id) DO UPDATE SET role = CASE
              WHEN excluded.role = 'MANAGER' THEN 'MANAGER'
              ELSE channel_members.role
            END
          `)
          .run(m.channel_id, toDeviceId, m.role, m.joined_at, m.added_by);
      }
      this.db.prepare('DELETE FROM channel_members WHERE device_id = ?').run(fromDeviceId);
    }

    if (this.hasTable('channel_join_requests')) {
      const reqs = this.db
        .prepare('SELECT channel_id, requested_at, status FROM channel_join_requests WHERE device_id = ?')
        .all(fromDeviceId);
      for (const r of reqs) {
        this.db
          .prepare(`
            INSERT INTO channel_join_requests (channel_id, device_id, requested_at, status)
            VALUES (?, ?, ?, ?)
            ON CONFLICT(channel_id, device_id) DO UPDATE SET
              requested_at = excluded.requested_at,
              status = excluded.status
          `)
          .run(r.channel_id, toDeviceId, r.requested_at, r.status);
      }
      this.db.prepare('DELETE FROM channel_join_requests WHERE device_id = ?').run(fromDeviceId);
    }
  }

  getSetting(key) {
    const row = this.db
      .prepare('SELECT setting_value FROM server_settings WHERE setting_key = ?')
      .get(key);
    return row ? row.setting_value : null;
  }

  setSetting(key, value) {
    this.db
      .prepare(`
        INSERT INTO server_settings (setting_key, setting_value, updated_at)
        VALUES (?, ?, ?)
        ON CONFLICT(setting_key) DO UPDATE SET
          setting_value = excluded.setting_value,
          updated_at = excluded.updated_at
      `)
      .run(key, String(value), Date.now());
  }

  hasSuperAdmin() {
    const row = this.db
      .prepare(
        "SELECT 1 FROM users WHERE global_role = 'SUPER_ADMIN' AND verification_status = 'VERIFIED' LIMIT 1"
      )
      .get();
    return Boolean(row);
  }

  ensureSecretsAndSetup() {
    let hmac = this.getSetting('hmac_secret');
    if (!hmac) {
      hmac = crypto.randomBytes(32).toString('hex');
      this.setSetting('hmac_secret', hmac);
    }
    this.hmacSecret = hmac;

    if (this.hasSuperAdmin()) {
      this.setSetting('setup_consumed', '1');
      this.setSetting('setup_secret_hash', '');
      return;
    }

    const consumed = this.getSetting('setup_consumed');
    if (consumed === '1') {
      return;
    }

    if (this.explicitSetupSecret && String(this.explicitSetupSecret).trim().length >= 6) {
      const normalized = String(this.explicitSetupSecret).trim().toUpperCase();
      this.setSetting('setup_secret_hash', hashSecret(normalized));
      this.setSetting('setup_consumed', '0');
      this.plaintextSetupSecret = normalized;
      return;
    }

    const existingHash = this.getSetting('setup_secret_hash');
    if (!existingHash) {
      const generated = generateSetupSecret();
      this.setSetting('setup_secret_hash', hashSecret(generated));
      this.setSetting('setup_consumed', '0');
      this.plaintextSetupSecret = generated;
    }
  }

  isSetupRequired() {
    if (this.hasSuperAdmin()) return false;
    return this.getSetting('setup_consumed') !== '1';
  }

  logAudit({
    actorUserId = null,
    actorDeviceId = null,
    actorRole = null,
    eventType,
    targetDeviceId = null,
    channelId = null,
    ipAddress = '',
    outcome = 'SUCCESS',
    details = {},
  }) {
    if (!eventType) return;
    this.db
      .prepare(`
        INSERT INTO security_audit_logs (
          timestamp, actor_user_id, actor_device_id, actor_role,
          event_type, target_device_id, channel_id, ip_address, outcome, details_json
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      `)
      .run(
        Date.now(),
        actorUserId || null,
        actorDeviceId || null,
        actorRole || null,
        String(eventType),
        targetDeviceId || null,
        channelId || null,
        String(ipAddress || '').slice(0, 64),
        String(outcome || 'SUCCESS'),
        JSON.stringify(details || {})
      );
  }

  listAuditLogs(limit = 80) {
    const safeLimit = Math.max(1, Math.min(200, Number(limit) || 80));
    const rows = this.db
      .prepare(`
        SELECT id, timestamp, actor_user_id, actor_device_id, actor_role,
               event_type, target_device_id, channel_id, ip_address, outcome, details_json
        FROM security_audit_logs
        ORDER BY id DESC
        LIMIT ?
      `)
      .all(safeLimit);

    return rows.map((row) => {
      let details = {};
      try {
        details = JSON.parse(row.details_json || '{}');
      } catch {
        details = {};
      }
      return {
        id: row.id,
        timestamp: row.timestamp,
        actorUserId: row.actor_user_id,
        actorDeviceId: row.actor_device_id,
        actorRole: row.actor_role,
        eventType: row.event_type,
        targetDeviceId: row.target_device_id,
        channelId: row.channel_id,
        ipAddress: row.ip_address,
        outcome: row.outcome,
        details,
      };
    });
  }

  hydrateUser(row) {
    if (!row) return null;
    return {
      userId: row.user_id,
      deviceId: row.device_id,
      fullName: row.full_name,
      employeeId: row.employee_id,
      department: row.department,
      designation: row.designation || '',
      globalRole: row.global_role,
      verificationStatus: row.verification_status,
      lastIp: row.last_ip || '',
      tokenVersion: row.token_version,
      isLoggedIn: row.is_logged_in !== 0,
      canAllCall: row.global_role === 'SUPER_ADMIN' || Boolean(row.can_all_call),
      verifiedBy: row.verified_by || null,
      verifiedAt: row.verified_at || null,
      createdAt: row.created_at,
      updatedAt: row.updated_at,
    };
  }

  getUserByDeviceId(deviceId) {
    if (!deviceId) return null;
    const row = this.db.prepare('SELECT * FROM users WHERE device_id = ?').get(String(deviceId));
    return this.hydrateUser(row);
  }

  getUserByUserId(userId) {
    if (!userId) return null;
    const row = this.db.prepare('SELECT * FROM users WHERE user_id = ?').get(String(userId));
    return this.hydrateUser(row);
  }

  getUsersMapByDeviceIds(deviceIds) {
    const map = new Map();
    if (!Array.isArray(deviceIds) || deviceIds.length === 0) return map;
    const unique = [...new Set(deviceIds.filter(Boolean).map(String))];
    if (unique.length === 0) return map;
    const placeholders = unique.map(() => '?').join(', ');
    const rows = this.db
      .prepare(`SELECT * FROM users WHERE device_id IN (${placeholders})`)
      .all(...unique);
    for (const row of rows) {
      map.set(row.device_id, this.hydrateUser(row));
    }
    return map;
  }

  issueTokenForUser(userRowOrProfile) {
    return signSessionToken(
      {
        userId: userRowOrProfile.userId || userRowOrProfile.user_id,
        deviceId: userRowOrProfile.deviceId || userRowOrProfile.device_id,
        tokenVersion: userRowOrProfile.tokenVersion || userRowOrProfile.token_version || 1,
      },
      this.hmacSecret
    );
  }

  authenticateToken(token, expectedDeviceId = null) {
    const check = verifySessionToken(token, this.hmacSecret);
    if (!check.valid) {
      return { ok: false, reason: check.reason };
    }
    const { userId, deviceId, tokenVersion } = check.payload;
    if (expectedDeviceId && expectedDeviceId !== deviceId) {
      return { ok: false, reason: 'device_id_mismatch' };
    }
    const row = this.db.prepare('SELECT * FROM users WHERE user_id = ? AND device_id = ?').get(userId, deviceId);
    if (!row) {
      return { ok: false, reason: 'user_not_found' };
    }
    if (Number(row.token_version) !== Number(tokenVersion)) {
      return { ok: false, reason: 'token_revoked' };
    }
    if (row.verification_status === 'REVOKED') {
      return { ok: false, reason: 'user_revoked', user: this.hydrateUser(row) };
    }
    return { ok: true, user: this.hydrateUser(row) };
  }

  authenticateDeviceSecret(deviceId, deviceSecret) {
    if (!deviceId || !deviceSecret) return { ok: false, reason: 'missing_credentials' };
    const row = this.db.prepare('SELECT * FROM users WHERE device_id = ?').get(String(deviceId));
    if (!row) return { ok: false, reason: 'user_not_found' };
    if (!verifySecret(deviceSecret, row.device_secret_hash)) {
      return { ok: false, reason: 'invalid_device_secret' };
    }
    if (row.verification_status === 'REVOKED') {
      return { ok: false, reason: 'user_revoked', user: this.hydrateUser(row) };
    }
    return { ok: true, user: this.hydrateUser(row) };
  }

  updateLastIp(deviceId, ipAddress) {
    if (!deviceId || !ipAddress) return;
    this.db
      .prepare('UPDATE users SET last_ip = ?, updated_at = ? WHERE device_id = ?')
      .run(String(ipAddress).slice(0, 64), Date.now(), String(deviceId));
  }

  redeemSuperAdminSetup({
    setupSecret,
    deviceId,
    deviceSecret,
    password = '',
    fullName,
    employeeId,
    department,
    designation,
    ipAddress = '',
  }) {
    if (!this.isSetupRequired()) {
      this.logAudit({
        actorDeviceId: deviceId,
        eventType: 'SUPER_ADMIN_SETUP_REJECTED',
        ipAddress,
        outcome: 'DENIED',
        details: { reason: 'setup_already_consumed' },
      });
      return {
        ok: false,
        status: 403,
        error: 'Initial Super Admin setup has already been completed.',
      };
    }

    const storedHash = this.getSetting('setup_secret_hash');
    const normalizedSecret = String(setupSecret || '').trim().toUpperCase();
    if (!verifySecret(normalizedSecret, storedHash)) {
      this.logAudit({
        actorDeviceId: deviceId,
        eventType: 'SUPER_ADMIN_SETUP_FAILED',
        ipAddress,
        outcome: 'DENIED',
        details: { reason: 'invalid_setup_secret' },
      });
      return {
        ok: false,
        status: 403,
        error: 'Invalid setup secret. Check the Walkie Link server console.',
      };
    }

    const normEmpId = normalizeEmployeeId(employeeId);
    const cleanName = sanitizeText(fullName, 64);
    const cleanDept = sanitizeText(department || 'Management', 48) || 'Management';
    const cleanDesig = sanitizeText(designation || 'Super Administrator', 48) || 'Super Administrator';
    const now = Date.now();

    const conflicting = this.db
      .prepare("SELECT device_id FROM users WHERE employee_id = ? AND device_id != ? AND verification_status != 'REVOKED'")
      .get(normEmpId, deviceId);
    if (conflicting) {
      return {
        ok: false,
        status: 409,
        error: 'Employee ID is already assigned to another device.',
      };
    }

    const existing = this.db.prepare('SELECT * FROM users WHERE device_id = ?').get(deviceId);
    if (existing && !verifySecret(deviceSecret, existing.device_secret_hash)) {
      return {
        ok: false,
        status: 403,
        error: 'Device secret mismatch for existing device.',
      };
    }

    const userId = existing ? existing.user_id : `USR-${crypto.randomUUID().slice(0, 8).toUpperCase()}`;
    const nextTokenVersion = existing ? Number(existing.token_version) + 1 : 1;
    const secretHash = hashSecret(deviceSecret);
    const pwdHash = password && String(password).length >= 4
      ? hashSecret(String(password))
      : (existing?.password_hash || '');

    this.db.exec('BEGIN IMMEDIATE');
    try {
      this.db
        .prepare(`
          INSERT INTO users (
            user_id, device_id, device_secret_hash, password_hash, is_logged_in, full_name, employee_id,
            department, designation, global_role, verification_status,
            last_ip, token_version, verified_by, verified_at, created_at, updated_at
          ) VALUES (?, ?, ?, ?, 1, ?, ?, ?, ?, 'SUPER_ADMIN', 'VERIFIED', ?, ?, 'SETUP_SECRET', ?, ?, ?)
          ON CONFLICT(device_id) DO UPDATE SET
            device_secret_hash = excluded.device_secret_hash,
            password_hash = CASE WHEN excluded.password_hash != '' THEN excluded.password_hash ELSE users.password_hash END,
            is_logged_in = 1,
            full_name = excluded.full_name,
            employee_id = excluded.employee_id,
            department = excluded.department,
            designation = excluded.designation,
            global_role = 'SUPER_ADMIN',
            verification_status = 'VERIFIED',
            last_ip = excluded.last_ip,
            token_version = excluded.token_version,
            verified_by = 'SETUP_SECRET',
            verified_at = excluded.verified_at,
            updated_at = excluded.updated_at
        `)
        .run(
          userId,
          deviceId,
          secretHash,
          pwdHash,
          cleanName,
          normEmpId,
          cleanDept,
          cleanDesig,
          String(ipAddress || '').slice(0, 64),
          nextTokenVersion,
          now,
          existing ? existing.created_at : now,
          now
        );

      this.db
        .prepare(`
          INSERT INTO enrolled_employees (
            employee_id, full_name, department, designation, status,
            claimed_by_user_id, enrolled_by, created_at, updated_at
          ) VALUES (?, ?, ?, ?, 'CLAIMED', ?, 'SETUP_SECRET', ?, ?)
          ON CONFLICT(employee_id) DO UPDATE SET
            full_name = excluded.full_name,
            department = excluded.department,
            designation = excluded.designation,
            status = 'CLAIMED',
            claimed_by_user_id = excluded.claimed_by_user_id,
            updated_at = excluded.updated_at
        `)
        .run(normEmpId, cleanName, cleanDept, cleanDesig, userId, now, now);

      this.setSetting('setup_consumed', '1');
      this.setSetting('setup_secret_hash', '');
      this.plaintextSetupSecret = null;
      this.db.exec('COMMIT');
    } catch (err) {
      this.db.exec('ROLLBACK');
      throw err;
    }

    const profile = this.getUserByDeviceId(deviceId);
    const token = this.issueTokenForUser(profile);
    this.logAudit({
      actorUserId: profile.userId,
      actorDeviceId: profile.deviceId,
      actorRole: profile.globalRole,
      eventType: 'SUPER_ADMIN_PROVISIONED',
      targetDeviceId: profile.deviceId,
      ipAddress,
      outcome: 'SUCCESS',
      details: { employeeId: profile.employeeId, fullName: profile.fullName },
    });

    return { ok: true, profile, token };
  }

  registerOrAuthenticateUser({
    deviceId,
    deviceSecret,
    password = '',
    fullName,
    employeeId,
    department,
    designation,
    requestedRole = null,
    ipAddress = '',
  }) {
    if (requestedRole && String(requestedRole).toUpperCase() !== 'WORKER') {
      this.logAudit({
        actorDeviceId: deviceId,
        actorRole: 'UNTRUSTED_CLIENT',
        eventType: 'ROLE_ESCALATION_BLOCKED',
        targetDeviceId: deviceId,
        ipAddress,
        outcome: 'DENIED',
        details: { attemptedRole: String(requestedRole) },
      });
    }

    const normEmpId = normalizeEmployeeId(employeeId);
    const cleanName = sanitizeText(fullName, 64);
    const cleanDept = sanitizeText(department, 48);
    const cleanDesig = sanitizeText(designation || '', 48);
    const now = Date.now();

    const existing = this.db.prepare('SELECT * FROM users WHERE device_id = ?').get(deviceId);
    if (existing) {
      if (!verifySecret(deviceSecret, existing.device_secret_hash)) {
        this.logAudit({
          actorDeviceId: deviceId,
          eventType: 'DEVICE_SPOOF_BLOCKED',
          targetDeviceId: deviceId,
          ipAddress,
          outcome: 'DENIED',
          details: { reason: 'device_secret_mismatch' },
        });
        return {
          ok: false,
          status: 403,
          error: 'Device verification failed. This Device ID is bound to another installation.',
        };
      }
      if (existing.verification_status === 'REVOKED') {
        return {
          ok: false,
          status: 403,
          error: 'This account has been revoked by an administrator.',
        };
      }
    }

    // Check if another active device already claimed this Employee ID
    const empConflict = this.db
      .prepare("SELECT device_id, user_id FROM users WHERE employee_id = ? AND device_id != ? AND verification_status != 'REVOKED'")
      .get(normEmpId, deviceId);
    if (empConflict) {
      this.logAudit({
        actorDeviceId: deviceId,
        eventType: 'EMPLOYEE_ID_CONFLICT',
        targetDeviceId: empConflict.device_id,
        ipAddress,
        outcome: 'DENIED',
        details: { employeeId: normEmpId },
      });
      return {
        ok: false,
        status: 409,
        error: `Employee ID ${normEmpId} is already registered on another device.`,
      };
    }

    // Check admin-controlled roster enrollment (revocations still enforced; self-registration auto-verifies cleanly without requiring admin login)
    const rosterEntry = this.db
      .prepare('SELECT * FROM enrolled_employees WHERE employee_id = ?')
      .get(normEmpId);

    if (rosterEntry && rosterEntry.status === 'REVOKED') {
      return {
        ok: false,
        status: 403,
        error: `Employee ID ${normEmpId} has been revoked by administration.`,
      };
    }

    const nextVerificationStatus = 'VERIFIED';
    let verifiedBy = 'SELF_REGISTERED';
    let verifiedAt = now;
    let nextGlobalRole = existing ? existing.global_role : 'WORKER';
    if (!GLOBAL_ROLES.has(nextGlobalRole)) nextGlobalRole = 'WORKER';

    if (rosterEntry) {
      if (rosterEntry.status === 'AVAILABLE' && rosterEntry.enrolled_by) {
        verifiedBy = rosterEntry.enrolled_by;
      } else if (
        rosterEntry.status === 'CLAIMED' &&
        existing &&
        rosterEntry.claimed_by_user_id === existing.user_id &&
        existing.verification_status === 'VERIFIED'
      ) {
        verifiedBy = existing.verified_by || 'SELF_REGISTERED';
        verifiedAt = existing.verified_at || now;
      }
    } else if (existing && existing.verification_status === 'VERIFIED') {
      verifiedBy = existing.verified_by || 'SELF_REGISTERED';
      verifiedAt = existing.verified_at || now;
    }

    // If re-registering with a different Employee ID while previously VERIFIED as WORKER/DEPT_ADMIN,
    // re-verification applies unless newly matched in enrolled_employees.
    const userId = existing ? existing.user_id : `USR-${crypto.randomUUID().slice(0, 8).toUpperCase()}`;
    const tokenVersion = existing ? Number(existing.token_version) : 1;
    const secretHash = existing ? existing.device_secret_hash : hashSecret(deviceSecret);
    const pwdHash = password && String(password).length >= 4
      ? hashSecret(String(password))
      : (existing?.password_hash || '');

    this.db.exec('BEGIN IMMEDIATE');
    try {
      this.db
        .prepare(`
          INSERT INTO users (
            user_id, device_id, device_secret_hash, password_hash, is_logged_in, full_name, employee_id,
            department, designation, global_role, verification_status,
            last_ip, token_version, verified_by, verified_at, created_at, updated_at
          ) VALUES (?, ?, ?, ?, 1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          ON CONFLICT(device_id) DO UPDATE SET
            full_name = excluded.full_name,
            employee_id = excluded.employee_id,
            department = excluded.department,
            designation = excluded.designation,
            password_hash = CASE WHEN excluded.password_hash != '' THEN excluded.password_hash ELSE users.password_hash END,
            is_logged_in = 1,
            verification_status = excluded.verification_status,
            last_ip = excluded.last_ip,
            verified_by = excluded.verified_by,
            verified_at = excluded.verified_at,
            updated_at = excluded.updated_at
        `)
        .run(
          userId,
          deviceId,
          secretHash,
          pwdHash,
          cleanName,
          normEmpId,
          cleanDept,
          cleanDesig,
          nextGlobalRole,
          nextVerificationStatus,
          String(ipAddress || '').slice(0, 64),
          tokenVersion,
          verifiedBy,
          verifiedAt,
          existing ? existing.created_at : now,
          now
        );

      if (nextVerificationStatus === 'VERIFIED' && rosterEntry && rosterEntry.status === 'AVAILABLE') {
        this.db
          .prepare(`
            UPDATE enrolled_employees
            SET status = 'CLAIMED', claimed_by_user_id = ?, updated_at = ?
            WHERE employee_id = ?
          `)
          .run(userId, now, normEmpId);
      }

      this.db.exec('COMMIT');
    } catch (err) {
      this.db.exec('ROLLBACK');
      throw err;
    }

    const profile = this.getUserByDeviceId(deviceId);
    const token = this.issueTokenForUser(profile);

    this.logAudit({
      actorUserId: profile.userId,
      actorDeviceId: profile.deviceId,
      actorRole: profile.globalRole,
      eventType: existing ? 'USER_PROFILE_UPDATED' : 'USER_REGISTERED',
      targetDeviceId: profile.deviceId,
      ipAddress,
      outcome: 'SUCCESS',
      details: {
        employeeId: profile.employeeId,
        fullName: profile.fullName,
        department: profile.department,
        verificationStatus: profile.verificationStatus,
      },
    });

    return { ok: true, profile, token };
  }

  enrollEmployee({ actorUser, employeeId, fullName, department, designation, ipAddress = '' }) {
    if (!actorUser || actorUser.globalRole !== 'SUPER_ADMIN') {
      return { ok: false, status: 403, error: 'Only Super Admin can enroll employees.' };
    }
    const normEmpId = normalizeEmployeeId(employeeId);
    const cleanName = sanitizeText(fullName, 64);
    const cleanDept = sanitizeText(department, 48);
    const cleanDesig = sanitizeText(designation || '', 48);
    const now = Date.now();

    const pendingMatch = this.db
      .prepare("SELECT * FROM users WHERE employee_id = ? AND verification_status = 'PENDING_VERIFICATION'")
      .get(normEmpId);

    this.db.exec('BEGIN IMMEDIATE');
    try {
      this.db
        .prepare(`
          INSERT INTO enrolled_employees (
            employee_id, full_name, department, designation, status,
            claimed_by_user_id, enrolled_by, created_at, updated_at
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
          ON CONFLICT(employee_id) DO UPDATE SET
            full_name = excluded.full_name,
            department = excluded.department,
            designation = excluded.designation,
            status = CASE
              WHEN enrolled_employees.status = 'CLAIMED' THEN 'CLAIMED'
              ELSE excluded.status
            END,
            claimed_by_user_id = COALESCE(enrolled_employees.claimed_by_user_id, excluded.claimed_by_user_id),
            updated_at = excluded.updated_at
        `)
        .run(
          normEmpId,
          cleanName,
          cleanDept,
          cleanDesig,
          pendingMatch && pendingMatch.full_name.trim().toLowerCase() === cleanName.toLowerCase()
            ? 'CLAIMED'
            : 'AVAILABLE',
          pendingMatch && pendingMatch.full_name.trim().toLowerCase() === cleanName.toLowerCase()
            ? pendingMatch.user_id
            : null,
          actorUser.employeeId || actorUser.userId,
          now,
          now
        );

      if (pendingMatch && pendingMatch.full_name.trim().toLowerCase() === cleanName.toLowerCase()) {
        this.db
          .prepare(`
            UPDATE users
            SET verification_status = 'VERIFIED',
                department = ?,
                designation = CASE WHEN ? != '' THEN ? ELSE designation END,
                verified_by = ?,
                verified_at = ?,
                updated_at = ?
            WHERE user_id = ?
          `)
          .run(cleanDept, cleanDesig, cleanDesig, actorUser.userId, now, now, pendingMatch.user_id);
      }

      this.db.exec('COMMIT');
    } catch (err) {
      this.db.exec('ROLLBACK');
      throw err;
    }

    this.logAudit({
      actorUserId: actorUser.userId,
      actorDeviceId: actorUser.deviceId,
      actorRole: actorUser.globalRole,
      eventType: 'EMPLOYEE_ENROLLED',
      targetDeviceId: pendingMatch ? pendingMatch.device_id : null,
      ipAddress,
      outcome: 'SUCCESS',
      details: {
        employeeId: normEmpId,
        fullName: cleanName,
        department: cleanDept,
        autoVerifiedUserId:
          pendingMatch && pendingMatch.full_name.trim().toLowerCase() === cleanName.toLowerCase()
            ? pendingMatch.user_id
            : null,
      },
    });

    return {
      ok: true,
      employee: this.db.prepare('SELECT * FROM enrolled_employees WHERE employee_id = ?').get(normEmpId),
      verifiedUser: pendingMatch ? this.getUserByUserId(pendingMatch.user_id) : null,
    };
  }

  verifyUser({ actorUser, targetDeviceId, approve, ipAddress = '' }) {
    if (!actorUser || actorUser.globalRole !== 'SUPER_ADMIN') {
      return { ok: false, status: 403, error: 'Only Super Admin can verify or reject users.' };
    }
    const target = this.db.prepare('SELECT * FROM users WHERE device_id = ?').get(targetDeviceId);
    if (!target) {
      return { ok: false, status: 404, error: 'Target user not found.' };
    }
    if (target.device_id === actorUser.deviceId && !approve) {
      return { ok: false, status: 400, error: 'Super Admin cannot revoke themselves.' };
    }

    const now = Date.now();
    this.db.exec('BEGIN IMMEDIATE');
    try {
      if (approve) {
        this.db
          .prepare(`
            UPDATE users
            SET verification_status = 'VERIFIED',
                verified_by = ?,
                verified_at = ?,
                updated_at = ?
            WHERE device_id = ?
          `)
          .run(actorUser.userId, now, now, targetDeviceId);

        this.db
          .prepare(`
            INSERT INTO enrolled_employees (
              employee_id, full_name, department, designation, status,
              claimed_by_user_id, enrolled_by, created_at, updated_at
            ) VALUES (?, ?, ?, ?, 'CLAIMED', ?, ?, ?, ?)
            ON CONFLICT(employee_id) DO UPDATE SET
              status = 'CLAIMED',
              claimed_by_user_id = excluded.claimed_by_user_id,
              updated_at = excluded.updated_at
          `)
          .run(
            target.employee_id,
            target.full_name,
            target.department,
            target.designation || '',
            target.user_id,
            actorUser.employeeId || actorUser.userId,
            now,
            now
          );
      } else {
        this.db
          .prepare(`
            UPDATE users
            SET verification_status = 'REVOKED',
                token_version = token_version + 1,
                updated_at = ?
            WHERE device_id = ?
          `)
          .run(now, targetDeviceId);
        this.db
          .prepare("UPDATE enrolled_employees SET status = 'REVOKED', updated_at = ? WHERE employee_id = ?")
          .run(now, target.employee_id);
      }
      this.db.exec('COMMIT');
    } catch (err) {
      this.db.exec('ROLLBACK');
      throw err;
    }

    const updated = this.getUserByDeviceId(targetDeviceId);
    this.logAudit({
      actorUserId: actorUser.userId,
      actorDeviceId: actorUser.deviceId,
      actorRole: actorUser.globalRole,
      eventType: approve ? 'USER_VERIFIED' : 'USER_VERIFICATION_REJECTED',
      targetDeviceId,
      ipAddress,
      outcome: 'SUCCESS',
      details: { employeeId: updated.employeeId, fullName: updated.fullName },
    });

    return { ok: true, user: updated };
  }

  assignGlobalRole({ actorUser, targetDeviceId, globalRole, ipAddress = '' }) {
    if (!actorUser || actorUser.globalRole !== 'SUPER_ADMIN') {
      this.logAudit({
        actorUserId: actorUser ? actorUser.userId : null,
        actorDeviceId: actorUser ? actorUser.deviceId : null,
        actorRole: actorUser ? actorUser.globalRole : 'UNKNOWN',
        eventType: 'ROLE_CHANGE_DENIED',
        targetDeviceId,
        ipAddress,
        outcome: 'DENIED',
        details: { attemptedRole: globalRole },
      });
      return { ok: false, status: 403, error: 'Only Super Admin can change administrator roles.' };
    }
    if (!GLOBAL_ROLES.has(globalRole) || globalRole === 'SUPER_ADMIN') {
      return {
        ok: false,
        status: 400,
        error: 'Only DEPARTMENT_ADMIN or WORKER roles can be assigned here.',
      };
    }
    const target = this.db.prepare('SELECT * FROM users WHERE device_id = ?').get(targetDeviceId);
    if (!target) {
      return { ok: false, status: 404, error: 'Target user not found.' };
    }
    if (target.global_role === 'SUPER_ADMIN') {
      return { ok: false, status: 400, error: 'Cannot downgrade primary Super Admin.' };
    }
    if (target.verification_status !== 'VERIFIED') {
      return { ok: false, status: 400, error: 'User must be verified before receiving an admin role.' };
    }

    this.db
      .prepare('UPDATE users SET global_role = ?, updated_at = ? WHERE device_id = ?')
      .run(globalRole, Date.now(), targetDeviceId);

    const updated = this.getUserByDeviceId(targetDeviceId);
    this.logAudit({
      actorUserId: actorUser.userId,
      actorDeviceId: actorUser.deviceId,
      actorRole: actorUser.globalRole,
      eventType: 'GLOBAL_ROLE_CHANGED',
      targetDeviceId,
      ipAddress,
      outcome: 'SUCCESS',
      details: {
        employeeId: updated.employeeId,
        previousRole: target.global_role,
        newRole: globalRole,
      },
    });

    return { ok: true, user: updated };
  }

  revokeUser({ actorUser, targetDeviceId, revoke = true, ipAddress = '' }) {
    if (!actorUser || actorUser.globalRole !== 'SUPER_ADMIN') {
      return { ok: false, status: 403, error: 'Only Super Admin can revoke or restore access.' };
    }
    const target = this.db.prepare('SELECT * FROM users WHERE device_id = ?').get(targetDeviceId);
    if (!target) {
      return { ok: false, status: 404, error: 'Target user not found.' };
    }
    if (target.device_id === actorUser.deviceId || target.global_role === 'SUPER_ADMIN') {
      return { ok: false, status: 400, error: 'Cannot revoke a Super Admin account.' };
    }

    const now = Date.now();
    const nextStatus = revoke ? 'REVOKED' : 'VERIFIED';
    this.db.exec('BEGIN IMMEDIATE');
    try {
      this.db
        .prepare(`
          UPDATE users
          SET verification_status = ?,
              global_role = CASE WHEN ? THEN 'WORKER' ELSE global_role END,
              can_all_call = CASE WHEN ? THEN 0 ELSE can_all_call END,
              token_version = token_version + 1,
              updated_at = ?
          WHERE device_id = ?
        `)
        .run(nextStatus, revoke ? 1 : 0, revoke ? 1 : 0, now, targetDeviceId);

      this.db
        .prepare('UPDATE enrolled_employees SET status = ?, updated_at = ? WHERE employee_id = ?')
        .run(revoke ? 'REVOKED' : 'CLAIMED', now, target.employee_id);
      this.db.exec('COMMIT');
    } catch (err) {
      this.db.exec('ROLLBACK');
      throw err;
    }

    const updated = this.getUserByDeviceId(targetDeviceId);
    this.logAudit({
      actorUserId: actorUser.userId,
      actorDeviceId: actorUser.deviceId,
      actorRole: actorUser.globalRole,
      eventType: revoke ? 'ACCESS_REVOKED' : 'ACCESS_RESTORED',
      targetDeviceId,
      ipAddress,
      outcome: 'SUCCESS',
      details: { employeeId: updated.employeeId, fullName: updated.fullName },
    });

    return { ok: true, user: updated };
  }

  setAllCallPermission({ actorUser, targetDeviceId, enabled, ipAddress = '' }) {
    if (!actorUser || actorUser.globalRole !== 'SUPER_ADMIN') {
      return {
        ok: false,
        status: 403,
        error: 'Only Super Admin can grant or revoke All-Call broadcast permission.',
      };
    }
    const target = this.db.prepare('SELECT * FROM users WHERE device_id = ?').get(targetDeviceId);
    if (!target) {
      return { ok: false, status: 404, error: 'Target user not found.' };
    }
    if (target.global_role === 'SUPER_ADMIN') {
      return { ok: true, user: this.hydrateUser(target) };
    }
    if (enabled && target.verification_status !== 'VERIFIED') {
      return {
        ok: false,
        status: 400,
        error: 'User must be verified before receiving Emergency All-Call authorization.',
      };
    }

    this.db
      .prepare('UPDATE users SET can_all_call = ?, updated_at = ? WHERE device_id = ?')
      .run(enabled ? 1 : 0, Date.now(), targetDeviceId);

    const updated = this.getUserByDeviceId(targetDeviceId);
    this.logAudit({
      actorUserId: actorUser.userId,
      actorDeviceId: actorUser.deviceId,
      actorRole: actorUser.globalRole,
      eventType: enabled ? 'ALL_CALL_AUTHORIZED' : 'ALL_CALL_REVOKED',
      targetDeviceId,
      ipAddress,
      outcome: 'SUCCESS',
      details: {
        employeeId: updated.employeeId,
        fullName: updated.fullName,
        canAllCall: updated.canAllCall,
      },
    });

    return { ok: true, user: updated };
  }

  loginUser({ employeeId, password, deviceId, deviceSecret, ipAddress = '' }) {
    const normEmpId = normalizeEmployeeId(employeeId);
    const cleanPass = String(password || '');
    if (!normEmpId || !cleanPass) {
      return { ok: false, status: 400, error: 'Employee ID and password are required.' };
    }

    const target = this.db
      .prepare("SELECT * FROM users WHERE employee_id = ? AND verification_status != 'REVOKED' LIMIT 1")
      .get(normEmpId);

    if (!target) {
      this.logAudit({
        actorDeviceId: deviceId,
        eventType: 'LOGIN_FAILED',
        ipAddress,
        outcome: 'DENIED',
        details: { employeeId: normEmpId, reason: 'not_found' },
      });
      return { ok: false, status: 401, error: 'Account not found. Register first or check Employee ID.' };
    }

    if (target.password_hash) {
      if (!verifySecret(cleanPass, target.password_hash)) {
        this.logAudit({
          actorUserId: target.user_id,
          actorDeviceId: deviceId,
          actorRole: target.global_role,
          eventType: 'LOGIN_FAILED',
          ipAddress,
          outcome: 'DENIED',
          details: { employeeId: normEmpId, reason: 'wrong_password' },
        });
        return { ok: false, status: 401, error: 'Incorrect password.' };
      }
    } else if (cleanPass.length < 4) {
      return { ok: false, status: 400, error: 'Set a password of at least 4 characters.' };
    }

    const now = Date.now();
    const prevDeviceId = target.device_id;
    const nextTokenVersion = Number(target.token_version || 1) + 1;
    const nextSecretHash = hashSecret(deviceSecret);
    const nextPwdHash = target.password_hash || hashSecret(cleanPass);

    let displacedDeviceId = null;
    this.db.exec('BEGIN IMMEDIATE');
    try {
      const occupant = this.db
        .prepare('SELECT * FROM users WHERE device_id = ? AND user_id != ?')
        .get(deviceId, target.user_id);

      if (occupant) {
        const parkedKey = `acct:${occupant.user_id}`;
        displacedDeviceId = occupant.device_id;
        this.db
          .prepare(`
            UPDATE users
            SET device_id = ?, is_logged_in = 0, token_version = token_version + 1, updated_at = ?
            WHERE user_id = ?
          `)
          .run(parkedKey, now, occupant.user_id);
        this.reassignMemberChannelKeyLocked(deviceId, parkedKey);
      }

      if (prevDeviceId !== deviceId) {
        this.reassignMemberChannelKeyLocked(prevDeviceId, deviceId);
      }

      this.db
        .prepare(`
          UPDATE users
          SET device_id = ?,
              device_secret_hash = ?,
              password_hash = ?,
              is_logged_in = 1,
              verification_status = 'VERIFIED',
              verified_by = COALESCE(verified_by, 'SELF_REGISTERED'),
              verified_at = COALESCE(verified_at, ?),
              last_ip = ?,
              token_version = ?,
              updated_at = ?
          WHERE user_id = ?
        `)
        .run(
          deviceId,
          nextSecretHash,
          nextPwdHash,
          now,
          String(ipAddress || '').slice(0, 64),
          nextTokenVersion,
          now,
          target.user_id
        );

      this.db.exec('COMMIT');
    } catch (err) {
      try {
        this.db.exec('ROLLBACK');
      } catch {}
      throw err;
    }

    const profile = this.getUserByUserId(target.user_id);
    const token = this.issueTokenForUser(profile);

    this.logAudit({
      actorUserId: profile.userId,
      actorDeviceId: profile.deviceId,
      actorRole: profile.globalRole,
      eventType: 'USER_LOGGED_IN',
      targetDeviceId: profile.deviceId,
      ipAddress,
      outcome: 'SUCCESS',
      details: {
        employeeId: profile.employeeId,
        switchedDevice: prevDeviceId !== deviceId,
        previousKey: prevDeviceId,
      },
    });

    return {
      ok: true,
      profile,
      token,
      previousDeviceId: prevDeviceId,
      displacedDeviceId,
    };
  }

  logoutUser({ actorUser, ipAddress = '' }) {
    if (!actorUser) {
      return { ok: false, status: 401, error: 'Not authenticated.' };
    }
    const now = Date.now();
    const parkedKey = `acct:${actorUser.userId}`;
    const currentDeviceId = actorUser.deviceId;

    this.db.exec('BEGIN IMMEDIATE');
    try {
      this.reassignMemberChannelKeyLocked(currentDeviceId, parkedKey);
      this.db
        .prepare(`
          UPDATE users
          SET device_id = ?, is_logged_in = 0, token_version = token_version + 1, updated_at = ?
          WHERE user_id = ?
        `)
        .run(parkedKey, now, actorUser.userId);
      this.db.exec('COMMIT');
    } catch (err) {
      try {
        this.db.exec('ROLLBACK');
      } catch {}
      throw err;
    }

    this.logAudit({
      actorUserId: actorUser.userId,
      actorDeviceId: currentDeviceId,
      actorRole: actorUser.globalRole,
      eventType: 'USER_LOGGED_OUT',
      targetDeviceId: currentDeviceId,
      ipAddress,
      outcome: 'SUCCESS',
      details: { employeeId: actorUser.employeeId },
    });

    return { ok: true, parkedKey, releasedDeviceId: currentDeviceId };
  }

  changePassword({ actorUser, currentPassword = '', newPassword, ipAddress = '' }) {
    if (!actorUser) {
      return { ok: false, status: 401, error: 'Not authenticated.' };
    }
    const row = this.db.prepare('SELECT * FROM users WHERE user_id = ?').get(actorUser.userId);
    if (!row) {
      return { ok: false, status: 404, error: 'User not found.' };
    }
    if (row.password_hash) {
      if (!verifySecret(String(currentPassword || ''), row.password_hash)) {
        this.logAudit({
          actorUserId: actorUser.userId,
          actorDeviceId: actorUser.deviceId,
          actorRole: actorUser.globalRole,
          eventType: 'PASSWORD_CHANGE_FAILED',
          ipAddress,
          outcome: 'DENIED',
          details: { reason: 'wrong_current_password' },
        });
        return { ok: false, status: 403, error: 'Current password is incorrect.' };
      }
    }

    const cleanNew = String(newPassword || '');
    if (cleanNew.length < 4 || cleanNew.length > 64) {
      return { ok: false, status: 400, error: 'New password must be 4-64 characters.' };
    }

    const nextVersion = Number(row.token_version || 1) + 1;
    this.db
      .prepare('UPDATE users SET password_hash = ?, token_version = ?, updated_at = ? WHERE user_id = ?')
      .run(hashSecret(cleanNew), nextVersion, Date.now(), actorUser.userId);

    const profile = this.getUserByUserId(actorUser.userId);
    const token = this.issueTokenForUser(profile);

    this.logAudit({
      actorUserId: profile.userId,
      actorDeviceId: profile.deviceId,
      actorRole: profile.globalRole,
      eventType: 'PASSWORD_CHANGED',
      targetDeviceId: profile.deviceId,
      ipAddress,
      outcome: 'SUCCESS',
      details: { employeeId: profile.employeeId },
    });

    return { ok: true, profile, token };
  }

  listUsers() {
    const rows = this.db
      .prepare(`
        SELECT * FROM users
        ORDER BY
          CASE global_role
            WHEN 'SUPER_ADMIN' THEN 0
            WHEN 'DEPARTMENT_ADMIN' THEN 1
            ELSE 2
          END,
          CASE verification_status
            WHEN 'PENDING_VERIFICATION' THEN 0
            WHEN 'VERIFIED' THEN 1
            ELSE 2
          END,
          full_name COLLATE NOCASE ASC
      `)
      .all();
    return rows.map((r) => this.hydrateUser(r));
  }

  listEnrolledEmployees() {
    return this.db
      .prepare('SELECT * FROM enrolled_employees ORDER BY updated_at DESC, employee_id ASC')
      .all()
      .map((r) => ({
        employeeId: r.employee_id,
        fullName: r.full_name,
        department: r.department,
        designation: r.designation || '',
        status: r.status,
        claimedByUserId: r.claimed_by_user_id || null,
        enrolledBy: r.enrolled_by,
        createdAt: r.created_at,
        updatedAt: r.updated_at,
      }));
  }
}

module.exports = {
  IdentityStore,
  GLOBAL_ROLES,
  VERIFICATION_STATUSES,
  normalizeEmployeeId,
};
