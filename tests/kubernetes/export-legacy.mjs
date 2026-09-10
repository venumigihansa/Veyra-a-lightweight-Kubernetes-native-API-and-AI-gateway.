#!/usr/bin/env node
// Read-only exporter: no Kubernetes writes, no database writes, no credential output.
import {readFileSync} from 'node:fs'

export function convert(document, mapping, namespace, gatewayName='public-api') {
  const source=document.configuration ?? document.gateway ?? document
  const errors=[], items=[]
  const object=(kind,name,spec)=>({apiVersion:kind==='MiniGatewayPolicy'?'configuration.minigateway.io/v1alpha1':'gateway.networking.k8s.io/v1',kind,metadata:{name,namespace},spec})
  const id=value=>/^[a-z0-9]([-a-z0-9]*[a-z0-9])?$/.test(value ?? '')
  if(!id(namespace)||!id(gatewayName)) errors.push('Namespace and Gateway name must be DNS labels')
  const listeners=[]
  for(const l of source.listeners ?? []) {
    if(!id(l.id)||l.tlsMode!=='DISABLED') {errors.push(`Listener ${l.id}: unsupported name or TLS mode; create certificate references manually`);continue}
    const hosts=l.hostnames?.length?l.hostnames:['*']
    hosts.forEach((h,i)=>listeners.push({name:hosts.length===1?l.id:`${l.id}-${i}`,port:l.port,protocol:'HTTP',...(h==='*'?{}:{hostname:h})}))
  }
  if(!listeners.length) errors.push('No convertible listeners')
  items.push(object('Gateway',gatewayName,{gatewayClassName:'minigateway',listeners}))
  for(const route of source.routes ?? []) {
    if(!id(route.id)) {errors.push(`Route ${route.id}: rename to a DNS label`);continue}
    if(route.priority) errors.push(`Route ${route.id}: numeric priority has no Gateway API equivalent; review precedence and remove priority before export`)
    if(route.subprotocols?.length) errors.push(`Route ${route.id}: explicit WebSocket subprotocol restrictions require manual resolution`)
    if(route.maxRequestBytes && route.maxRequestBytes!==1048576) errors.push(`Route ${route.id}: custom request-size policy is not represented in the CRD`)
    if(route.requestHeaders?.length || route.responseHeaders?.length) errors.push(`Route ${route.id}: header allowlists differ from standards-aware forwarding; review and remove before export`)
    const service=source.services?.find(s=>s.id===route.serviceId)
    if(!service) {errors.push(`Route ${route.id}: missing logical Service`);continue}
    if(service.connectTimeout && !['PT2S','2s'].includes(service.connectTimeout) || service.responseTimeout && !['PT30S','30s'].includes(service.responseTimeout))
      errors.push(`Service ${service.id}: custom timeouts require manual resolution`)
    const targets=source.targets?.filter(t=>t.upstreamId===service.upstreamId&&t.enabled) ?? []
    const backends=[], paths=new Set()
    for(const target of targets) {
      const m=mapping[target.id]
      if(!m||!id(m.service)||!Number.isInteger(m.port)||m.port<1||m.port>65535) {errors.push(`Target ${target.id}: supply an explicit existing Service and Service port mapping`);continue}
      if(m.namespace && m.namespace!==namespace) {errors.push(`Target ${target.id}: cross-namespace mapping requires a reviewed ReferenceGrant; export within one namespace first`);continue}
      const uri=new URL(target.baseUri)
      if(!['http:','ws:'].includes(uri.protocol)||uri.search||uri.hash||uri.username||uri.password) {errors.push(`Target ${target.id}: unsupported TLS, query or credential-bearing URI`);continue}
      paths.add(uri.pathname)
      backends.push({name:m.service,port:m.port,weight:target.weight})
    }
    if(!backends.length) errors.push(`Route ${route.id}: no mapped backends`)
    if(paths.size>1) errors.push(`Route ${route.id}: per-target base paths cannot be represented by one rewrite`)
    const path=[...paths][0] ?? '/'
    if(!route.stripPrefix && path!=='/') errors.push(`Route ${route.id}: prepending an upstream base path requires manual rewrite`)
    const parents=(route.listenerIds ?? []).flatMap(name=>listeners.filter(l=>l.name===name||l.name.startsWith(name+'-')).map(l=>({name:gatewayName,sectionName:l.name})))
    if(!parents.length) errors.push(`Route ${route.id}: missing listener mapping`)
    const matches=(route.methods?.length?route.methods:[null]).map(method=>({path:{type:'PathPrefix',value:route.pathPrefix},...(method?{method}:{})}))
    const filters=route.stripPrefix?[{type:'URLRewrite',urlRewrite:{path:{type:'ReplacePrefixMatch',replacePrefixMatch:path}}}]:[]
    items.push(object('HTTPRoute',route.id,{parentRefs:parents,rules:[{matches,backendRefs:backends,...(filters.length?{filters}:{})}]}))
    const bindings=(source.policyBindings ?? []).filter(b=>b.enabled&&(b.scope==='GLOBAL'||b.scope==='SERVICE'&&b.resourceId===service.id||b.scope==='ROUTE'&&b.resourceId===route.id))
    const auth=bindings.filter(b=>b.policyType==='AUTHENTICATION').sort((a,b)=>['GLOBAL','SERVICE','ROUTE'].indexOf(b.scope)-['GLOBAL','SERVICE','ROUTE'].indexOf(a.scope))
    if(auth.length>1&&auth[0].scope===auth[1].scope) errors.push(`Route ${route.id}: conflicting authentication bindings`)
    const authentication=auth.length?source.authenticationPolicies?.find(p=>p.id===auth[0].policyId):null
    if(auth.length&&!authentication) errors.push(`Route ${route.id}: missing authentication definition`)
    const limits=bindings.filter(b=>b.policyType==='TRAFFIC')
    if(limits.length>1) errors.push(`Route ${route.id}: multiple additive traffic buckets require separate Gateway/route policy design`)
    const traffic=limits.length?source.trafficPolicies?.find(p=>p.id===limits[0].policyId):null
    if(limits.length&&!traffic) errors.push(`Route ${route.id}: missing traffic definition`)
    if(authentication||traffic) items.push(object('MiniGatewayPolicy',route.id+'-policy',{
      targetRef:{group:'gateway.networking.k8s.io',kind:'HTTPRoute',name:route.id},
      ...(authentication?{authentication:{mode:authentication.mode,requiredScopes:authentication.requiredScopes ?? []}}:{}),
      ...(traffic?{traffic:{requests:traffic.requests,webSocket:traffic.webSocket}}:{})}))
  }
  return {errors,manifest:{apiVersion:'v1',kind:'List',items}}
}

if(process.argv[1] && import.meta.url===new URL('file://'+process.argv[1]).href) {
  const [file,map,namespace,name]=process.argv.slice(2)
  if(!file||!map||!namespace) {console.error('Usage: node tests/kubernetes/export-legacy.mjs configuration.json targets.json namespace [gateway-name]');process.exitCode=2}
  else try {
    const result=convert(JSON.parse(readFileSync(file,'utf8')),JSON.parse(readFileSync(map,'utf8')),namespace,name)
    if(result.errors.length) {console.error(result.errors.join('\n'));process.exitCode=2}
    else process.stdout.write(JSON.stringify(result.manifest,null,2)+'\n')
  } catch {console.error('Invalid input. Check JSON configuration and target mapping; no manifests were emitted.');process.exitCode=2}
}
