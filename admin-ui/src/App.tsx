import { useEffect, useState } from 'react'
import { KubernetesAdmin } from './KubernetesAdmin'
import { request } from './api'

type Version = { id: string; version: number | null; status: string; document: unknown; createdBy: string }
type Client = { id: string; name: string; enabled: boolean; scopes: string[] }
export function versionLabel(version: Version) { return `Version ${version.version ?? 'draft'}` }

export function App() {
  const [mode, setMode] = useState<boolean | null>(null)
  const [error, setError] = useState('')
  useEffect(() => { request<{enabled:boolean}>('/api/v1/kubernetes/mode').then(value => setMode(value.enabled)).catch(e => setError(e.message)) }, [])
  if (error) return <main role="alert">{error}</main>
  if (mode === null) return <main>Loading configuration mode…</main>
  return mode ? <KubernetesAdmin/> : <StandaloneAdmin/>
}

function StandaloneAdmin() {
  const [versions, setVersions] = useState<Version[]>([])
  const [clients, setClients] = useState<Client[]>([])
  const [draft, setDraft] = useState<Version | null>(null)
  const [text, setText] = useState('')
  const [message, setMessage] = useState('')

  const reload = async () => {
    await request('/auth/csrf')
    const [configuration, apiClients] = await Promise.all([
      request<Version[]>('/api/v1/configuration/versions'),
      request<Client[]>('/internal/admin/clients')
    ])
    setVersions(configuration); setClients(apiClients)
  }
  useEffect(() => { reload().catch(error => setMessage(error.message)) }, [])

  const createDraft = async () => {
    const created = await request<Version>('/api/v1/configuration/drafts', {
      method: 'POST', body: JSON.stringify({ sourceVersionId: versions.find(v => v.status === 'PUBLISHED')?.id })
    })
    setDraft(created); setText(JSON.stringify(created.document, null, 2)); await reload()
  }
  const save = async () => {
    if (!draft) return
    const updated = await request<Version>(`/api/v1/configuration/drafts/${draft.id}`, {
      method: 'PUT', body: JSON.stringify({ document: JSON.parse(text) })
    })
    setDraft(updated); setMessage('Draft saved')
  }
  const validate = async () => {
    if (!draft) return
    await save()
    const result = await request<{valid:boolean; errors:string[]}>(`/api/v1/configuration/drafts/${draft.id}/validate`, { method: 'POST' })
    setMessage(result.valid ? 'Configuration is valid' : result.errors.join('\n'))
  }
  const publish = async () => {
    if (!draft) return
    await save(); await request(`/api/v1/configuration/drafts/${draft.id}/publish`, { method: 'POST' })
    setDraft(null); setText(''); setMessage('Configuration published'); await reload()
  }

  return <main>
    <header><div><p className="eyebrow">MINIGATEWAY</p><h1>Control plane</h1></div><button onClick={createDraft}>New draft</button></header>
    {message && <pre className="notice">{message}</pre>}
    <section><h2>Configuration versions</h2><div className="cards">{versions.map(version =>
      <button className="card" key={version.id} onClick={() => { setDraft(version); setText(JSON.stringify(version.document, null, 2)) }}>
        <strong>{version.status}</strong><span>{versionLabel(version)}</span><small>{version.createdBy}</small>
      </button>)}</div></section>
    {draft && <section><h2>Configuration editor</h2><textarea value={text} onChange={event => setText(event.target.value)} spellCheck={false}/>
      <div className="actions"><button onClick={save}>Save</button><button onClick={validate}>Validate</button><button className="primary" onClick={publish}>Publish</button></div></section>}
    <section><h2>API clients</h2><table><thead><tr><th>Name</th><th>Status</th><th>Scopes</th></tr></thead><tbody>{clients.map(client =>
      <tr key={client.id}><td>{client.name}</td><td>{client.enabled ? 'Enabled' : 'Disabled'}</td><td>{client.scopes.join(', ')}</td></tr>)}</tbody></table></section>
  </main>
}
