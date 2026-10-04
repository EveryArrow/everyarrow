// Match strings first so numbers inside strings and property names remain untouched.
const JSON_TOKEN = /"(?:[^"\\]|\\.)*"|-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?/g;

function needsNumberText(token: string): boolean {
  if (token.startsWith('"')) return false;
  const number = Number(token);
  return !Number.isFinite(number) || String(number) !== token
    || (Number.isInteger(number) && !Number.isSafeInteger(number));
}

export function needsExactNumberText(json: string): boolean {
  return [...json.matchAll(JSON_TOKEN)].some(match => needsNumberText(match[0]));
}

/** Display-only projection. The original JSON remains authoritative for requests and copying. */
export function parseFoundryDisplayJson(json: string): unknown {
  // Validate before transforming tokens; this must not make invalid JSON acceptable.
  JSON.parse(json);
  return JSON.parse(json.replace(JSON_TOKEN, token =>
    needsNumberText(token) ? JSON.stringify(token) : token));
}
