// 仅在测试设备本机运行。表单不带 name，不读取输入值，提交只导航到固定页面。
import { createServer } from 'node:http'
import { pathToFileURL } from 'node:url'

const fields = {
  username: ['用户名', 'text'],
  'current-password': ['当前密码', 'password'],
  'new-password': ['新密码', 'password'],
  'one-time-code': ['一次性验证码', 'text'],
}
const forms = {
  '/login': ['登录', '/done', 'username', 'current-password'],
  '/step': ['分步登录', '/password', 'username'],
  '/password': ['第二步', '/done', 'current-password'],
  '/otp': ['验证码', '/done', 'one-time-code'],
  '/register': ['注册', '/done', 'username', 'new-password'],
  '/change': ['修改密码', '/done', 'current-password', 'new-password'],
}
const pages = new Map([['/done', '<h2>模拟完成，未传输字段值</h2>']])
let links = ''
for (const [path, [label, target, ...types]] of Object.entries(forms)) {
  links += `<p><a href="${path}">${label}</a></p>`
  const inputs = types.map(key => {
    const [title, type] = fields[key]
    return `<label>${title}<input type="${type}" autocomplete="${key}" required></label>`
  })
  pages.set(path, `<h2>${label}</h2><form method="get" action="${target}">${inputs.join('')}<button>继续</button></form>`)
}
pages.set('/', links + '<a href="/frame">跨站嵌入测试</a>')
pages.set('/frame', '<iframe title="不同站点" height="350" src="http://localhost:18764/login"></iframe>')

export function createLab() {
  return createServer((req, res) => {
    const host = req.headers.host
    const path = req.url.replace(/\?$/, '')
    const child = host === 'localhost:18764'
    if (req.method !== 'GET' || (!child && host !== '127.0.0.1:18764') ||
        !pages.has(path) || (child && !['/login', '/done'].includes(path))) {
      res.writeHead(404).end()
      return
    }
    const ancestors = child ? 'http://127.0.0.1:18764' : "'none'"
    res.writeHead(200, {
      'Content-Type': 'text/html; charset=utf-8',
      'Cache-Control': 'no-store',
      'Referrer-Policy': 'no-referrer',
      'Content-Security-Policy': `default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors ${ancestors}; frame-src http://localhost:18764`,
    })
    res.end(`<!doctype html><html lang="zh"><meta name="viewport" content="width=device-width,initial-scale=1">
      <title>自动填充测试</title><style>body{font:18px system-ui;margin:5%;color-scheme:light dark}
      input,button{display:block;font:inherit;min-height:44px;margin:10px 0;width:95%}</style>
      <strong>仅使用隔离测试库及虚构数据</strong>
      ${pages.get(path)}<p><a href="/">返回测试目录</a></p></html>`)
  })
}
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  createLab().listen(18764, '127.0.0.1', () => console.log('http://127.0.0.1:18764/'))
}
