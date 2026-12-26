'use strict';

const http = require('http');
const os = require('os');
const crypto = require('crypto');
const express = require('express');
const { Server } = require('socket.io');

const config = require('./config');
const { getLanIpv4Addresses } = require('./utils/network');
const { startLocalDiscovery } = require('./discovery/localDiscovery');
const { BoundedDedupCache } = require('./utils/dedupCache');
const { SosStore } = require('./db/sosStore');
const { PhotoStore } = require('./db/photoStore');
const { ChannelStore } = require('./db/channelStore');
const { MessageStore } = require('./db/messageStore');
const { IdentityStore } = require('./db/identityStore');
const { createAuthMiddleware } = require('./utils/authMiddleware');
const { createIdentityRoutes } = require('./routes/identityRoutes');
const { createChannelAccessCoordinator } = require('./socket/channelAccess');
const { registerChatHandlers } = require('./socket/chatHandler');
const { createVoiceRouter } = require('./routes/voiceRoutes');
const { createPhotoRouter } = require('./routes/photoRoutes');
const { startVoiceCleanupScheduler } = require('./utils/voiceStorage');

const app = express();
app.disable('x-powered-by');
app.use(express.json({ limit: '16kb' }));

const httpServer = http.createServer(app);

const io = new Server(httpServer, {
  pingInterval: config.PING_INTERVAL_MS,
  pingTimeout: config.PING_TIMEOUT_MS,
  cors: {
    origin: '*',
    methods: ['GET', 'POST'],
  },
});

const dedupCache = new BoundedDedupCache(config.DEDUP_CACHE_LIMIT);
const sosStore = new SosStore(config.SOS_DB_PATH);
const photoStore = new PhotoStore(sosStore.db);
const channelStore = new ChannelStore(sosStore.db);
const messageStore = new MessageStore(sosStore.db);
const identityStore = new IdentityStore(sosStore.db);
const authMiddleware = createAuthMiddleware(identityStore);
const channelLocks = new Map();
const channelAccess = createChannelAccessCoordinator(
  io,
  channelStore,
  messageStore,
  channelLocks,
  identityStore
);

const serverHostLabel = os.hostname().replace(/[^a-zA-Z0-9-]/g, '-').slice(0, 24) || 'Relay';
const serverId = `srv-${crypto.createHash('sha1').update(`${os.hostname()}:${config.PORT}`).digest('hex').slice(0, 10)}`;
const serverName = `Walkie Link (${serverHostLabel})`;

app.get('/api/health', (_req, res) => {
  const alerts = sosStore.listAlerts(100);
  const activeAlerts = alerts.filter((a) => a.status !== 'RESOLVED').length;
  const activeChannels = channelStore.listChannels({ includeArchived: false });
  res.json({
    ok: true,
    service: 'walkie-server',
    version: '6.0.0',
    serverId,
    serverName,
    serviceType: config.DISCOVERY_SERVICE_TYPE,
    udpDiscoveryPort: config.DISCOVERY_UDP_PORT,
    discoveryEnabled: config.ENABLE_LOCAL_DISCOVERY,
    voiceEnabled: true,
    webrtcSignaling: true,
    sosEnabled: true,
    photoSharingEnabled: true,
    channelsEnabled: true,
    rbACIdentityEnabled: true,
    setupRequired: identityStore.isSetupRequired(),
    channelCount: activeChannels.length,
    activeSosAlerts: activeAlerts,
    connectedDevices: io.engine.clientsCount,
    uptimeSeconds: Math.floor(process.uptime()),
  });
});

app.use('/api', createIdentityRoutes({
  io,
  identityStore,
  channelStore,
  channelAccess,
  authMiddleware,
}));

app.get('/api/sos', authMiddleware.requireAuth, (req, res) => {
  const allAlerts = sosStore.listAlerts(100);
  const activeOnly = req.query.activeOnly === 'true';
  const alerts = activeOnly
    ? allAlerts.filter((a) => a.status !== 'RESOLVED')
    : allAlerts;
  res.json({
    ok: true,
    alerts,
    activeCount: allAlerts.filter((a) => a.status !== 'RESOLVED').length,
    resolvedCount: allAlerts.filter((a) => a.status === 'RESOLVED').length,
    serverTime: Date.now(),
  });
});

app.get('/api/channels', authMiddleware.requireAuth, (req, res) => {
  res.json({
    ok: true,
    channels: channelStore
      .listChannels({ includeArchived: false })
      .map((ch) => channelAccess.enrichChannelForDevice(ch, req.authUser.deviceId)),
    serverTime: Date.now(),
  });
});

app.use('/api/voice', (req, res, next) => {
  res.on('finish', () => {
    console.log(`[HTTP] ${req.method} ${req.originalUrl} -> ${res.statusCode}`);
  });
  next();
}, createVoiceRouter(io, dedupCache, { channelStore, messageStore, channelAccess, identityStore, authMiddleware }));

app.use('/api/photos', (req, res, next) => {
  res.on('finish', () => {
    console.log(`[HTTP] ${req.method} ${req.originalUrl} -> ${res.statusCode}`);
  });
  next();
}, createPhotoRouter(io, photoStore, { channelStore, channelAccess, identityStore, authMiddleware }));

app.use((_req, res) => {
  res.status(404).json({
    ok: false,
    error: 'Route not found. Use /api/health, /api/identity, /api/channels, /api/voice, /api/photos, /api/sos, or Socket.IO.',
  });
});

registerChatHandlers(io, dedupCache, {
  sosStore,
  photoStore,
  channelStore,
  messageStore,
  channelAccess,
  channelLocks,
  identityStore,
});
const cleanupTimer = startVoiceCleanupScheduler();
let discoveryHandle = null;

httpServer.on('error', (err) => {
  if (err.code === 'EADDRINUSE') {
    console.error(
      `Port ${config.PORT} is already in use. Stop the existing process or set PORT to another value.`
    );
  } else {
    console.error('Server error:', err);
  }
  process.exit(1);
});

httpServer.listen(config.PORT, config.HOST, () => {
  const lanAddresses = getLanIpv4Addresses();

  console.log('====================================================');
  console.log(' Walkie Link - Walkie Relay Server v6 (Auto-Discovery+Channels+PTT+SOS)');
  console.log('====================================================');
  console.log(`Server:  ${serverName} [${serverId}]`);
  console.log(`Local:   http://localhost:${config.PORT}`);
  console.log(`DB:      ${config.SOS_DB_PATH}`);
  if (identityStore.isSetupRequired()) {
    console.log('----------------------------------------------------');
    console.log('[SETUP] First Super Admin provisioning is REQUIRED.');
    if (identityStore.plaintextSetupSecret) {
      console.log(`[SETUP] One-Time Setup Secret: ${identityStore.plaintextSetupSecret}`);
    } else {
      console.log('[SETUP] Use configured setup secret from WALKIE_SETUP_SECRET env.');
    }
    console.log('----------------------------------------------------');
  }

  if (lanAddresses.length === 0) {
    console.log('LAN:     No active external IPv4 interface detected.');
  } else {
    for (const item of lanAddresses) {
      console.log(
        `LAN (${item.interfaceName}): http://${item.address}:${config.PORT}`
      );
      console.log(
        `Health (${item.interfaceName}): http://${item.address}:${config.PORT}/api/health`
      );
      console.log(
        `Voice Upload (${item.interfaceName}): POST http://${item.address}:${config.PORT}/api/voice/upload`
      );
      console.log(
        `Photo Upload (${item.interfaceName}): POST http://${item.address}:${config.PORT}/api/photos/upload`
      );
    }
  }
  console.log('====================================================');

  if (config.ENABLE_LOCAL_DISCOVERY) {
    discoveryHandle = startLocalDiscovery({
      port: config.PORT,
      serviceType: config.DISCOVERY_SERVICE_TYPE,
      udpPort: config.DISCOVERY_UDP_PORT,
      mdnsGroup: config.MDNS_GROUP,
      mdnsPort: config.MDNS_PORT,
      serverId,
      serverName,
    });
  }
});

function shutdown(signal) {
  console.log(`\nReceived ${signal}. Shutting down Walkie server...`);
  clearInterval(cleanupTimer);
  try { discoveryHandle?.stop(); } catch {}
  io.close(() => {
    httpServer.close(() => {
      try {
        sosStore.close();
      } catch {}
      process.exit(0);
    });
  });
}

process.on('SIGINT', () => shutdown('SIGINT'));
process.on('SIGTERM', () => shutdown('SIGTERM'));
