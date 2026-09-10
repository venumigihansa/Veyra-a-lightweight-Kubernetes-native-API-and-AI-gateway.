import {test} from 'node:test'
import assert from 'node:assert/strict'
import {convert} from './export-legacy.mjs'
const configuration={listeners:[{id:'http',port:80,tlsMode:'DISABLED'}],services:[{id:'orders',upstreamId:'orders'}],targets:[{id:'one',upstreamId:'orders',baseUri:'http://localhost:8081/orders',weight:1,enabled:true}],routes:[{id:'orders',serviceId:'orders',listenerIds:['http'],pathPrefix:'/api/orders',stripPrefix:true}],policyBindings:[]}
test('exports only explicitly mapped customer Services, never Deployments',()=>{
  const result=convert(configuration,{one:{service:'orders',port:8080}},'apps')
  assert.deepEqual(result.errors,[])
  assert.deepEqual(result.manifest.items.map(x=>x.kind),['Gateway','HTTPRoute'])
  assert.equal(result.manifest.items[1].spec.rules[0].backendRefs[0].name,'orders')
})
test('unsupported priority and missing target mapping are explicit errors',()=>{
  const copy=structuredClone(configuration);copy.routes[0].priority=10
  const result=convert(copy,{},'apps')
  assert.ok(result.errors.some(x=>x.includes('priority')))
  assert.ok(result.errors.some(x=>x.includes('explicit existing Service')))
})
