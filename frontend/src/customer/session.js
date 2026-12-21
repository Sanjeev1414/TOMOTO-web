// The customer's login session (token + profile).
// Kept in localStorage so a page refresh keeps you logged in. Trade-off: a script injected into the page
// could read it; React escapes all text we render and we never use dangerouslySetInnerHTML, which keeps that risk low.
const KEY = 'tomato.session';

export function loadSession() {
  try {
    const raw = localStorage.getItem(KEY);
    const session = raw ? JSON.parse(raw) : null;
    if (!session?.token || !session?.expiresAt || Date.now() > session.expiresAt) return null;
    return session;
  } catch {
    return null; // storage blocked (private mode): just log in again
  }
}

export function saveSession(login) {
  const session = {
    token: login.token,
    user: { id: login.user_id, name: login.name, phone: login.phone, role: login.role },
    profileComplete: login.profile_complete,
    expiresAt: Date.now() + login.expires_in_seconds * 1000,
  };
  try {
    localStorage.setItem(KEY, JSON.stringify(session));
  } catch {
    /* ignore: the session still lives in memory */
  }
  return session;
}

/** After the profile is saved: keep the same token, refresh what we show. */
export function updateSessionProfile(session, profile) {
  const next = {
    ...session,
    user: { ...session.user, name: profile.name, phone: profile.phone },
    address: profile.address,
    profileComplete: profile.profile_complete,
  };
  try {
    localStorage.setItem(KEY, JSON.stringify(next));
  } catch {
    /* ignore */
  }
  return next;
}

export function clearSession() {
  try {
    localStorage.removeItem(KEY);
  } catch {
    /* ignore */
  }
}
