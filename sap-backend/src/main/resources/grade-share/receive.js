async function loadFileInfo() {
  const token = location.hash.slice(1)
  const status = document.getElementById('status')
  if (!/^[A-Za-z0-9_-]{43}$/.test(token)) {
    status.textContent = '链接已失效'
    return
  }

  try {
    const response = await fetch('info', {
      method: 'POST',
      body: new URLSearchParams({ token }),
      credentials: 'omit',
      cache: 'no-store'
    })
    if (response.status === 410) {
      status.textContent = '链接已失效'
      return
    }
    if (!response.ok) throw new Error('File info unavailable')
    const file = await response.json()
    const expiresAt = typeof file.expiresAt === 'string' && /^\d+$/.test(file.expiresAt)
      ? Number(file.expiresAt)
      : file.expiresAt
    if (typeof file.filename !== 'string' || typeof file.scope !== 'string' ||
        !Number.isFinite(file.size) || !Number.isSafeInteger(expiresAt) || expiresAt <= 0) {
      throw new Error('File info unavailable')
    }
    document.getElementById('filename').textContent = file.filename
    document.getElementById('scope').textContent = file.scope
    document.getElementById('size').textContent = new Intl.NumberFormat('zh-CN').format(file.size) + ' 字节'
    document.getElementById('expires').textContent = new Date(expiresAt).toLocaleString()
    document.getElementById('token').value = token
    document.getElementById('info').hidden = false
    document.getElementById('download').hidden = false
    status.textContent = '点击「下载」领取文件。'
  } catch {
    status.textContent = '无法读取文件信息，请稍后重试。'
  }
}

loadFileInfo()
