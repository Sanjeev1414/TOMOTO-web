// Where the backend lives. Empty = same origin (the web app served by Spring Boot).
// The separately deployed mobile app sets VITE_API_BASE=https://<backend>.onrender.com at build time.
export const API_BASE = (import.meta.env.VITE_API_BASE || '').replace(/\/$/, '');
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
    const error = new Error(json?.error?.message || `HTTP ${res.status}`);
    error.code = json?.error?.code;
    error.status = res.status;
    throw error;
  }
  return json;
}
