<template>
  <div class="zr-page">
    <div class="zr-card">
      <div class="zr-card-title">离线评测中心
        <div style="display:flex;gap:8px;align-items:center">
          <el-select v-model="strategy" size="small" style="width:170px">
            <el-option label="全部三策略对照" value="ALL" />
            <el-option label="纯向量 VECTOR" value="VECTOR" />
            <el-option label="混合检索 HYBRID" value="HYBRID" />
            <el-option label="混合 + 重排 HYBRID_RERANK" value="HYBRID_RERANK" />
          </el-select>
          <el-button size="small" @click="importCases">导入评测集</el-button>
          <el-button type="primary" size="small" :loading="running" @click="runEval">运行评测</el-button>
        </div>
      </div>
      <div style="display:flex;gap:8px;flex-wrap:wrap;align-items:center">
        <span class="zr-muted" style="font-size:12px">评测用例 {{ cases.length }} 条：</span>
        <el-tag v-for="(n, k) in categoryCount" :key="k" size="small" effect="plain">{{ k }} {{ n }}</el-tag>
      </div>
    </div>

    <el-row :gutter="16" v-if="latestRuns.length">
      <el-col :span="14">
        <div class="zr-card">
          <div class="zr-card-title">最新批次策略对照</div>
          <div ref="chart" style="height:280px"></div>
        </div>
      </el-col>
      <el-col :span="10">
        <div class="zr-card">
          <div class="zr-card-title">指标数值</div>
          <el-table :data="latestRuns" size="small" stripe>
            <el-table-column prop="strategy" label="策略" min-width="120" />
            <el-table-column label="Recall@3" width="90"><template #default="{ row }">{{ pct(row.recallAt3) }}</template></el-table-column>
            <el-table-column label="MRR" width="75"><template #default="{ row }">{{ Number(row.mrr || 0).toFixed(3) }}</template></el-table-column>
            <el-table-column label="拒答" width="80"><template #default="{ row }">{{ pct(row.refusalAccuracy) }}</template></el-table-column>
            <el-table-column label="忠实度" width="80"><template #default="{ row }">{{ pct(row.faithfulness) }}</template></el-table-column>
            <el-table-column label="延迟" width="75"><template #default="{ row }">{{ row.avgLatencyMs }}ms</template></el-table-column>
          </el-table>
          <div class="zr-muted" style="font-size:12px;margin-top:12px;line-height:1.7">
            Recall@K：TopK 覆盖关键事实比例；MRR：首个正确命中排名倒数均值；引用准确率：引用编号指向正确分块比例；拒答准确率：库内不误拒 + 库外正确拒答；忠实度：答案包含关键事实比例（拒答题不计入分母）。
          </div>
        </div>
      </el-col>
    </el-row>

    <div class="zr-card">
      <div class="zr-card-title">评测批次历史</div>
      <el-table :data="runs" size="small" stripe>
        <el-table-column prop="id" label="ID" width="65" />
        <el-table-column prop="runName" label="批次" width="150" />
        <el-table-column prop="strategy" label="策略" width="150" />
        <el-table-column prop="caseCount" label="用例数" width="80" />
        <el-table-column label="Recall@3" width="90"><template #default="{ row }">{{ pct(row.recallAt3) }}</template></el-table-column>
        <el-table-column label="Recall@5" width="90"><template #default="{ row }">{{ pct(row.recallAt5) }}</template></el-table-column>
        <el-table-column label="MRR" width="80"><template #default="{ row }">{{ Number(row.mrr || 0).toFixed(3) }}</template></el-table-column>
        <el-table-column label="引用" width="85"><template #default="{ row }">{{ pct(row.citationAccuracy) }}</template></el-table-column>
        <el-table-column label="拒答" width="85"><template #default="{ row }">{{ pct(row.refusalAccuracy) }}</template></el-table-column>
        <el-table-column label="忠实度" width="85"><template #default="{ row }">{{ pct(row.faithfulness) }}</template></el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }"><el-button link type="primary" size="small" @click="openRun(row)">逐条明细</el-button></template>
        </el-table-column>
      </el-table>
    </div>

    <el-drawer v-model="drawer" :title="`批次 #${currentRun?.id} 逐条明细（${currentRun?.strategy}）`" size="760px">
      <el-table :data="detailRows" size="small" stripe>
        <el-table-column prop="question" label="问题" min-width="220" show-overflow-tooltip />
        <el-table-column prop="category" label="分类" width="90" />
        <el-table-column label="应拒答" width="75"><template #default="{ row }">{{ row.shouldRefuse ? '是' : '否' }}</template></el-table-column>
        <el-table-column label="命中" width="80"><template #default="{ row }">{{ row.hitRank ? '#' + row.hitRank : '—' }}</template></el-table-column>
        <el-table-column label="引用" width="65"><template #default="{ row }">{{ badge(row.citationOk) }}</template></el-table-column>
        <el-table-column label="拒答" width="65"><template #default="{ row }">{{ badge(row.refusalOk) }}</template></el-table-column>
        <el-table-column label="忠实" width="65"><template #default="{ row }">{{ badge(row.faithful) }}</template></el-table-column>
      </el-table>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
import * as echarts from 'echarts'
import { api } from '../api'

const cases = ref([]), runs = ref([]), strategy = ref('ALL'), running = ref(false)
const drawer = ref(false), currentRun = ref(null), detailRows = ref([])
const chart = ref()
const pct = v => ((Number(v) || 0) * 100).toFixed(1) + '%'
const badge = v => v === null || v === undefined ? '—' : (v === 1 ? '✓' : '✗')
const categoryCount = computed(() => {
  const m = {}
  for (const c of cases.value) m[c.category || '未分类'] = (m[c.category || '未分类'] || 0) + 1
  return m
})
const latestRuns = computed(() => {
  const topId = runs.value.length ? runs.value[0].id : null
  return runs.value.filter(r => r.id >= topId - 2).slice(0, 3).sort((a, b) => a.id - b.id)
})

async function load() {
  const [c, r] = await Promise.all([api.evalCases(), api.evalRuns({ page: 1, size: 30 })])
  cases.value = c || []
  runs.value = r.records || []
  await nextTick()
  renderChart()
}

function renderChart() {
  if (!chart.value || !latestRuns.value.length) return
  const data = latestRuns.value
  echarts.init(chart.value).setOption({
    tooltip: { trigger: 'axis' },
    legend: { bottom: 0, textStyle: { fontSize: 11 } },
    grid: { left: 46, right: 20, top: 30, bottom: 50 },
    xAxis: { type: 'category', data: data.map(r => r.strategy), axisLabel: { fontSize: 10 } },
    yAxis: { type: 'value', max: 1, axisLabel: { formatter: v => (v * 100).toFixed(0) + '%' } },
    series: ['recallAt3', 'citationAccuracy', 'refusalAccuracy', 'faithfulness'].map((key, i) => ({
      name: { recallAt3: 'Recall@3', citationAccuracy: '引用准确率', refusalAccuracy: '拒答准确率', faithfulness: '忠实度' }[key],
      type: 'bar', barMaxWidth: 20,
      data: data.map(r => Number(r[key] || 0)),
      itemStyle: { color: ['#2563EB', '#0891B2', '#16A34A', '#7C3AED'][i], borderRadius: [3, 3, 0, 0] }
    }))
  })
}

async function importCases() {
  const n = await api.evalImport('')
  ElMessage.success(`已导入 ${n} 条评测用例`)
  load()
}

async function runEval() {
  running.value = true
  try {
    const res = await api.evalRun(strategy.value)
    ElMessage.success(`评测完成，生成 ${res.length} 个批次`)
    await load()
  } finally { running.value = false }
}

async function openRun(row) {
  currentRun.value = row
  const d = await api.evalRunDetail(row.id)
  detailRows.value = d.results || []
  drawer.value = true
}

onMounted(load)
</script>
