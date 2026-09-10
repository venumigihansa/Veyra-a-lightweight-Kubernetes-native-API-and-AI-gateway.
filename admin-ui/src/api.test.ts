import {afterEach, expect, test, vi} from 'vitest'
afterEach(()=>{vi.unstubAllGlobals();vi.resetModules()})
test('uses the issued CSRF token and includes the session cookie on a write',async()=>{
  const fetch=vi.fn().mockResolvedValueOnce(new Response(JSON.stringify({token:'masked-token'}),{status:200}))
    .mockResolvedValueOnce(new Response(JSON.stringify({kind:'HTTPRoute'}),{status:200}))
  vi.stubGlobal('fetch',fetch)
  const {request}=await import('./api')
  await request('/auth/csrf')
  await request('/api/v1/kubernetes/namespaces/apps/httproutes',{method:'POST',body:'{}'})
  expect(fetch.mock.calls[1][1]).toMatchObject({credentials:'include',headers:{'X-XSRF-TOKEN':'masked-token'}})
})
test('a conflict does not retry or overwrite externally managed configuration',async()=>{
  const fetch=vi.fn().mockResolvedValue(new Response('',{status:409}));vi.stubGlobal('fetch',fetch)
  const {request}=await import('./api')
  await expect(request('/api/v1/kubernetes/namespaces/apps/httproutes/r',{method:'PUT'})).rejects.toThrow('externally managed')
  expect(fetch).toHaveBeenCalledTimes(1)
})
