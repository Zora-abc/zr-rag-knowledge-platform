<template>
  <div class="zr-page">
    <div class="zr-card">
      <div class="zr-card-title">检索调试台
        <span class="zr-muted" style="font-size:12px;font-weight:400">观察向量召回、BM25 召回、RRF 融合与弱信号拒答判定的完整过程</span>
      </div>
      <el-form :inline="true" @submit.prevent="run">
        <el-form-item label="测试问题" style="width:48%">
          <el-input v-model="question" placeholder="输入问题以观察召回排名" clearable />
        </el-form-item>
        <el-form-item label="检索策略">
          <el-select v-model="strategy" style="width:160px">
            <el-option label="纯向量 VECTOR" value="VECTOR" />
            <el-option label="混合检索 HYBRID" value="HYBRID" />
            <el-option label="混合 + 重排 HYBRID_RERANK" value="HYBRID_RERANK" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="run">执行检索</el-button>
        </el-form-item>
      </el-form>
      <div style="display:flex;gap:6px;flex-wrap:wrap">
        <el-tag v-for="q in samples" :key="q" size="small" effect="plain" style="cursor:pointer" @click="question = q; run()">{{ q }}</el-tag>
      </div>
    </div>

    <template v-if="result">
      <div class="zr-kpi-grid" style="grid-template-columns:repeat(4,1fr)">
        <div class="zr-kpi"><div class="zr-kpi-label">最终策略</div><div style="font-size:18px;font-weight:600;margin-top:6px">{{ result.strategy }}</div></div>
        <div class="zr-kpi"><div class="zr-kpi-label">Top 融合分</div><div style="font-size:22px;font-weight:600;margin-top:6px">{{ result.topScore.toFixed(4) }}</div></div>
        <div class="zr-kpi"><div class="zr-kpi-label">拒答判定</div><div style="font-size:22px;font-weight:600;margin-top:6px" :style="{color: result.refused ? '#ea580c' : '#16a34a'}">{{ result.refused ? '拒绝回答' : '通过' }}</div></div>
        <div class="zr-kpi"><div class="zr-kpi-label">检索耗时</div><div style="font-size:22px;font-weight:600;margin-top:6px">{{ result.retrieveMs }} ms</div></div>
      </div>

      <div class="zr-card">
        <div class="zr-card-title">召回分块排序（{{ result.chunks.length }}）</div>
        <el-table :data="result.chunks" size="small" stripe>
          <el-table-column prop="rank" label="排名" width="60" />
          <el-table-column label="来源" width="190" show-overflow-tooltip>
            <template #default="{ row }">
              <div>{{ row.fileName }}</div>
              <div class="zr-muted" style="font-size:11px">第 {{ row.pageNo }} 页 · {{ row.sectionTitle || '正文' }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="content" label="分块内容" min-width="240" show-overflow-tooltip />
          <el-table-column label="向量余弦" width="110">
            <template #default="{ row }">
              <div style="font-size:12px">{{ row.vectorScore.toFixed(4) }}</div>
              <div class="zr-score-bar"><div class="zr-score-fill" :style="{width: Math.min(100, row.vectorScore * 100) + '%'}"></div></div>
            </template>
          </el-table-column>
          <el-table-column label="BM25" width="90">
            <template #default="{ row }"><span style="font-size:12px">{{ row.bm25Score.toFixed(2) }}</span></template>
          </el-table-column>
          <el-table-column label="RRF 融合" width="100">
            <template #default="{ row }"><span style="font-size:12px">{{ row.rrfScore.toFixed(4) }}</span></template>
          </el-table-column>
          <el-table-column label="最终得分" width="110">
            <template #default="{ row }">
              <div style="font-size:12px;font-weight:600;color:#2563EB">{{ row.finalScore.toFixed(4) }}</div>
              <div class="zr-score-bar"><div class="zr-score-fill" :style="{width: Math.min(100, row.finalScore * 100) + '%', background: '#16A34A'}"></div></div>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div class="zr-card">
        <div class="zr-card-title">打分细节（向量 Top5 / BM25 Top5 / 拒答阈值）</div>
        <div class="zr-code" style="max-height:320px;overflow:auto">{{ JSON.stringify(result.scoreDetail, null, 2) }}</div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api'

const question = ref('单笔采购金额超过多少需要分管副总审批？')
const strategy = ref('HYBRID_RERANK')
const loading = ref(false)
const result = ref(null)
const samples = ['GB/T 2828.1 抽样标准', 'A 级供应商可以享受哪些待遇？', '公司员工食堂的午餐菜单是什么？']

async function run() {
  if (!question.value.trim()) { ElMessage.warning('请输入问题'); return }
  loading.value = true
  try {
    result.value = await api.search({ question: question.value.trim(), strategy: strategy.value })
  } finally { loading.value = false }
}
</script>
