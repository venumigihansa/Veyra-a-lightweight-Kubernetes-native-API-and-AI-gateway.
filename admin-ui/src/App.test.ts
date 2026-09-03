import { describe, expect, it } from 'vitest'
import { versionLabel } from './App'

describe('versionLabel', () => {
  it('distinguishes drafts from published versions', () => {
    expect(versionLabel({ id: '1', version: null, status: 'DRAFT', document: {}, createdBy: 'admin' })).toBe('Version draft')
    expect(versionLabel({ id: '2', version: 7, status: 'PUBLISHED', document: {}, createdBy: 'admin' })).toBe('Version 7')
  })
})
