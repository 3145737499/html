/**
 * 卡片封面映射：按条目标题匹配本地动漫水墨插画（public/cards/*.webp）
 * 首页精选、搜索结果、详情页相关条目共用同一套映射，保证同一条目处处同一张图。
 * 标题来自数据库 app_item.title；首页静态兜底标题也一并兼容。
 */
const COVER_MAP = {
  // —— 数据库真实标题 ——
  '我的油纸伞': '/cards/card-my-umbrella.webp',
  '纸伞保养': '/cards/card-umbrella-care.webp',
  '伞面丹青': '/cards/card-umbrella-art.webp',
  '节气伞面': '/cards/card-season-umbrella.webp',
  '江湖动态': '/cards/card-news.webp',
  '烟雨快报': '/cards/card-rain-news.webp',
  '门派名录': '/cards/card-sects.webp',
  '青山剑派': '/cards/card-qingshan.webp',
  '烟雨楼': '/cards/card-tower.webp',
  '听雨小筑': '/cards/card-pavilion.webp',
  '江湖徽章': '/cards/card-badge.webp',
  '徽章图鉴': '/cards/card-badge-atlas.webp',
  '朱砂印鉴': '/cards/card-seal.webp',
  '行侠日志': '/cards/card-log.webp',
  '行侠路线': '/cards/card-route.webp',
  '随笔小记': '/cards/card-notes.webp',
  '侠客同游': '/cards/card-companions.webp',
  '侠客排行': '/cards/card-ranking.webp',
  '飞鸽传书': '/cards/card-pigeon.webp',
  '急救飞信': '/cards/card-sos.webp',
  '账号设置': '/cards/card-account.webp',
  '消息提醒': '/cards/card-notify.webp',
  '桥上看景': '/cards/card-bridge.webp',
  '岁晚风暖': '/cards/card-sun.webp',
  '镜花辞树': '/cards/card-mirror.webp',
  // —— 首页静态兜底标题（接口未就绪时展示）——
  '青竹油纸伞': '/cards/card-umbrella.webp',
  '江湖同心徽': '/cards/card-badge.webp',
  '听雨剑谱': '/cards/card-sword.webp',
  '行侠手札': '/cards/card-log.webp',
}

/** 取封面图地址；无匹配返回空串（配合 v-if 不影响无图卡片） */
export function cardCover(item) {
  if (!item) return ''
  return COVER_MAP[item.title] || ''
}

export default cardCover
