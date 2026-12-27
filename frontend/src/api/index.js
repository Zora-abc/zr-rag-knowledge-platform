import axios from 'axios'
import { ElMessage } from 'element-plus'

const request = axios.create({ baseURL: '/api', timeout: 120000 })

request.interceptors.response.use(
  resp => {
    const data = resp.data
    if (data && typeof data === 'object' && 'code' in data) {
      if (data.code === 200) return data.data
      ElMessage.error(data.message || '请求失败')
      return Promise.reject(data)
    }
    return data
  },
  err => {
    const msg = err.response?.data?.message || err.message || '网络异常'
    ElMessage.error(msg)
    return Promise.reject(err)
  }
)

export const api = {
  stats: () => request.get('/kb/stats'),
  documents: params => request.get('/kb/documents', { params }),
  documentDetail: id => request.get('/kb/documents/' + id),
  uploadDocument: formData => request.post('/kb/documents', formData),
  deleteDocument: id => request.delete('/kb/documents/' + id),
  ask: data => request.post('/kb/ask', data),
  search: data => request.post('/kb/search', data),
  queryLogs: params => request.get('/kb/query-logs', { params }),
  evalCases: () => request.get('/kb/eval/cases'),
  evalImport: json => request.post('/kb/eval/import', json, { headers: { 'Content-Type': 'application/json' } }),
  evalRun: strategy => request.post('/kb/eval/run', { strategy }),
  evalRuns: params => request.get('/kb/eval/runs', { params }),
  evalRunDetail: id => request.get('/kb/eval/runs/' + id)
}

export default request
