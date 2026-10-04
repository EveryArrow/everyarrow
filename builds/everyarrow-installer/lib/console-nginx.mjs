import { readFileSync } from "node:fs";

/** Shared routing template also consumed by committed-source release images. */
export function consoleNginxConfig({ mode }) {
  const upstream = mode === "cloud"
    ? "http://cloud-api-proxy:8080"
    : "http://event-manager:8080";
  return readFileSync(new URL("./console-nginx.conf.template", import.meta.url), "utf8")
    .replaceAll("__EVERYARROW_API_UPSTREAM__", upstream);
}
