<script setup>
/**
 * 个人中心 · 离恨烟烟雨阁
 * 四块：账户与积分等级 / 我的收藏 / 浏览足迹 / 我的留句
 * 数据来自 /api/profile 一次汇总；需登录（路由守卫要求）。
 * 收藏可在此取消；卡片点击进详情。
 */
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'

import { useUserStore } from '@/stores/user'
import { useReveal } from '@/composables/useReveal'
import { fetchProfileSummary, toggleFavorite, fetchAchievements, updateNickname } from '@/api/profile'
import { cardCover } from '@/utils/cardCover'
import InkMotif from '@/components/InkMotif.vue'

const router = useRouter()
const user = useUserStore()
const root = ref(null)
useReveal(root)

const loading = ref(true)
const data = ref(null)
const activeTab = ref('favorites')
const achievements = ref(null)
// 昵称编辑
const editingNick = ref(false)
const nickDraft = ref('')
const nickSaving = ref(false)

onMounted(async () => {
  // 确保账号信息已回补（角色等），不影响展示
  if (user.token) await user.ensureProfile()
  await Promise.all([load(), loadAchievements()])
})

/** 成就：全部由后端判定（含听雨知音，读 app_rain_score 历史最高分），换端同步、不可伪造 */
async function loadAchievements() {
  const res = await fetchAchievements()
  if (res.success && res.data) achievements.value = res.data
}

async function load() {
  loading.value = true
  const res = await fetchProfileSummary()
  loading.value = false
  if (res.success && res.data) {
    data.value = res.data
    // 与 store 里的昵称/角色保持同步（以接口为准）
    if (res.data.nickname) user.account = res.data.nickname
    if (res.data.role) user.setRole(res.data.role)
  }
}

const stats = computed(() => data.value?.stats || { favorites: 0, visits: 0, poems: 0 })

async function onUnfav(id) {
  const res = await toggleFavorite(id)
  if (res.success) await load()
}

/** 昵称编辑：打开 / 保存 / 取消 */
function startEditNick() {
  nickDraft.value = data.value?.nickname || data.value?.account || ''
  editingNick.value = true
}
async function saveNick() {
  const v = nickDraft.value.trim()
  if (!v || v.length > 20) return
  nickSaving.value = true
  const res = await updateNickname(v)
  nickSaving.value = false
  if (res.success) {
    editingNick.value = false
    if (res.data?.nickname) user.account = res.data.nickname
    await load()
  }
}

function goDetail(id) {
  router.push({ name: 'item', params: { id } })
}

const tabs = [
  { key: 'favorites', label: '我的收藏' },
  { key: 'visits', label: '浏览足迹' },
  { key: 'poems', label: '我的留句' },
  { key: 'achievements', label: '成就徽章' },
]
const currentList = computed(() => {
  if (!data.value) return []
  return data.value[activeTab.value] || []
})
</script>

<template>
  <section ref="root" class="profile-view">
    <div class="pf-mist m1"></div>
    <div class="pf-mist m2"></div>

    <div class="pf-inner">
      <!-- 页首 -->
      <header class="pf-head reveal">
        <span class="seal seal-mark pf-seal">我</span>
        <h1 class="pf-title">个人中心 · 江湖行录</h1>
        <p class="pf-sub">一寸光阴一寸江湖，此处记你拾遗展卷的点滴。</p>
      </header>

      <div v-if="loading" class="pf-loading">烟雨簿翻阅中…</div>

      <template v-else-if="data">
        <!-- 账户卡 + 积分进度 -->
        <div class="pf-account card reveal">
          <div class="pf-avatar">{{ (data.nickname || data.account || '客').slice(0, 1) }}</div>
          <div class="pf-identity">
            <template v-if="editingNick">
              <div class="pf-nick-edit">
                <input
                  v-model="nickDraft" class="pf-nick-input" maxlength="20"
                  placeholder="起个江湖名号（1-20 字）"
                  @keyup.enter="saveNick" @keyup.esc="editingNick = false"
                />
                <button type="button" class="pf-nick-save" :disabled="nickSaving || !nickDraft.trim()" @click="saveNick">保存</button>
                <button type="button" class="pf-nick-cancel" @click="editingNick = false">取消</button>
              </div>
            </template>
            <template v-else>
              <h2>
                {{ data.nickname || data.account }}
                <button type="button" class="pf-nick-edit-btn" title="修改名号" @click="startEditNick">✎</button>
              </h2>
              <p class="pf-acc-line">{{ data.account }}<span class="pf-role">{{ data.role === 'admin' ? '阁主' : '侠客' }}</span></p>
            </template>
          </div>
          <div class="pf-level">
            <div class="pf-level-top">
              <span class="pf-level-name">{{ data.level }}</span>
              <span class="pf-points">{{ data.points }} 文气</span>
            </div>
            <div class="pf-bar"><i :style="{ width: (data.levelProgress || 0) + '%' }"></i></div>
            <p class="pf-next">{{ data.nextPoints > 0 ? `距下一境界还差 ${data.nextPoints - data.points} 文气` : '已臻化境，江湖任你行' }}</p>
          </div>
        </div>

        <!-- 数字速览 -->
        <div class="pf-stats reveal">
          <div class="pf-stat">
            <span class="pf-stat-n">{{ stats.favorites }}</span>
            <span class="pf-stat-l">珍藏</span>
          </div>
          <div class="pf-stat">
            <span class="pf-stat-n">{{ stats.visits }}</span>
            <span class="pf-stat-l">足迹</span>
          </div>
          <div class="pf-stat">
            <span class="pf-stat-n">{{ stats.poems }}</span>
            <span class="pf-stat-l">留句</span>
          </div>
          <button type="button" class="pf-stat pf-stat-btn" @click="activeTab = 'achievements'">
            <span class="pf-stat-n">{{ achievements ? achievements.unlocked : '—' }}<small v-if="achievements">/{{ achievements.total }}</small></span>
            <span class="pf-stat-l">成就</span>
          </button>
        </div>

        <!-- 三个分栏 -->
        <div class="pf-panel card reveal">
          <div class="pf-tabs">
            <button
              v-for="t in tabs" :key="t.key" type="button"
              :class="{ active: activeTab === t.key }"
              @click="activeTab = t.key"
            >{{ t.label }}</button>
          </div>

          <!-- 成就徽章墙 -->
          <div v-if="activeTab === 'achievements'" class="pf-ach">
            <div v-if="!achievements" class="pf-empty">徽章簿翻阅中…</div>
            <template v-else>
              <p class="pf-ach-lead">已解锁 {{ achievements.unlocked }} / {{ achievements.total }} 枚徽章 · 不争朝夕，慢慢攒来</p>
              <div class="pf-ach-grid">
                <div
                  v-for="a in achievements.items" :key="a.code"
                  class="pf-badge" :class="{ got: a.unlocked }"
                >
                  <div class="pf-badge-icon">{{ a.icon }}</div>
                  <div class="pf-badge-name">{{ a.name }}</div>
                  <p class="pf-badge-desc">{{ a.desc }}</p>
                  <div class="pf-badge-bar"><i :style="{ width: a.progress + '%' }"></i></div>
                  <span class="pf-badge-prog">{{ a.unlocked ? '已达成' : a.current + ' / ' + a.target }}</span>
                </div>
              </div>
            </template>
          </div>

          <div v-else-if="!currentList.length" class="pf-empty">
            <InkMotif :cat="activeTab" class="pf-empty-motif" />
            <p>{{ activeTab === 'favorites' ? '还没有珍藏，去首页拾几件心仪之物吧。' : activeTab === 'visits' ? '尚未留下足迹，展卷阅读自会记下。' : '尚未留句，去「众声诗笺」写一句吧。' }}</p>
            <button type="button" class="btn primary" @click="router.push({ name: 'home' })">入阁拾遗</button>
          </div>

          <!-- 收藏 / 足迹：卡片网格 -->
          <div v-else-if="activeTab !== 'poems'" class="pf-grid">
            <div v-for="it in currentList" :key="it.id" class="pf-card" @click="goDetail(it.id)">
              <div class="pf-cover">
                <img v-if="cardCover(it)" :src="cardCover(it)" :alt="it.title" loading="lazy" />
                <InkMotif v-else :cat="it.category" />
                <button
                  v-if="activeTab === 'favorites'" type="button" class="pf-unfav"
                  title="取消收藏" @click.stop="onUnfav(it.id)"
                >✕</button>
              </div>
              <div class="pf-card-body">
                <h3>{{ it.title }}</h3>
                <p>{{ it.desc }}</p>
                <p v-if="activeTab === 'visits'" class="pf-visit-meta">读过 {{ it.times }} 次 · {{ it.visitedAt }}</p>
              </div>
            </div>
          </div>

          <!-- 我的留句：竖排诗笺列表 -->
          <div v-else class="pf-poems">
            <div v-for="p in currentList" :key="p.id" class="pf-poem">
              <span class="pf-poem-quote">「</span>
              <p class="pf-poem-text">{{ p.content }}</p>
              <p class="pf-poem-source">— {{ p.source || '佚名' }} · {{ p.createdAt }}</p>
            </div>
          </div>
        </div>
      </template>

      <div v-else class="pf-empty">登录状态已失效，请重新登录。</div>

      <footer class="pf-foot">离恨烟 © 烟雨阁 · 江湖行录</footer>
    </div>
  </section>
</template>

<style scoped>
.profile-view { position: relative; min-height: 100vh; padding: 64px 20px 40px; overflow: hidden; }
.pf-mist { position: absolute; border-radius: 50%; filter: blur(70px); opacity: 0.28; pointer-events: none; z-index: 0; }
.pf-mist.m1 { width: 460px; height: 460px; background: #a9cdc5; top: -140px; left: -120px; }
.pf-mist.m2 { width: 400px; height: 400px; background: #e6d9bd; bottom: -120px; right: -100px; }
.pf-inner { position: relative; z-index: 2; max-width: 1040px; margin: 0 auto; }

.pf-head { text-align: center; margin-bottom: 30px; position: relative; }
.pf-seal { margin: 0 auto 14px; }
.pf-title { font-size: 30px; letter-spacing: 6px; margin: 0 0 10px; color: var(--ink); font-weight: normal; }
.pf-sub { font-size: 14px; letter-spacing: 2px; color: var(--ink-soft); opacity: 0.75; margin: 0; }
.pf-loading, .pf-empty { text-align: center; color: var(--ink-soft); padding: 50px 10px; font-size: 14px; letter-spacing: 2px; }
.pf-empty .btn { margin-top: 16px; }

.pf-account { display: flex; align-items: center; gap: 20px; padding: 24px 28px; margin-bottom: 18px; flex-wrap: wrap; }
.pf-avatar { width: 64px; height: 64px; border-radius: 50%; flex: none; display: flex; align-items: center; justify-content: center; background: linear-gradient(120deg, #28524b, #3d6f66); color: #f8f2e4; font-size: 28px; box-shadow: 0 6px 16px rgba(40, 82, 75, 0.25); }
.pf-identity { flex: 1; min-width: 180px; }
.pf-identity h2 { margin: 0 0 6px; font-size: 21px; letter-spacing: 3px; color: var(--ink); font-weight: 500; display: flex; align-items: center; gap: 8px; }
.pf-nick-edit-btn { border: 0; background: transparent; color: var(--gold-deep); font-size: 16px; cursor: pointer; opacity: 0.6; padding: 2px 6px; transition: opacity 0.2s, transform 0.2s; }
.pf-nick-edit-btn:hover { opacity: 1; transform: scale(1.15); }
.pf-nick-edit { display: flex; align-items: center; gap: 8px; margin-bottom: 6px; }
.pf-nick-input { flex: 1; min-width: 140px; max-width: 260px; border: 1px solid rgba(163, 127, 61, 0.5); border-radius: 6px; padding: 6px 10px; font: inherit; font-size: 15px; color: var(--ink); background: rgba(255,255,255,0.6); outline: none; }
.pf-nick-input:focus { border-color: var(--jade); }
.pf-nick-save, .pf-nick-cancel { border: 0; border-radius: 6px; padding: 6px 12px; font-size: 13px; cursor: pointer; }
.pf-nick-save { background: linear-gradient(120deg, #28524b, #3d6f66); color: #f8f2e4; }
.pf-nick-save:disabled { opacity: 0.5; cursor: not-allowed; }
.pf-nick-cancel { background: transparent; color: var(--ink-soft); border: 1px solid rgba(61,80,75,0.25); }
.pf-acc-line { margin: 0; font-size: 13px; color: var(--ink-soft); opacity: 0.8; display: flex; align-items: center; gap: 10px; }
.pf-role { border: 1px solid rgba(163, 127, 61, 0.6); color: var(--gold-deep); border-radius: 999px; padding: 1px 10px; font-size: 12px; }
.pf-level { flex: 1; min-width: 240px; }
.pf-level-top { display: flex; justify-content: space-between; align-items: baseline; margin-bottom: 8px; }
.pf-level-name { font-size: 16px; letter-spacing: 3px; color: var(--cinnabar); }
.pf-points { font-size: 12px; color: var(--gold-deep); }
.pf-bar { height: 7px; border-radius: 999px; background: rgba(61, 80, 75, 0.15); overflow: hidden; }
.pf-bar i { display: block; height: 100%; border-radius: 999px; background: linear-gradient(90deg, var(--jade), var(--gold-deep)); transition: width 0.6s ease; }
.pf-next { margin: 8px 0 0; font-size: 12px; color: var(--ink-soft); opacity: 0.7; }

.pf-stats { display: grid; grid-template-columns: repeat(4, 1fr); gap: 14px; margin-bottom: 18px; }
.pf-stat { background: var(--color-background-primary, rgba(250, 248, 240, 0.85)); border: 0.5px solid rgba(163, 127, 61, 0.3); border-radius: 12px; padding: 18px; text-align: center; }
.pf-stat-btn { font-family: inherit; cursor: pointer; transition: transform 0.2s, border-color 0.2s; }
.pf-stat-btn:hover { transform: translateY(-3px); border-color: var(--gold-deep); }
.pf-stat-n { display: block; font-size: 30px; color: var(--ink); font-weight: 500; line-height: 1.2; }
.pf-stat-n small { font-size: 15px; color: var(--ink-soft); font-weight: 400; }
.pf-stat-l { display: block; font-size: 13px; letter-spacing: 3px; color: var(--ink-soft); margin-top: 6px; }

.pf-panel { padding: 24px 28px 30px; }
.pf-tabs { display: flex; gap: 8px; border-bottom: 1px solid rgba(163, 127, 61, 0.25); margin-bottom: 22px; flex-wrap: wrap; }
.pf-tabs button { border: none; background: none; font-family: inherit; font-size: 15px; letter-spacing: 3px; color: var(--ink-soft); padding: 10px 4px; cursor: pointer; position: relative; }
.pf-tabs button.active { color: var(--cinnabar); }
.pf-tabs button.active::after { content: ''; position: absolute; left: 0; right: 0; bottom: -1px; height: 2px; background: var(--cinnabar); border-radius: 2px; }

.pf-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(210px, 1fr)); gap: 18px; }
.pf-card { border: 0.5px solid rgba(163, 127, 61, 0.3); border-radius: 12px; overflow: hidden; cursor: pointer; background: rgba(250, 248, 240, 0.6); transition: transform 0.25s, box-shadow 0.25s; }
.pf-card:hover { transform: translateY(-4px); box-shadow: 0 12px 28px rgba(40, 62, 57, 0.16); }
.pf-cover { position: relative; height: 120px; background: rgba(207, 227, 222, 0.35); display: flex; align-items: center; justify-content: center; color: var(--jade); }
.pf-cover img { width: 100%; height: 100%; object-fit: cover; }
.pf-cover .ink-motif { width: 48px; height: 48px; opacity: 0.5; }
.pf-unfav { position: absolute; top: 8px; right: 8px; width: 26px; height: 26px; border-radius: 50%; border: none; background: rgba(179, 54, 43, 0.85); color: #fff; font-size: 13px; cursor: pointer; line-height: 1; }
.pf-unfav:hover { background: #8f2a21; }
.pf-card-body { padding: 12px 14px 16px; }
.pf-card-body h3 { margin: 0 0 6px; font-size: 15px; letter-spacing: 1px; color: var(--ink); font-weight: 500; }
.pf-card-body p { margin: 0; font-size: 12.5px; color: var(--ink-soft); line-height: 1.6; opacity: 0.85; }
.pf-visit-meta { margin-top: 8px !important; font-size: 11.5px !important; color: var(--gold-deep) !important; }

.pf-poems { display: flex; flex-direction: column; gap: 14px; }
.pf-poem { position: relative; border-left: 2px solid rgba(179, 54, 43, 0.4); padding: 6px 16px; background: rgba(250, 248, 240, 0.5); border-radius: 0 10px 10px 0; }
.pf-poem-quote { position: absolute; left: 6px; top: 2px; font-size: 26px; color: rgba(179, 54, 43, 0.25); }
.pf-poem-text { margin: 4px 0 8px; font-size: 16px; letter-spacing: 2px; color: var(--ink); line-height: 1.7; }
.pf-poem-source { margin: 0; font-size: 12px; color: var(--ink-soft); opacity: 0.7; text-align: right; }
.pf-empty-motif { width: 42px; height: 42px; opacity: 0.35; color: var(--jade); margin: 0 auto 12px; display: block; }

/* 成就徽章墙 */
.pf-ach-lead { text-align: center; font-size: 13px; letter-spacing: 2px; color: var(--ink-soft); margin: 0 0 20px; }
.pf-ach-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(150px, 1fr)); gap: 16px; }
.pf-badge { position: relative; border: 0.5px solid rgba(163, 127, 61, 0.28); border-radius: 14px; padding: 18px 12px 14px; text-align: center; background: rgba(240, 238, 228, 0.5); filter: grayscale(0.85); opacity: 0.62; transition: all 0.3s; }
.pf-badge.got { filter: none; opacity: 1; background: rgba(250, 246, 232, 0.9); border-color: rgba(163, 127, 61, 0.65); box-shadow: 0 6px 18px rgba(163, 127, 61, 0.16); }
.pf-badge-icon { font-size: 34px; line-height: 1; margin-bottom: 10px; }
.pf-badge.got .pf-badge-icon { animation: badge-pop 0.5s ease both; }
@keyframes badge-pop { 0% { transform: scale(0.6); opacity: 0; } 70% { transform: scale(1.15); } 100% { transform: scale(1); opacity: 1; } }
.pf-badge-name { font-size: 15px; letter-spacing: 2px; color: var(--ink); margin-bottom: 6px; }
.pf-badge.got .pf-badge-name { color: var(--cinnabar); }
.pf-badge-desc { font-size: 11.5px; color: var(--ink-soft); line-height: 1.5; margin: 0 0 12px; min-height: 34px; opacity: 0.85; }
.pf-badge-bar { height: 5px; border-radius: 999px; background: rgba(61, 80, 75, 0.14); overflow: hidden; margin-bottom: 6px; }
.pf-badge-bar i { display: block; height: 100%; border-radius: 999px; background: linear-gradient(90deg, var(--jade), var(--gold-deep)); transition: width 0.6s ease; }
.pf-badge-prog { font-size: 11px; color: var(--gold-deep); }
.pf-badge.got .pf-badge-prog { color: var(--cinnabar); }

.pf-foot { text-align: center; margin-top: 34px; font-size: 12px; letter-spacing: 3px; color: var(--ink-soft); opacity: 0.5; }

@media (max-width: 640px) {
  .profile-view { padding: 40px 14px 30px; }
  .pf-title { font-size: 24px; letter-spacing: 4px; }
  .pf-account { padding: 18px; gap: 14px; }
  .pf-panel { padding: 18px 14px 24px; }
  .pf-stats { gap: 8px; grid-template-columns: repeat(2, 1fr); }
  .pf-stat { padding: 12px 6px; }
  .pf-stat-n { font-size: 24px; }
  .pf-ach-grid { gap: 10px; }
}
</style>
