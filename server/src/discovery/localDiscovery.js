'use strict';

const dgram = require('dgram');
const os = require('os');
const { getLanIpv4Addresses, pickMatchingLanAddress } = require('../utils/network');

const DNS_TYPE_A = 1;
const DNS_TYPE_PTR = 12;
const DNS_TYPE_TXT = 16;
const DNS_TYPE_SRV = 33;
const DNS_TYPE_ANY = 255;

const DNS_CLASS_IN = 1;
const DNS_CLASS_IN_FLUSH = 0x8001;

function encodeDnsName(fqdn) {
  const labels = fqdn.replace(/\.$/, '').split('.').filter(Boolean);
  const chunks = [];
  for (const label of labels) {
    const buf = Buffer.from(label, 'utf8');
    const len = Math.min(buf.length, 63);
    chunks.push(Buffer.from([len]), buf.subarray(0, len));
  }
  chunks.push(Buffer.from([0]));
  return Buffer.concat(chunks);
}

function readDnsName(buf, startOffset) {
  const labels = [];
  let offset = startOffset;
  let jumped = false;
  let nextOffset = startOffset;
  let guard = 0;

  while (offset < buf.length && guard++ < 64) {
    const len = buf[offset];
    if (len === 0) {
      if (!jumped) nextOffset = offset + 1;
      break;
    }
    if ((len & 0xc0) === 0xc0) {
      if (offset + 1 >= buf.length) return null;
      const ptr = ((len & 0x3f) << 8) | buf[offset + 1];
      if (!jumped) nextOffset = offset + 2;
      offset = ptr;
      jumped = true;
    } else {
      offset += 1;
      if (offset + len > buf.length) return null;
      labels.push(buf.subarray(offset, offset + len).toString('utf8'));
      offset += len;
      if (!jumped) nextOffset = offset;
    }
  }

  return {
    name: labels.join('.').toLowerCase(),
    nextOffset,
  };
}

function buildTxtRdata(pairs) {
  const chunks = [];
  for (const entry of pairs) {
    const b = Buffer.from(entry, 'utf8');
    if (b.length <= 255) {
      chunks.push(Buffer.from([b.length]), b);
    }
  }
  if (chunks.length === 0) return Buffer.from([0]);
  return Buffer.concat(chunks);
}

function buildSrvRdata(port, targetFqdn) {
  const header = Buffer.alloc(6);
  header.writeUInt16BE(0, 0); // priority
  header.writeUInt16BE(0, 2); // weight
  header.writeUInt16BE(port, 4);
  return Buffer.concat([header, encodeDnsName(targetFqdn)]);
}

function buildIpv4Rdata(ip) {
  const parts = String(ip).split('.').map(Number);
  if (parts.length !== 4 || parts.some((n) => !Number.isInteger(n) || n < 0 || n > 255)) {
    return null;
  }
  return Buffer.from(parts);
}

function buildRecord(name, type, cls, ttl, rdata) {
  const encodedName = encodeDnsName(name);
  const meta = Buffer.alloc(10);
  meta.writeUInt16BE(type, 0);
  meta.writeUInt16BE(cls, 2);
  meta.writeUInt32BE(ttl, 4);
  meta.writeUInt16BE(rdata.length, 8);
  return Buffer.concat([encodedName, meta, rdata]);
}

function buildMdnsResponsePacket(answers, additionals = []) {
  const header = Buffer.alloc(12);
  header.writeUInt16BE(0, 0); // transaction id = 0 for mDNS
  header.writeUInt16BE(0x8400, 2); // QR=1, AA=1
  header.writeUInt16BE(0, 4); // questions = 0
  header.writeUInt16BE(answers.length, 6);
  header.writeUInt16BE(0, 8);
  header.writeUInt16BE(additionals.length, 10);
  return Buffer.concat([header, ...answers, ...additionals]);
}

/**
 * Starts both:
 * 1) RFC 6762/6763 mDNS responder (`_walkielink._tcp.local.` on `224.0.0.251:5353`)
 * 2) UDP broadcast fallback responder on `DISCOVERY_UDP_PORT` (default `41234`)
 *
 * Works offline on local Wi-Fi routers and Windows mobile hotspots with zero external deps.
 */
function startLocalDiscovery({ port, serviceType, udpPort, mdnsGroup, mdnsPort, serverId, serverName }) {
  const safeHostLabel = os.hostname()
    .toLowerCase()
    .replace(/[^a-z0-9-]/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 32) || 'walkielink-host';

  const hostFqdn = `${safeHostLabel}.local`;
  const serviceFqdn = `${serviceType.replace(/\.$/, '')}.local`;
  const instanceLabel = serverName.replace(/\./g, '-').slice(0, 58);
  const instanceFqdn = `${instanceLabel}.${serviceFqdn}`;
  const serviceEnumFqdn = '_services._dns-sd._udp.local';

  let mdnsSocket = null;
  let udpSocket = null;
  let announceTimer = null;
  let closed = false;

  function buildServiceRecords(targetIp, ttl = 120) {
    const srvData = buildSrvRdata(port, hostFqdn);
    const txtData = buildTxtRdata([
      'service=walkie-server',
      `serverId=${serverId}`,
      `name=${instanceLabel}`,
      'version=6.0.0',
      `port=${port}`,
    ]);
    const ips = targetIp
      ? [targetIp]
      : getLanIpv4Addresses().map((entry) => entry.address);

    const aRecords = ips
      .map((ip) => {
        const ipBuf = buildIpv4Rdata(ip);
        return ipBuf ? buildRecord(hostFqdn, DNS_TYPE_A, DNS_CLASS_IN_FLUSH, ttl, ipBuf) : null;
      })
      .filter(Boolean);

    return {
      ptrEnum: buildRecord(serviceEnumFqdn, DNS_TYPE_PTR, DNS_CLASS_IN, ttl, encodeDnsName(serviceFqdn)),
      ptrService: buildRecord(serviceFqdn, DNS_TYPE_PTR, DNS_CLASS_IN, ttl, encodeDnsName(instanceFqdn)),
      srv: buildRecord(instanceFqdn, DNS_TYPE_SRV, DNS_CLASS_IN_FLUSH, ttl, srvData),
      txt: buildRecord(instanceFqdn, DNS_TYPE_TXT, DNS_CLASS_IN_FLUSH, ttl, txtData),
      aRecords,
    };
  }

  function sendMdnsAnnouncement(ttl = 120) {
    if (!mdnsSocket || closed) return;
    const lanAddrs = getLanIpv4Addresses();
    if (lanAddrs.length === 0) return;

    const recs = buildServiceRecords(null, ttl);
    const packet = buildMdnsResponsePacket(
      [recs.ptrEnum, recs.ptrService, recs.srv, recs.txt, ...recs.aRecords]
    );

    for (const item of lanAddrs) {
      try {
        mdnsSocket.setMulticastInterface(item.address);
        mdnsSocket.send(packet, mdnsPort, mdnsGroup);
      } catch {}
    }
  }

  function handleMdnsMessage(msg, rinfo) {
    if (msg.length < 12) return;
    const flags = msg.readUInt16BE(2);
    const isQuery = (flags & 0x8000) === 0;
    if (!isQuery) return;

    const qdCount = msg.readUInt16BE(4);
    let offset = 12;
    const matchedIp = pickMatchingLanAddress(rinfo.address);
    const recs = buildServiceRecords(matchedIp, 120);

    const answers = [];
    const additionals = [];
    let preferUnicast = rinfo.port !== mdnsPort;

    for (let i = 0; i < Math.min(qdCount, 16); i++) {
      const parsed = readDnsName(msg, offset);
      if (!parsed || parsed.nextOffset + 4 > msg.length) break;
      const qtype = msg.readUInt16BE(parsed.nextOffset);
      const qclassRaw = msg.readUInt16BE(parsed.nextOffset + 2);
      const quRequested = (qclassRaw & 0x8000) !== 0;
      if (quRequested) preferUnicast = true;
      offset = parsed.nextOffset + 4;

      const qname = parsed.name;
      if (qname === serviceEnumFqdn.toLowerCase() && (qtype === DNS_TYPE_PTR || qtype === DNS_TYPE_ANY)) {
        answers.push(recs.ptrEnum);
      } else if (qname === serviceFqdn.toLowerCase() && (qtype === DNS_TYPE_PTR || qtype === DNS_TYPE_ANY)) {
        answers.push(recs.ptrService);
        additionals.push(recs.srv, recs.txt, ...recs.aRecords);
      } else if (qname === instanceFqdn.toLowerCase()) {
        if (qtype === DNS_TYPE_SRV || qtype === DNS_TYPE_ANY) answers.push(recs.srv);
        if (qtype === DNS_TYPE_TXT || qtype === DNS_TYPE_ANY) answers.push(recs.txt);
        additionals.push(...recs.aRecords);
      } else if (qname === hostFqdn.toLowerCase() && (qtype === DNS_TYPE_A || qtype === DNS_TYPE_ANY)) {
        answers.push(...recs.aRecords);
      }
    }

    if (answers.length === 0) return;

    const packet = buildMdnsResponsePacket(answers, additionals);
    try {
      if (preferUnicast) {
        mdnsSocket.send(packet, rinfo.port, rinfo.address);
      } else {
        if (matchedIp) {
          try { mdnsSocket.setMulticastInterface(matchedIp); } catch {}
        }
        mdnsSocket.send(packet, mdnsPort, mdnsGroup);
      }
    } catch {}
  }

  function startMdnsResponder() {
    try {
      const sock = dgram.createSocket({ type: 'udp4', reuseAddr: true });
      mdnsSocket = sock;

      sock.on('error', (err) => {
        console.warn(`[DISCOVERY mDNS WARN]: ${err.message}`);
      });

      sock.on('message', handleMdnsMessage);

      sock.bind(mdnsPort, '0.0.0.0', () => {
        const lanAddrs = getLanIpv4Addresses();
        for (const item of lanAddrs) {
          try {
            sock.addMembership(mdnsGroup, item.address);
          } catch {}
        }
        try {
          sock.setMulticastTTL(255);
          sock.setMulticastLoopback(true);
        } catch {}

        console.log(
          `[DISCOVERY mDNS] Advertising ${serviceType} ("${instanceLabel}") -> ${hostFqdn}:${port}`
        );

        sendMdnsAnnouncement(120);
        announceTimer = setInterval(() => sendMdnsAnnouncement(120), 25000);
        if (announceTimer.unref) announceTimer.unref();
      });
    } catch (err) {
      console.warn(`[DISCOVERY mDNS DISABLED]: ${err.message}`);
    }
  }

  function startUdpFallbackResponder() {
    try {
      const sock = dgram.createSocket({ type: 'udp4', reuseAddr: true });
      udpSocket = sock;

      sock.on('error', (err) => {
        console.warn(`[DISCOVERY UDP WARN]: ${err.message}`);
      });

      sock.on('message', (msg, rinfo) => {
        let parsed;
        try {
          parsed = JSON.parse(msg.toString('utf8'));
        } catch {
          return;
        }
        if (!parsed || parsed.type !== 'WALKIE_DISCOVER_V1') return;

        const host = pickMatchingLanAddress(rinfo.address);
        if (!host) return;

        const offer = Buffer.from(
          JSON.stringify({
            type: 'WALKIE_SERVER_OFFER_V1',
            service: 'walkie-server',
            serverId,
            serverName,
            host,
            port,
            protocolVersion: '6.0.0',
          }),
          'utf8'
        );

        sock.send(offer, rinfo.port, rinfo.address, (sendErr) => {
          if (!sendErr) {
            console.log(
              `[DISCOVERY UDP] Probe from ${rinfo.address}:${rinfo.port} -> offered ${host}:${port}`
            );
          }
        });
      });

      sock.bind(udpPort, '0.0.0.0', () => {
        try {
          sock.setBroadcast(true);
        } catch {}
        console.log(`[DISCOVERY UDP] Listening on 0.0.0.0:${udpPort} (fallback responder)`);
      });
    } catch (err) {
      console.warn(`[DISCOVERY UDP DISABLED]: ${err.message}`);
    }
  }

  startMdnsResponder();
  startUdpFallbackResponder();

  return {
    stop() {
      if (closed) return;
      if (announceTimer) {
        clearInterval(announceTimer);
        announceTimer = null;
      }
      try {
        sendMdnsAnnouncement(0);
      } catch {}
      closed = true;
      try { mdnsSocket?.close(); } catch {}
      try { udpSocket?.close(); } catch {}
    },
  };
}

module.exports = {
  startLocalDiscovery,
};
