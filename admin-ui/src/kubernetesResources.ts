/** Optional Gateway API fields may be omitted by kubectl/GitOps users. Do not mutate the server object. */
export function prepareResource<T>(resource:T):T {
  const copy = structuredClone(resource) as T & {kind?:string; spec?:{rules?:Record<string,unknown>[]}}
  if (copy.kind === 'HTTPRoute') for (const rule of copy.spec?.rules ?? []) {
    if (!Array.isArray(rule.matches) || rule.matches.length === 0) rule.matches = [{}]
    for (const match of rule.matches as Record<string,unknown>[]) {
      match.path = {type:'PathPrefix', value:'/', ...(match.path as object ?? {})}
    }
    if (!Array.isArray(rule.backendRefs)) rule.backendRefs = []
  }
  return copy
}
