import { createRouter, createWebHistory } from 'vue-router'
import Layout from '../layout/Layout.vue'

const routes = [
  {
    path: '/', component: Layout, redirect: '/dashboard',
    children: [
      { path: 'dashboard', component: () => import('../views/Dashboard.vue'), meta: { title: '工作台' } },
      { path: 'documents', component: () => import('../views/Documents.vue'), meta: { title: '文档管理' } },
      { path: 'ask', component: () => import('../views/Ask.vue'), meta: { title: '智能问答' } },
      { path: 'retrieval', component: () => import('../views/RetrievalDebug.vue'), meta: { title: '检索调试' } },
      { path: 'evaluation', component: () => import('../views/Evaluation.vue'), meta: { title: '评测中心' } }
    ]
  }
]

export default createRouter({ history: createWebHistory(), routes })
