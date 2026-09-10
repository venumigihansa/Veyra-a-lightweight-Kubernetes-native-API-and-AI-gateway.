import { useEffect, useState } from 'react'
import { request } from './api'
import { prepareResource } from './kubernetesResources'

type Listener = {name:string; port:number; protocol:string; hostname?:string; tls?:{mode:string; certificateRefs:{name:string}[]}}
type Backend = {name:string; port:number; weight:number}
type Rule = {matches:{path:{type:string; value:string}; method?:string}[]; backendRefs:Backend[]; filters?:{type:string; urlRewrite:{path:{type:string; replaceFullPath:string}}}[]}
type Bucket = {capacity:number; refillTokens:number; refillPeriod:string}
type Policy = {targetRef:{group:string; kind:string; name:string}; authentication:{mode:string; requiredScopes:string[]}; traffic?:{requests?:Bucket; webSocket?:{concurrentConnections:number; heartbeatInterval:string; leaseDuration:string; establishments:Bucket; messages:Bucket}}}
type Spec = {gatewayClassName?:string; listeners?:Listener[]; parentRefs?:{name:string}[]; hostnames?:string[]; rules?:Rule[]; ports?:{port:number; name?:string}[]} & Partial<Policy>
type Resource = {kind:string; metadata:{name:string; resourceVersion?:string}; spec:Spec; readOnly?:boolean; status?:unknown}
type Client = {id:string; name:string; enabled:boolean; scopes:string[]}
const base = '/api/v1/kubernetes'
const blank = (kind:string):Resource => ({kind, metadata:{name:''}, spec: kind === 'Gateway'
  ? {gatewayClassName:'minigateway', listeners:[{name:'http', port:80, protocol:'HTTP'}]}
  : kind === 'HTTPRoute' ? {parentRefs:[{name:'public-api'}], rules:[{matches:[{path:{type:'PathPrefix', value:'/'}}], backendRefs:[{name:'',port:80,weight:1}]}]}
  : {targetRef:{group:'gateway.networking.k8s.io',kind:'HTTPRoute',name:''},authentication:{mode:'PUBLIC',requiredScopes:[]}}})
const plural = (kind:string) => kind === 'Gateway' ? 'gateways' : kind === 'HTTPRoute' ? 'httproutes' : 'policies'

export function KubernetesAdmin() {
  const [namespaces, setNamespaces] = useState<string[]>([]), [namespace,setNamespace] = useState('')
  const [resources,setResources] = useState<Resource[]>([]), [services,setServices] = useState<Resource[]>([])
  const [clients,setClients] = useState<Client[]>([])
  const [edit,setEdit] = useState<Resource|null>(null), [message,setMessage] = useState(''), [saving,setSaving] = useState(false)
  const reload = async (ns = namespace) => {
    if (!ns) return
    const values = await Promise.all(['gateways','httproutes','policies','services'].map(p => request<Resource[]>(`${base}/namespaces/${ns}/${p}`)))
    setResources(values.slice(0,3).flat()); setServices(values[3])
  }
  useEffect(() => { request('/auth/csrf').then(() => request<string[]>(`${base}/namespaces`)).then(values => {setNamespaces(values);setNamespace(values[0] ?? '')}).catch(e=>setMessage(e.message)) }, [])
  useEffect(() => { request<Client[]>('/internal/admin/clients').then(setClients).catch(e=>setMessage(e.message)) }, [])
  useEffect(() => { setEdit(null); reload().catch(e=>setMessage(e.message)); const timer = window.setInterval(() => reload().catch(e=>setMessage(e.message)),5000); return () => window.clearInterval(timer) }, [namespace])
  const change = (update:(copy:Resource)=>void) => { if (!edit) return; const copy=structuredClone(edit); update(copy);setEdit(copy) }
  const save = async () => {
    if (!edit) return
    setSaving(true)
    try {
      const existing = Boolean(edit.metadata.resourceVersion)
      const saved = await request<Resource>(`${base}/namespaces/${namespace}/${plural(edit.kind)}${existing ? '/'+edit.metadata.name : ''}`, {method:existing?'PUT':'POST',body:JSON.stringify(edit)})
      setEdit(saved);setMessage('Saved to Kubernetes. Watch conditions below for proxy rollout.');await reload()
    } catch(e) { setMessage((e as Error).message) } finally { setSaving(false) }
  }
  const remove = async () => {
    if (!edit?.metadata.resourceVersion || !window.confirm(`Delete ${edit.metadata.name}? This immediately removes its routing configuration.`)) return
    try { await request(`${base}/namespaces/${namespace}/${plural(edit.kind)}/${edit.metadata.name}`, {method:'DELETE',headers:{'If-Match':edit.metadata.resourceVersion}});setEdit(null);await reload() } catch(e) {setMessage((e as Error).message)}
  }
  return <main><header><div><p className="eyebrow">MINIGATEWAY</p><h1>Kubernetes routing</h1></div>
    <label>Namespace <select value={namespace} onChange={e=>setNamespace(e.target.value)}>{namespaces.map(ns=><option key={ns}>{ns}</option>)}</select></label></header>
    <p>Saving applies Kubernetes resources immediately. Customer microservices are discovered, never deployed here. Routes without an authentication policy are public.</p>
    {message && <pre role="status" className="notice">{message}</pre>}
    <div className="actions">{['Gateway','HTTPRoute','MiniGatewayPolicy'].map(kind=><button key={kind} onClick={()=>setEdit(blank(kind))}>New {kind}</button>)}</div>
    <section><h2>Resources and rollout</h2>{resources.map(resource=><article key={resource.kind+resource.metadata.name}>
      <button onClick={()=>setEdit(prepareResource(resource))}>{resource.kind}: {resource.metadata.name} {resource.readOnly ? '(external / read-only)' : ''}</button>
      <details><summary>Validation and rollout conditions</summary><pre>{JSON.stringify(resource.status ?? 'Waiting for controller',null,2)}</pre></details>
    </article>)}</section>
    {edit && <section><h2>{edit.kind}</h2><fieldset disabled={edit.readOnly || saving}>
      <label>Name <input value={edit.metadata.name} disabled={Boolean(edit.metadata.resourceVersion)} onChange={e=>change(c=>{c.metadata.name=e.target.value})}/></label>
      {edit.kind==='Gateway' && <><p>GatewayClass: minigateway. HTTPS requires an existing TLS Secret in this namespace.</p>
        {edit.spec.listeners?.map((listener,i)=><div key={i}>
          <label>Listener name <input value={listener.name} onChange={e=>change(c=>{c.spec.listeners![i].name=e.target.value})}/></label>
          <label>Port <input type="number" min="1" max="65535" value={listener.port} onChange={e=>change(c=>{c.spec.listeners![i].port=Number(e.target.value)})}/></label>
          <label>Protocol <select value={listener.protocol} onChange={e=>change(c=>{c.spec.listeners![i].protocol=e.target.value;if(e.target.value==='HTTPS')c.spec.listeners![i].tls={mode:'Terminate',certificateRefs:[{name:''}]};else delete c.spec.listeners![i].tls})}><option>HTTP</option><option>HTTPS</option></select></label>
          <label>Hostname <input value={listener.hostname ?? ''} onChange={e=>change(c=>{c.spec.listeners![i].hostname=e.target.value || undefined})}/></label>
          {listener.tls && <label>TLS Secret <input value={listener.tls.certificateRefs?.[0]?.name ?? ''} onChange={e=>change(c=>{c.spec.listeners![i].tls!.certificateRefs=[{name:e.target.value}]})}/></label>}
          <button onClick={()=>change(c=>{c.spec.listeners!.splice(i,1)})}>Remove listener</button>
        </div>)}<button onClick={()=>change(c=>{c.spec.listeners!.push({name:`http-${c.spec.listeners!.length}`,port:8081,protocol:'HTTP'})})}>Add listener</button></>}
      {edit.kind==='HTTPRoute' && <>
        <label>Gateway <select value={edit.spec.parentRefs?.[0]?.name ?? ''} onChange={e=>change(c=>{c.spec.parentRefs=[{name:e.target.value}]})}><option value="">Select Gateway</option>{resources.filter(r=>r.kind==='Gateway').map(r=><option key={r.metadata.name}>{r.metadata.name}</option>)}</select></label>
        <label>Hostnames (comma-separated) <input value={edit.spec.hostnames?.join(',') ?? ''} onChange={e=>change(c=>{c.spec.hostnames=e.target.value.split(',').map(x=>x.trim()).filter(Boolean)})}/></label>
        {edit.spec.rules?.map((rule,i)=><div key={i}>
          <label>Path match <select value={rule.matches[0].path.type} onChange={e=>change(c=>{c.spec.rules![i].matches[0].path.type=e.target.value})}><option>PathPrefix</option><option>Exact</option></select></label>
          <label>Path <input value={rule.matches[0].path.value} onChange={e=>change(c=>{c.spec.rules![i].matches[0].path.value=e.target.value})}/></label>
          <label>Method <select value={rule.matches[0].method ?? ''} onChange={e=>change(c=>{c.spec.rules![i].matches[0].method=e.target.value || undefined})}>{['','GET','POST','PUT','PATCH','DELETE','HEAD','OPTIONS'].map(m=><option key={m} value={m}>{m || 'All methods'}</option>)}</select></label>
          {rule.backendRefs.map((backend,j)=><div key={j}>
            <label>Existing Service <select value={backend.name} onChange={e=>change(c=>{c.spec.rules![i].backendRefs[j].name=e.target.value;c.spec.rules![i].backendRefs[j].port=services.find(s=>s.metadata.name===e.target.value)?.spec.ports?.[0].port ?? 80})}><option value="">Select Service</option>{services.map(s=><option key={s.metadata.name}>{s.metadata.name}</option>)}</select></label>
            <label>Service port <select value={backend.port} onChange={e=>change(c=>{c.spec.rules![i].backendRefs[j].port=Number(e.target.value)})}>{services.find(s=>s.metadata.name===backend.name)?.spec.ports?.map(p=><option key={p.port} value={p.port}>{p.port} {p.name}</option>)}</select></label>
            <label>Weight <input type="number" min="0" value={backend.weight} onChange={e=>change(c=>{c.spec.rules![i].backendRefs[j].weight=Number(e.target.value)})}/></label>
          </div>)}<button onClick={()=>change(c=>{c.spec.rules![i].backendRefs.push({name:'',port:80,weight:1})})}>Add backend</button>
          <label>Replace full path (optional) <input value={rule.filters?.[0]?.urlRewrite?.path?.replaceFullPath ?? ''} onChange={e=>change(c=>{c.spec.rules![i].filters=e.target.value ? [{type:'URLRewrite',urlRewrite:{path:{type:'ReplaceFullPath',replaceFullPath:e.target.value}}}] : []})}/></label>
          <button onClick={()=>change(c=>{c.spec.rules!.splice(i,1)})}>Remove rule</button>
        </div>)}<button onClick={()=>change(c=>{c.spec.rules!.push({matches:[{path:{type:'PathPrefix',value:'/'}}],backendRefs:[{name:'',port:80,weight:1}]})})}>Add rule</button></>}
      {edit.kind==='MiniGatewayPolicy' && <>
        <label>Attach to <select value={edit.spec.targetRef!.kind} onChange={e=>change(c=>{c.spec.targetRef!.kind=e.target.value;c.spec.targetRef!.name=''})}><option>HTTPRoute</option><option>Gateway</option></select></label>
        <label>Resource <select value={edit.spec.targetRef!.name} onChange={e=>change(c=>{c.spec.targetRef!.name=e.target.value})}><option value="">Select resource</option>{resources.filter(r=>r.kind===edit.spec.targetRef!.kind).map(r=><option key={r.metadata.name}>{r.metadata.name}</option>)}</select></label>
        <label>Authentication <select value={edit.spec.authentication?.mode ?? ''} onChange={e=>change(c=>{c.spec.authentication=e.target.value ? {mode:e.target.value,requiredScopes:c.spec.authentication?.requiredScopes ?? []} : undefined})}>{['','PUBLIC','API_KEY','JWT','API_KEY_OR_JWT'].map(mode=><option key={mode} value={mode}>{mode || 'Inherit Gateway policy'}</option>)}</select></label>
        <label>Required scopes <input disabled={!edit.spec.authentication} value={edit.spec.authentication?.requiredScopes?.join(' ') ?? ''} onChange={e=>change(c=>{c.spec.authentication!.requiredScopes=e.target.value.split(/\s+/).filter(Boolean)})}/></label>
        <label>Requests per second (0 disables this bucket) <input type="number" min="0" value={edit.spec.traffic?.requests?.refillTokens ?? 0} onChange={e=>change(c=>{const n=Number(e.target.value);c.spec.traffic={...c.spec.traffic,requests:n>0 ? {capacity:n*2,refillTokens:n,refillPeriod:'PT1S'} : undefined}})}/></label>
        <label>Concurrent WebSockets per client (0 disables this policy) <input type="number" min="0" value={edit.spec.traffic?.webSocket?.concurrentConnections ?? 0} onChange={e=>change(c=>{const n=Number(e.target.value);c.spec.traffic={...c.spec.traffic,webSocket:n>0 ? {...(c.spec.traffic?.webSocket ?? {heartbeatInterval:'PT20S',leaseDuration:'PT60S',establishments:{capacity:10,refillTokens:10,refillPeriod:'PT1M'},messages:{capacity:40,refillTokens:20,refillPeriod:'PT1S'}}),concurrentConnections:n} : undefined}})}/></label>
        {edit.spec.traffic?.webSocket && <>
          <label>WebSocket messages per second <input type="number" min="1" value={edit.spec.traffic.webSocket.messages?.refillTokens ?? 20} onChange={e=>change(c=>{const n=Number(e.target.value);c.spec.traffic!.webSocket!.messages={capacity:n*2,refillTokens:n,refillPeriod:'PT1S'}})}/></label>
          <label>New connections per minute <input type="number" min="1" value={edit.spec.traffic.webSocket.establishments?.refillTokens ?? 10} onChange={e=>change(c=>{const n=Number(e.target.value);c.spec.traffic!.webSocket!.establishments={capacity:n,refillTokens:n,refillPeriod:'PT1M'}})}/></label>
        </>}
      </>}
      <div className="actions"><button onClick={save} disabled={!edit.metadata.name}>Save to Kubernetes</button>{edit.metadata.resourceVersion && <button onClick={remove}>Delete</button>}</div>
    </fieldset>{edit.readOnly && <p>Use the owning Helm/GitOps source to change this resource.</p>}</section>}
    <section><h2>API clients</h2><p>Client credentials remain managed by the authenticated client administration API, independently of Kubernetes routes.</p>
      <table><thead><tr><th>Name</th><th>Status</th><th>Scopes</th></tr></thead><tbody>{clients.map(client=><tr key={client.id}><td>{client.name}</td><td>{client.enabled?'Enabled':'Disabled'}</td><td>{client.scopes.join(', ')}</td></tr>)}</tbody></table>
    </section>
  </main>
}
