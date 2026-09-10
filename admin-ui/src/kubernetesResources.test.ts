import {expect, test} from 'vitest'
import {prepareResource} from './kubernetesResources'

test('omitted matches and redirect-only routes can be displayed without mutation', () => {
  const value={kind:'HTTPRoute',spec:{rules:[{filters:[{type:'RequestRedirect'}]}]}}
  const prepared=prepareResource(value)
  expect(prepared.spec.rules[0]).toMatchObject({matches:[{path:{type:'PathPrefix',value:'/'}}],backendRefs:[]})
  expect(value.spec.rules[0]).not.toHaveProperty('matches')
  expect(prepared.spec.rules[0].filters).toEqual(value.spec.rules[0].filters)
})

test('unknown fields and externally managed metadata survive editing preparation', () => {
  const value={kind:'HTTPRoute',readOnly:true,metadata:{resourceVersion:'42'},spec:{rules:[{matches:[{headers:[{name:'x-test',value:'yes'}]}],backendRefs:[]}]}}
  expect(prepareResource(value)).toMatchObject(value)
})
