<template>
  <div class="app-container noon-home">
    <!-- 欢迎 / 站点上下文 -->
    <el-card class="welcome-card" shadow="never">
      <div class="welcome-main">
        <div>
          <div class="welcome-title">你好，{{ displayName }}，欢迎回到 Noon ERP 工作台</div>
          <div class="welcome-sub">
            查看当前站点的采购和库存相关信息。
          </div>
        </div>
        <div class="welcome-meta">
          <el-tag type="primary" effect="plain" size="small">当前站点：{{ siteLabel }}</el-tag>
          <span class="welcome-date">{{ today }}</span>
        </div>
      </div>
    </el-card>

    <!-- 关键指标：真实计数 -->
    <div class="section-head">
      <div>
        <span class="section-title">关键指标</span>
        <span class="section-sub">单据数量来自真实接口 · 站点：{{ siteLabel }}</span>
      </div>
      <el-button link type="primary" :loading="loading" @click="loadCounts">刷新数据</el-button>
    </div>

    <el-row :gutter="16" class="kpi-row">
      <el-col v-for="k in countKpis" :key="k.key" :xs="12" :sm="12" :md="6">
        <el-card class="kpi-card" shadow="hover" @click="go(k.path)">
          <div class="kpi-label">{{ k.label }}</div>
          <div class="kpi-value">
            {{ kpiDisplay(k) }}<span v-if="k.value !== null" class="kpi-unit">{{ k.unit }}</span>
          </div>
          <div class="kpi-source">{{ k.source }}</div>
          <div class="kpi-foot">
            <el-tag v-if="k.noPerm" size="small" type="warning" effect="plain">无接口权限</el-tag>
            <el-tag v-else-if="k.failed" size="small" type="danger" effect="plain">接口暂不可用</el-tag>
            <el-tag v-else size="small" type="success" effect="plain">真实数据</el-tag>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 常用业务入口 -->
    <el-card class="flow-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span class="section-title">常用业务入口</span>
          <span class="section-sub">点击进入对应页面</span>
        </div>
      </template>
      <el-row :gutter="12">
        <el-col v-for="(step, index) in flowSteps" :key="step.name" :xs="24" :sm="12" :md="8" :lg="3">
          <div
            class="flow-node"
            :class="{ 'flow-disabled': !step.path }"
            @click="go(step.path)"
          >
            <div class="flow-index">0{{ index + 1 }}</div>
            <div class="flow-name">{{ step.name }}</div>
            <div class="flow-desc">{{ step.desc }}</div>
            <div class="flow-status">
              <el-tag v-if="step.path" size="small" type="success" effect="plain">已实现</el-tag>
              <el-tag v-else size="small" type="info" effect="plain">{{ step.tag || '规划中' }}</el-tag>
            </div>
          </div>
        </el-col>
      </el-row>
    </el-card>

    <el-card class="planned-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span class="section-title">后续规划</span>
        </div>
      </template>
      <el-row :gutter="16">
        <el-col :xs="24" :sm="12">
          <div class="planned-item">
            <div class="planned-title">财务与利润 <el-tag size="small" type="info" effect="plain">未实现</el-tag></div>
            <div class="planned-desc">销售额、费用、利润与账单核对</div>
          </div>
        </el-col>
        <el-col :xs="24" :sm="12">
          <div class="planned-item">
            <div class="planned-title">AI 辅助分析 <el-tag size="small" type="info" effect="plain">未实现</el-tag></div>
            <div class="planned-desc">智能分析与待复核建议</div>
          </div>
        </el-col>
      </el-row>
    </el-card>

  </div>
</template>

<script setup name="Index">
import { listOrder } from '@/api/noon/purchasing/order'
import { listSupplier } from '@/api/noon/purchasing/supplier'
import useSiteStore from '@/store/modules/site'
import useUserStore from '@/store/modules/user'

const router = useRouter()
const siteStore = useSiteStore()
const userStore = useUserStore()

const loading = ref(false)
const displayName = computed(() => userStore.nickName || '用户')
const siteLabel = computed(() => {
  const code = siteStore.siteCode
  if (code === 'ALL') return '全部授权站点'
  const found = siteStore.siteOptions.find(item => item.value === code)
  return found ? found.label : code
})
const today = new Date().toLocaleDateString('zh-CN', {
  year: 'numeric', month: 'long', day: 'numeric', weekday: 'long'
})

// 单据计数：仅展示真实 list 接口返回的 total；无权限/失败时显示占位而非模拟数字
// 订单退货菜单组已移除，首页不再展示销售订单/退货单计数卡片（详见协作记录 2026-12-11）
const countKpis = reactive([
  { key: 'purchase', label: '采购单', unit: '单', perm: 'noon:purchasing:order:list', source: '来源：采购单 list 接口 total', path: '/noon-purchasing/order', value: null, noPerm: false, failed: false },
  { key: 'supplier', label: '供应商', unit: '家', perm: 'noon:purchasing:supplier:list', source: '来源：供应商 list 接口 total', path: '/noon-purchasing/supplier', value: null, noPerm: false, failed: false }
])

const listApis = {
  purchase: listOrder,
  supplier: listSupplier
}

function hasPerm(perm) {
  const perms = userStore.permissions || []
  return perms.includes('*:*:*') || perms.includes(perm)
}

function kpiDisplay(k) {
  if (k.value === null) return loading.value && !k.failed && !k.noPerm ? '…' : '—'
  return String(k.value)
}

async function loadCounts() {
  loading.value = true
  const siteQuery = siteStore.siteCode === 'ALL' ? {} : { siteCode: siteStore.siteCode }
  await Promise.all(countKpis.map(async (k) => {
    if (!hasPerm(k.perm)) {
      k.noPerm = true
      k.failed = false
      k.value = null
      return
    }
    k.noPerm = false
    try {
      const res = await listApis[k.key]({ ...siteQuery, offset: 0, limit: 1 })
      const payload = res && res.data ? res.data : {}
      k.value = Number(payload.total || 0)
      k.failed = false
    } catch (e) {
      k.value = null
      k.failed = true
    }
  }))
  loading.value = false
}

function go(path) {
  if (path) router.push(path)
}

// 业务闭环：仅指向已注册的、真实存在的路由；未实现环节不跳转
const flowSteps = [
  { name: '商品映射', desc: 'Partner SKU 映射', path: '/noon-masterdata/partner-sku' },
  { name: '采购', desc: '采购单管理', path: '/noon-purchasing/order' },
  { name: 'ASN 送仓', desc: '系统 ASN 入仓', path: '/noon-logistics/asn' },
  { name: '平台 ASN', desc: '平台实收与确认', path: '/noon-official/asn-list' },
  { name: '销售明细', desc: 'Noon Sales 明细', path: '/noon-official/sales-list' },
  { name: '库存快照', desc: 'Noon 平台库存', path: '/noon-official/fbn-compare' }
]

onMounted(loadCounts)
watch(() => siteStore.siteCode, loadCounts)
</script>

<style scoped lang="scss">
.noon-home {
  padding: 16px;

  .planned-card {
    margin-bottom: 16px;
    .planned-item { padding: 8px 0; }
    .planned-title { font-size: 14px; font-weight: 600; }
    .planned-desc { margin-top: 8px; font-size: 12px; color: var(--el-text-color-secondary); }
  }

  .scope-alert {
    margin-bottom: 16px;
    :deep(.el-alert__title) {
      font-weight: 600;
      font-size: 13px;
    }
    :deep(.el-alert__description) {
      font-size: 12px;
      line-height: 1.7;
    }
  }

  .welcome-card {
    margin-bottom: 16px;
    background: linear-gradient(100deg, var(--el-color-primary-light-9), var(--el-bg-color) 60%);
    border-color: var(--el-border-color-lighter);

    .welcome-main {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 12px;

      .welcome-title {
        font-size: 18px;
        font-weight: 600;
        color: var(--el-text-color-primary);
      }
      .welcome-sub {
        margin-top: 6px;
        font-size: 12px;
        color: var(--el-text-color-regular);
      }
      .welcome-meta {
        display: flex;
        align-items: center;
        gap: 12px;
        .welcome-date {
          font-size: 12px;
          color: var(--el-text-color-secondary);
        }
      }
    }
  }

  .section-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin: 4px 0 12px;
  }
  .section-title {
    font-size: 15px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }
  .section-sub {
    margin-left: 10px;
    font-size: 12px;
    font-weight: 400;
    color: var(--el-text-color-secondary);
  }
  .card-header {
    display: flex;
    align-items: baseline;
    flex-wrap: wrap;
  }

  .kpi-row {
    margin-bottom: 16px;
  }
  .kpi-card {
    min-height: 124px;
    cursor: pointer;
    border-color: var(--el-border-color-lighter);
    &:hover {
      border-color: var(--el-color-primary-light-5);
    }
    .kpi-label {
      font-size: 13px;
      color: var(--el-text-color-regular);
    }
    .kpi-value {
      margin: 8px 0 4px;
      font-size: 26px;
      font-weight: 600;
      line-height: 1.2;
      color: var(--el-color-primary);
      .kpi-unit {
        margin-left: 4px;
        font-size: 12px;
        font-weight: 400;
        color: var(--el-text-color-secondary);
      }
    }
    .kpi-value-muted {
      color: var(--el-text-color-placeholder);
    }
    .kpi-source {
      font-size: 11px;
      color: var(--el-text-color-secondary);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    .kpi-foot {
      margin-top: 10px;
    }
    &.kpi-pending {
      cursor: default;
      background: var(--el-fill-color-lighter);
      &:hover {
        border-color: var(--el-border-color-lighter);
      }
    }
  }

  .flow-card {
    margin-bottom: 16px;
    .flow-node {
      height: 132px;
      padding: 12px;
      box-sizing: border-box;
      border: 1px solid var(--el-border-color-lighter);
      border-radius: 6px;
      background: var(--el-bg-color);
      cursor: pointer;
      transition: border-color 0.2s, box-shadow 0.2s, transform 0.2s;
      &:hover {
        border-color: var(--el-color-primary-light-5);
        box-shadow: 0 2px 10px rgba(0, 0, 0, 0.06);
        transform: translateY(-2px);
      }
      .flow-index {
        font-size: 12px;
        font-weight: 700;
        color: var(--el-color-primary);
      }
      .flow-name {
        margin-top: 8px;
        font-size: 14px;
        font-weight: 600;
        color: var(--el-text-color-primary);
      }
      .flow-desc {
        margin-top: 4px;
        font-size: 11px;
        color: var(--el-text-color-secondary);
        min-height: 16px;
      }
      .flow-status {
        margin-top: 10px;
      }
      &.flow-disabled {
        cursor: not-allowed;
        background: var(--el-fill-color-lighter);
        border-color: var(--el-border-color-lighter);
        opacity: 0.72;
        &:hover {
          border-color: var(--el-border-color-lighter);
          box-shadow: none;
          transform: none;
        }
        .flow-index,
        .flow-name {
          color: var(--el-text-color-secondary);
        }
      }
    }
    .flow-note {
      margin-top: 14px;
      padding: 10px 12px;
      font-size: 12px;
      line-height: 1.7;
      color: var(--el-text-color-regular);
      background: var(--el-fill-color-lighter);
      border-radius: 4px;
    }
    .planned-modules {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: 8px;
      margin-top: 12px;
      font-size: 12px;
      color: var(--el-text-color-secondary);
    }
  }

  .bottom-row {
    margin-bottom: 16px;
    .info-card {
      height: 100%;
      .plain-list {
        list-style: none;
        margin: 12px 0 0;
        padding: 0;
        li {
          display: flex;
          align-items: center;
          justify-content: space-between;
          padding: 6px 0;
          font-size: 12px;
          color: var(--el-text-color-regular);
          border-bottom: 1px solid var(--el-border-color-lighter);
          &:last-child {
            border-bottom: none;
          }
        }
      }
      .empty-tip {
        font-size: 12px;
        line-height: 1.6;
        color: var(--el-text-color-secondary);
        text-align: center;
        padding: 0 8px 12px;
      }
    }
  }

  .footer-note {
    text-align: center;
    font-size: 12px;
    color: var(--el-text-color-placeholder);
    padding: 8px 0 16px;
  }
}
</style>
