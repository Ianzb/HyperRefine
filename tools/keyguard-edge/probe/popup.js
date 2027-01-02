const statusLine = document.querySelector('#status')
const button = document.querySelector('button')
const checks = [
  ['tabs.query', chrome.tabs?.query],
  ['scripting.executeScript', chrome.scripting?.executeScript],
  ['offscreen.createDocument', chrome.offscreen?.createDocument],
  ['runtime.connectNative', chrome.runtime?.connectNative],
  ['WebSocket', globalThis.WebSocket],
]
for (const [name, api] of checks) {
  const row = document.createElement('li')
  row.textContent = name + (typeof api === 'function' ? ' 可见' : ' 未暴露')
  document.querySelector('ul').append(row)
}

async function check() {
  button.disabled = true
  statusLine.textContent = '正在检查后台…'
  let timer
  try {
    const result = await Promise.race([
      chrome.runtime.sendMessage('ping'),
      new Promise(resolve => { timer = setTimeout(resolve, 3000) }),
    ])
    statusLine.textContent = result === 'awake' ? '后台往返成功' : '未收到预期响应'
  } catch {
    statusLine.textContent = '后台通信失败'
  } finally {
    clearTimeout(timer)
    button.disabled = false
  }
}
button.onclick = check
check()
