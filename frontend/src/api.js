// Small fetch wrapper: JSON in and out, Bearer token, our error format turned into an Error with the server's message.
export async function api(path, { token, method = 'GET', body, headers = {} } = {}) {
  const res = await fetch(path, {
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
