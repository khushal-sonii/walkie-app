'use strict';

const os = require('os');

function ipv4ToInt(ip) {
  const parts = String(ip).split('.').map(Number);
  if (parts.length !== 4 || parts.some((n) => !Number.isInteger(n) || n < 0 || n > 255)) {
    return null;
  }
  return ((parts[0] << 24) >>> 0) + ((parts[1] << 16) >>> 0) + ((parts[2] << 8) >>> 0) + (parts[3] >>> 0);
}

/**
 * Collects non-internal IPv4 addresses across active network interfaces
 * along with netmask details so discovery selects the subnet reachable by peers.
 *
 * @returns {Array<{ interfaceName: string, address: string, netmask: string }>}
 */
function getLanIpv4Addresses() {
  const interfaces = os.networkInterfaces();
  const results = [];

  for (const [interfaceName, entries] of Object.entries(interfaces)) {
    if (!entries) continue;

    for (const entry of entries) {
      const isIpv4 = entry.family === 'IPv4' || entry.family === 4;
      if (isIpv4 && !entry.internal) {
        results.push({
          interfaceName,
          address: entry.address,
          netmask: entry.netmask || '255.255.255.0',
        });
      }
    }
  }

  return results;
}

/**
 * Selects the laptop LAN IPv4 that shares the same subnet as `remoteIp`.
 * Crucial on multi-NIC Windows laptops running Wi-Fi and Mobile Hotspot together.
 */
function pickMatchingLanAddress(remoteIp) {
  const candidates = getLanIpv4Addresses();
  if (candidates.length === 0) return null;

  const remoteInt = ipv4ToInt(remoteIp);
  if (remoteInt !== null) {
    for (const item of candidates) {
      const localInt = ipv4ToInt(item.address);
      const maskInt = ipv4ToInt(item.netmask);
      if (localInt !== null && maskInt !== null) {
        if (((remoteInt & maskInt) >>> 0) === ((localInt & maskInt) >>> 0)) {
          return item.address;
        }
      }
    }
  }

  return candidates[0].address;
}

module.exports = {
  getLanIpv4Addresses,
  pickMatchingLanAddress,
};
