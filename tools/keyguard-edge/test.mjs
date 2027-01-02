import assert from 'node:assert/strict'
import { once } from 'node:events'
import { readFile } from 'node:fs/promises'
import { request } from 'node:http'
import test from 'node:test'
import { createLab } from './forms.mjs'

test('测试环境只处理本机固定路径，不收集表单值', async t => {
  const server = createLab().listen(0, '127.0.0.1')
  t.after(() => server.close())
  await once(server, 'listening')
  function fetchLocal(path, host = '127.0.0.1:18764', method = 'GET') {
    return new Promise((resolve, reject) => {
      request({ hostname: '127.0.0.1', port: server.address().port, path, method, headers: { host } }, res => {
        let html = ''
        res.setEncoding('utf8')
        res.on('data', chunk => { html += chunk })
        res.on('end', () => resolve({ html, code: res.statusCode, headers: res.headers }))
      }).on('error', reject).end()
    })
  }
  for (const page of ['login', 'step', 'password', 'otp', 'register', 'change']) {
    const { html, code, headers } = await fetchLocal('/' + page)
    assert.equal(code, 200)
    assert.match(html, /<input /)
    assert.doesNotMatch(html, /<script|<input[^>]*\b(name|value)\s*=/i)
    assert.equal(headers['cache-control'], 'no-store')
    assert.match(headers['content-security-policy'], /form-action 'self'/)
  }
  assert.equal((await fetchLocal('/done?')).code, 200)
  assert.equal((await fetchLocal('/login', 'localhost:18764')).code, 200)
  assert.equal((await fetchLocal('/login', 'untrusted.invalid')).code, 404)
  assert.equal((await fetchLocal('/login?example=1')).code, 404)
  assert.equal((await fetchLocal('/login', undefined, 'POST')).code, 404)
})

test('探针没有主机权限、内容脚本、外部消息或联网权限', async () => {
  const manifest = JSON.parse(await readFile(new URL('probe/manifest.json', import.meta.url)))
  for (const key of ['permissions', 'host_permissions', 'optional_permissions',
    'optional_host_permissions', 'externally_connectable', 'content_scripts']) {
    assert.equal(manifest[key], undefined)
  }
  assert.equal(manifest.content_security_policy.extension_pages,
    "default-src 'none'; script-src 'self'; style-src 'self'")
})
