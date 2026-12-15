// 电影海报服务
// 优先使用后端上传的海报，如果没有则使用兜底图

const BASE_URL = 'https://picsum.photos'

export const moviePosterMap = {
  '流浪地球2': { id: 1025, seed: 'wandering-earth-2' },
  '满江红': { id: 1040, seed: 'full-river-red' },
  '长津湖': { id: 1071, seed: 'battle-lake-changjin' },
  '你好，李焕英': { id: 1074, seed: 'hi-mom' },
  '唐人街探案3': { id: 1084, seed: 'detective-chinatown-3' },
  '我不是药神': { id: 1036, seed: 'dying-to-survive' },
  '哪吒之魔童降世': { id: 1015, seed: 'ne-zha' },
  '疯狂的外星人': { id: 1006, seed: 'crazy-alien' },
  '飞驰人生': { id: 1031, seed: 'pegasus' },
  '红海行动': { id: 1048, seed: 'operation-red-sea' },
  '战狼2': { id: 1060, seed: 'wolf-warrior-2' },
  '万里归途': { id: 1069, seed: 'home-coming' },
  '消失的她': { id: 1082, seed: 'lost-in-stars' },
  '孤注一掷': { id: 1083, seed: 'no-more-bets' },
  '封神第一部': { id: 1080, seed: 'creation-of-gods' },
  '流浪地球': { id: 1019, seed: 'wandering-earth' },
  '长津湖之水门桥': { id: 1075, seed: 'water-gate-bridge' },
  '独行月球': { id: 1035, seed: 'moon-man' },
  '这个杀手不太冷静': { id: 1081, seed: 'too-cool-to-kill' },
  '流浪地球3': { id: 1020, seed: 'wandering-earth-3' },
  '飞驰人生3': { id: 1032, seed: 'pegasus-3' },
}

const FALLBACK_IDS = [1006, 1015, 1019, 1025, 1031, 1036, 1040, 1048, 1060, 1071, 1074, 1080, 1082, 1083, 1084]

function buildUrl(id, w, h) {
  return `${BASE_URL}/id/${id}/${w}/${h}`
}

/**
 * 获取该电影对应的 picsum 兜底图 URL（不依赖后端文件）
 */
function getPicsumFallback(title, width) {
  const height = Math.round(width * 1.43)
  const entry = moviePosterMap[title]
  if (entry) {
    return buildUrl(entry.id, width, height)
  }
  const hash = title.split('').reduce((acc, char) => acc + char.charCodeAt(0), 0)
  const id = FALLBACK_IDS[hash % FALLBACK_IDS.length]
  return buildUrl(id, width, height)
}

// 海报等静态资源优先走 COS；未配置时回退到后端 /uploads
const COS_BASE = (import.meta.env.VITE_COS_BASE || '').replace(/\/$/, '')
const COS_ROOT = (import.meta.env.VITE_COS_ROOT || '').replace(/\/$/, '')
const LOCAL_BASE = import.meta.env.VITE_API_URL ? import.meta.env.VITE_API_URL.replace('/api', '') : ''

/** 把库里的文件名拼成可访问 URL（兼容已经是完整 URL 的情况） */
export function posterUrl(path) {
  if (!path) return ''
  if (/^https?:\/\//i.test(path)) return path
  if (COS_BASE) return `${COS_BASE}/${path}`
  return `${LOCAL_BASE}/uploads/${path}`
}

/** 影迷圈图片：forum/ 前缀走 COS，本地回退文件走 /uploads */
export function forumImageUrl(path) {
  if (!path) return ''
  if (/^https?:\/\//i.test(path)) return path
  // 影迷圈图片可能是 forum/ 新上传，也可能是引用影片海报 movie_uploads/
  if (COS_ROOT && path.includes('/')) return `${COS_ROOT}/${path}`
  return `${LOCAL_BASE}/uploads/${path}`
}

/** 预告片地址：BV 号走 B 站播放器，文件名走 COS trailers/，未配置时回退后端流式接口 */
export function trailerUrl(path) {
  if (!path) return ''
  if (/^https?:\/\//i.test(path)) return path
  if (path.startsWith('BV')) {
    return `https://player.bilibili.com/player.html?bvid=${path}&high_quality=1`
  }
  if (COS_ROOT) return `${COS_ROOT}/trailers/${path}`
  return `/api/files/stream/${path}`
}

/**
 * 获取电影海报
 * @param {string} title - 电影标题
 * @param {string|null} posterPath - 后端上传的海报路径
 * @param {number} width - 图片宽度（默认600，轮播图用1200）
 * @returns {string} 海报URL
 */
export function getMoviePoster(title, posterPath = null, width = 600) {
  if (posterPath) {
    return posterUrl(posterPath)
  }
  return getPicsumFallback(title, width)
}

/**
 * 获取电影兜底海报（后端图片加载失败时使用）
 */
export function getMovieFallback(title) {
  return getPicsumFallback(title, 600)
}

/**
 * 获取轮播图专用大图（高清晰度）
 */
export function getHeroPoster(title, posterPath = null) {
  return getMoviePoster(title, posterPath, 1200)
}

/**
 * 获取海报信息
 */
export function getPosterInfo(title, posterPath) {
  const url = getMoviePoster(title, posterPath)
  return {
    url,
    source: posterPath ? '上传海报' : 'Picsum Photos',
    title,
  }
}
