// Where the backend lives. Empty = same origin (the web app served by Spring Boot).
// The separately deployed mobile app sets VITE_API_BASE=https://<backend>.onrender.com at build time.
export const API_BASE = (import.meta.env.VITE_API_BASE || '').trim().replace(/\/+$/, '');
export const apiUrl = path => API_BASE + path;

// Small fetch wrapper: JSON in and out, Bearer token, our error format turned into an Error with the server's message.
export async function api(path, { token, method = 'GET', body, headers = {} } = {}) {
  const res = await fetch(apiUrl(path), {
    method,
    headers: {
      'content-type': 'application/json',
      ...(token ? { authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = null;
  }
  if (!res.ok) {
    const error = new Error(json?.error?.message || `Server error (HTTP ${res.status})`);
    error.code = json?.error?.code;
    error.status = res.status;
    throw error;
  }
  // Every API answer is JSON. Anything else (an empty body, an HTML page) means we did not reach the API,
  // e.g. a deployed app built without VITE_API_BASE. Say so instead of failing later on "null".
  if (json === null && res.status !== 204) {
    const error = new Error('The app could not reach the Tomato server. Please try again in a moment.');
    error.code = 'API_UNREACHABLE';
    throw error;
  }
  return json;
}
