<template>
  <div class="zr-page">
    <div class="zr-card">
      <div class="zr-card-title">上传知识文档
        <span class="zr-muted" style="font-size:12px;font-weight:400">支持 PDF / DOCX / MD / TXT，单文件 ≤ 10MB，自动解析分块并生成向量</span>
      </div>
      <el-upload
        drag
        multiple
        :auto-upload="true"
        :action="'/api/kb/documents'"
        accept=".pdf,.docx,.md,.txt"
        :before-upload="beforeUpload"
        :on-success="onUploadSuccess"
        :on-error="onUploadError"
      >
        <el-icon class="el-icon--upload" style="font-size:38px;color:#2563EB"><UploadFilled /></el-icon>
        <div class="el-upload__text">将文件拖到此处，或 <em>点击上传</em></div>
        <template #tip>
          <div class="el-upload__tip">按 SHA-256 校验幂等去重，重复上传同一文件不会重复入库</div>
        </template>
      </el-upload>
    </div>

    <div class="zr-card">
      <div class="zr-card-title">文档列表
        <el-button size="small" @click="load"><el-icon><Refresh /></el-icon> 刷新</el-button>
      </div>
      <el-table :data="rows" size="small" stripe v-loading="loading">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="fileName" label="文件名" min-width="220" show-overflow-tooltip />
        <el-table-column prop="fileType" label="类型" width="80" />
        <el-table-column label="大小" width="100">
          <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
        </el-table-column>
        <el-table-column prop="chunkCount" label="分块数" width="80" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 'INDEXED' ? 'success' : row.status === 'FAILED' ? 'danger' : 'warning'" size="small">
              {{ row.status === 'INDEXED' ? '已索引' : row.status === 'FAILED' ? '失败' : '解析中' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="上传时间" width="160" />
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">分块详情</el-button>
            <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div style="display:flex;justify-content:flex-end;margin-top:12px">
        <el-pagination layout="total, prev, pager, next" :total="total" :page-size="size" v-model:current-page="page" @current-change="load" />
      </div>
    </div>

    <el-drawer v-model="drawer" :title="detailDoc?.fileName || '分块详情'" size="600px">
      <template v-if="detailDoc">
        <el-descriptions :column="2" size="small" border style="margin-bottom:16px">
          <el-descriptions-item label="文档标题">{{ detailDoc.docTitle }}</el-descriptions-item>
          <el-descriptions-item label="分块数">{{ detailDoc.chunkCount }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ detailDoc.status }}</el-descriptions-item>
          <el-descriptions-item label="向量模型">{{ detailDoc.embeddingModel || 'hash-1024' }}</el-descriptions-item>
        </el-descriptions>
        <el-alert v-if="detailDoc.errorMessage" :title="detailDoc.errorMessage" type="error" :closable="false" style="margin-bottom:12px" />
        <div style="font-weight:600;margin-bottom:10px">分块内容（{{ chunks.length }}）</div>
        <div v-for="c in chunks" :key="c.id" class="zr-card" style="padding:12px 14px;margin-bottom:10px">
          <div style="display:flex;gap:8px;align-items:center;margin-bottom:8px">
            <el-tag size="small" type="primary">#{{ c.chunkIndex }}</el-tag>
            <el-tag size="small" type="info">第 {{ c.pageNo }} 页</el-tag>
            <span style="font-size:12px;color:#6b7280">{{ c.sectionTitle || '正文' }} · {{ c.tokenCount }} tokens</span>
          </div>
          <div class="zr-code" style="max-height:180px;overflow:auto">{{ c.content }}</div>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'

const rows = ref([]), total = ref(0), page = ref(1), size = 10, loading = ref(false)
const drawer = ref(false), detailDoc = ref(null), chunks = ref([])

function formatSize(n) {
  if (!n) return '0 B'
  return n < 1024 ? n + ' B' : n < 1048576 ? (n / 1024).toFixed(1) + ' KB' : (n / 1048576).toFixed(2) + ' MB'
}

async function load() {
  loading.value = true
  try {
    const d = await api.documents({ page: page.value, size })
    rows.value = d.records || []
    total.value = d.total || 0
  } finally { loading.value = false }
}

function beforeUpload(file) {
  const ok = /\.(pdf|docx|md|txt)$/i.test(file.name)
  if (!ok) ElMessage.error('仅支持 PDF / DOCX / MD / TXT')
  if (file.size > 10 * 1024 * 1024) { ElMessage.error('文件不能超过 10MB'); return false }
  return ok
}

function onUploadSuccess(d) {
  ElMessage.success(`入库完成：${d.fileName}（${d.chunkCount} 个分块，${d.status === 'INDEXED' ? '已索引' : d.status}）`)
  load()
}

function onUploadError() { ElMessage.error('上传失败，请检查文件格式或后端日志') }

async function openDetail(row) {
  const d = await api.documentDetail(row.id)
  detailDoc.value = d.document
  chunks.value = d.chunks || []
  drawer.value = true
}

async function remove(row) {
  await ElMessageBox.confirm(`确认删除「${row.fileName}」及其全部分块？`, '删除确认', { type: 'warning' })
  await api.deleteDocument(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>
