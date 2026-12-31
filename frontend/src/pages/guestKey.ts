const storedKey = "rallyboro.guestReturnKey";
export function remember(key: string) {
  try {
    if (key) {
      sessionStorage.setItem(storedKey, key);
    } else {
      sessionStorage.removeItem(storedKey);
    }
  } catch {
    /* Private return links still work when storage is unavailable. */
  }
}
export function remembered() {
  try {
    return sessionStorage.getItem(storedKey) ?? "";
  } catch {
    return "";
  }
}

export function parseGuestKey(value: string) {
  const valid = /^[A-Za-z0-9_-]{43}$/;
  if (valid.test(value)) {
    return value;
  }
  try {
    const url = new URL(value);
    const key = new URLSearchParams(url.hash.slice(1)).get("key") ?? "";
    if (url.origin === window.location.origin && url.pathname === "/guest" && valid.test(key)) {
      return key;
    }
  } catch {
    /* Malformed or incomplete private link. */
  }
  return "";
}
