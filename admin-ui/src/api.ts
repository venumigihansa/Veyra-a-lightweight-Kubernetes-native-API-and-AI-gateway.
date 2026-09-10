let csrfToken: string | undefined
export async function request<T>(url: string, init?: RequestInit): Promise<T> {
  const response = await fetch(url, {
    credentials: 'include', ...init,
    headers: { 'Content-Type': 'application/json', ...(csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : {}), ...init?.headers }
  })
  if (response.status === 401) { window.location.assign('/oauth2/authorization/keycloak'); throw new Error('Login required') }
  if (response.status === 409) throw new Error('Resource changed or is externally managed. Reload before editing; your changes were not applied.')
  if (!response.ok) throw new Error(await response.text())
  if (response.status === 204) return undefined as T
  const body = await response.json()
  // Spring Security's default handler expects the masked token returned by /auth/csrf,
  // not the unmasked value in the double-submit cookie.
  if (url === '/auth/csrf') csrfToken = body.token
  return body as T
}
