const failureNames = {
  CE: '编译错误', WA: '答案错误', RE: '运行错误',
  TLE: '超时', MLE: '内存超限', OLE: '输出超限'
}

export function formatOjFailures(errors) {
  return Object.entries(errors || {})
    .filter(([, count]) => count > 0)
    .sort(([, a], [, b]) => b - a)
    .map(([code, count]) => (failureNames[code] || '') + ' ' + code + ' × ' + count)
    .join('、') || '—'
}

// 切换周次或重复刷新后，只允许最新请求更新成员进度。
export function createStudyProgressLoader(request, update) {
  let latest = 0
  return async (activityId, week) => {
    const id = ++latest
    update({ loading: true })
    try {
      const res = await request.get('/api/study/homework/oj-progress', {
        params: { activityId, week }, silent: true
      })
      if (id === latest) update({ data: res.data })
    } catch {
      if (id === latest) update({ error: true })
    }
  }
}
