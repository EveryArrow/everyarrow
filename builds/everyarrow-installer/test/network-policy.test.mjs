import assert from "node:assert/strict";
import test from "node:test";

import {
  isPrivateIpv4,
  privateIpv4Default,
  privateIpv4Value,
} from "../lib/network-policy.mjs";

test("accepts only RFC1918 private IPv4 addresses", () => {
  for (const address of [
    "10.0.0.1",
    "10.255.255.254",
    "172.16.0.1",
    "172.31.255.254",
    "192.168.0.1",
    "192.168.255.254",
  ]) {
    assert.equal(isPrivateIpv4(address), true, address);
  }
});

test("rejects wildcard, loopback, public, DNS, and malformed broker bind values", () => {
  for (const address of [
    "",
    "0.0.0.0",
    "127.0.0.1",
    "169.254.169.254",
    "172.15.255.255",
    "172.32.0.1",
    "192.0.2.10",
    "8.8.8.8",
    "broker.internal",
    "::1",
  ]) {
    assert.equal(isPrivateIpv4(address), false, address);
  }
});

test("normalizes valid bind values and fails closed for invalid values", () => {
  assert.equal(privateIpv4Default(" 10.2.3.4 "), "10.2.3.4");
  assert.equal(privateIpv4Default("broker.internal"), "");
  assert.equal(privateIpv4Value(" 192.168.10.12 ", "Broker bind"), "192.168.10.12");
  assert.throws(
    () => privateIpv4Value("0.0.0.0", "Broker bind"),
    /must be an RFC1918 private IPv4 address/,
  );
});
