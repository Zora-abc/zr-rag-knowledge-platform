<template>
  <div class="zr-page">
    <div class="zr-kpi-grid">
      <div class="zr-kpi"><div class="zr-kpi-label">已入库文档</div><div class="zr-kpi-value">{{ stats.documents || 0 }}</div><div class="zr-kpi-sub">PDF / DOCX / MD / TXT</div></div>
      <div class="zr-kpi"><div class="zr-kpi-label">索引分块</div><div class="zr-kpi-value">{{ stats.chunks || 0 }}</div><div class="zr-kpi-sub">带页码与章节标题</div></div>
      <div class="zr-kpi"><div class="zr-kpi-label">累计问答</div><div class="zr-kpi-value">{{ stats.queries || 0 }}</div><div class="zr-kpi-sub">全链路留痕</div></div>
      <div class="zr-kpi"><div class="zr-kpi-label">边界拒答率</div><div class="zr-kpi-value" style="color:#ea580c">{{ pct(stats.refusalRate) }}</div><div class="zr-kpi-sub">拒答 {{ stats.refused || 0 }} 次</div></div>
    </div>

    <el-row :gutter="16">
      <el-col :span="12">
        <div class="zr-card">
          <div class="zr-card-title">检索策略评测对照
            <el-button link type="primary" @click="$router.push('/evaluation')">进入评测中心 →</el-button>
          </div>
          <div ref="evalChart" style="height:270px"></div>
          <div v-if="!latestRuns.length" class="zr-muted" style="text-align:center;font-size:12px">暂无评测批次，可在评测中心一键运行</div>
        </div>
      </el-col>
      <el-col :span="12">
        <div class="zr-card">
          <div class="zr-card-title">问答链路耗时构成（最近 20 条，ms）</div>
          <div ref="latencyChart" style="height:270px"></div>
        </div>
      </el-col>
    </el-row>

    <div class="zr-card">
      <div class="zr-card-title">最近问答记录
        <el-button link type="primary" @click="$router.push('/ask')">开始提问 →</el-button>
      </div>
      <el-table :data="recentLogs" size="small" stripe>
        <el-table-column prop="question" label="问题" show-overflow-tooltip min-width="260" />
        <el-table-column label="结果" width="90">
          <template #default="{ row }">
            <el-tag :type="row.refused ? 'warning' : 'success'" size="small">{{ row.refused ? '已拒答' : '已回答' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="hitCount" label="命中分块" width="90" />
        <el-table-column label="总耗时" width="90">
          <template #default="{ row }">{{ (row.embeddingMs || 0) + (row.retrieveMs || 0) + (row.generateMs || 0) }} ms</template>
        </el-table-column>
        <el-table-column prop="model" label="生成模型" width="150" show-overflow-tooltip />
        <el-table-column prop="createTime" label="时间" width="160" />
      </el-table>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, nextTick } from 'vue'
import * as echarts from 'echarts'
import { api } from '../api'

const stats = ref({})
const recentLogs = ref([])
const latestRuns = ref([])
const evalChart = ref()
const latencyChart = ref()

const pct = v => ((Number(v) || 0) * 100).toFixed(1) + '%'

onMounted(async () => {
  const [s, logs, runs] = await Promise.all([
    api.stats(),
    api.queryLogs({ page: 1, size: 20 }),
    api.evalRuns({ page: 1, size: 20 })
  ])
  stats.value = s
  recentLogs.value = logs.records || []
  // 取同一批（最近三个）评测结果做策略对照
  const all = runs.records || []
  const topId = all.length ? all[0].id : null
  latestRuns.value = all.filter(r => r.id >= topId - 2).slice(0, 3).sort((a, b) => a.id - b.id)
  await nextTick()
  renderCharts()
})

function renderCharts() {
  const runs = latestRuns.value
  echarts.init(evalChart.value).setOption({
    tooltip: { trigger: 'axis' },
    legend: { bottom: 0, textStyle: { fontSize: 11 } },
    grid: { left: 46, right: 20, top: 30, bottom: 50 },
    xAxis: { type: 'category', data: runs.map(r => r.strategy), axisLabel: { fontSize: 10 } },
    yAxis: { type: 'value', max: 1, axisLabel: { formatter: v => (v * 100).toFixed(0) + '%' } },
    series: [
      { name: 'Recall@3', type: 'bar', barMaxWidth: 26, data: runs.map(r => Number(r.recallAt3 || 0)), itemStyle: { color: '#2563EB', borderRadius: [3, 3, 0, 0] } },
      { name: '拒答准确率', type: 'bar', barMaxWidth: 26, data: runs.map(r => Number(r.refusalAccuracy || 0)), itemStyle: { color: '#16A34A', borderRadius: [3, 3, 0, 0] } },
      { name: 'MRR', type: 'line', smooth: true, data: runs.map(r => Number(r.mrr || 0)), itemStyle: { color: '#EA580C' } }
    ]
  })
  const logs = recentLogs.value
  const avg = key => Math.round(logs.reduce((s, r) => s + (Number(r[key]) || 0), 0) / (logs.length || 1))
  echarts.init(latencyChart.value).setOption({
    tooltip: { trigger: 'item', formatter: '{b}: {c} ms' },
    legend: { bottom: 0, textStyle: { fontSize: 11 } },
    series: [{
      type: 'pie', radius: ['42%', '68%'], center: ['50%', '44%'],
      label: { formatter: '{b}\n{c} ms' },
      data: [
        { name: '向量化', value: avg('embeddingMs'), itemStyle: { color: '#2563EB' } },
        { name: '混合检索', value: avg('retrieveMs'), itemStyle: { color: '#0891B2' } },
        { name: '生成', value: avg('generateMs'), itemStyle: { color: '#7C3AED' } }
      ]
    }]
  })
}
</script>
