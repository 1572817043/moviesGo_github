/** 影迷圈时间显示：近期用相对时间，超过一周显示日期 */
export function forumTime(value) {
  if (!value) return ''
  const date = new Date(String(value).replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return String(value).slice(0, 16)
  const diff = Math.max(0, (Date.now() - date.getTime()) / 1000)
  if (diff < 60) return '刚刚'
  if (diff < 3600) return `${Math.floor(diff / 60)} 分钟前`
  if (diff < 86400) return `${Math.floor(diff / 3600)} 小时前`
  if (diff < 86400 * 7) return `${Math.floor(diff / 86400)} 天前`
  return String(value).slice(0, 10)
}

/** 头像占位色，按用户 id 固定，避免每次渲染跳色 */
const AVATAR_COLORS = ['#e50914', '#c2185b', '#7b1fa2', '#303f9f', '#00796b', '#f57c00', '#5d4037']
export function avatarColor(id) {
  return AVATAR_COLORS[Math.abs(Number(id) || 0) % AVATAR_COLORS.length]
}
