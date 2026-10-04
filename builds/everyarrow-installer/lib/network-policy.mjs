import net from "node:net";

export function privateIpv4Default(value) {
  return isPrivateIpv4(value) ? String(value).trim() : "";
}

export function privateIpv4Value(value, label) {
  const normalized = String(value).trim();
  if (!isPrivateIpv4(normalized)) {
    throw new Error(`${label} must be an RFC1918 private IPv4 address, got '${value}'`);
  }
  return normalized;
}

export function isPrivateIpv4(value) {
  const normalized = String(value).trim();
  if (net.isIP(normalized) !== 4) {
    return false;
  }

  const [first, second] = normalized.split(".").map(Number);
  return first === 10
    || (first === 172 && second >= 16 && second <= 31)
    || (first === 192 && second === 168);
}
