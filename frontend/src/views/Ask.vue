<template>
  <div class="zr-page">
    <el-row :gutter="16">
      <el-col :span="16">
        <div class="zr-card">
          <div class="zr-card-title">智能问答
            <el-radio-group v-model="strategy" size="small">
              <el-radio-button value="VECTOR">纯向量</el-radio-button>
              <el-radio-button value="HYBRID">混合检索</el-radio-button>
              <el-radio-button value="HYBRID_RERANK">混合 + 重排</el-radio-button>
            </el-radio-group>
          </div>
          <el-input v-model="question" type="textarea" :rows="2" maxlength="500"
            placeholder="输入知识库相关问题，例如：单笔采购金额超过多少需要分管副总审批？"
            @keydown.enter.ctrl="ask" />
          <div style="display:flex;justify-content:space-between;align-items:center;margin-top:10px">
            <div style="display:flex;gap:6px;flex-wrap:wrap">
              <el-tag v-for="q in samples" :key="q" size="small" effect="plain" style="cursor:pointer" @click="question = q; ask()">{{ q }}</el-tag>
            </div>
            <el-button type="primary" :loading="loading" @click="ask"><el-icon><Promotion /></el-icon> 提问</el-button>
          </div>
        </div>

        <div v-if="result" class="zr-card">
          <div class="zr-card-title">
            回答
            <el-tag :type="result.refused ? 'warning' : 'success'" size="small">
              {{ result.refused ? '边界拒答（无依据不生成）' : '带引用溯源回答' }}
            </el-tag>
          </div>
          <el-alert v-if="result.refused" type="warning" :closable="false" show-icon
            title="知识库中未找到相关内容，为抑制幻觉已拒答" style="margin-bottom:12px" />
          <div class="zr-answer" v-html="renderAnswer(result.answer)"></div>

          <template v-if="result.citations && result.citations.length">
            <el-divider content-position="left">引用溯源（{{ result.citations.length }}）</el-divider>
            <div v-for="c in result.citations" :key="c.index" class="zr-card" style="margin-bottom:8px;padding:10px 12px;background:#f8fafc">
              <div style="display:flex;gap:8px;align-items:center;margin-bottom:6px">
                <span class="zr-cite-num" style="cursor:default">[{{ c.index }}]</span>
                <b style="font-size:13px">{{ c.fileName }}</b>
                <el-tag size="small" type="info">第 {{ c.pageNo }} 页</el-tag>
                <span class="zr-muted" style="font-size:12px">{{ c.sectionTitle || '正文' }}</span>
              </div>
              <div class="zr-muted" style="font-size:12px;line-height:1.6">{{ c.excerpt }}…</div>
            </div>
          </template>

          <el-divider content-position="left">链路诊断</el-divider>
          <el-row :gutter="10" style="margin-bottom:10px">
            <el-col :span="6"><div class="zr-kpi" style="padding:10px 12px"><div class="zr-kpi-label">向量化</div><div style="font-size:18px;font-weight:600">{{ debug.embeddingMs || 0 }} ms</div></div></el-col>
            <el-col :span="6"><div class="zr-kpi" style="padding:10px 12px"><div class="zr-kpi-label">混合检索</div><div style="font-size:18px;font-weight:600">{{ debug.retrieveMs || 0 }} ms</div></div></el-col>
            <el-col :span="6"><div class="zr-kpi" style="padding:10px 12px"><div class="zr-kpi-label">生成</div><div style="font-size:18px;font-weight:600">{{ debug.generateMs || 0 }} ms</div></div></el-col>
            <el-col :span="6"><div class="zr-kpi" style="padding:10px 12px"><div class="zr-kpi-label">总耗时</div><div style="font-size:18px;font-weight:600;color:#2563EB">{{ debug.totalMs || 0 }} ms</div></div></el-col>
          </el-row>
          <el-collapse>
            <el-collapse-item title="查看命中分块与打分明细">
              <el-table :data="result.retrieved || []" size="small" stripe>
                <el-table-column prop="rank" label="排名" width="60" />
                <el-table-column prop="fileName" label="来源文档" width="180" show-overflow-tooltip />
                <el-table-column prop="pageNo" label="页" width="55" />
                <el-table-column prop="content" label="内容" min-width="220" show-overflow-tooltip />
                <el-table-column prop="vectorScore" label="向量分" width="80" />
                <el-table-column prop="bm25Score" label="BM25" width="80" />
                <el-table-column prop="finalScore" label="最终分" width="80" />
              </el-table>
            </el-collapse-item>
          </el-collapse>
        </div>
      </el-col>

      <el-col :span="8">
        <div class="zr-card">
          <div class="zr-card-title">最近问答</div>
          <div v-if="!logs.length" class="zr-muted" style="font-size:12px">暂无记录</div>
          <div v-for="l in logs" :key="l.id" style="padding:8px 0;border-bottom:1px solid #f0f1f4;cursor:pointer"
            @click="question = l.question">
            <div style="display:flex;justify-content:space-between;gap:8px">
              <span style="font-size:13px;line-height:1.4">{{ l.question }}</span>
              <el-tag :type="l.refused ? 'warning' : 'success'" size="small">{{ l.refused ? '拒答' : '命中' }}</el-tag>
            </div>
            <div class="zr-muted" style="font-size:11px;margin-top:4px">{{ l.createTime }} · {{ l.hitCount }} 分块</div>
          </div>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api'

const question = ref('')
const strategy = ref('HYBRID_RERANK')
const loading = ref(false)
const result = ref(null)
const logs = ref([])
const debug = computed(() => result.value?.debug || {})
const samples = [
  '单笔采购金额超过多少需要分管副总审批？',
  '质检部按哪个抽样标准执行检验？',
  'A 级供应商可以享受哪些待遇？',
  '公司员工食堂的午餐菜单是什么？'
]

function escapeHtml(s) {
  return String(s || '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
}
function renderAnswer(s) {
  return escapeHtml(s).replace(/\[(\d+)\]/g, '<span class="zr-cite-num">[$1]</span>')
}

async function ask() {
  if (!question.value.trim()) { ElMessage.warning('请输入问题'); return }
  loading.value = true
  try {
    result.value = await api.ask({ question: question.value.trim(), strategy: strategy.value })
    const d = await api.queryLogs({ page: 1, size: 8 })
    logs.value = d.records || []
  } finally { loading.value = false }
}

onMounted(async () => {
  const d = await api.queryLogs({ page: 1, size: 8 })
  logs.value = d.records || []
})
</script>
